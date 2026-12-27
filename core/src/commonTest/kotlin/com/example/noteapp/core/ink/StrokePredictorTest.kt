package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StrokePredictorTest {

    /** A pen moving steadily right at 1 pt/ms. */
    private fun steadyRight(count: Int = 6): StrokePoints = StrokePoints(
        x = FloatArray(count) { it * 8f },
        y = FloatArray(count),
        pressure = FloatArray(count) { 0.6f },
        timeOffsetsMillis = IntArray(count) { it * 8 },
    )

    @Test
    fun predictsAheadInTheDirectionOfTravel() {
        val tail = StrokePredictor.predict(steadyRight(), lookaheadMillis = 16f)
        assertTrue(!tail.isEmpty)
        // 1 pt/ms for 16 ms, from the last sample at x=40.
        assertEquals(56f, tail.x, absoluteTolerance = 1f)
        assertEquals(0f, tail.y, absoluteTolerance = 0.5f)
    }

    @Test
    fun theLookaheadScalesTheDistance() {
        val near = StrokePredictor.predict(steadyRight(), lookaheadMillis = 8f)
        val far = StrokePredictor.predict(steadyRight(), lookaheadMillis = 24f)
        assertTrue(far.x - 40f > (near.x - 40f) * 2f, "a longer lookahead should reach further")
    }

    /** A stationary pen has no reliable direction; predicting from noise sprouts a whisker. */
    @Test
    fun aStationaryPenIsNotPredicted() {
        val still = StrokePoints(
            x = FloatArray(6) { 10f },
            y = FloatArray(6) { 10f },
            timeOffsetsMillis = IntArray(6) { it * 8 },
        )
        assertTrue(StrokePredictor.predict(still).isEmpty)
    }

    @Test
    fun tooFewSamplesAreNotPredicted() {
        assertTrue(
            StrokePredictor.predict(
                StrokePoints(floatArrayOf(0f), floatArrayOf(0f)),
            ).isEmpty,
        )
        assertTrue(
            StrokePredictor.predict(StrokePoints(FloatArray(0), FloatArray(0))).isEmpty,
        )
    }

    /** A spurious jump must not fling the prediction across the page. */
    @Test
    fun aWildJumpIsClamped() {
        val jump = StrokePoints(
            x = floatArrayOf(0f, 5f, 5000f),
            y = FloatArray(3),
            timeOffsetsMillis = intArrayOf(0, 8, 16),
        )
        val tail = StrokePredictor.predict(jump, lookaheadMillis = 20f)
        if (!tail.isEmpty) {
            assertTrue(
                hypot(tail.x - 5000f, tail.y) <= 25f,
                "prediction travelled ${hypot(tail.x - 5000f, tail.y)} pt from the last sample",
            )
        }
    }

    @Test
    fun predictionIsAppendedWithoutTouchingTheOriginal() {
        val original = steadyRight()
        val extended = StrokePredictor.withPrediction(original, lookaheadMillis = 16f)

        assertEquals(original.size + 1, extended.size)
        assertEquals(40f, original.x.last(), "the input must not be modified")
        assertTrue(extended.x.last() > original.x.last())
        // Every channel keeps its length, or the renderer would read past the end.
        assertEquals(extended.size, extended.pressure!!.size)
        assertEquals(extended.size, extended.timeOffsetsMillis!!.size)
        assertEquals(original.startTimeMillis, extended.startTimeMillis)
    }

    /**
     * Pressure is carried over rather than extrapolated. A pen lifting reports falling pressure,
     * and extrapolating it would taper the prediction away exactly when the stroke needs to reach
     * the tip.
     */
    @Test
    fun pressureIsCarriedOverNotExtrapolated() {
        val lifting = StrokePoints(
            x = FloatArray(5) { it * 8f },
            y = FloatArray(5),
            pressure = floatArrayOf(0.9f, 0.7f, 0.5f, 0.3f, 0.1f),
            timeOffsetsMillis = IntArray(5) { it * 8 },
        )
        val extended = StrokePredictor.withPrediction(lifting)
        assertEquals(0.1f, extended.pressure!!.last(), absoluteTolerance = 1e-4f)
    }

    @Test
    fun strokesWithoutTimingAreStillPredicted() {
        val untimed = StrokePoints(
            x = FloatArray(5) { it * 4f },
            y = FloatArray(5),
            timeOffsetsMillis = null,
        )
        val tail = StrokePredictor.predict(untimed)
        assertTrue(!tail.isEmpty, "a missing clock should not disable prediction")
        assertTrue(tail.x > 16f)
    }

    @Test
    fun nothingIsAppendedWhenPredictionDeclines() {
        val still = StrokePoints(
            x = FloatArray(4) { 3f },
            y = FloatArray(4) { 3f },
            timeOffsetsMillis = IntArray(4) { it * 8 },
        )
        assertEquals(still.size, StrokePredictor.withPrediction(still).size)
    }

    @Test
    fun aDiagonalIsPredictedAlongItsDiagonal() {
        val diagonal = StrokePoints(
            x = FloatArray(5) { it * 6f },
            y = FloatArray(5) { it * 6f },
            timeOffsetsMillis = IntArray(5) { it * 8 },
        )
        val tail = StrokePredictor.predict(diagonal, lookaheadMillis = 16f)
        assertEquals(tail.x - 24f, tail.y - 24f, absoluteTolerance = 0.5f)
    }

    /** Handwriting-like loops, sampled like an S Pen, with the true position at any time. */
    private fun loopAt(millis: Float): Pair<Float, Float> {
        val angle = 2.0 * kotlin.math.PI * 5.0 * millis / 1000.0
        return (0.06f * millis + 5f * kotlin.math.cos(angle).toFloat()) to
            (8f * kotlin.math.sin(angle).toFloat())
    }

    private fun loopUntil(endMillis: Int, step: Int = 4): StrokePoints {
        val times = IntArray(endMillis / step + 1) { it * step }
        return StrokePoints(
            x = FloatArray(times.size) { loopAt(times[it].toFloat()).first },
            y = FloatArray(times.size) { loopAt(times[it].toFloat()).second },
            timeOffsetsMillis = times,
        )
    }

    private fun gaps(lookahead: Float, tipOf: (StrokePoints) -> Pair<Float, Float>): Double =
        (60..600 step 4).map { now ->
            val (tx, ty) = loopAt(now + lookahead)
            val (x, y) = tipOf(loopUntil(now))
            hypot(x - tx, y - ty).toDouble()
        }.average()

    /**
     * The guess must follow a loop round. Without a prediction the ink ends where the pen was, and
     * a straight-line guess closed barely half of that; following the turn closes most of it.
     */
    @Test
    fun aLoopIsFollowedRound() {
        for (lookahead in listOf(20f, 30f)) {
            val none = gaps(lookahead) { it.x.last() to it.y.last() }
            val straight = gaps(lookahead) {
                val from = it.size - 4
                val per = lookahead / 12f
                (it.x.last() + (it.x.last() - it.x[from]) * per) to
                    (it.y.last() + (it.y.last() - it.y[from]) * per)
            }
            val ours = gaps(lookahead) { StrokePredictor.predict(it, lookahead).let { t -> t.x to t.y } }
            assertTrue(ours < none * 0.45, "$lookahead ms: $ours pt off, against $none with no guess")
            assertTrue(ours < straight * 0.7, "$lookahead ms: $ours pt off, against $straight straight on")
        }
    }

    @Test
    fun aBentGuessIsDrawnAsACurve() {
        val points = loopUntil(200)
        val extended = StrokePredictor.withPrediction(points, lookaheadMillis = 25f)
        assertTrue(extended.size > points.size + 1, "a curve needs more than its end point")
        assertEquals(extended.size, extended.timeOffsetsMillis!!.size)
        assertTrue(extended.timeOffsetsMillis!!.toList().zipWithNext().all { (a, b) -> b >= a })
    }

    /** A sharp corner says nothing about where the pen goes next; its turn must not be repeated. */
    @Test
    fun aCornerIsNotCarriedOnAsACurve() {
        // Right for three samples, then straight down for three.
        val corner = StrokePoints(
            x = floatArrayOf(0f, 4f, 8f, 12f, 12f, 12f, 12f),
            y = floatArrayOf(0f, 0f, 0f, 0f, 4f, 8f, 12f),
            timeOffsetsMillis = IntArray(7) { it * 4 },
        )
        val tail = StrokePredictor.predict(corner, lookaheadMillis = 10f)
        assertEquals(12f, tail.x, absoluteTolerance = 0.01f)
        assertTrue(tail.y > 12f)
    }

    /** What the setting being off hands over: the ink ends where the pen is. */
    @Test
    fun noLeadMeansNoGuess() {
        val points = loopUntil(200)
        assertEquals(points.size, StrokePredictor.withPrediction(points, lookaheadMillis = 0f).size)
    }
}
