package com.example.noteapp.together

import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.sync.NoSeal
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath

class OwnServerTest {
    private val directory = Files.createTempDirectory("own").toFile()
    private val port = ServerSocket(0).use { it.localPort }
    private val secret = SecretInSealedFile(directory.resolve("password"), NoSeal)
    private fun book() = TogetherBook(FileSystem.SYSTEM, directory.toOkioPath() / "together.json", secret)

    @AfterTest fun clean() { directory.deleteRecursively() }

    @Test
    fun othersMeetHereWhileItIsOnAndItIsOnAgainTheNextTime() = runBlocking {
        val invite = LiveInvite.new("127.0.0.1:$port", NoteId("note00000001"), JavaCrypto)
        suspend fun reaches(password: String) = runCatching {
            KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { password }.connect(invite.url, "0123456789abcdef".repeat(2)).close()
        }.isSuccess
        val first = OwnServer(book(), port)
        assertFalse(first.state.value.isOn)
        first.set(true)
        assertTrue(first.state.value.isOn)
        val password = first.password
        assertEquals(12, password.length)
        assertTrue(reaches(password))
        assertFalse(reaches("guess"))
        first.close()
        assertFalse(reaches(password))
        val next = OwnServer(book(), port)
        assertTrue(next.state.value.isOn && next.password == password)
        next.set(false)
        assertFalse(OwnServer(book(), port).state.value.isOn)
    }

    @Test
    fun aPortThatIsTakenIsSaid() = ServerSocket(port).use {
        val server = OwnServer(book(), port)
        server.set(true)
        assertTrue(server.state.value.isPortTaken && !server.state.value.isOn)
    }

    @Test
    fun thePasswordIsKeptWhereOnlyItsOwnerReadsIt() {
        assertNull(secret.get())
        secret.put("open sesame")
        assertEquals("open sesame", secret.get())
        assertEquals("open sesame", book().password)
        val file = directory.resolve("password").toPath()
        assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(file)))
        book().password = ""
        assertNull(secret.get())
    }
}
