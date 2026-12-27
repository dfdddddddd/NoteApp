package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.abs

/**
 * Accumulates a stroke as the pen moves, and hands back the samples to store.
 *
 * ## It stores raw input, not smoothed input
 *
 * Stabilisation is *not* applied here. The spec requires strokes to persist as raw input points
 * plus brush parameters, and that is not a technicality: smoothing baked into the stored samples
 * could never be undone, so the smoothing slider would only affect future strokes, a pressure
 * curve could never be re-tuned, and handwriting recognition would be fed a filtered signal. The
 * same [StrokeSmoother] runs over these samples for the live preview and for every later redraw,
 * so what the user sees while writing is what the file reproduces.
 *
 * ## It does drop redundant samples
 *
 * A digitiser reporting at 240 Hz emits samples a fraction of a point apart when the pen is barely
 * moving, and several per pixel during slow deliberate strokes. Those carry no information a
 * renderer or a recogniser can use, and a long note accumulates millions of them. Dropping samples
 * closer than [minSampleDistancePoints] to the last kept one is lossless in any way that matters,
 * and it is a decimation rather than a filter - every kept sample is exactly what the hardware
 * said.
 *
 * Two exceptions keep the decimation honest: a sample is always kept if enough time has passed
 * (so a pen held still while pressing harder still records the pressure change, which is how a
 * deliberate dot or a pause is drawn), and the final sample is always kept, so a stroke ends
 * exactly where the pen lifted instead of slightly short of it.
 *
 * Not thread-safe; one builder belongs to one in-progress stroke on one input thread.
 */
