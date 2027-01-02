package com.example.noteapp.server

import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.application.serverConfig
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString.Companion.toByteString

/**
 * [Relay], reached over WebSockets.
 *
 * The talk before anything is passed on, in text: the server says `noteapp 1 <challenge>`, the app answers
 * `room <name> <proof>`, and the server either `in <number>` or `no <why>`. From then on every message is bytes: to
 * the server the number it is for (0 for everyone) and what is passed on, from the server the number it is from and
 * the same. `left <number>` says that somebody has gone, and `here` nothing but that the server is still there.
 */
class RelayServer(
    private val port: Int, door: Doorkeeper, limits: RelayLimits = RelayLimits(),
    /** Only this computer is let in when it is `127.0.0.1`. */
    private val host: String = "0.0.0.0",
    /** Takes the port back at once after it was let go of. Not on Windows, where two programs could then have the same one. */
    private val takesPortBack: Boolean = false,
    /** Who may connect at all. Asked with the address somebody comes from, as a proxy before this server says it if there is one. */
    private val visitors: Visitors? = null,
) {
    constructor(port: Int, password: String?, limits: RelayLimits = RelayLimits(), host: String = "0.0.0.0", takesPortBack: Boolean = false) :
        this(port, PasswordDoor(password), limits, host, takesPortBack)

    /** Counts those who are connected, for a server that everybody can reach. */
    interface Visitors {
        fun nameOf(address: String, forwardedFor: String?): String
        fun comes(who: String): Boolean
        fun goes(who: String)
    }

    val relay = Relay(door, limits)

    private val config = serverConfig {
        // What goes wrong with the network inside the server is for it alone: on Android it would end the whole app.
        parentCoroutineContext = CoroutineExceptionHandler { _, _ -> }
        module {
            install(WebSockets) {
                pingPeriodMillis = 20_000
                timeoutMillis = 40_000
                maxFrameSize = limits.frameBytes.toLong()
            }
            routing {
                webSocket(PATH) {
                    val who = visitors?.nameOf(call.request.origin.remoteHost, call.request.headers["X-Forwarded-For"])
                    if (who != null && !visitors.comes(who)) return@webSocket close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "too many"))
                    try { serve() } finally { if (who != null) visitors.goes(who) }
                }
                // For whatever watches over a server on the internet. Says nothing about who is there.
                get(HEALTH) { call.respondText("ok") }
            }
        }
    }

    private val server = embeddedServer(CIO, config) {
        connector { port = this@RelayServer.port; host = this@RelayServer.host }
        reuseAddress = takesPortBack
    }

    /** Throws when the port is taken. */
    fun start() { server.start(wait = false) }
    fun stop() { server.stop(200, 1_000) }

    /** The one it has: with 0 it is given any that is free. */
    suspend fun boundPort(): Int = server.engine.resolvedConnectors().first().port

    private suspend fun DefaultWebSocketServerSession.serve() {
        val challenge = secureBytes(16).toByteString().hex()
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
                relay.pass(seat, Relay.numberIn(bytes), bytes.copyOfRange(Int.SIZE_BYTES, bytes.size))
            }
            writer.cancel()
            pulse.cancel()
        } finally {
            withContext(NonCancellable) { relay.leave(seat) }
        }
    }

    companion object {
        const val PATH = "/live/1"
        const val HEALTH = "/health"
        const val DEFAULT_PORT = 8474
        private const val HERE_EVERY = 15_000L

        /** Where others on the same network find this computer. */
        fun addresses(): List<String> = addressesByInterface().map { it.second }

        /** The same, each after the name of the way it is reached by. */
        fun addressesByInterface(): List<Pair<String, String>> = localAddresses()

        /** Easy to type on a tablet, and as hard to guess as is needed where each guess costs a second. */
        fun newPassword(): String {
            val letters = "abcdefghijkmnpqrstuvwxyz23456789"
            return secureBytes(12).joinToString("") { letters[it.toInt() and 31].toString() }
        }
    }
}

/** Bytes nobody can foresee, from the system. */
expect fun secureBytes(count: Int): ByteArray

/** The IPv4 addresses of this device that only its own network can reach, each after the name of its interface. */
internal expect fun localAddresses(): List<Pair<String, String>>
