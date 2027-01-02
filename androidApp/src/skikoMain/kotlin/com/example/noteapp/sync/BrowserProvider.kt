package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudAccess
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.DriveStorage
import com.example.noteapp.core.sync.cloud.OneDriveStorage
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.nowMillis
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.URLBuilder
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path

/** What differs from one service to the next. */
class SignInServer(
    val service: CloudService,
    /** Where the person signs in, and where a code is made into a token. */
    val authorize: String,
    val token: String,
    /** This computer, by the name that the service accepts. */
    val host: String = "localhost",
    val scopes: List<String>,
    /** What the person can take away while signing in, and without which nothing works. */
    val needed: String? = null,
    val extra: Map<String, String> = emptyMap(),
) {
    companion object {
        val GOOGLE = SignInServer(
            CloudService.GOOGLE_DRIVE,
            authorize = "https://accounts.google.com/o/oauth2/v2/auth", token = "https://oauth2.googleapis.com/token",
            host = "127.0.0.1", scopes = listOf(DriveStorage.SCOPE), needed = DriveStorage.SCOPE,
            // Without `consent` somebody who signed in before gets no token that lasts.
            extra = mapOf("access_type" to "offline", "prompt" to "consent select_account"),
        )

        /** `consumers`: an app folder of its own is something only personal accounts have. */
        val MICROSOFT = SignInServer(
            CloudService.ONEDRIVE,
            authorize = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize", token = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token",
            host = "localhost", scopes = OneDriveStorage.SCOPES, extra = mapOf("prompt" to "select_account"),
        )
    }
}

/** What a service knows this app by. Google gives an app on a computer a [secret] too, and says itself that it is none. */
data class Registration(val clientId: String, val secret: String? = null)

/** Where the app finds how it is registered with Google and Microsoft. */
fun interface AppRegistrations {
    fun of(service: CloudService): Registration?
}

/** Who is signed in, and what lets the app ask for access again without them. */
data class SignedIn(val user: CloudUser, val refreshToken: String)

/** Where that is kept, by the name of the service. */
interface SignIns {
    fun account(key: String): SignedIn?
    fun keep(key: String, account: SignedIn?)
}

/** What the browser came back with. One of the two is there. */
data class BrowserSaid(val code: String?, val error: String?)

/** Where the browser goes to sign in, and the way back. */
interface SignInDoor : AutoCloseable {
    /** Where the service sends the browser when it is done. */
    val address: String

    /** Shows [page] in a browser. False when there is none. */
    fun open(page: String): Boolean

    /** Null when the person closed it, where that can be known. */
    suspend fun await(): BrowserSaid?
}

fun interface SignInDoors {
    /** [state] is what the answer has to repeat, so that no other page can give one. */
    fun to(server: SignInServer, registration: Registration, state: String): SignInDoor
}