class StrokeBuilder(
    val brush: BrushSpec,
    /** Wall clock at the first sample; stored so audio replay can locate the stroke later. */
    val startTimeMillis: Long,
    private val minSampleDistancePoints: Float = DEFAULT_MIN_DISTANCE_POINTS,
    private val maxTimeGapMillis: Long = DEFAULT_MAX_TIME_GAP_MILLIS,
    expectedSamples: Int = 128,
) {
    // Hand-rolled growable primitive arrays. This is the pen path: an ArrayList<Float> would box
    // every coordinate, and a stroke is thousands of them.
    private var xs = FloatArray(expectedSamples)
    private var ys = FloatArray(expectedSamples)
    private var pressures = FloatArray(expectedSamples)
    private var tilts = FloatArray(expectedSamples)
    private var orientations = FloatArray(expectedSamples)
    private var times = IntArray(expectedSamples)
    private var count = 0

    private var sawPressure = false
    private var sawTilt = false
    private var sawOrientation = false

    private var left = Float.MAX_VALUE
    private var top = Float.MAX_VALUE
    private var right = -Float.MAX_VALUE
    private var bottom = -Float.MAX_VALUE

    private var lastKeptTimeMillis = Long.MIN_VALUE

    /** Samples kept so far. */
    val sampleCount: Int get() = count

    val isEmpty: Boolean get() = count == 0

    /** Bounds of what has been kept, for invalidating just the affected region. */
    fun bounds(): RectPt =
        if (count == 0) RectPt.EMPTY else RectPt(left, top, right, bottom)

    fun lastX(): Float = if (count == 0) 0f else xs[count - 1]

    fun lastY(): Float = if (count == 0) 0f else ys[count - 1]

    /**
     * Offers a sample. Returns true if it was kept, false if it was decimated away.
     *
     * A false return still means the stroke is fine; it only tells a renderer that nothing new
     * needs drawing.
     */
    fun add(sample: InkSample): Boolean {
        if (count > 0 && !isWorthKeeping(sample)) return false
        append(sample)
        return true
    }

    private fun append(sample: InkSample) {
        ensureCapacity(count + 1)

        xs[count] = sample.x
        ys[count] = sample.y
        // An unreported channel is carried forward from the previous sample rather than set to
        // zero, so one dropped reading cannot punch a hole in an otherwise valid channel.
        pressures[count] = sample.pressure ?: previousOr(pressures, DEFAULT_PRESSURE)
        tilts[count] = sample.tilt ?: previousOr(tilts, 0f)
        orientations[count] = sample.orientation ?: previousOr(orientations, 0f)
        times[count] = (sample.timeMillis - startTimeMillis).coerceAtLeast(0L).toInt()

        if (sample.pressure != null) sawPressure = true
        if (sample.tilt != null) sawTilt = true
        if (sample.orientation != null) sawOrientation = true

        if (sample.x < left) left = sample.x
        if (sample.x > right) right = sample.x
        if (sample.y < top) top = sample.y
        if (sample.y > bottom) bottom = sample.y

        lastKeptTimeMillis = sample.timeMillis
        count += 1
    }

    /**
     * Finishes the stroke, keeping [finalSample] whatever the decimation would have said.
     *
     * Returns null for a stroke with no samples at all. A *single* sample is kept and returned: a
     * deliberate dot is a stroke, and discarding it would silently swallow the user's input.
     */
    fun finish(finalSample: InkSample? = null): StrokePoints? {
        if (finalSample != null) {
            val isNew = count == 0 ||
                abs(finalSample.x - xs[count - 1]) > 0f ||
                abs(finalSample.y - ys[count - 1]) > 0f
            // Appended directly: the decimation rule must not be able to discard the point where
            // the pen actually lifted.
            if (isNew) append(finalSample)
        }
        if (count == 0) return null

        return StrokePoints(
            x = xs.copyOf(count),
            y = ys.copyOf(count),
            pressure = if (sawPressure) pressures.copyOf(count) else null,
            tilt = if (sawTilt) tilts.copyOf(count) else null,
            orientation = if (sawOrientation) orientations.copyOf(count) else null,
            timeOffsetsMillis = times.copyOf(count),
            startTimeMillis = startTimeMillis,
        )
    }

    /** Samples kept so far, for rendering the stroke while it is still being drawn. */
    fun snapshot(): StrokePoints? {
        if (count == 0) return null
        return StrokePoints(
            x = xs.copyOf(count),
            y = ys.copyOf(count),
            pressure = if (sawPressure) pressures.copyOf(count) else null,
            tilt = if (sawTilt) tilts.copyOf(count) else null,
            orientation = if (sawOrientation) orientations.copyOf(count) else null,
            timeOffsetsMillis = times.copyOf(count),
            startTimeMillis = startTimeMillis,
        )
    }

    private fun isWorthKeeping(sample: InkSample): Boolean {
        val dx = sample.x - xs[count - 1]
        val dy = sample.y - ys[count - 1]
        if (dx * dx + dy * dy >= minSampleDistancePoints * minSampleDistancePoints) return true
        // Pen held still: keep sampling occasionally so a change in pressure is still recorded.
        return sample.timeMillis - lastKeptTimeMillis >= maxTimeGapMillis
    }

    private fun previousOr(channel: FloatArray, fallback: Float): Float =
        if (count > 0) channel[count - 1] else fallback

    private fun ensureCapacity(needed: Int) {
        if (needed <= xs.size) return
        val grown = maxOf(needed, xs.size * 2)
        xs = xs.copyOf(grown)
        ys = ys.copyOf(grown)
        pressures = pressures.copyOf(grown)
        tilts = tilts.copyOf(grown)
        orientations = orientations.copyOf(grown)
        times = times.copyOf(grown)
    }

    companion object {
        /**
         * About 0.1 mm. Finer than any digitiser resolves and far finer than a pen tip, so nothing
         * a person could see is lost.
         */
        const val DEFAULT_MIN_DISTANCE_POINTS: Float = 0.3f

        /** Keep sampling a stationary pen at ~30 Hz so pressure changes are still recorded. */
        const val DEFAULT_MAX_TIME_GAP_MILLIS: Long = 32L

        /** Assumed pressure when the hardware reports none, e.g. a finger or a mouse. */
        const val DEFAULT_PRESSURE: Float = 0.5f
    }
}
