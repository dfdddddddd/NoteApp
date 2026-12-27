package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The numbers that decide whether a stroke is a scribble.
 *
 * Each is a guess at the line between *scribbling something out* and *writing*, and the second is
 * the one that matters. A pen on paper makes zigzags constantly - an "m", "www", a shaded patch -
 * and a gesture that deletes things must not fire on handwriting. So the thresholds are tight
 * enough to refuse letters and loose enough to accept a hurried scrawl, and they sit here as one
 * record because they are the thing to change if a device says it is wrong.
 */
data class ScribbleSettings(
    /**
     * The spacing the stroke is thinned to before it is measured, in points.
     *
     * Raw samples arrive every millimetre or less and jitter by a fraction of that; measuring
     * direction between neighbours would count every wobble as a reversal.
     */
    val stepPoints: Float = 4f,
    /**
     * Back-and-forth turns needed. Four means five sweeps.
     *
     * Two or three are a "W" or an "N" or a flourish; a scribble out is a sustained scrubbing.
     */
    val minReversals: Int = 4,
    /**
     * How long a typical sweep must be, in points: about 6 mm.
     *
     * The line between a scribble and handwriting. Letters on a ruled page are 8 to 12 points
     * high, so the zigzags *inside* them - "mmm", "www" - have sweeps of that size; a scribble over
     * a word sweeps the word's width. The median is used rather than the mean so the half-sweeps at
     * the start and end do not decide it.
     *
     * The cost is that a scribble over a very short word is too small to count and stays a stroke.
     */
    val minSweepPoints: Float = 18f,
    /**
     * Path length over the diagonal of the stroke's bounds.
     *
     * A scribble doubles back over the same patch, so it is long for its size; a wave or a
     * sawtooth travelling along a line is not, however many times it turns. Straight is 1,
     * a circle is about 2.2, and five sweeps over the same span is about 5.
     */
    val minPathToDiagonal: Float = 3f,
    /**
     * How sharp a turn must be to be a reversal, as the smallest angle between the way the pen was
     * going and the way it goes next, in degrees. 180 would be a perfect U-turn.
     *
     * What separates a scribble from a spiral. Projected onto one axis, a spiral swings back and
     * forth exactly as a scribble does - but it does it through gentle arcs, where a scribble
     * doubles back on itself. Rounded ends are fine (a hand never makes a perfect corner); a wide
     * curve is not.
     */
    val minTurnDegrees: Float = 110f,
    /** The fraction of reversals that must be that sharp. Most, not all: one clumsy turn is ok. */
    val minSharpFraction: Float = 0.7f,
) {
    companion object {
        /**
         * The strict reading: a scribble with nothing of the user's handwriting under it.
         *
         * Used for typed text, where the stroke is the only evidence that striking something out
         * was meant.
         */
        val DEFAULT = ScribbleSettings()

        /**
         * The lenient reading, for a scribble that has existing handwriting under it.
         *
         * The thresholds above exist to stop *writing* being taken for a scribble. But a zigzag
         * that lies over strokes already on the page is the user doing something to those strokes,
         * and writing does not do that - a new word goes beside the old ones. So the evidence
         * needed from the stroke's own shape is much smaller: three turns, sweeps of a few
         * millimetres. That is what lets a small quick scribble over a short word work, which the
         * strict reading ignored - and it is how GoodNotes feels, because it too only acts on what
         * is there.
         *
         * Shading over a drawing is the same motion and is still recognised; that is a limit of
         * the gesture and not of the thresholds.
         */
        val OVER_INK = ScribbleSettings(
            minReversals = 3,
            minSweepPoints = 8f,
            minPathToDiagonal = 2.5f,
            minTurnDegrees = 100f,
            minSharpFraction = 0.6f,
        )
    }
}

/** A stroke that is a scribble, and what it measured. */
class ScribbleVerdict(
    /** The area it was scribbled over, in the stroke's own coordinates. */
    val bounds: RectPt,
    val reversals: Int,
    val medianSweepPoints: Float,
    val pathToDiagonal: Float,
)

