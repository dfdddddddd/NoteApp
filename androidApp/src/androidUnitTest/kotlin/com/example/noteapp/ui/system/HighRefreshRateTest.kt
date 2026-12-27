package com.example.noteapp.ui.system

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HighRefreshRateTest {

    private val slow = DisplayRate(1, 2800, 1752, 60f)
    private val fast = DisplayRate(2, 2800, 1752, 120f)

    @Test
    fun theFastestModeIsAskedForWhicheverIsInUse() {
        assertEquals(2, fastestModeId(slow, listOf(slow, fast)))
        // In use now is not kept: the display drops back by itself unless it is asked not to.
        assertEquals(2, fastestModeId(fast, listOf(slow, fast)))
    }

    @Test
    fun theResolutionIsLeftAlone() {
        val sharp = DisplayRate(3, 3840, 2400, 144f)
        assertEquals(2, fastestModeId(slow, listOf(slow, fast, sharp)))
        assertNull(fastestModeId(slow, listOf(slow, sharp)))
        val wider = DisplayRate(4, 3840, 1752, 144f)
        assertNull(fastestModeId(slow, listOf(slow, wider)))
        val taller = DisplayRate(5, 2800, 2400, 144f)
        assertNull(fastestModeId(slow, listOf(slow, taller)))
    }

    @Test
    fun aDisplayWithOneRateIsLeftAlone() {
        assertNull(fastestModeId(slow, listOf(slow)))
    }
}
