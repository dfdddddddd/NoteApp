package com.example.noteapp.server

import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveConnection
import com.example.noteapp.core.live.LiveRefused
import com.example.noteapp.core.live.LiveTrouble
import com.example.noteapp.core.live.ServerPass
import com.example.noteapp.core.platform.JavaCrypto
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class PassesTest {
    private val directory = Files.createTempDirectory("passes").toFile()
    private val file = directory.resolve("passes.txt")
    private val key = "k".repeat(40)
    private val book = PassBook(file, key)
    private var today = Instant.parse("2027-01-02T10:00:00Z")
    private var server: RelayServer? = null
    private val month = Duration.ofDays(30)

    @AfterTest fun clean() { server?.stop(); directory.deleteRecursively() }

    private fun room(number: Int) = "%032x".format(number)

    private suspend fun goes(password: String?, room: String, port: Int): LiveConnection =
        KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { password }.connect("ws://127.0.0.1:$port${RelayServer.PATH}", room)

    private suspend fun refused(password: String?, room: String, port: Int) = assertFailsWith<LiveRefused> { goes(password, room, port) }.trouble

    @Test
    fun whoHasAPassBeginsAndInvitesOthersWhoHaveNone() = runBlocking {
        val pass = book.add(month, "order 1", today)
        val on = RelayServer(0, PassDoor(book, roomsEach = 1) { today }, host = "127.0.0.1").also { it.start(); server = it }
        val port = on.boundPort()
        assertEquals("ok", HttpClient(OkHttp).get("http://127.0.0.1:$port${RelayServer.HEALTH}").bodyAsText())
        assertEquals(LiveTrouble.NOBODY_THERE, refused(null, room(1), port))
        assertEquals(LiveTrouble.PASSWORD, refused("open sesame", room(1), port))
        // One letter of the secret is another.
        assertEquals(LiveTrouble.PASSWORD, refused(pass.dropLast(1) + if (pass.last() == 'a') 'b' else 'a', room(1), port))
        val host = goes(pass, room(1), port)
        val guest = goes(null, room(1), port)
        assertEquals(LiveTrouble.FULL, refused(pass, room(2), port))
        host.close(); guest.close()
        // Its place is free again as soon as both have gone.
        withTimeout(5_000) { while (on.relay.roomCount() > 0) kotlinx.coroutines.delay(20) }
        goes(pass, room(2), port).close()
    }

    @Test
    fun onePassIsWorthNothingOnceItHasRunOutOrWasStopped() = runBlocking {
        val id = assertNotNull(ServerPass.parse(book.add(month, "", today))).id
        val door = PassDoor(book) { today }
        suspend fun begins() = door.begins(room(1), "c", "$id:" + Relay.proofOf(book.secretOf(id), room(1), "c")) is Doorkeeper.Entry.Welcome
        assertTrue(begins())
        today += Duration.ofDays(31)
        assertFalse(begins())
        assertTrue(book.extend(id, month, today) && begins())
        // Another program changes the file while the server runs.
        PassBook(file, key).stop(id)
        assertFalse(begins())
        assertFalse(book.extend("nobody2222", month))
        // What was overheard is worth nothing for another room or another time.
        assertNull(door.begins(room(2), "c", "$id:" + Relay.proofOf(book.secretOf(id), room(1), "c")))
    }

    @Test
    fun theFileGivesNobodyAPass() {
        val pass = assertNotNull(ServerPass.parse(book.add(month, "order\t2\nx", today)))
        assertFalse(pass.secret in file.readText())
        assertEquals("order 2 x", PassBook(file, key).find(pass.id)?.note)
        assertEquals(pass.text(), PassBook(file, key).textOf(pass.id))
        assertFalse(PassBook(file, "x".repeat(40)).textOf(pass.id) == pass.text())
        assertFailsWith<IllegalArgumentException> { PassBook(file, "short") }
    }

    @Test
    fun oneAddressCannotTakeTheWholeServer() {
        var at = 1_000_000L
        val limits = VisitorLimits(atOnce = 2, perMinute = 3) { at }
        assertTrue(limits.comes("a") && limits.comes("a"))
        assertFalse(limits.comes("a"))
        assertTrue(limits.comes("b"))
        limits.goes("a")
        assertTrue(limits.comes("a"))
        limits.goes("a")
        assertFalse(limits.comes("a"), "too often in a minute")
        at += 60_000
        assertTrue(limits.comes("a"))
        // Somebody who says they are another is believed only by way of the proxy, which adds who it saw.
        assertEquals("1.1.1.1", limits.nameOf("1.1.1.1", "9.9.9.9"))
        assertEquals("2.2.2.2", VisitorLimits(isBehindProxy = true).nameOf("127.0.0.1", "9.9.9.9, 2.2.2.2"))
    }
}
