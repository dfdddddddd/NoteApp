@file:OptIn(ExperimentalForeignApi::class)


package com.example.noteapp.sync

import androidx.compose.runtime.Composable
import com.example.noteapp.backup.BackupService
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.di.inject
import com.example.noteapp.platform.AppScreen
import com.example.noteapp.platform.Keychain
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.platform.onMainThread
import kotlin.concurrent.Volatile
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLQueryItem
import platform.Network.nw_path_get_status
import platform.Network.nw_path_is_expensive
import platform.Network.nw_path_monitor_cancel
import platform.Network.nw_path_monitor_create
import platform.Network.nw_path_monitor_set_queue
import platform.Network.nw_path_monitor_set_update_handler
import platform.Network.nw_path_monitor_start
import platform.Network.nw_path_monitor_t
import platform.Network.nw_path_status_satisfied
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import platform.darwin.dispatch_get_main_queue

/** Not used: the browser window belongs to [BrowserProvider]. */
actual class SignInQuestion
actual class SignInAnswer

@Composable
actual fun rememberSignInWindow(onAnswer: (SignInAnswer?) -> Unit): (SignInQuestion) -> Unit = {}

/**
 * What the services know the app by: put into the app when it was made ([built], from `config/app-config.properties`),
 * or in files that the person puts into [folder]. See docs/SYNC-SETUP.md.
 */
class AppleRegistrations(val folder: Path, private val built: String?) : AppRegistrations {
    override fun of(service: CloudService): Registration? = texts().firstNotNullOfOrNull { idIn(it, service) }?.let(::Registration)

    private fun texts(): Sequence<String> = sequence {
        for (file in deviceFiles.listOrNull(folder).orEmpty().sortedBy { it.name }) {
            if ((deviceFiles.metadataOrNull(file)?.size ?: 0L) in 1..LONGEST) runCatching { deviceFiles.read(file) { readUtf8() } }.getOrNull()?.let { yield(it) }
        }
        built?.let { yield(it) }
    }

    private companion object { const val LONGEST = 100_000L }
}

/** Signs in in the system's own browser window over the app, which shows whose page it is and which the app cannot see into. */
class AppleSignInDoor(server: SignInServer, registration: Registration, private val state: String) : SignInDoor {
    private val scheme: String
    override val address: String
    private val said = CompletableDeferred<BrowserSaid?>()
    private var session: ASWebAuthenticationSession? = null

    /** The session does not hold on to it. */
    private val overTheApp = OverTheApp()

    init { wayBack(server.service, registration.clientId).let { (scheme, address) -> this.scheme = scheme; this.address = address } }

    /** A class and not an object, which the compiler cannot make of one of Apple's classes. */
    private class OverTheApp : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
        override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor = AppScreen.root?.view?.window ?: UIWindow()
    }

    override fun open(page: String): Boolean {
        val url = NSURL.URLWithString(page) ?: return false
        onMainThread {
            val made = ASWebAuthenticationSession(uRL = url, callbackURLScheme = scheme) { back, _ -> said.complete(back?.let(::answerIn)) }
            made.presentationContextProvider = overTheApp
            session = made
            if (!made.start()) said.complete(null)
        }
        return true
    }

    /** An address with another state is not an answer to us. */
    private fun answerIn(back: NSURL): BrowserSaid? {
        val given = NSURLComponents(uRL = back, resolvingAgainstBaseURL = false).queryItems.orEmpty().associate { (it as NSURLQueryItem).name to it.value }
        return if (given["state"] != state) null else BrowserSaid(given["code"], given["error"]).takeIf { it.code != null || it.error != null }
    }

    override suspend fun await(): BrowserSaid? = said.await()

    override fun close() = onMainThread { session?.cancel() }
}

/** Who is signed in, in the system's keychain. */
object KeychainSignIns : SignIns {
    private fun nameOf(key: String) = "signed-in-$key"

    override fun account(key: String): SignedIn? = runCatching {
        val entry = Json.parseToJsonElement(Keychain.get(nameOf(key))!!.decodeToString()).jsonObject
        fun text(name: String) = entry.getValue(name).jsonPrimitive.content
        SignedIn(CloudUser(text("id"), text("label")), text("token"))
    }.getOrNull()

    override fun keep(key: String, account: SignedIn?) {
        if (account == null) return Keychain.delete(nameOf(key))
        val entry = JsonObject(mapOf("id" to JsonPrimitive(account.user.id), "label" to JsonPrimitive(account.user.label), "token" to JsonPrimitive(account.refreshToken)))
        check(Keychain.put(nameOf(key), entry.toString().encodeToByteArray())) { "the keychain does not take it" }
    }
}

class KeychainSecret(private val name: String) : com.example.noteapp.together.KeptSecret {
    override fun get(): String? = Keychain.get(name)?.decodeToString()
    override fun put(text: String?) { if (text == null) Keychain.delete(name) else Keychain.put(name, text.encodeToByteArray()) }
}

/** The system says what connection there is, a moment after it is first asked. Until then there is taken to be one. */
actual class DeviceConnection {
    @Volatile private var latest = Connection(connected = true, metered = false)
    private var changed: () -> Unit = {}
    private val monitor: nw_path_monitor_t = nw_path_monitor_create()

    init {
        nw_path_monitor_set_queue(monitor, dispatch_get_main_queue())
        nw_path_monitor_set_update_handler(monitor) { path ->
            val now = Connection(nw_path_get_status(path) == nw_path_status_satisfied, nw_path_is_expensive(path))
            if (now != latest) { latest = now; changed() }
        }
        nw_path_monitor_start(monitor)
    }

    actual fun now(): Connection = latest
    actual fun watch(onChange: () -> Unit) { changed = onChange }
    actual fun stop() { changed = {} }
}

/** iOS lets an app that was left go on for half a minute. What is not sent by then is sent the next time. */
actual fun syncAfterLeaving(status: SyncStatus, backup: BackupStatus, network: SyncNetwork) {
    val app = UIApplication.sharedApplication
    var task = UIBackgroundTaskInvalid
    fun end() { if (task != UIBackgroundTaskInvalid) { app.endBackgroundTask(task); task = UIBackgroundTaskInvalid } }
    task = app.beginBackgroundTaskWithExpirationHandler(::end)
    CoroutineScope(Dispatchers.Main).launch {
        // Notes that were open are written down first, by whoever closes them.
        withTimeoutOrNull(LONGEST_AFTERWARDS_MILLIS) {
            val copying = inject<BackupService>().request(all = true)
            inject<SyncService>().now()
            copying?.join()
        }
        end()
    }
}

private const val LONGEST_AFTERWARDS_MILLIS = 25_000L