/**
 * Recognises a scribble: a hurried back-and-forth over something, meant to strike it out.
 *
 * ## How
 *
 * A scribble sweeps back and forth along *one* axis, so the stroke is projected onto its principal
 * axis and the turns of that projection are counted, with a hysteresis threshold so a wobble inside
 * a sweep is not a turn. That one move does most of the work:
 *
 * * A wavy underline or a sawtooth border travels along its axis, so its projection only ever
 *   goes one way: no turns, not a scribble, however wavy.
 * * A circle or a spiral has no sharp turns on any axis.
 * * Handwriting has turns, but short ones.
 *
 * Then it asks that the sweeps be long ([ScribbleSettings.minSweepPoints]) and the stroke be long
 * for its size ([ScribbleSettings.minPathToDiagonal]).
 *
 * ## What it cannot tell
 *
 * Scribbling something out and shading it in with hatching are the same motion. Hatching over a
 * drawing is therefore recognised, and with *Remove* chosen it removes what it covers. That is the
 * price of the gesture, and the reason it is opt-in and one undo step.
 */
object ScribbleDetector {

    /** The stroke as a scribble, or null when it is anything else. */
    fun detect(
        points: StrokePoints,
        settings: ScribbleSettings = ScribbleSettings.DEFAULT,
    ): ScribbleVerdict? {
        if (points.size < MIN_SAMPLES) return null
        val waypoints = thinned(points, settings.stepPoints)
        if (waypoints.size < settings.minReversals + 2) return null

        val bounds = points.bounds()
        val diagonal = hypot(bounds.width, bounds.height)
        if (diagonal < settings.minSweepPoints * 0.5f) return null
        val ratio = pathLength(waypoints) / diagonal
        if (ratio < settings.minPathToDiagonal) return null

        val projection = projectedOnPrincipalAxis(waypoints)
        val pivots = pivotsOf(projection, threshold = settings.minSweepPoints * 0.5f)
        val sweeps = (1 until pivots.size).map {
            abs(projection[pivots[it]] - projection[pivots[it - 1]])
        }
        val reversals = sweeps.size - 1
        if (reversals < settings.minReversals) return null

        val median = sweeps.sorted()[sweeps.size / 2]
        if (median < settings.minSweepPoints) return null

        if (sharpFraction(waypoints, pivots, settings.minTurnDegrees) < settings.minSharpFraction) {
            return null
        }

        return ScribbleVerdict(bounds, reversals, median, ratio)
    }

    // ------------------------------------------------------------------ the measuring

    private class Waypoints(val x: FloatArray, val y: FloatArray) {
        val size: Int get() = x.size
    }

    /** The stroke thinned to one point every [step] points of travel. */
    private fun thinned(points: StrokePoints, step: Float): Waypoints {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        xs += points.x[0]
        ys += points.y[0]
        for (index in 1 until points.size) {
            if (hypot(points.x[index] - xs.last(), points.y[index] - ys.last()) >= step) {
                xs += points.x[index]
                ys += points.y[index]
            }
        }
        return Waypoints(xs.toFloatArray(), ys.toFloatArray())
    }

    private fun pathLength(w: Waypoints): Float {
        var total = 0f
        for (index in 1 until w.size) {
            total += hypot(w.x[index] - w.x[index - 1], w.y[index] - w.y[index - 1])
        }
        return total
    }

    /**
     * Each waypoint's distance along the stroke's principal axis.
     *
     * The axis is the direction the points vary most in - the long axis of their covariance - which
     * for a scribble is the direction of the sweeps, and for a wave is the direction it travels.
     */
    private fun projectedOnPrincipalAxis(w: Waypoints): FloatArray {
        var meanX = 0f
        var meanY = 0f
        for (index in 0 until w.size) {
            meanX += w.x[index]
            meanY += w.y[index]
        }
        meanX /= w.size
        meanY /= w.size
        var sxx = 0f
        var syy = 0f
        var sxy = 0f
        for (index in 0 until w.size) {
            val dx = w.x[index] - meanX
            val dy = w.y[index] - meanY
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
        }
        // The angle of the long axis of the covariance ellipse, in closed form.
        val angle = 0.5f * atan2(2f * sxy, sxx - syy)
        val ux = cos(angle)
        val uy = sin(angle)
        return FloatArray(w.size) { index ->
            (w.x[index] - meanX) * ux + (w.y[index] - meanY) * uy
        }
    }

