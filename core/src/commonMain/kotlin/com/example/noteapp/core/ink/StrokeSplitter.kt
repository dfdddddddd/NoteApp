package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.sqrt

/**
 * The path an eraser swept: a polyline of centres with a radius.
 *
 * A swept path rather than a single circle, because touch and pen events arrive in batches. Testing
 * only the latest position would let a fast eraser stroke skip over thin lines between samples,
 * which users experience as "the eraser missed bits".
 */
class EraserPath(
    val x: FloatArray,
    val y: FloatArray,
    val radiusPoints: Float,
) {
    init {
        require(x.size == y.size) { "eraser path channels must match" }
        require(x.isNotEmpty()) { "eraser path needs at least one point" }
        require(radiusPoints > 0f) { "eraser radius must be positive" }
    }

    val size: Int get() = x.size

    fun bounds(): RectPt = RectPt.ofPoints(x, y).inflate(radiusPoints)

    /** Squared distance from a point to the swept centre line. */
    fun distanceSquaredTo(px: Float, py: Float): Float {
        if (size == 1) {
            val dx = px - x[0]
            val dy = py - y[0]
            return dx * dx + dy * dy
        }
        var best = Float.MAX_VALUE
        for (index in 0 until size - 1) {
            val distance = StrokeGeometry.segmentDistanceSquared(
                x[index], y[index], x[index + 1], y[index + 1], px, py,
            )
            if (distance < best) best = distance
        }
        return best
    }

    companion object {
        fun of(cx: Float, cy: Float, radiusPoints: Float): EraserPath =
            EraserPath(floatArrayOf(cx), floatArrayOf(cy), radiusPoints)
    }
}

/**
 * Cuts strokes apart where an eraser crossed them - the "pixel" or partial eraser.
 *
 * ## Why splitting rather than masking
 *
 * The naive implementation of a partial eraser paints transparent pixels over the ink. That is
 * wrong for this app for several reasons at once: it is not resolution-independent, so a stroke
 * erased at 100% zoom reappears at 800%; it cannot be stored as raw input points, so the file
 * format's promise of re-rendering on any engine breaks; and it cannot be undone cleanly.
 *
 * Splitting keeps everything true. Erasing part of a stroke tombstones the original and creates
 * fragments that are themselves ordinary strokes of raw samples. It re-renders perfectly, exports
 * as vectors, undoes in one step, and converges under sync like any other edit.
 *
 * ## Boundary interpolation
 *
 * A fragment must end where the eraser's edge actually fell, not at the last surviving sample. With
 * samples up to a third of a point apart that difference is invisible, but with a fast stroke they
 * can be several points apart and a fragment would visibly stop short. So the crossing point is
 * found along the segment and added, with every channel interpolated to match.
 */
object StrokeSplitter {

    sealed interface Result {
        /** The eraser did not touch this stroke; leave it alone. */
        data object Untouched : Result

        /** Every sample was erased; tombstone the stroke and create nothing. */
        data object FullyErased : Result

        /** Tombstone the original and create these in its place. */
        data class Split(val fragments: List<StrokePoints>) : Result
    }

    /** Fragments shorter than this are dropped: a sub-pixel remnant is visual litter. */
    const val MIN_FRAGMENT_SAMPLES: Int = 2

    /** About 0.2 mm. Shorter surviving slivers are not what the user meant to keep. */
    const val MIN_FRAGMENT_LENGTH_POINTS: Float = 0.5f

    private const val BOUNDARY_SEARCH_STEPS = 12

    /** Resolution of the initial scan along a segment, before bisection refines it. */
    private const val SEGMENT_SCAN_STEPS = 24

