package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Partial erasing is the one editing operation that creates geometry, so it is the easiest place
 * to silently corrupt a note. These tests pin both the behaviour and the invariants the file format
 * depends on: fragments are ordinary strokes of raw samples, channels stay consistent, and nothing
 * survives that the eraser covered.
 */
class StrokeSplitterTest {

    /** A horizontal line from x=0 to x=100 at y=0, sampled every 2 pt. */
    private fun horizontalLine(
        length: Float = 100f,
        step: Float = 2f,
        withChannels: Boolean = true,
    ): StrokePoints {
        val count = (length / step).toInt() + 1
        return StrokePoints(
            x = FloatArray(count) { it * step },
            y = FloatArray(count),
            pressure = if (withChannels) FloatArray(count) { 0.2f + 0.6f * it / count } else null,
            tilt = if (withChannels) FloatArray(count) { 0.3f } else null,
            timeOffsetsMillis = if (withChannels) IntArray(count) { it * 8 } else null,
            startTimeMillis = 1_700_000_000_000,
        )
    }

    @Test
    fun anEraserNowhereNearTheStrokeLeavesItAlone() {
        val result = StrokeSplitter.erase(
            horizontalLine(),
            EraserPath.of(50f, 500f, radiusPoints = 10f),
        )
        assertIs<StrokeSplitter.Result.Untouched>(result)
    }

    @Test
    fun anEraserCoveringEverythingRemovesTheStroke() {
        val result = StrokeSplitter.erase(
            horizontalLine(),
            EraserPath.of(50f, 0f, radiusPoints = 200f),
        )
        assertIs<StrokeSplitter.Result.FullyErased>(result)
    }

    @Test
    fun erasingTheMiddleLeavesTwoFragments() {
        val result = StrokeSplitter.erase(
            horizontalLine(),
            EraserPath.of(50f, 0f, radiusPoints = 10f),
        )
        val split = assertIs<StrokeSplitter.Result.Split>(result)
        assertEquals(2, split.fragments.size)

        val (left, right) = split.fragments
        assertTrue(left.x.first() == 0f, "the left fragment should still start at the beginning")
        assertTrue(left.x.last() <= 40.001f, "the left fragment ran into the eraser: ${left.x.last()}")
        assertTrue(right.x.first() >= 59.999f, "the right fragment started inside the eraser")
        assertTrue(right.x.last() == 100f, "the right fragment should still reach the end")
    }

    @Test
    fun erasingAnEndLeavesOneFragment() {
        val result = StrokeSplitter.erase(
            horizontalLine(),
            EraserPath.of(0f, 0f, radiusPoints = 20f),
        )
        val split = assertIs<StrokeSplitter.Result.Split>(result)
        assertEquals(1, split.fragments.size)
        assertTrue(split.fragments.single().x.first() >= 19.9f)
    }

    /**
     * A fragment must end at the eraser's edge, not at the last surviving sample. With sparse
     * samples the difference is visible as a line stopping short of the gap.
     */
    @Test
    fun fragmentEndsAreInterpolatedToTheEraserEdge() {
        // 20 pt between samples: without interpolation the gap would be up to 20 pt too wide.
        val sparse = horizontalLine(length = 100f, step = 20f)
        val result = StrokeSplitter.erase(sparse, EraserPath.of(50f, 0f, radiusPoints = 8f))
        val split = assertIs<StrokeSplitter.Result.Split>(result)

        val leftEnd = split.fragments[0].x.last()
        val rightStart = split.fragments[1].x.first()
        assertTrue(
            leftEnd > 40f,
            "left fragment stopped at a sample ($leftEnd) rather than the eraser edge (~42)",
        )
        assertTrue(
            rightStart < 60f,
            "right fragment started at a sample ($rightStart) rather than the eraser edge (~58)",
        )
        assertTrue(leftEnd <= 42.5f && rightStart >= 57.5f, "interpolation overshot the edge")
    }

    @Test
    fun fragmentsKeepEveryChannelTheOriginalHad() {
        val result = StrokeSplitter.erase(
            horizontalLine(),
            EraserPath.of(50f, 0f, radiusPoints = 10f),
        )
        val split = assertIs<StrokeSplitter.Result.Split>(result)
        for (fragment in split.fragments) {
            assertNotNull(fragment.pressure, "pressure channel lost")
            assertNotNull(fragment.tilt, "tilt channel lost")
            assertNotNull(fragment.timeOffsetsMillis, "timing lost")
            assertEquals(fragment.size, fragment.pressure!!.size)
            assertEquals(fragment.size, fragment.tilt!!.size)
            assertEquals(fragment.size, fragment.timeOffsetsMillis!!.size)
            assertTrue(fragment.pressure!!.all { it in 0f..1f }, "interpolated pressure out of range")
        }
    }

