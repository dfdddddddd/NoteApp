package com.example.noteapp.sync

import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.together.KeptSecret
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** A real encrypted connection, to a server with a certificate it made for itself, as a NAS has. */
class NasLineTest {
    private val folder: File = Files.createTempDirectory("nas").toFile()
    private val servers = mutableListOf<HttpsServer>()
    private val told = mutableListOf<String?>()

    private fun keys(name: String): KeyStore {
        val file = folder.resolve("$name.p12")
        val tool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(tool, "-genkeypair", "-alias", "nas", "-keyalg", "EC", "-dname", "CN=$name", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "secret").redirectErrorStream(true).start()
        val said = made.inputStream.bufferedReader().readText()
        check(made.waitFor() == 0) { said }
        return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "secret".toCharArray()) } }
    }

    private fun certificateOf(keys: KeyStore) = keys.getCertificate("nas") as X509Certificate

    private fun serve(keys: KeyStore, port: Int = 0): Int {
        val context = SSLContext.getInstance("TLS").apply {
            init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, "secret".toCharArray()) }.keyManagers, null, null)
        }
        val server = HttpsServer.create(InetSocketAddress("127.0.0.1", port), 0)
        server.httpsConfigurator = HttpsConfigurator(context)
        server.createContext("/") { exchange ->
            told += exchange.requestHeaders.getFirst("Authorization")
            exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"nas\"")
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        server.start()
        servers += server
        return server.address.port
    }

    private class Secret : KeptSecret {
        var kept: String? = null
        override fun get() = kept
        override fun put(text: String?) { kept = text }
    }

    private val secret = Secret()
    private fun provider(lines: NasLines = NasLines(::JavaNasLine)) = NasProvider(lines, secret, FileSystem.SYSTEM, folder.toOkioPath() / "trial")
    private fun account(port: Int, certificate: String? = null) = NasAccount("https://127.0.0.1:$port", "home/NoteApp", "me", "pass", certificate)

    @AfterTest
    fun stop() { servers.forEach { it.stop(0) }; folder.deleteRecursively() }

    @Test
    fun aCertificateNobodyVouchesForIsShownBeforeThePasswordIsSent() = runBlocking {
        val keys = keys("synology")
        val port = serve(keys)
        val fingerprint = fingerprintOf(certificateOf(keys).encoded)
        val no = assertFailsWith<SyncProblem.ServerNotReady> { provider().connect(account(port)) }
        assertEquals(ServerFault.CERTIFICATE to fingerprint, no.fault to no.detail)
        assertEquals(emptyList(), told, "nothing was asked yet, so nobody has the password")
        // Agreed to, though it is made out to another name. That the password is wrong is heard over the connection.
        assertFailsWith<SyncProblem.SignInNeeded> { provider().connect(account(port, fingerprint)) }
        assertEquals(1, told.size)
        assertNull(secret.kept, "what does not work is not kept")
    }

    @Test
    fun anotherCertificateThanTheAgreedOneIsTurnedDown() = runBlocking {
        val (mine, theirs) = keys("mine") to keys("theirs")
        val port = serve(theirs)
        val no = assertFailsWith<SyncProblem.ServerNotReady> { provider().connect(account(port, fingerprintOf(certificateOf(mine).encoded))) }
        assertEquals(fingerprintOf(certificateOf(theirs).encoded), no.detail)
        assertEquals(emptyList(), told)
    }

    /** One that is in order, but for somebody else, is no better than none. */
    @Test
    fun aTrustedCertificateForAnotherNameIsTurnedDown() = runBlocking {
        val keys = keys("elsewhere.example.com")
        val trusted = KeyStore.getInstance("PKCS12").apply { load(null, null); setCertificateEntry("a", certificateOf(keys)) }
        val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trusted) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        val port = serve(keys)
        val no = assertFailsWith<SyncProblem.ServerNotReady> { provider { JavaNasLine(it, system) }.connect(account(port)) }
        assertEquals(ServerFault.CERTIFICATE, no.fault)
        assertEquals(emptyList(), told)
    }

    @Test
    fun nobodyThereIsNotACertificate() = runBlocking {
        val port = serve(keys("nas")).also { servers.single().stop(0) }
        val line = JavaNasLine(null)
        assertFailsWith<SyncProblem.Offline> { provider { line }.connect(account(port)) }
        Unit
    }
}
