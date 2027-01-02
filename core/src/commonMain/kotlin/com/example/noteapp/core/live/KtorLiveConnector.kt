package com.example.noteapp.core.live

import com.example.noteapp.core.lock.Crypto
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readBytes
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** Goes to the server of module `server`. See `RelayServer` there for what is said. */
class KtorLiveConnector(
    client: HttpClient,
    private val crypto: Crypto,
    /** Longer than the server is ever silent. */
    private val silentFor: Long = 50_000L,
    /** The password of the server at this address, and of no other: whoever runs another could try to guess it. */
    private val password: (url: String) -> String?,
) : LiveConnector {
    private val client = client.config { install(WebSockets) }

    override suspend fun connect(url: String, room: String): LiveConnection {
        val session = try {
            withTimeout(REACHED_WITHIN) { client.webSocketSession(url) }
        } catch (_: TimeoutCancellationException) {
            throw LiveRefused(LiveTrouble.NOT_REACHED)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            throw LiveRefused(LiveTrouble.NOT_REACHED)
        }
        try {
            val hello = withTimeout(REACHED_WITHIN) { session.text() }?.split(' ')
            if (hello?.size != 3 || hello[0] != "noteapp") throw LiveRefused(LiveTrouble.NOT_A_SERVER)
            val proof = password(url)?.takeIf { it.isNotBlank() }?.let { known ->
                val pass = ServerPass.parse(known)
                val made = crypto.hmacSha256((pass?.secret ?: known).encodeToByteArray(), "${hello[2]} $room".encodeToByteArray()).toHex()
                if (pass == null) made else "${pass.id}:$made"
            }
            session.send(Frame.Text("room $room ${proof ?: "-"}"))
            val answer = withTimeout(REACHED_WITHIN) { session.text() }?.split(' ')
            if (answer?.firstOrNull() == "in") return Connection(session, silentFor)
            throw LiveRefused(
                when (answer?.getOrNull(1)) {
                    "password" -> LiveTrouble.PASSWORD
                    "nobody" -> LiveTrouble.NOBODY_THERE
                    "full" -> LiveTrouble.FULL
                    else -> LiveTrouble.NOT_A_SERVER
                },
            )
        } catch (failure: Exception) {
            session.close()
            throw when (failure) {
                is TimeoutCancellationException -> LiveRefused(LiveTrouble.NOT_A_SERVER)
                is LiveRefused, is CancellationException -> failure
                else -> LiveRefused(LiveTrouble.NOT_REACHED)
            }
        }
    }

    private suspend fun DefaultClientWebSocketSession.text(): String? = (incoming.receiveCatching().getOrNull() as? Frame.Text)?.readText()

    private class Connection(private val session: DefaultClientWebSocketSession, private val silentFor: Long) : LiveConnection {
        // Few, so that a slow device makes the sender wait and not its own memory fill up.
        private val events = Channel<LiveEvent>(16)
        override val incoming: ReceiveChannel<LiveEvent> get() = events

        init {
            session.launch {
                try {
                    while (true) when (val frame = next() ?: break) {
                        is Frame.Binary -> frame.readBytes().let { bytes -> if (bytes.size > HEAD) events.send(LiveEvent.Frame(numberIn(bytes), bytes.copyOfRange(HEAD, bytes.size))) }
                        is Frame.Text -> frame.readText().removePrefix("left ").toIntOrNull()?.let { events.send(LiveEvent.Left(it)) }
                        else -> Unit
                    }
                } catch (_: Exception) {
                    // Lost. Closing says so.
                } finally {
                    events.close()
                }
            }
        }

        /** Null when it is over, or when nothing came for so long that the network must have gone without a word. */
        private suspend fun next(): Frame? = withTimeoutOrNull(silentFor) { session.incoming.receiveCatching().getOrNull() }

        override suspend fun send(to: Int, bytes: ByteArray) {
            val head = ByteArray(HEAD) { (to ushr (24 - 8 * it)).toByte() }
            // That it is lost is heard from [incoming].
            try { session.send(Frame.Binary(true, head + bytes)) } catch (cancelled: CancellationException) { if (events.isClosedForReceive || !session.isOpen()) return else throw cancelled } catch (_: Exception) { }
        }

        private fun DefaultClientWebSocketSession.isOpen() = coroutineContext[kotlinx.coroutines.Job]?.isActive == true

        override suspend fun close() { session.close() }

        private fun numberIn(bytes: ByteArray) = (0 until HEAD).fold(0) { all, i -> (all shl 8) or (bytes[i].toInt() and 0xFF) }
    }

    private companion object {
        const val HEAD = 4
        const val REACHED_WITHIN = 10_000L
    }
}