    /** Offsets stay relative to the original start, so a fragment still lines up with audio. */
    @Test
    fun fragmentsKeepTheOriginalStartTime() {
        val original = horizontalLine()
        val split = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(original, EraserPath.of(50f, 0f, radiusPoints = 10f)),
        )
        for (fragment in split.fragments) {
            assertEquals(original.startTimeMillis, fragment.startTimeMillis)
        }
        assertTrue(
            split.fragments[1].timeOffsetsMillis!!.first() > split.fragments[0].timeOffsetsMillis!!.last(),
            "the right fragment was drawn later, so its offsets must be larger",
        )
    }

    @Test
    fun strokesWithoutChannelsSplitFine() {
        val plain = horizontalLine(withChannels = false)
        val split = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(plain, EraserPath.of(50f, 0f, radiusPoints = 10f)),
        )
        assertEquals(2, split.fragments.size)
        assertTrue(split.fragments.all { it.pressure == null })
    }

    /**
     * A sample left over at the end is still a real fragment, because boundary interpolation gives
     * it a second endpoint at the eraser's edge. It should be kept: the user erased what they
     * erased, and a surviving 10 pt stub is part of their drawing.
     */
    @Test
    fun aSurvivingSliverIsKeptAsAProperFragment() {
        val line = horizontalLine(length = 100f, step = 20f)
        // A sweep covering everything from x=10 rightwards; only the sample at x=0 survives.
        val sweep = EraserPath(
            x = floatArrayOf(60f, 160f),
            y = floatArrayOf(0f, 0f),
            radiusPoints = 50f,
        )
        val split = assertIs<StrokeSplitter.Result.Split>(StrokeSplitter.erase(line, sweep))

        assertEquals(1, split.fragments.size)
        val fragment = split.fragments.single()
        assertEquals(2, fragment.size, "the sliver should have gained an interpolated endpoint")
        assertEquals(0f, fragment.x.first())
        assertTrue(fragment.x.last() in 9f..11f, "should end at the eraser edge, got ${fragment.x.last()}")
    }

    /** A fragment with essentially no length is litter, not drawing, and is dropped. */
    @Test
    fun degenerateSliversAreDropped() {
        val line = StrokePoints(x = floatArrayOf(0f, 1f, 2f, 3f), y = FloatArray(4))
        // Radius chosen so x=0 sits a thousandth of a point outside the eraser.
        val result = StrokeSplitter.erase(line, EraserPath.of(1f, 0f, radiusPoints = 0.999f))

        val split = assertIs<StrokeSplitter.Result.Split>(result)
        assertEquals(1, split.fragments.size, "the near-zero-length stub should have been dropped")
        assertTrue(
            split.fragments.single().x.first() > 1.5f,
            "the surviving fragment should be the right-hand one",
        )
    }

    @Test
    fun severalHolesLeaveSeveralFragments() {
        val eraser = EraserPath(
            x = floatArrayOf(25f, 25f),
            y = floatArrayOf(-1f, 1f),
            radiusPoints = 6f,
        )
        val firstPass = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(horizontalLine(), eraser),
        )
        assertEquals(2, firstPass.fragments.size)

        // Erase again inside the right-hand fragment.
        val second = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(
                firstPass.fragments[1],
                EraserPath.of(70f, 0f, radiusPoints = 6f),
            ),
        )
        assertEquals(2, second.fragments.size)
    }

    /**
     * A swept path, not a single circle. A fast eraser stroke must not skip over a line between
     * input samples - users experience that as "the eraser missed bits".
     */
    @Test
    fun aSweptEraserCutsEverythingItPassedOver() {
        val vertical = StrokePoints(
            x = FloatArray(51) { 50f },
            y = FloatArray(51) { it * 2f },
        )
        val sweep = EraserPath(
            x = floatArrayOf(0f, 100f),
            y = floatArrayOf(50f, 50f),
            radiusPoints = 5f,
        )
        val split = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(vertical, sweep),
        )
        assertEquals(2, split.fragments.size, "a sweep across a line should cut it")
    }

    /** A thicker stroke is caught from further away, so erasing feels pen-independent. */
    @Test
    fun strokeWidthWidensTheEraserReach() {
        val line = horizontalLine()
        val justMissing = EraserPath.of(50f, 12f, radiusPoints = 10f)

        assertIs<StrokeSplitter.Result.Untouched>(
            StrokeSplitter.erase(line, justMissing, strokeHalfWidth = 0f),
        )
        assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(line, justMissing, strokeHalfWidth = 4f),
        )
    }

    @Test
    fun noFragmentSampleSurvivesInsideTheEraser() {
        val eraser = EraserPath.of(50f, 0f, radiusPoints = 10f)
        val split = assertIs<StrokeSplitter.Result.Split>(
            StrokeSplitter.erase(horizontalLine(), eraser),
        )
        val radiusSquared = eraser.radiusPoints * eraser.radiusPoints
        for (fragment in split.fragments) {
            for (index in 0 until fragment.size) {
                val distance = eraser.distanceSquaredTo(fragment.x[index], fragment.y[index])
                assertTrue(
                    distance >= radiusSquared - 0.5f,
                    "sample ${fragment.x[index]} survived inside the eraser",
                )
            }
        }
    }

    @Test
    fun emptyStrokeIsUntouched() {
        assertIs<StrokeSplitter.Result.Untouched>(
            StrokeSplitter.erase(
                StrokePoints(FloatArray(0), FloatArray(0)),
                EraserPath.of(0f, 0f, radiusPoints = 5f),
            ),
        )
    }
}
