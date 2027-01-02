package com.example.noteapp.sync

import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.DriveStorage
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.forms.FormDataContent
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.Base64
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** A person, their browser and Google, all pretended; the address the browser comes back to is a real one. */
class BrowserSignInTest {
    private val folder = Files.createTempDirectory("sign-in").toFile()
    private val file = File(folder, "accounts.json")
    private val registrations = Registrations(File(folder, "none"), Properties().apply { setProperty("google.desktop.clientId", "app"); setProperty("google.desktop.clientSecret", "not one"); setProperty("onedrive.clientId", "ms") })

    private val asked = mutableListOf<Map<String, String>>()
    private var tokens: (Map<String, String>) -> Pair<Int, String> = { 200 to """{"access_token":"a${asked.size}","expires_in":3600,"refresh_token":"r1","scope":"openid ${DriveStorage.SCOPE}"}""" }
    private var email = "me@example.com"
    private val used = mutableListOf<String?>()
    private var now = 0L
    private var opened: Url? = null
    private var pages = mutableListOf<Pair<Int, String>>()

    private val client = HttpClient(MockEngine { request ->
        val json = headersOf("Content-Type", "application/json")
        if (request.url.encodedPath.endsWith("/token")) {
            val form = (request.body as FormDataContent).formData
            asked += form.names().associateWith { form[it]!! }
            val (status, text) = tokens(asked.last())
            respond(text, HttpStatusCode.fromValue(status), json)
        } else {
            used += request.headers["Authorization"]
            if (request.url.host == "graph.microsoft.com") respond("""{"parentReference":{"driveId":"d"},"createdBy":{"user":{"displayName":"Me"}}}""", HttpStatusCode.OK, json)
            else respond("""{"user":{"emailAddress":"$email","permissionId":"id-$email"}}""", HttpStatusCode.OK, json)
        }
    })

    private fun visit(address: String) {
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        pages += connection.responseCode to (if (connection.responseCode == 200) connection.inputStream.readBytes().decodeToString() else "")
    }

    /** Presses Allow, or whatever [answer] says, given where to go back to and what to repeat. */
    private fun provider(server: SignInServer = SignInServer.GOOGLE, purpose: String = "", answer: (back: String, state: String) -> List<String> = { back, state -> listOf("$back/?state=$state&code=4%2Fc") }) = BrowserProvider(
        server, registrations, KeptAccounts(file, NoSeal), client, FileSystem.SYSTEM, folder.toOkioPath(),
        doors = { to, _, state ->
            BrowserAnswer(to.host, state, page = { allowed -> "allowed $allowed" }, browse = { address ->
                val url = Url(address).also { opened = it }
                answer(url.parameters["redirect_uri"]!!, URLEncoder.encode(url.parameters["state"], "UTF-8")).forEach(::visit)
                true
            })
        },
        secretBytes = JavaCrypto::randomBytes, nowMillis = { now }, purpose = purpose,
    )

    @Test
    fun signsInAndIsStillSignedInTheNextTime() = runBlocking {
        val google = provider()
        assertTrue(google.isAvailable)
        assertNull(google.user.value)
        assertEquals(SignInStep.Done, google.signIn())
        assertEquals(CloudUser("id-me@example.com", "me@example.com"), google.user.value)
        assertEquals("a1", google.token(false))

        val question = opened!!.parameters
        val given = asked.single()
        assertEquals("4/c", given["code"])
        assertEquals("not one", given["client_secret"])
        assertEquals(question["redirect_uri"], given["redirect_uri"])
        val hash = MessageDigest.getInstance("SHA-256").digest(given["code_verifier"]!!.encodeToByteArray())
        assertEquals(question["code_challenge"], Base64.getUrlEncoder().withoutPadding().encodeToString(hash))
        assertEquals("offline", question["access_type"])
        assertEquals(DriveStorage.SCOPE, question["scope"])
        assertTrue(question["redirect_uri"]!!.startsWith("http://127.0.0.1:"))
        assertEquals(listOf(200 to "allowed true"), pages)

        val later = provider()
        assertEquals("me@example.com", later.user.value?.label)
        assertEquals("a2", later.token(false))
        assertEquals("refresh_token" to "r1", asked.last()["grant_type"] to asked.last()["refresh_token"])
    }

    @Test
    fun aTokenIsUsedUntilItRunsOut() = runBlocking {
        val google = provider().apply { signIn() }
        now = 3_500_000
        assertEquals("a1", google.token(false))
        now = 3_545_000
        assertEquals("a2", google.token(false))
        assertEquals("a3", google.token(refresh = true))
    }

    @Test
    fun aNewLastingTokenReplacesTheOldOne() = runBlocking {
        val microsoft = provider(SignInServer.MICROSOFT)
        microsoft.signIn()
        assertTrue(opened!!.parameters["redirect_uri"]!!.startsWith("http://localhost:"))
        assertNull(asked.single()["client_secret"])
        tokens = { 200 to """{"access_token":"x","expires_in":1,"refresh_token":"r2"}""" }
        microsoft.token(true)
        provider(SignInServer.MICROSOFT).token(true)
        assertEquals("r2", asked.last()["refresh_token"])
        assertNull(provider().user.value, "the other service is not signed in to")
    }

    @Test
    fun onlyTheRightPageIsListenedTo() = runBlocking {
        provider { back, state -> listOf("$back/?state=other&code=stolen", "$back/favicon.ico", "$back/?code=none", "$back/?state=$state&code=right") }.signIn()
        assertEquals("right", asked.single()["code"])
        assertEquals(listOf(404, 404, 404, 200), pages.map { it.first })
    }