    /**
     * @param strokeHalfWidth half the stroke's drawn width, so a thick line is caught from
     *   further away and erasing feels the same whatever pen drew it.
     */
    fun erase(
        points: StrokePoints,
        eraser: EraserPath,
        strokeHalfWidth: Float = 0f,
    ): Result {
        val count = points.size
        if (count == 0) return Result.Untouched

        val reach = eraser.radiusPoints + strokeHalfWidth
        val reachSquared = reach * reach

        val erased = BooleanArray(count)
        var erasedCount = 0
        for (index in 0 until count) {
            if (eraser.distanceSquaredTo(points.x[index], points.y[index]) <= reachSquared) {
                erased[index] = true
                erasedCount += 1
            }
        }
        if (erasedCount == count) return Result.FullyErased

        // A fast eraser can pass clean between two consecutive samples without covering either of
        // them - which happens constantly on sparsely sampled strokes. Detecting that is not
        // enough; the segment has to be cut where the eraser actually crossed it, or the stroke
        // would be reported as "erased" and then left whole.
        val cuts = arrayOfNulls<Cut>(if (count > 1) count - 1 else 0)
        var cutCount = 0
        for (index in 0 until count - 1) {
            if (erased[index] || erased[index + 1]) continue
            val cut = findCut(points, eraser, reachSquared, index)
            if (cut != null) {
                cuts[index] = cut
                cutCount += 1
            }
        }

        if (erasedCount == 0 && cutCount == 0) return Result.Untouched

        val fragments = mutableListOf<StrokePoints>()
        var runStart = -1
        var leading: InterpolatedSample? = null

        for (index in 0 until count) {
            if (erased[index]) {
                if (runStart >= 0) {
                    fragments += buildFragment(
                        points = points,
                        firstKept = runStart,
                        lastKept = index - 1,
                        leading = leading,
                        trailing = boundaryTowards(points, eraser, reachSquared, index - 1, index),
                    )
                    runStart = -1
                    leading = null
                }
                continue
            }

            if (runStart < 0) {
                runStart = index
                if (leading == null && index > 0 && erased[index - 1]) {
                    leading = boundaryTowards(points, eraser, reachSquared, index, index - 1)
                }
            }

            val cut = if (index < count - 1) cuts[index] else null
            if (cut != null) {
                fragments += buildFragment(
                    points = points,
                    firstKept = runStart,
                    lastKept = index,
                    leading = leading,
                    trailing = interpolate(points, index, index + 1, cut.entryT),
                )
                runStart = -1
                // The run resuming at index+1 starts where the eraser let go.
                leading = interpolate(points, index, index + 1, cut.exitT)
            }
        }

        if (runStart >= 0) {
            fragments += buildFragment(points, runStart, count - 1, leading, trailing = null)
        }

        val kept = fragments.filter {
            it.size >= MIN_FRAGMENT_SAMPLES &&
                StrokeGeometry.length(it) >= MIN_FRAGMENT_LENGTH_POINTS
        }
        return if (kept.isEmpty()) Result.FullyErased else Result.Split(kept)
    }

    /** Where the eraser enters and leaves a segment whose endpoints both survive. */
    private class Cut(val entryT: Float, val exitT: Float)

    /**
     * Scans the segment coarsely for any point inside the eraser, then bisects each end for
     * precision. Scanning first is what makes this robust: the eraser is a disc and a segment can
     * clip it anywhere along its length, so there is no closed form to solve against a swept path.
     */
    private fun findCut(
        points: StrokePoints,
        eraser: EraserPath,
        reachSquared: Float,
        segment: Int,
    ): Cut? {
        var firstInside = -1
        var lastInside = -1
        for (step in 0..SEGMENT_SCAN_STEPS) {
            val t = step.toFloat() / SEGMENT_SCAN_STEPS
            if (isInside(points, eraser, reachSquared, segment, t)) {
                if (firstInside < 0) firstInside = step
                lastInside = step
            }
        }
        if (firstInside < 0) return null

        val entryT = bisect(
            points, eraser, reachSquared, segment,
            outside = (firstInside - 1).coerceAtLeast(0).toFloat() / SEGMENT_SCAN_STEPS,
            inside = firstInside.toFloat() / SEGMENT_SCAN_STEPS,
        )
        val exitT = bisect(
            points, eraser, reachSquared, segment,
            outside = (lastInside + 1).coerceAtMost(SEGMENT_SCAN_STEPS).toFloat() / SEGMENT_SCAN_STEPS,
            inside = lastInside.toFloat() / SEGMENT_SCAN_STEPS,
        )
        return Cut(entryT = entryT, exitT = exitT)
    }

    private fun isInside(
        points: StrokePoints,
        eraser: EraserPath,
        reachSquared: Float,
        segment: Int,
        t: Float,
    ): Boolean {
        val px = points.x[segment] + (points.x[segment + 1] - points.x[segment]) * t
        val py = points.y[segment] + (points.y[segment + 1] - points.y[segment]) * t
        return eraser.distanceSquaredTo(px, py) <= reachSquared
    }

    /** Converges on the eraser's edge, returning the last position still outside it. */
    private fun bisect(
        points: StrokePoints,
        eraser: EraserPath,
        reachSquared: Float,
        segment: Int,
        outside: Float,
        inside: Float,
    ): Float {
        var low = outside
        var high = inside
        repeat(BOUNDARY_SEARCH_STEPS) {
            val middle = (low + high) * 0.5f
            if (isInside(points, eraser, reachSquared, segment, middle)) high = middle else low = middle
        }
        return low
    }