/** A service that is signed in to in a browser. The password is typed there, and never seen here. */
class BrowserProvider(
    private val server: SignInServer,
    private val registrations: AppRegistrations,
    private val accounts: SignIns,
    private val client: HttpClient,
    private val fileSystem: FileSystem,
    private val privateRoot: Path,
    private val doors: SignInDoors,
    /** From the system's generator for secrets. */
    private val secretBytes: (Int) -> ByteArray,
    /** Something to tell this sign-in from another one to the same service: see [CloudProviders.backup]. */
    private val purpose: String = "",
    private val nowMillis: () -> Long = ::nowMillis,
) : CloudProvider, CloudAccess {
    private class Access(val token: String, val untilMillis: Long)

    /** An answer to a request for a token. */
    private class Granted(val access: Access, val refreshToken: String?, val scopes: Set<String>?)

    override val service: CloudService = server.service
    override val isAvailable: Boolean get() = registrations.of(service) != null

    private val key = service.name + purpose
    private val one = Mutex()
    @Volatile private var account: SignedIn? = accounts.account(key)
    @Volatile private var access: Access? = null
    private val state = MutableStateFlow(account?.user)
    override val user: StateFlow<CloudUser?> = state.asStateFlow()

    override suspend fun signIn(): SignInStep = withContext(ioDispatcher) {
        val registration = registrations.of(service) ?: throw AppNotRegistered()
        val verifier = random()
        val expected = random()
        val granted = doors.to(server, registration, expected).use { door ->
            val address = URLBuilder(server.authorize).apply {
                parameters.append("client_id", registration.clientId)
                parameters.append("response_type", "code")
                parameters.append("redirect_uri", door.address)
                parameters.append("scope", server.scopes.joinToString(" "))
                parameters.append("state", expected)
                parameters.append("code_challenge", verifier.encodeUtf8().sha256().base64Url().trimEnd('='))
                parameters.append("code_challenge_method", "S256")
                server.extra.forEach { (name, value) -> parameters.append(name, value) }
            }.buildString()
            if (!door.open(address)) throw NoBrowser()
            val said = withTimeoutOrNull(LONGEST_SIGN_IN_MILLIS) { door.await() } ?: return@withContext SignInStep.Cancelled
            val code = said.code ?: if (said.error == "access_denied") return@withContext SignInStep.Cancelled else throw refusal(said.error, null)
            ask(registration, mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to door.address, "code_verifier" to verifier))
        }
        if (server.needed != null && granted.scopes != null && server.needed !in granted.scopes) throw NotAllowed()
        val refreshToken = granted.refreshToken ?: throw refusal("no_refresh_token", null)
        // Who it was that signed in is asked with the new token, and nothing changes here until that is known.
        val fresh = userOf(storage(object : CloudAccess {
            override suspend fun token(refresh: Boolean) = granted.access.token
        }))
        one.withLock {
            access = granted.access
            keep(SignedIn(fresh, refreshToken))
        }
        SignInStep.Done
    }

    /** All of it happens in [signIn]. */
    override suspend fun finishSignIn(answer: SignInAnswer?): Boolean = false

    override suspend fun token(refresh: Boolean): String = one.withLock {
        val signedIn = account ?: throw SyncProblem.SignInNeeded()
        access?.takeIf { !refresh && it.untilMillis > nowMillis() }?.let { return it.token }
        val registration = registrations.of(service) ?: throw AppNotRegistered()
        val granted = ask(registration, mapOf("grant_type" to "refresh_token", "refresh_token" to signedIn.refreshToken, "scope" to server.scopes.joinToString(" ")))
        access = granted.access
        // Microsoft hands out a new one each time, and the old one runs out.
        if (granted.refreshToken != null && granted.refreshToken != signedIn.refreshToken) keep(signedIn.copy(refreshToken = granted.refreshToken))
        granted.access.token
    }

    /** Only here: telling Google to forget it would sign out the tablet as well. */
    override suspend fun signOut() = one.withLock {
        access = null
        keep(null)
    }

    private suspend fun keep(changed: SignedIn?) {
        withContext(ioDispatcher) { accounts.keep(key, changed) }
        account = changed
        state.value = changed?.user
    }

    override fun storage(): SyncStorage = storage(this)

    private fun storage(access: CloudAccess): SyncStorage = when (service) {
        CloudService.ONEDRIVE -> OneDriveStorage(client, access, fileSystem, privateRoot / "onedrive$purpose-index.json")
        else -> DriveStorage(client, access, fileSystem, privateRoot / "drive$purpose-index.json")
    }

    private suspend fun userOf(storage: SyncStorage): CloudUser = when (storage) {
        is OneDriveStorage -> storage.user()
        else -> (storage as DriveStorage).user()
    }

    private suspend fun ask(registration: Registration, question: Map<String, String>): Granted {
        val (status, text) = try {
            val answer = client.submitForm(server.token, parameters {
                append("client_id", registration.clientId)
                registration.secret?.let { append("client_secret", it) }
                question.forEach { (name, value) -> append(name, value) }
            })
            answer.status to answer.bodyAsText()
        } catch (broken: okio.IOException) {
            throw SyncProblem.Offline(broken)
        }
        val said = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
        fun word(name: String) = (said?.get(name) as? JsonPrimitive)?.contentOrNull
        val token = word("access_token")
        if (!status.isSuccess() || token == null) {
            if (status.value >= 500 || status.value == 429) throw SyncProblem.TryLater(PAUSE_SECONDS)
            throw refusal(word("error"), word("error_description"))
        }
        val lasts = word("expires_in")?.toLongOrNull() ?: 0
        return Granted(
            Access(token, nowMillis() + (lasts - EARLIER_SECONDS) * 1000), word("refresh_token"),
            word("scope")?.split(' ')?.toSet(),
        )
    }

    private fun refusal(error: String?, description: String?): Exception = when (error) {
        "invalid_grant" -> SyncProblem.SignInNeeded()
        "invalid_client", "unauthorized_client" -> AppNotRegistered()
        else -> SyncProblem.Refused("${service.name()}: ${error ?: "no answer"} ${description.orEmpty()}".trim())
    }

    private fun random(): String = secretBytes(32).toByteString().base64Url().trimEnd('=')

    private companion object {
        /** Finding a password and a phone for the second step takes a while. */
        const val LONGEST_SIGN_IN_MILLIS = 15 * 60 * 1000L
        const val PAUSE_SECONDS = 60L

        /** A token is renewed this long before it runs out. */
        const val EARLIER_SECONDS = 60L
    }
}
