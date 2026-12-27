package com.example.noteapp.core.canvas

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ZoomBucketsTest {

    @Test
    fun bandsArePowersOfTwoAtOrBelowTheScale() {
        assertEquals(0, ZoomBuckets.bucketFor(1f))
        assertEquals(0, ZoomBuckets.bucketFor(1.99f))
        assertEquals(1, ZoomBuckets.bucketFor(2f))
        assertEquals(-1, ZoomBuckets.bucketFor(0.5f))
        assertEquals(-2, ZoomBuckets.bucketFor(0.3f))

        assertEquals(1f, ZoomBuckets.scaleOf(0))
        assertEquals(4f, ZoomBuckets.scaleOf(2))
        assertEquals(0.25f, ZoomBuckets.scaleOf(-2))
    }

    @Test
    fun bandsAreClampedSoToleancesStaySane() {
        assertEquals(ZoomBuckets.MAX_BUCKET, ZoomBuckets.bucketFor(100_000f))
        assertEquals(ZoomBuckets.MIN_BUCKET, ZoomBuckets.bucketFor(0.0000001f))
    }

    /**
     * The bound the whole scheme rests on: geometry built for a band is never more than a factor
     * of two away from the scale it is drawn at, which is what keeps its sub-pixel shortcuts
     * sub-pixel.
     */
    @Test
    fun driftIsAlwaysBetweenOneAndTwo() {
        var scale = 0.06f
        while (scale < 19f) {
            val drift = ZoomBuckets.driftAt(scale)
            assertTrue(drift >= 1f && drift < 2f, "drift at $scale was $drift")
            scale *= 1.07f
        }
    }

    /** Both zoom ranges in the spec fit inside the clamped band range, with room over. */
    @Test
    fun bothZoomRangesFitInsideTheBands() {
        for (limits in listOf(ZoomLimits.PAGES, ZoomLimits.CANVAS)) {
            assertTrue(ZoomBuckets.bucketFor(limits.min) > ZoomBuckets.MIN_BUCKET)
            assertTrue(ZoomBuckets.bucketFor(limits.max) < ZoomBuckets.MAX_BUCKET)
        }
    }
}
