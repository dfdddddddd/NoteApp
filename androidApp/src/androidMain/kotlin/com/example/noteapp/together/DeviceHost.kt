package com.example.noteapp.together

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.server.RelayLimits
import com.example.noteapp.server.RelayServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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

/** The server of module `server` on a tablet or phone. */
class DeviceHost(
    private val scope: CoroutineScope,
    private val port: Int = RelayServer.DEFAULT_PORT,
    private val lookEvery: Long = 3_000L,
    /** Where others reach this device, the likeliest first. */
    private val find: () -> List<String>,
) : HostPlace {
    private class Running(val server: RelayServer, val port: Int, val password: String, val looking: Job)

    private val lock = Mutex()
    @Volatile private var running: Running? = null
    private val current = MutableStateFlow(HostPlace.State())
    override val state: StateFlow<HostPlace.State> = current.asStateFlow()

    override suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (running != null) return@withLock true
            // Known to this app alone: others on the network cannot use this device for meetings of their own.
            val password = RelayServer.newPassword()
            // Always the same port where it can be had, so that an invitation is good again another day.
            val server = listOf(port, 0).firstNotNullOfOrNull { on ->
                val made = RelayServer(on, password, LIMITS)
                runCatching { made.start(); made }.onFailure { runCatching { made.stop() } }.getOrNull()
            } ?: return@withLock false
            val at = server.boundPort()
            fun look() { current.value = HostPlace.State(isOn = true, addresses = find().map { if (at == RelayServer.DEFAULT_PORT) it else "$it:$at" }) }
            // Another Wi-Fi, or a hotspot switched on. Android tells apps nothing of the latter.
            val looking = scope.launch(Dispatchers.IO) { while (isActive) { delay(lookEvery); lock.withLock { if (running?.server === server) look() } } }
            running = Running(server, at, password, looking)
            look()
            true
        }
    }

    override suspend fun stop() = withContext(Dispatchers.IO) {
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

        /** Not by mobile data or a VPN, where nobody beside this device gets to it. A hotspot of its own comes first: it was switched on for others. */
        fun addressesOf(context: Context): List<String> {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val networks = @Suppress("DEPRECATION") manager.allNetworks.mapNotNull { network ->
                val name = manager.getLinkProperties(network)?.interfaceName ?: return@mapNotNull null
                name to (manager.getNetworkCapabilities(network) ?: return@mapNotNull null)
            }
            val closed = networks.filter { (_, can) -> can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || can.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }.map { it.first }
            return inOrder(RelayServer.addressesByInterface(), closed.toSet(), networks.map { it.first }.toSet())
        }

        internal fun inOrder(all: List<Pair<String, String>>, closed: Set<String>, joined: Set<String>): List<String> =
            all.filter { (name, _) -> name !in closed && MOBILE.none(name::startsWith) }.sortedBy { (name, _) -> name in joined }.map { it.second }.distinct()

        /** What mobile data is called on different makes, for when the system does not list it. */
        private val MOBILE = listOf("rmnet", "ccmni", "v4-", "pdp", "tun", "clat")
    }
}
