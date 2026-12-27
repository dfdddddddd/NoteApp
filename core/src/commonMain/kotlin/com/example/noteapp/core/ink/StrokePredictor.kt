package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Extends the live stroke a little ahead of the pen, to hide input latency.
 *
 * ## Why prediction helps, and why it is safe
 *
 * Between the pen touching the glass and ink appearing there is sampling, event delivery, drawing
 * and compositing - tens of milliseconds on most hardware. The ink cannot be made to appear sooner,
 * but it can be drawn slightly *further along* than the last sample, so the gap between the pen tip
 * and the ink closes. At normal writing speed a 10 ms lead is about a point of ink.
 *
 * Being wrong is cheap. Predicted points are never stored and never committed: they exist only in
 * the live preview, and the next real sample replaces them. A bad guess shows as a few pixels of
 * overshoot for one frame, which is why prediction is worth doing even though it is a guess.
 *
 * ## Why the guess follows the curve of the hand
 *
 * Handwriting is loops, and a straight continuation leaves a loop at once: at an ordinary fast
 * hand the old straight-line guess was wrong by more than half of the gap it was closing. So the
 * turn and the change of speed between the last two stretches of the stroke are carried on as well,
 * damped, which about halves the error on loops in simulation.
 *
 * ## Why this rather than the platform's predictor
 *
 * `androidx.input:input-motionprediction` was read for this. It aims one frame ahead of *now* -
 * about ten milliseconds on a 120 Hz tablet - which is no more than this does, and this one is
 * testable without a device.
 */
object StrokePredictor {

    /**
     * How far ahead the ink is drawn when the user has asked for a guess.
     *
     * Short on purpose. The lag to hide is longer, and up to 30 ms was tried and the person
     * writing asked for less: a long lead is seen, as ink that runs on where the pen turned. Whether there is a guess at all
     * is [com.example.noteapp.core.settings.AppSettings.drawAheadOfPen].
     */
    const val DEFAULT_LOOKAHEAD_MILLIS: Float = 10f

    /** Samples considered when estimating velocity. More is smoother but slower to react. */
    private const val VELOCITY_WINDOW = 4

    /**
     * Below this speed, in points per millisecond, no prediction is made.
     *
     * A nearly stationary pen has no reliable direction, and predicting from noise makes a dot
     * sprout a whisker.
     */
    private const val MIN_SPEED = 0.02f

    /** How much of the measured turn and change of speed is believed. All of it amplifies noise. */
    private const val TREND_DAMPING = 0.6f

    /** A turn sharper than this between two stretches is a corner, not a curve to carry on. */
    private const val CORNER_RADIANS = 1.2f

    /** The furthest the guess may bend, so a noisy reading cannot curl it back on itself. */
    private const val MAX_BEND_RADIANS = 1.6f

    /** The guess may not reach more than this many times the present speed. */
    private const val MAX_SPEED_UP = 1.5f

    /** Points a bent continuation is drawn with. A straight one needs only its end. */
    private const val CURVE_POINTS = 3

    /** Less bend than this, in radians, is a straight line. */
    private const val STRAIGHT_RADIANS = 0.05f

    /** Guards against extrapolating a spurious jump across the page. */
    private const val MAX_PREDICTED_DISTANCE = 24f

