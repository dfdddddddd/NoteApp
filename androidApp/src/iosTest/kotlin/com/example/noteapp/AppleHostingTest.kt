package com.example.noteapp

import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.platform.qrCodeOf
import com.example.noteapp.platform.squaresIn
import com.example.noteapp.together.DeviceHost
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking

class AppleHostingTest {
    @Test
    fun theSystemsCodeIsTurnedIntoSquares() {
        val code = assertNotNull(qrCodeOf("noteapp-live://192.168.1.20/" + "a1".repeat(40)))
        // Every size there is: 21, 25, 29 ...
        assertTrue(code.size >= 21 && (code.size - 17) % 4 == 0, "${code.size}")
        for ((x, y) in listOf(0 to 0, code.size - 7 to 0, 0 to code.size - 7)) for (i in 0 until 7) {
            assertTrue(code.dark(x + i, y) && code.dark(x, y + i) && code.dark(x + 3, y + 3), "no corner at $x, $y")
        }
        assertFalse(code.dark(1, 1) || code.dark(7, 7) || code.dark(code.size - 2, 1))
        assertNull(squaresIn(5) { _, _ -> false })
    }

    @Test
    fun thisDeviceIsTheMeetingPlaceAndStaysSoAfterItWasAway() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + Job())
        val host = DeviceHost(scope, port = 18474, takesPortBack = true) { listOf("192.168.1.5") }
        assertTrue(host.start())
        val before = host.state.value
        assertEquals(listOf("192.168.1.5:18474"), before.addresses)
        val password = assertNotNull(host.passwordOf(LiveInvite.urlOf(before.addresses.single())))
        host.again()
        assertEquals(before, host.state.value)
        assertEquals(password, host.passwordOf(LiveInvite.urlOf(before.addresses.single())))
        host.stop()
        assertFalse(host.state.value.isOn)
        host.again()
        assertFalse(host.state.value.isOn, "nobody asked for it")
        scope.cancel()
    }
}
