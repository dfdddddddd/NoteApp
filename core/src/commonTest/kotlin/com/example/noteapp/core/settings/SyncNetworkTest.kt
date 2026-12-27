package com.example.noteapp.core.settings

import com.example.noteapp.core.sync.NetworkAllowance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncNetworkTest {
    @Test
    fun mobileDataIsUsedOnlyAsChosen() {
        val big = NetworkAllowance.BIG_FILE_BYTES
        for (choice in SyncNetwork.entries) {
            assertNull(choice.allowance(connected = false, metered = false))
            assertTrue(choice.allowance(connected = true, metered = false)!!.permits(big + 1))
        }
        assertNull(SyncNetwork.WIFI_ONLY.allowance(connected = true, metered = true))
        val some = SyncNetwork.WIFI_FOR_BIG_FILES.allowance(connected = true, metered = true)!!
        assertTrue(some.permits(big))
        assertFalse(some.permits(big + 1))
        assertTrue(SyncNetwork.EVERYTHING.allowance(connected = true, metered = true)!!.permits(big + 1))
        assertEquals(SyncNetwork.WIFI_FOR_BIG_FILES, SyncSettings().network)
        assertEquals(CloudService.NONE, SyncSettings().service)
    }
}
