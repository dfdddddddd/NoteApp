package com.example.noteapp.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The server on Apple's side, over real connections. */
class AppleRelayTest {
    private val client = HttpClient(Darwin) { install(WebSockets) }
    private val room = "0123456789abcdef".repeat(2)

    private suspend fun DefaultClientWebSocketSession.text(): String { while (true) { val frame = incoming.receive(); if (frame is Frame.Text) return frame.readText() } }
    private suspend fun DefaultClientWebSocketSession.bytes(): ByteArray { while (true) { val frame = incoming.receive(); if (frame is Frame.Binary) return frame.readBytes() } }

    private suspend fun come(port: Int, password: String?): Pair<DefaultClientWebSocketSession, String> {
        val session = client.webSocketSession("ws://127.0.0.1:$port${RelayServer.PATH}")
        val challenge = session.text().split(' ').last()
        session.send(Frame.Text("room $room ${password?.let { Relay.proofOf(it, room, challenge) } ?: Relay.NO_PROOF}"))
        return session to session.text()
    }

    @Test
    fun twoMeetOnAnAppleDeviceAndAgainAfterItWasClosed() = runBlocking {
        var server = RelayServer(0, "open sesame", takesPortBack = true).also { it.start() }
        val port = server.boundPort()
        repeat(2) { time ->
            if (time == 1) { server.stop(); server = RelayServer(port, "open sesame", takesPortBack = true).also { it.start() } }
            withTimeout(30_000) {
                assertEquals("no nobody", come(port, null).second)
                assertEquals("no password", come(port, "guess").second)
                val (host, first) = come(port, "open sesame")
                val (guest, second) = come(port, null)
                assertTrue(first.startsWith("in ") && second.startsWith("in "), "$first, $second")
                val large = ByteArray(300_000) { it.toByte() }
                host.send(Frame.Binary(true, ByteArray(4) + large))
                assertContentEquals(large, guest.bytes().drop(4).toByteArray())
                guest.send(Frame.Binary(true, ByteArray(4) + byteArrayOf(7)))
                assertEquals(7, host.bytes().last())
                guest.close()
                assertTrue(host.text().startsWith("left "))
                host.close()
            }
        }
        server.stop()
    }

    @Test
    fun itsNumbersAndAddressesAreReal() {
        assertTrue(secureBytes(32).toSet().size > 8)
        assertEquals(12, RelayServer.newPassword().length)
        for ((name, address) in RelayServer.addressesByInterface()) { println("$name $address"); assertTrue(Regex("(10|172|192)(\\.\\d{1,3}){3}").matches(address), address) }
    }
}
