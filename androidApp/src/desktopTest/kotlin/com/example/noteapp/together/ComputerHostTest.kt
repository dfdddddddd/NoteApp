package com.example.noteapp.together

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.live.KtorLiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.platform.JavaCrypto
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

/** A computer hosts one note, as a tablet does, apart from being everybody's server. */
class ComputerHostTest {
    private val scope = CoroutineScope(Dispatchers.Default + Job())
    private val port = ServerSocket(0).use { it.localPort }
    private val host = DeviceHost(scope, port) { listOf("127.0.0.1") }

    @AfterTest fun stop() { runBlocking { host.stop() }; scope.cancel() }

    private suspend fun reaches(password: String?): Boolean {
        val url = LiveInvite.new(host.reachedAt().first(), NoteId("note00000001"), JavaCrypto).url
        return runCatching { KtorLiveConnector(HttpClient(OkHttp), JavaCrypto) { password }.connect(url, "0123456789abcdef".repeat(2)).close() }.isSuccess
    }
    private fun own() = host.passwordOf(LiveInvite.urlOf(host.reachedAt().first()))

    @Test
    fun othersComeWhileItHostsAndOnlyThen() = runBlocking {
        assertFalse(reaches(null))
        assertTrue(host.start() && reaches(own()))
        assertFalse(reaches("guess"))
        val before = own()
        host.again()
        assertEquals(before, own())
        assertTrue(reaches(own()), "the invitations already given still lead here")
        host.stop()
        assertFalse(reaches(before))
    }

    @Test
    fun besideTheServerThatHasThePortItTakesAnother() = ServerSocket(port).use {
        runBlocking {
            assertTrue(host.start())
            assertFalse(host.reachedAt().first().endsWith(":$port"))
            assertTrue(reaches(own()))
        }
    }

    @Test
    fun networksOfVirtualMachinesAreNotOffered() {
        val all = listOf("eth3" to "172.20.0.1", "eth1" to "192.168.56.1", "eth5" to "10.0.0.7", "wlan0" to "192.168.1.20", "docker0" to "172.17.0.1")
        val names = mapOf("eth3" to "Hyper-V Virtual Ethernet Adapter", "eth1" to "VirtualBox Host-Only Ethernet Adapter", "eth5" to "Realtek PCIe GbE", "wlan0" to "Intel Wi-Fi 6")
        assertEquals(listOf("192.168.1.20", "10.0.0.7"), hostAddressesInOrder(all, names, wayOut = "192.168.1.20"))
        assertEquals(listOf("10.0.0.7", "192.168.1.20"), hostAddressesInOrder(all, names, wayOut = null))
    }
}
