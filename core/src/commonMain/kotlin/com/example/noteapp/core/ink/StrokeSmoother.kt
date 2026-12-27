package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.roundToInt

/**
 * Turns stored samples into something drawable: jitter removed, pressure and tilt resolved into a
 * width at every point.
 *
 * ## Why smoothing happens here and not on capture
 *
 * [StrokeBuilder] stores raw samples, so this runs on every draw - for the live preview *and* for
 * every later redraw. That has two consequences worth stating. The stroke cannot jump when it is
 * committed, because the pixels come from the same function either way. And the smoothing slider
 * and pressure curve apply retroactively: changing a pen's stabilisation re-renders existing
 * strokes rather than only affecting the next one.
 *
 * ## Why a centred average, and why it does not lag
 *
 * The usual complaint about stabilisation is that the ink trails behind the pen. That happens when
 * a filter is causal - each output depends only on past input, so it is always behind. A *centred*
 * window has no such delay, because it averages equally on both sides.
 *
 * For a finished stroke every point has neighbours on both sides, so the whole stroke is lag-free.
 * While drawing, the last few points have no future neighbours yet, so the window shrinks towards
 * the tip and reaches radius zero at the final point - which means the ink always touches the pen
 * exactly, and the tail firms up as more samples arrive. No separate "live" code path is needed;
 * edge shrinking handles both.
 *
 * Width is smoothed too, over a slightly wider window. Reported pressure is far noisier than
 * reported position, and unsmoothed it makes a line visibly lumpy even when its centre is clean.
 */
object StrokeSmoother {

    /** Window radius at full smoothing, in samples. */
    const val MAX_POSITION_RADIUS: Int = 6

    /** Width is always smoothed at least this much; pressure noise demands it. */
    const val MIN_WIDTH_RADIUS: Int = 2

    /** Window radius this brush's stabilisation uses, in samples. */
    fun positionRadius(brush: BrushSpec): Int =
        (brush.smoothing.coerceIn(0f, 1f) * MAX_POSITION_RADIUS).roundToInt()

    /**
     * Index of the last sample whose smoothed position will no longer move.
     *
     * A centred window needs neighbours on both sides, so sample `i` is only final once sample
     * `i + radius` has arrived. Returns -1 when nothing has settled yet.
     *
     * This is what lets a front-buffered renderer draw ink *incrementally*. A preserved buffer
     * cannot un-draw anything, so only settled geometry may be committed to it - and the cost of
     * that is a direct trade between stabilisation and latency: more smoothing means more samples
     * held back. At the default 0.35 the radius is 2, about 8 ms at a 240 Hz report rate; at full
     * smoothing it is 6. Worth stating plainly rather than hiding, because it is inherent to
     * centred filtering rather than an implementation shortcoming.
     */
    fun settledIndex(sampleCount: Int, brush: BrushSpec): Int =
        (sampleCount - 1 - positionRadius(brush)).coerceAtLeast(-1)

    fun toRenderStroke(points: StrokePoints, brush: BrushSpec): RenderStroke {
        val count = points.size
        if (count == 0) return RenderStroke.EMPTY

        val positionRadius = positionRadius(brush)

        val x = if (positionRadius == 0) points.x.copyOf() else smooth(points.x, positionRadius)
        val y = if (positionRadius == 0) points.y.copyOf() else smooth(points.y, positionRadius)

        val rawWidths = FloatArray(count) { index ->
            brush.sizePoints * PressureCurve.widthFactor(
                pressure = points.pressure?.get(index),
                tilt = points.tilt?.get(index),
                brush = brush,
            )
        }
        val widths = smooth(rawWidths, maxOf(MIN_WIDTH_RADIUS, positionRadius))

        val alpha = if (brush.pen.modulatesOpacityWithPressure && points.pressure != null) {
            val raw = FloatArray(count) { index ->
                PressureCurve.alphaFactor(points.pressure?.get(index), brush)
            }
            smooth(raw, MIN_WIDTH_RADIUS)
        } else {
            null
        }

        return RenderStroke(x = x, y = y, widthPoints = widths, alpha = alpha)
    }

    /**
     * Centred moving average with the window shrinking at both ends.
     *
     * The shrinking is what makes this usable for a stroke still being drawn: at the last sample
     * the radius is zero, so the output equals the input and the ink reaches the pen tip.
     */
    fun smooth(values: FloatArray, radius: Int): FloatArray {
        if (radius <= 0 || values.size < 3) return values.copyOf()
        val out = FloatArray(values.size)
        for (index in values.indices) {
            // Symmetric window, clamped by whichever end is closer - keeping it symmetric is what
            // guarantees no phase shift, i.e. no lag.
            val reach = minOf(radius, index, values.size - 1 - index)
            if (reach == 0) {
                out[index] = values[index]
                continue
            }
            var sum = 0f
            for (offset in -reach..reach) sum += values[index + offset]
            out[index] = sum / (2 * reach + 1)
        }
        return out
    }
}
