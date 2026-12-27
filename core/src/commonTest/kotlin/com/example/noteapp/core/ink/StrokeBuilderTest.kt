package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrokeBuilderTest {

    private fun builder(
        brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT,
        minDistance: Float = StrokeBuilder.DEFAULT_MIN_DISTANCE_POINTS,
    ) = StrokeBuilder(brush = brush, startTimeMillis = 1_000L, minSampleDistancePoints = minDistance)

    @Test
    fun keepsTheFirstSampleUnconditionally() {
        val builder = builder()
        assertTrue(builder.add(InkSample(10f, 20f, timeMillis = 1_000L)))
        assertEquals(1, builder.sampleCount)
    }

    /** A digitiser at 240 Hz emits samples a fraction of a point apart; they carry no information. */
    @Test
    fun decimatesSamplesTooCloseToMatter() {
        val builder = builder(minDistance = 1f)
        builder.add(InkSample(0f, 0f, timeMillis = 1_000L))

        assertFalse(builder.add(InkSample(0.1f, 0f, timeMillis = 1_001L)), "0.1 pt away")
        assertFalse(builder.add(InkSample(0.2f, 0.2f, timeMillis = 1_002L)), "still under 1 pt")
        assertTrue(builder.add(InkSample(1.5f, 0f, timeMillis = 1_003L)), "1.5 pt away")

        assertEquals(2, builder.sampleCount)
    }

    /**
     * A pen held still while pressing harder must still record the pressure change, or a
     * deliberate dot or pause would store a single flat sample.
     */
    @Test
    fun keepsSamplesFromAStationaryPenAfterATimeGap() {
        val builder = builder(minDistance = 1f)
        builder.add(InkSample(0f, 0f, pressure = 0.2f, timeMillis = 1_000L))
        assertFalse(builder.add(InkSample(0f, 0f, pressure = 0.5f, timeMillis = 1_010L)))
        assertTrue(
            builder.add(InkSample(0f, 0f, pressure = 0.9f, timeMillis = 1_100L)),
            "after the time gap the sample must be kept",
        )
    }

    /** The stroke must end exactly where the pen lifted, not at the last sample that survived. */
    @Test
    fun finalSampleIsAlwaysKept() {
        val builder = builder(minDistance = 5f)
        builder.add(InkSample(0f, 0f, timeMillis = 1_000L))
        builder.add(InkSample(1f, 0f, timeMillis = 1_001L))

        val points = builder.finish(InkSample(1.2f, 0.3f, timeMillis = 1_002L))
        assertNotNull(points)
        assertEquals(1.2f, points.x.last())
        assertEquals(0.3f, points.y.last())
    }

    @Test
    fun aSingleTapIsAStroke() {
        val builder = builder()
        val points = builder.finish(InkSample(5f, 5f, pressure = 0.7f, timeMillis = 1_000L))
        assertNotNull(points, "a deliberate dot must not be swallowed")
        assertEquals(1, points.size)
    }

    @Test
    fun emptyStrokeYieldsNothing() {
        assertNull(builder().finish())
    }

    /**
     * Channels are present only if the hardware reported them. A finger's stroke must not claim a
     * pressure measurement that was never taken.
     */
    @Test
    fun unreportedChannelsStayAbsent() {
        val builder = builder()
        builder.add(InkSample(0f, 0f, timeMillis = 1_000L))
        builder.add(InkSample(10f, 10f, timeMillis = 1_010L))

        val points = builder.finish()!!
        assertNull(points.pressure, "a finger reports no pressure")
        assertNull(points.tilt)
        assertNull(points.orientation)
        assertNotNull(points.timeOffsetsMillis)
    }

    @Test
    fun reportedChannelsArePreserved() {
        val builder = builder()
        builder.add(InkSample(0f, 0f, pressure = 0.3f, tilt = 0.4f, orientation = 0.5f, timeMillis = 1_000L))
        builder.add(InkSample(10f, 10f, pressure = 0.8f, tilt = 0.2f, orientation = -0.5f, timeMillis = 1_020L))

        val points = builder.finish()!!
        assertEquals(2, points.size)
        assertEquals(0.3f, points.pressure!![0])
        assertEquals(0.8f, points.pressure!![1])
        assertEquals(0.4f, points.tilt!![0])
        assertEquals(-0.5f, points.orientation!![1])
    }

    /** One dropped pressure reading must not punch a zero into an otherwise valid channel. */
    @Test
    fun aMissingReadingCarriesTheLastValueForward() {
        val builder = builder()
        builder.add(InkSample(0f, 0f, pressure = 0.6f, timeMillis = 1_000L))
        builder.add(InkSample(10f, 0f, pressure = null, timeMillis = 1_010L))

        val points = builder.finish()!!
        assertEquals(0.6f, points.pressure!![1], "pressure should be carried forward, not zeroed")
    }

    @Test
    fun timeOffsetsAreRelativeToTheStrokeStart() {
        val builder = builder()
        builder.add(InkSample(0f, 0f, timeMillis = 1_000L))
        builder.add(InkSample(10f, 0f, timeMillis = 1_050L))
        builder.add(InkSample(20f, 0f, timeMillis = 1_125L))

        val points = builder.finish()!!
        assertEquals(1_000L, points.startTimeMillis)
        assertEquals(listOf(0, 50, 125), points.timeOffsetsMillis!!.toList())
    }

    @Test
    fun boundsCoverEverythingKept() {
        val builder = builder()
        builder.add(InkSample(10f, 50f, timeMillis = 1_000L))
        builder.add(InkSample(-5f, 80f, timeMillis = 1_010L))
        builder.add(InkSample(30f, 20f, timeMillis = 1_020L))

        val bounds = builder.bounds()
        assertEquals(-5f, bounds.left)
        assertEquals(20f, bounds.top)
        assertEquals(30f, bounds.right)
        assertEquals(80f, bounds.bottom)
    }

    @Test
    fun snapshotMatchesWhatHasBeenKept() {
        val builder = builder()
        builder.add(InkSample(0f, 0f, timeMillis = 1_000L))
        builder.add(InkSample(10f, 0f, timeMillis = 1_010L))

        val snapshot = builder.snapshot()!!
        assertEquals(2, snapshot.size)
        assertEquals(10f, snapshot.x[1])
    }

    @Test
    fun growsBeyondItsInitialCapacity() {
        val builder = StrokeBuilder(
            brush = BrushSpec.of(PenKind.BRUSH),
            startTimeMillis = 0L,
            minSampleDistancePoints = 0f,
            expectedSamples = 4,
        )
        repeat(5_000) { index ->
            builder.add(InkSample(index.toFloat(), 0f, timeMillis = index.toLong()))
        }
        assertEquals(5_000, builder.sampleCount)
        assertEquals(4_999f, builder.finish()!!.x.last())
    }
}