    /**
     * The point on the edge of the eraser between a surviving sample and an erased one.
     *
     * A fragment must end where the eraser's edge fell, not at the last surviving sample. With
     * samples a third of a point apart that is invisible; with a fast stroke they can be twenty
     * points apart and the fragment would visibly stop short of the gap.
     */
    private fun boundaryTowards(
        points: StrokePoints,
        eraser: EraserPath,
        reachSquared: Float,
        from: Int,
        towards: Int,
    ): InterpolatedSample {
        // `from` is outside the eraser and `towards` is inside, so t=0 is outside and t=1 inside.
        var low = 0f
        var high = 1f
        repeat(BOUNDARY_SEARCH_STEPS) {
            val middle = (low + high) * 0.5f
            val px = points.x[from] + (points.x[towards] - points.x[from]) * middle
            val py = points.y[from] + (points.y[towards] - points.y[from]) * middle
            if (eraser.distanceSquaredTo(px, py) <= reachSquared) high = middle else low = middle
        }
        return interpolate(points, from, towards, low)
    }

    private fun buildFragment(
        points: StrokePoints,
        firstKept: Int,
        lastKept: Int,
        leading: InterpolatedSample?,
        trailing: InterpolatedSample?,
    ): StrokePoints {
        val keptCount = lastKept - firstKept + 1
        val total = keptCount + (if (leading != null) 1 else 0) + (if (trailing != null) 1 else 0)

        val x = FloatArray(total)
        val y = FloatArray(total)
        val pressure = if (points.pressure != null) FloatArray(total) else null
        val tilt = if (points.tilt != null) FloatArray(total) else null
        val orientation = if (points.orientation != null) FloatArray(total) else null
        val times = if (points.timeOffsetsMillis != null) IntArray(total) else null

        var cursor = 0
        fun put(sample: InterpolatedSample) {
            x[cursor] = sample.x
            y[cursor] = sample.y
            pressure?.set(cursor, sample.pressure)
            tilt?.set(cursor, sample.tilt)
            orientation?.set(cursor, sample.orientation)
            times?.set(cursor, sample.timeOffset)
            cursor += 1
        }

        leading?.let(::put)
        for (index in firstKept..lastKept) put(sampleAt(points, index))
        trailing?.let(::put)

        return StrokePoints(
            x = x,
            y = y,
            pressure = pressure,
            tilt = tilt,
            orientation = orientation,
            timeOffsetsMillis = times,
            // Unchanged on purpose: offsets stay relative to the original stroke, so a fragment
            // still lines up with an audio recording made while it was drawn.
            startTimeMillis = points.startTimeMillis,
        )
    }

    private fun sampleAt(points: StrokePoints, index: Int) = InterpolatedSample(
        x = points.x[index],
        y = points.y[index],
        pressure = points.pressure?.get(index) ?: 0f,
        tilt = points.tilt?.get(index) ?: 0f,
        orientation = points.orientation?.get(index) ?: 0f,
        timeOffset = points.timeOffsetsMillis?.get(index) ?: 0,
    )

    private fun interpolate(
        points: StrokePoints,
        from: Int,
        towards: Int,
        t: Float,
    ): InterpolatedSample {
        fun lerp(channel: FloatArray?): Float {
            if (channel == null) return 0f
            return channel[from] + (channel[towards] - channel[from]) * t
        }
        val timeFrom = points.timeOffsetsMillis?.get(from) ?: 0
        val timeTo = points.timeOffsetsMillis?.get(towards) ?: 0
        return InterpolatedSample(
            x = points.x[from] + (points.x[towards] - points.x[from]) * t,
            y = points.y[from] + (points.y[towards] - points.y[from]) * t,
            pressure = lerp(points.pressure),
            tilt = lerp(points.tilt),
            orientation = lerp(points.orientation),
            timeOffset = (timeFrom + (timeTo - timeFrom) * t).toInt(),
        )
    }

    private class InterpolatedSample(
        val x: Float,
        val y: Float,
        val pressure: Float,
        val tilt: Float,
        val orientation: Float,
        val timeOffset: Int,
    )

    /** Half the widest the stroke gets, used as the hit margin. */
    fun maxHalfWidth(points: StrokePoints, nominalWidth: Float): Float {
        val maxPressure = points.pressure?.maxOrNull() ?: 1f
        return nominalWidth * 0.5f * maxOf(1f, sqrt(maxPressure.coerceAtLeast(0f)))
    }
}
