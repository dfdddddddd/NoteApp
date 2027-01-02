package com.example.noteapp.together

import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.server.RelayLimits
import com.example.noteapp.server.RelayServer
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The server of module `relay` in the app, for as long as somebody at this device wants others to come to it. */
class DeviceHost(
    private val scope: CoroutineScope,
    private val port: Int = RelayServer.DEFAULT_PORT,
    private val lookEvery: Long = 3_000L,
    /** See [RelayServer]. */
    private val takesPortBack: Boolean = false,
    /** Where others reach this device, the likeliest first. */
    private val find: () -> List<String>,
) : HostPlace {
    private class Running(val server: RelayServer, val port: Int, val password: String, val looking: Job)

    private val lock = Mutex()
    @Volatile private var running: Running? = null
    private val current = MutableStateFlow(HostPlace.State())
    override val state: StateFlow<HostPlace.State> = current.asStateFlow()

    override suspend fun start(): Boolean = withContext(ioDispatcher) {
        lock.withLock {
            if (running != null) return@withLock true
            // Known to this app alone: others on the network cannot use this device for meetings of their own.
            // Always the same port where it can be had, so that an invitation is good again another day.
            open(listOf(port, 0), RelayServer.newPassword())
        }
    }

    /** What a system took away while the app was out of sight is made anew, where the invitations already say it is. */
    override suspend fun again() {
        withContext(ioDispatcher) {
            lock.withLock {
                val was = running ?: return@withLock
                running = null
                was.looking.cancel()
                runCatching { was.server.stop() }
                if (!open(listOf(was.port, port, 0).distinct(), was.password)) current.value = HostPlace.State()
            }
        }
    }

    /** Holding [lock]. */
    private suspend fun open(ports: List<Int>, password: String): Boolean {
        val server = ports.firstNotNullOfOrNull { on ->
            val made = RelayServer(on, password, LIMITS, takesPortBack = takesPortBack)
            runCatching { made.start(); made }.onFailure { runCatching { made.stop() } }.getOrNull()
        } ?: return false
        val at = server.boundPort()
        fun look() { current.value = HostPlace.State(isOn = true, addresses = find().map { if (at == RelayServer.DEFAULT_PORT) it else "$it:$at" }) }
        // Another Wi-Fi, or a hotspot switched on. Android tells apps nothing of the latter.
        val looking = scope.launch(ioDispatcher) { while (isActive) { delay(lookEvery); lock.withLock { if (running?.server === server) look() } } }
        running = Running(server, at, password, looking)
        look()
        return true
    }

    override suspend fun stop() = withContext(ioDispatcher) {
        lock.withLock {
            val was = running ?: return@withLock
            running = null
            was.looking.cancel()
            current.value = HostPlace.State()
            was.server.stop()
        }
    }

    override fun reachedAt(): List<String> = current.value.addresses.ifEmpty { find().map { if (port == RelayServer.DEFAULT_PORT) it else "$it:$port" } }

    override fun passwordOf(url: String): String? =
        running?.password?.takeIf { current.value.addresses.any { LiveInvite.urlOf(it) == url } }

    companion object {
        /** A tablet has less memory to spare than a computer. */
        private val LIMITS = RelayLimits(rooms = 64, waitAbove = 4L * 1024 * 1024, dropAbove = 24L * 1024 * 1024)

        internal fun inOrder(all: List<Pair<String, String>>, closed: Set<String>, joined: Set<String>): List<String> =
            all.filter { (name, _) -> name !in closed && MOBILE.none(name::startsWith) }.sortedBy { (name, _) -> name in joined }.map { it.second }.distinct()

        /** What mobile data is called on different makes, for when the system does not list it. */
        private val MOBILE = listOf("rmnet", "ccmni", "v4-", "pdp", "tun", "clat")
    }
}
