package com.example.noteapp.together

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.example.noteapp.core.live.Beacon
import com.example.noteapp.core.live.LiveInvite
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Android's own way for devices to find each other on a network. What is announced names nobody. */
class NetworkFinder(context: Context, scope: CoroutineScope) : DeviceFinder {
    private val manager: NsdManager? = context.getSystemService(NsdManager::class.java)
    private val current = MutableStateFlow<Map<String, DeviceFinder.Found>>(emptyMap())
    private val list = MutableStateFlow<List<DeviceFinder.Found>>(emptyList())
    override val found: StateFlow<List<DeviceFinder.Found>> = list.asStateFlow()

    private var looking: NsdManager.DiscoveryListener? = null
    private var announced: NsdManager.RegistrationListener? = null
    /** Asked about one after another: Android refuses a second question at a time. */
    private val questions = Channel<NsdServiceInfo>(Channel.UNLIMITED)

    init {
        scope.launch { for (one in questions) resolved(one)?.let { found -> change { it + (one.serviceName to found) } } }
    }

    private fun change(how: (Map<String, DeviceFinder.Found>) -> Map<String, DeviceFinder.Found>) { current.update(how); list.value = current.value.values.toList() }

    @Synchronized
    override fun look(on: Boolean) {
        val manager = manager ?: return
        looking?.let { runCatching { manager.stopServiceDiscovery(it) } }
        looking = null
        change { emptyMap() }
        if (!on) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
            override fun onServiceFound(service: NsdServiceInfo) { questions.trySend(service) }
            override fun onServiceLost(service: NsdServiceInfo) = change { it - service.serviceName }
        }
        // Without it the last known addresses are tried.
        if (runCatching { manager.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess) looking = listener
    }

    @Synchronized
    override fun announce(port: Int?, beacon: Beacon?) {
        val manager = manager ?: return
        announced?.let { runCatching { manager.unregisterService(it) } }
        announced = null
        if (port == null || beacon == null) return
        val service = NsdServiceInfo().apply {
            // The nonce, so that nobody can tell from the name that it is the same device as yesterday.
            serviceName = "noteapp-${beacon.nonce.take(8)}"
            serviceType = TYPE
            this.port = port
            setAttribute(NONCE, beacon.nonce)
            setAttribute(MARKS, beacon.marks.joinToString(","))
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(service: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(service: NsdServiceInfo, code: Int) = Unit
            override fun onServiceUnregistered(service: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(service: NsdServiceInfo, code: Int) = Unit
        }
        if (runCatching { manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess) announced = listener
    }

    @Suppress("DEPRECATION")
    private suspend fun resolved(service: NsdServiceInfo): DeviceFinder.Found? = withTimeoutOrNull(ANSWERED_WITHIN) {
        suspendCancellableCoroutine { waiting ->
            val listener = object : NsdManager.ResolveListener {
                override fun onResolveFailed(service: NsdServiceInfo, code: Int) { if (waiting.isActive) waiting.resume(null) }
                override fun onServiceResolved(service: NsdServiceInfo) { if (waiting.isActive) waiting.resume(read(service)) }
            }
            runCatching { manager?.resolveService(service, listener) }.onFailure { if (waiting.isActive) waiting.resume(null) }
        }
    }

    internal companion object {
        const val TYPE = "_noteapp._tcp"
        private const val NONCE = "n"
        private const val MARKS = "m"
        private const val ANSWERED_WITHIN = 5_000L

        @Suppress("DEPRECATION")
        fun read(service: NsdServiceInfo): DeviceFinder.Found? {
            val address = (service.host as? Inet4Address)?.hostAddress ?: return null
            val nonce = service.attributes[NONCE]?.decodeToString() ?: return null
            val marks = service.attributes[MARKS]?.decodeToString()?.split(',') ?: return null
            return DeviceFinder.Found(if (service.port == LiveInvite.DEFAULT_PORT) address else "$address:${service.port}", Beacon(nonce, marks))
        }
    }
}