    /**
     * Returns the predicted continuation of [points], or an empty result when prediction would be
     * unreliable. Never modifies the input.
     */
    fun predict(
        points: StrokePoints,
        lookaheadMillis: Float = DEFAULT_LOOKAHEAD_MILLIS,
    ): PredictedTail {
        val count = points.size
        if (count < 2 || lookaheadMillis <= 0f) return PredictedTail.EMPTY

        val last = count - 1
        val middle = maxOf(0, count - VELOCITY_WINDOW)
        val elapsed = points.millisBetween(middle, last)
        if (elapsed <= 0f) return PredictedTail.EMPTY

        val vx = (points.x[last] - points.x[middle]) / elapsed
        val vy = (points.y[last] - points.y[middle]) / elapsed
        val speed = sqrt(vx * vx + vy * vy)
        if (speed < MIN_SPEED) return PredictedTail.EMPTY

        // How the hand is turning and speeding up, from this stretch and the one before it.
        var turnRate = 0f
        var acceleration = 0f
        val first = maxOf(0, middle - (VELOCITY_WINDOW - 1))
        val before = points.millisBetween(first, middle)
        if (before > 0f) {
            val ux = (points.x[middle] - points.x[first]) / before
            val uy = (points.y[middle] - points.y[first]) / before
            val earlierSpeed = sqrt(ux * ux + uy * uy)
            if (earlierSpeed >= MIN_SPEED) {
                val turn = atan2(ux * vy - uy * vx, ux * vx + uy * vy)
                if (abs(turn) <= CORNER_RADIANS) {
                    val apart = (elapsed + before) / 2f
                    turnRate = TREND_DAMPING * turn / apart
                    acceleration = TREND_DAMPING * (speed - earlierSpeed) / apart
                }
            }
        }

        // The measured velocity belongs to the middle of its stretch; bring it up to the tip.
        val topSpeed = speed * MAX_SPEED_UP
        val heading = atan2(vy, vx) + turnRate * elapsed / 2f
        val tipSpeed = (speed + acceleration * elapsed / 2f).coerceIn(0f, topSpeed)
        val bend = (turnRate * lookaheadMillis).coerceIn(-MAX_BEND_RADIANS, MAX_BEND_RADIANS)

        val steps = if (abs(bend) < STRAIGHT_RADIANS) 1 else CURVE_POINTS
        val xs = FloatArray(steps)
        val ys = FloatArray(steps)
        var x = points.x[last]
        var y = points.y[last]
        var travelled = 0f
        for (step in 0 until steps) {
            val along = (step + 0.5f) / steps
            val stepSpeed = (tipSpeed + acceleration * along * lookaheadMillis).coerceIn(0f, topSpeed)
            val length = (stepSpeed * lookaheadMillis / steps)
                .coerceAtMost(MAX_PREDICTED_DISTANCE - travelled)
            val direction = heading + bend * along
            x += length * cos(direction)
            y += length * sin(direction)
            travelled += length
            xs[step] = x
            ys[step] = y
        }
        // A pen braking to a stop is not going anywhere worth drawing.
        if (travelled <= 0f) return PredictedTail.EMPTY

        return PredictedTail(
            xs = xs,
            ys = ys,
            // Pressure is carried over rather than extrapolated: a pen lifting reports falling
            // pressure, and extrapolating that would taper the prediction to nothing just as the
            // stroke needs to reach the tip.
            pressure = points.pressure?.get(last),
            tilt = points.tilt?.get(last),
            orientation = points.orientation?.get(last),
        )
    }

    private fun StrokePoints.millisBetween(from: Int, to: Int): Float {
        // No timing: assume a typical 8 ms reporting interval so prediction still works.
        val times = timeOffsetsMillis ?: return (to - from) * ASSUMED_SAMPLE_INTERVAL_MILLIS
        return (times[to] - times[from]).toFloat()
    }

    /**
     * The live stroke with its predicted continuation appended, for rendering only.
     *
     * The result must never be stored: it contains a sample the hardware never reported.
     */
    fun withPrediction(
        points: StrokePoints,
        lookaheadMillis: Float = DEFAULT_LOOKAHEAD_MILLIS,
    ): StrokePoints {
        val tail = predict(points, lookaheadMillis)
        if (tail.isEmpty) return points

        val count = points.size
        val added = tail.size
        fun FloatArray.carriedOn(value: Float?): FloatArray =
            copyOf(count + added).also { it.fill(value ?: this[count - 1], count, count + added) }
        return StrokePoints(
            x = points.x.copyOf(count + added).also { tail.xs.copyInto(it, count) },
            y = points.y.copyOf(count + added).also { tail.ys.copyInto(it, count) },
            pressure = points.pressure?.carriedOn(tail.pressure),
            tilt = points.tilt?.carriedOn(tail.tilt),
            orientation = points.orientation?.carriedOn(tail.orientation),
            timeOffsetsMillis = points.timeOffsetsMillis?.let { source ->
                source.copyOf(count + added).also {
                    for (step in 0 until added) {
                        it[count + step] =
                            source[count - 1] + (lookaheadMillis * (step + 1) / added).toInt()
                    }
                }
            },
            startTimeMillis = points.startTimeMillis,
        )
    }

    private const val ASSUMED_SAMPLE_INTERVAL_MILLIS = 8f
}

/** Where the pen is expected to go next: one point, or a few when the path bends. */
class PredictedTail(
    val xs: FloatArray,
    val ys: FloatArray,
    val pressure: Float?,
    val tilt: Float?,
    val orientation: Float?,
) {
    val size: Int get() = xs.size
    val isEmpty: Boolean get() = xs.isEmpty()

    /** Where the guess ends. */
    val x: Float get() = xs.last()
    val y: Float get() = ys.last()

    companion object {
        val EMPTY = PredictedTail(FloatArray(0), FloatArray(0), null, null, null)
    }
}
