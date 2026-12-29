package com.example.noteapp.server

import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [Relay], reached over WebSockets.
 *
 * The talk before anything is passed on, in text: the server says `noteapp 1 <challenge>`, the app answers
 * `room <name> <proof>`, and the server either `in <number>` or `no <why>`. From then on every message is bytes: to
 * the server the number it is for (0 for everyone) and what is passed on, from the server the number it is from and
 * the same. `left <number>` says that somebody has gone, and `here` nothing but that the server is still there.
 */
class RelayServer(
    private val port: Int, password: String?, limits: RelayLimits = RelayLimits(),
    /** Only this computer is let in when it is `127.0.0.1`. */
    host: String = "0.0.0.0",
) {
    val relay = Relay(password, limits)

    /** What goes wrong with the network inside the server is for it alone: on Android it would end the whole app. */
    private val scope = CoroutineScope(CoroutineExceptionHandler { _, _ -> })

    private val server = scope.embeddedServer(CIO, port = port, host = host) {
        install(WebSockets) {
            pingPeriodMillis = 20_000
            timeoutMillis = 40_000
            maxFrameSize = limits.frameBytes.toLong()
        }
        routing { webSocket(PATH) { serve() } }
    }

    /** Throws when the port is taken. */
    fun start() { server.start(wait = false) }
    fun stop() { server.stop(200, 1_000) }

    /** The one it has: with 0 it is given any that is free. */
    fun boundPort(): Int = runBlocking { server.engine.resolvedConnectors().first().port }

    private suspend fun DefaultWebSocketServerSession.serve() {
        val challenge = ByteArray(16).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        send(Frame.Text("noteapp 1 $challenge"))
        val asked = withTimeoutOrNull(10_000) { incoming.receiveCatching().getOrNull() }
        val words = (asked as? Frame.Text)?.readText()?.split(' ')
        if (words == null || words.size != 3 || words[0] != "room") return close(CloseReason(CloseReason.Codes.PROTOCOL_ERROR, "room?"))
        val seat = relay.enter(words[1], challenge, words[2]) { why -> send(Frame.Text("no $why")) } ?: return close()
        try {
            send(Frame.Text("in ${seat.number}"))
            // The apps cannot see the pings below this, and have to notice that the network went without a word.
            val pulse = launch { while (true) { delay(HERE_EVERY); seat.outgoing.trySend(Outgoing.Text("here")) } }
            val writer = launch {
                for (what in seat.outgoing) {
                    when (what) { is Outgoing.Frame -> send(Frame.Binary(true, what.bytes)); is Outgoing.Text -> send(Frame.Text(what.text)) }
                    seat.sent(what)
                }
                close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "too far behind"))
            }
            for (frame in incoming) {
                if (frame !is Frame.Binary) continue
                val bytes = frame.readBytes()
                if (bytes.size <= Int.SIZE_BYTES) continue
                relay.pass(seat, java.nio.ByteBuffer.wrap(bytes).int, bytes.copyOfRange(Int.SIZE_BYTES, bytes.size))
            }
            writer.cancel()
            pulse.cancel()
        } finally {
            withContext(NonCancellable) { relay.leave(seat) }
        }
    }

    companion object {
        const val PATH = "/live/1"
        const val DEFAULT_PORT = 8474
        private const val HERE_EVERY = 15_000L

        /** Where others on the same network find this computer. */
        fun addresses(): List<String> = addressesByInterface().map { it.second }

        /** The same, each after the name of the way it is reached by. */
        fun addressesByInterface(): List<Pair<String, String>> = runCatching {
            NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .flatMap { way -> way.inetAddresses.asSequence().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { way.name to it.hostAddress } }
                .toList()
        }.getOrDefault(emptyList())

        /** Easy to type on a tablet, and as hard to guess as is needed where each guess costs a second. */
        fun newPassword(): String {
            val letters = "abcdefghijkmnpqrstuvwxyz23456789"
            return ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { letters[it.toInt() and 31].toString() }
        }
    }
}