    /**
     * The indices of the turning points of [values], where a turn is a reversal of at least
     * [threshold]. The first and last are the start and the end of the stroke's travel.
     *
     * A zigzag filter: the running extreme of the current direction is remembered, and only a
     * retreat from it by the whole threshold confirms that the direction has changed. A wobble
     * smaller than that - jitter, or a bumpy sweep - never starts a new one.
     */
    private fun pivotsOf(values: FloatArray, threshold: Float): List<Int> {
        val pivots = ArrayList<Int>()
        pivots += 0
        var rising: Boolean? = null
        var extreme = 0
        for (index in 1 until values.size) {
            val value = values[index]
            when (rising) {
                null -> if (abs(value - values[0]) >= threshold) {
                    rising = value > values[0]
                    extreme = index
                }

                true -> if (value > values[extreme]) {
                    extreme = index
                } else if (values[extreme] - value >= threshold) {
                    pivots += extreme
                    rising = false
                    extreme = index
                }

                false -> if (value < values[extreme]) {
                    extreme = index
                } else if (value - values[extreme] >= threshold) {
                    pivots += extreme
                    rising = true
                    extreme = index
                }
            }
        }
        if (rising != null) pivots += extreme
        return pivots
    }

    /**
     * The fraction of the reversals that are sharp in two dimensions.
     *
     * At each interior turning point, the direction the pen was going over the few waypoints before
     * is compared with the direction over the few after. A scribble doubles back - the two point
     * almost opposite ways. A spiral, or a wide loop, turns through the same half-circle over a
     * long arc, so the two only differ by a modest angle. Turns too near the ends of the stroke to
     * be measured are left out rather than counted either way.
     */
    private fun sharpFraction(w: Waypoints, pivots: List<Int>, minTurnDegrees: Float): Float {
        val window = TURN_WINDOW_WAYPOINTS
        // cos of the smallest angle that counts as sharp, between "going in" and "going out".
        val limit = cos(minTurnDegrees * PI.toFloat() / 180f)
        var measured = 0
        var sharp = 0
        for (k in 1 until pivots.size - 1) {
            val at = pivots[k]
            if (at - window < 0 || at + window >= w.size) continue
            val inX = w.x[at] - w.x[at - window]
            val inY = w.y[at] - w.y[at - window]
            val outX = w.x[at + window] - w.x[at]
            val outY = w.y[at + window] - w.y[at]
            val norm = hypot(inX, inY) * hypot(outX, outY)
            if (norm == 0f) continue
            measured += 1
            // Going in and coming straight back out is a cosine of -1.
            if ((inX * outX + inY * outY) / norm <= limit) sharp += 1
        }
        // Nothing measurable means nothing to object to: the other tests have already passed.
        return if (measured == 0) 1f else sharp.toFloat() / measured
    }

    /** About 12 points of travel on each side of a turn, at the default thinning. */
    private const val TURN_WINDOW_WAYPOINTS = 3

    /** Fewer samples than this cannot be a sustained scrubbing, whatever they trace. */
    private const val MIN_SAMPLES = 12
}

/**
 * Which strokes a scribble was scribbled over.
 *
 * A stroke is covered when most of it lies inside the scribbled area, which is the same idea as the
 * lasso's default: a scribble over a word takes the word and leaves the underline running past it
 * on both sides. A stroke that merely crosses the area is not taken - striking out a word must not
 * also strike out the line it sits on.
 */
object ScribbleTargets {

    /**
     * The fraction of a stroke's samples that must lie inside the area for it to count.
     *
     * Half. It was 0.6, which a hurried scribble over a word misses on the strokes at its edges:
     * the first and last letters are the ones the pen reaches least. An underline running well past
     * the word is still safely under half.
     */
    const val COVERED_FRACTION: Float = 0.5f

    /** Slack round the scribble: it rarely reaches the very edge of what it is meant to hit. */
    const val MARGIN_POINTS: Float = 4f

    fun strokesCovered(
        strokes: List<LoadedStroke>,
        area: RectPt,
        minFraction: Float = COVERED_FRACTION,
    ): List<LoadedStroke> {
        val region = area.inflate(MARGIN_POINTS)
        return strokes.filter { stroke ->
            val points = stroke.points
            if (points.size == 0 || !stroke.bounds.intersects(region)) return@filter false
            var inside = 0
            for (index in 0 until points.size) {
                if (region.contains(points.x[index], points.y[index])) inside += 1
            }
            inside.toFloat() / points.size >= minFraction
        }
    }
}