    @Test
    fun whoeverSaysNoStaysWhoTheyWere() = runBlocking {
        provider().signIn()
        val again = provider { back, state -> listOf("$back/?state=$state&error=access_denied") }
        assertEquals(SignInStep.Cancelled, again.signIn())
        assertEquals("allowed false", pages.last().second)
        assertEquals("me@example.com", again.user.value?.label)
        assertEquals("me@example.com", provider().user.value?.label)
    }

    @Test
    fun theBackupIsSignedInToByItself() = runBlocking {
        provider().signIn()
        email = "second@example.com"
        val backup = provider(purpose = CloudProviders.FOR_BACKUP)
        assertNull(backup.user.value)
        backup.signIn()
        assertEquals("me@example.com" to "second@example.com", provider().user.value?.label to provider(purpose = CloudProviders.FOR_BACKUP).user.value?.label)
        backup.signOut()
        assertEquals("me@example.com" to null, provider().user.value?.label to provider(purpose = CloudProviders.FOR_BACKUP).user.value?.label)
    }

    @Test
    fun withoutTheTickNothingIsKept() {
        tokens = { 200 to """{"access_token":"a","expires_in":3600,"refresh_token":"r","scope":"openid"}""" }
        val google = provider()
        assertFailsWith<NotAllowed> { runBlocking { google.signIn() } }
        assertNull(google.user.value)
        assertFalse(file.exists())
    }

    @Test
    fun whatTheServiceSaysIsPutIntoWords(): Unit = runBlocking {
        val google = provider().apply { signIn() }
        fun refused(status: Int, error: String) { tokens = { status to """{"error":"$error"}""" } }
        refused(400, "invalid_grant"); assertFailsWith<SyncProblem.SignInNeeded> { google.token(true) }
        refused(401, "invalid_client"); assertFailsWith<AppNotRegistered> { google.token(true) }
        refused(503, "oh"); assertFailsWith<SyncProblem.TryLater> { google.token(true) }
        refused(400, "invalid_scope"); assertFailsWith<SyncProblem.Refused> { google.token(true) }
        tokens = { throw java.io.IOException("no line") }; assertFailsWith<SyncProblem.Offline> { google.token(true) }
        assertEquals("me@example.com", google.user.value?.label, "signed out by none of these")
    }

    @Test
    fun signingOutForgets(): Unit = runBlocking {
        val google = provider().apply { signIn(); signOut() }
        assertNull(google.user.value)
        assertFailsWith<SyncProblem.SignInNeeded> { google.token(false) }
        assertNull(provider().user.value)
        assertFalse("r1" in file.readText())
    }

    @Test
    fun aComputerWithoutABrowserSaysSo() {
        val google = BrowserProvider(SignInServer.GOOGLE, registrations, KeptAccounts(file, NoSeal), client, FileSystem.SYSTEM, folder.toOkioPath(), { to, _, state -> BrowserAnswer(to.host, state, { "" }) }, JavaCrypto::randomBytes)
        assertFailsWith<NoBrowser> { runBlocking { google.signIn() } }
    }

    @Test
    fun theTokenCanBeReadByItsOwnerOnly() {
        KeptAccounts(file, NoSeal).keep("a", SignedIn(CloudUser("1", "me"), "secret"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
        val other = object : Seal { override fun close(text: String) = "sealed"; override fun open(closed: String): String? = null }
        KeptAccounts(file, other).keep("b", SignedIn(CloudUser("2", "you"), "secret 2"))
        assertFalse("secret 2" in file.readText())
        assertNull(KeptAccounts(file, other).account("b"), "somebody else's")
        assertEquals("secret", KeptAccounts(file, NoSeal).account("a")?.refreshToken)
        file.writeText("not json")
        assertNull(KeptAccounts(file, NoSeal).account("a"))
    }
}

class RegistrationsTest {
    private val folder = Files.createTempDirectory("sync-setup").toFile()
    private val built = Properties().apply { setProperty("onedrive.clientId", " built "); setProperty("google.desktop.clientId", "") }
    private val registrations = Registrations(folder, built)
    private fun put(name: String, text: String) = File(folder, name).writeText(text)

    @Test
    fun nothingIsThereUntilItIsPutThere() {
        assertNull(registrations.of(CloudService.GOOGLE_DRIVE))
        assertEquals("built", registrations.of(CloudService.ONEDRIVE)?.clientId)
        assertNull(Registrations(File(folder, "missing")).of(CloudService.ONEDRIVE))
        put("web.json", """{"web":{"client_id":"wrong kind"}}""")
        put("broken.json", "{")
        assertNull(registrations.of(CloudService.GOOGLE_DRIVE))
        put("client_secret_1-a.apps.googleusercontent.com.json", """{"installed":{"client_id":"1-a","client_secret":"s","redirect_uris":["http://localhost"]}}""")
        assertEquals(Registration("1-a", "s"), registrations.of(CloudService.GOOGLE_DRIVE))
    }

    @Test
    fun anIdFromNotepadIsFound() {
        put("OneDrive.txt.txt", "\uFEFFID: 1234ABCD-12ab-34cd-56ef-1234567890ab\r\n")
        assertEquals("1234abcd-12ab-34cd-56ef-1234567890ab", registrations.of(CloudService.ONEDRIVE)?.clientId)
    }
}
