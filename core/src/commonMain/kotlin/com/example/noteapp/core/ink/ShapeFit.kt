package com.example.noteapp.core.ink

import com.example.noteapp.core.format.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A corner, in double precision: these are intersected, and floats lose the far ones. */
internal class Corner(val x: Double, val y: Double)

/**
 * A closed stroke as an evenly spaced ring of points, and how well shapes lie on it.
 *
 * ## Fitting, not counting corners
 *
 * Counting the corners a simplification leaves is what this used to do, and it asks the wrong
 * question of a hand. A corner taken round is two corners or none, a finish that runs past the
 * start is one more, and a square with one of those is a pentagon. So shapes are *fitted* instead:
 * straight edges are laid through the middles of the sides, where a hand is steady, and the corners
 * are where those edges meet, however the pen went round them. What decides is how far the ink is
 * from the fitted shape, which can be asked of polygons and ellipses alike.
 *
 * Distances are given as a share of [scale], so that they mean the same at any size.
 */
internal class DrawnLoop private constructor(val x: DoubleArray, val y: DoubleArray) {
    private val count = x.size

    /** A quarter of the way round: a square's side. */
    val scale: Double = (0 until count).sumOf { hypot(x[(it + 1) % count] - x[it], y[(it + 1) % count] - y[it]) } / 4.0

    /** Mean distance of the ink from the closed polygon through [corners]. */
    fun distanceFrom(corners: List<Corner>): Double {
        var total = 0.0
        for (index in 0 until count) {
            var best = Double.MAX_VALUE
            for (corner in corners.indices) {
                val a = corners[corner]
                val b = corners[(corner + 1) % corners.size]
                best = min(best, segmentDistance(a, b, x[index], y[index]))
            }
            total += best
        }
        return total / count / scale
    }

    /**
     * The best polygon of each number of corners from [most] down to three.
     *
     * Corners are taken away one at a time, always the one that says least - the one making the
     * smallest triangle with its neighbours - and at each count worth asking about, the edges are
     * fitted to the ink between those that are left.
     */
    fun polygons(most: Int): Map<Int, List<Corner>> {
        val left = (0 until count).toMutableList()
        val found = HashMap<Int, List<Corner>>()
        while (left.size > 3) {
            if (left.size <= most) found[left.size] = fitted(left)
            var least = -1
            var smallest = Double.MAX_VALUE
            for (at in left.indices) {
                val a = left[(at - 1 + left.size) % left.size]
                val b = left[at]
                val c = left[(at + 1) % left.size]
                val area = abs((x[b] - x[a]) * (y[c] - y[a]) - (x[c] - x[a]) * (y[b] - y[a]))
                if (area < smallest) {
                    smallest = area
                    least = at
                }
            }
            left.removeAt(least)
        }
        found[3] = fitted(left)
        return found
    }

    /** Straight edges through the middle of each side, and the corners where they meet. */
    private fun fitted(starting: List<Int>): List<Corner> {
        var at = starting.toList()
        var corners = at.map { Corner(x[it], y[it]) }
        repeat(FIT_ROUNDS) {
            val edges = at.indices.map { edgeBetween(at[it], at[(it + 1) % at.size]) ?: return corners }
            val met = at.indices.map { edges[(it - 1 + at.size) % at.size].meets(edges[it]) ?: return corners }
            // An intersection far from where the pen turned is two edges that hardly turn at all.
            for (index in met.indices) {
                val sample = at[index]
                if (hypot(met[index].x - x[sample], met[index].y - y[sample]) > scale * FARTHEST_CORNER) return corners
            }
            corners = met
            val moved = corners.map(::nearestTo)
            // The corners have to stay in the order they were drawn in, or the sides cross over.
            val steps = moved.indices.map { (moved[(it + 1) % moved.size] - moved[it] + count) % count }
            if (steps.any { it == 0 } || steps.sum() != count) return corners
            at = moved
        }
        return corners
    }

    private fun nearestTo(corner: Corner): Int =
        (0 until count).minByOrNull { hypot(x[it] - corner.x, y[it] - corner.y) }!!

    private fun edgeBetween(from: Int, to: Int): Edge? {
        val span = (to - from + count) % count
        val skip = (span * CORNER_SHARE).toInt()
        val used = (skip..span - skip).map { (from + it) % count }
        if (used.size < 3) return null
        val cx = used.sumOf { x[it] } / used.size
        val cy = used.sumOf { y[it] } / used.size
        var xx = 0.0
        var xy = 0.0
        var yy = 0.0
        for (index in used) {
            val dx = x[index] - cx
            val dy = y[index] - cy
            xx += dx * dx
            xy += dx * dy
            yy += dy * dy
        }
        val angle = 0.5 * atan2(2 * xy, xx - yy)
        return Edge(cx, cy, cos(angle), sin(angle))
    }

    private class Edge(val x: Double, val y: Double, val dx: Double, val dy: Double) {
        fun meets(other: Edge): Corner? {
            val cross = dx * other.dy - dy * other.dx
            if (abs(cross) < LEAST_TURN) return null
            val along = ((other.x - x) * other.dy - (other.y - y) * other.dx) / cross
            return Corner(x + dx * along, y + dy * along)
        }
    }

    /** The ellipse with the ring's area and balance. Null when it encloses next to nothing, like an eight. */
    fun ellipse(): FittedEllipse? {
        var area = 0.0
        var mx = 0.0
        var my = 0.0
        // About a point of its own, or the corner of a far-off page swamps the arithmetic.
        val ox = x[0]
        val oy = y[0]
        fun each(block: (Double, Double, Double, Double, Double) -> Unit) {
            for (index in 0 until count) {
                val next = (index + 1) % count
                val ax = x[index] - ox
                val ay = y[index] - oy
                val bx = x[next] - ox
                val by = y[next] - oy
                block(ax, ay, bx, by, ax * by - bx * ay)
            }
        }
        each { ax, ay, bx, by, cross ->
            area += cross / 2
            mx += (ax + bx) * cross / 6
            my += (ay + by) * cross / 6
        }
        if (abs(area) < scale * scale * LEAST_AREA) return null
        val cx = mx / area
        val cy = my / area
        var xx = 0.0
        var yy = 0.0
        var xy = 0.0
        each { ax, ay, bx, by, cross ->
            xx += (ax * ax + ax * bx + bx * bx) * cross / 12
            yy += (ay * ay + ay * by + by * by) * cross / 12
            xy += (ax * by + 2 * ax * ay + 2 * bx * by + bx * ay) * cross / 24
        }
        val vx = xx / area - cx * cx
        val vy = yy / area - cy * cy
        val vxy = xy / area - cx * cy
        val spread = hypot((vx - vy) / 2, vxy)
        val middle = (vx + vy) / 2
        if (middle - spread <= 0) return null
        return FittedEllipse(
            cx + ox, cy + oy, 2 * sqrt(middle + spread), 2 * sqrt(middle - spread), 0.5 * atan2(2 * vxy, vx - vy) * 180 / PI,
        )
    }

    /** Mean distance of the ink from [ellipse]. */
    fun distanceFrom(ellipse: FittedEllipse): Double {
        val turn = ellipse.degrees * PI / 180
        val c = cos(turn)
        val s = sin(turn)
        val aa = ellipse.long * ellipse.long
        val bb = ellipse.short * ellipse.short
        var total = 0.0
        for (index in 0 until count) {
            val dx = x[index] - ellipse.x
            val dy = y[index] - ellipse.y
            val u = dx * c + dy * s
            val v = -dx * s + dy * c
            val slope = 2 * hypot(u / aa, v / bb)
            total += if (slope < 1e-9) ellipse.short else min(abs(u * u / aa + v * v / bb - 1) / slope, ellipse.long)
        }
        return total / count / scale
    }

    class FittedEllipse(val x: Double, val y: Double, val long: Double, val short: Double, val degrees: Double)

    companion object {
        private const val POINTS = 160
        private const val FIT_ROUNDS = 3

        /** How much of each end of a side is the corner's and not the side's. */
        private const val CORNER_SHARE = 0.2
        private const val FARTHEST_CORNER = 0.45

        /** Edges turning less than this, about 9 degrees, do not make a corner. */
        private const val LEAST_TURN = 0.16
        private const val LEAST_AREA = 0.02

        /** How far in from either end the finish may meet the beginning, as a share of the stroke. */
        private const val LOOSE_END = 0.2

        /** What throwing a stretch of an end away costs, against the gap it closes. */
        private const val TRIM_COST = 0.15

        /**
         * The ring [points] draw, or null when they do not come round.
         *
         * A finish that ran past the start is cut off where it crosses it, and so is a start that
         * the finish cut across: the tails are how a hand stops, not part of the shape.
         */
        fun of(points: StrokePoints, closeFraction: Float): DrawnLoop? {
            val (px, py) = evenly(points.size, { points.x[it].toDouble() }, { points.y[it].toDouble() }, POINTS, closed = false) ?: return null
            val step = hypot(px[1] - px[0], py[1] - py[0])
            val reach = (POINTS * LOOSE_END).toInt()
            var first = 0
            var last = POINTS - 1
            var cheapest = Double.MAX_VALUE
            for (start in 0..reach) for (end in POINTS - 1 - reach until POINTS) {
                val cost = hypot(px[end] - px[start], py[end] - py[start]) + TRIM_COST * step * (start + POINTS - 1 - end)
                if (cost < cheapest) {
                    cheapest = cost
                    first = start
                    last = end
                }
            }
            val gap = hypot(px[last] - px[first], py[last] - py[first])
            if (gap > closeFraction * step * (last - first)) return null
            val ring = evenly(last - first + 1, { px[first + it] }, { py[first + it] }, POINTS, closed = true) ?: return null
            return DrawnLoop(ring.first, ring.second)
        }

        /**
         * [wanted] points spaced evenly along a path. A pen held still, which is how a shape is
         * asked for, leaves a pile of samples on one spot; spaced by length they weigh nothing.
         */
        private fun evenly(
            count: Int,
            xAt: (Int) -> Double,
            yAt: (Int) -> Double,
            wanted: Int,
            closed: Boolean,
        ): Pair<DoubleArray, DoubleArray>? {
            val pieces = if (closed) count else count - 1
            var length = 0.0
            for (index in 0 until pieces) length += hypot(xAt((index + 1) % count) - xAt(index), yAt((index + 1) % count) - yAt(index))
            if (length <= 0.0) return null
            val step = length / if (closed) wanted else wanted - 1
            val xs = DoubleArray(wanted)
            val ys = DoubleArray(wanted)
            var filled = 0
            var travelled = 0.0
            for (index in 0 until pieces) {
                val ax = xAt(index)
                val ay = yAt(index)
                val bx = xAt((index + 1) % count)
                val by = yAt((index + 1) % count)
                val piece = hypot(bx - ax, by - ay)
                while (filled < wanted && filled * step <= travelled + piece) {
                    val t = if (piece <= 0.0) 0.0 else (filled * step - travelled) / piece
                    xs[filled] = ax + (bx - ax) * t
                    ys[filled] = ay + (by - ay) * t
                    filled += 1
                }
                travelled += piece
            }
            while (filled < wanted) {
                xs[filled] = xAt(if (closed) 0 else count - 1)
                ys[filled] = yAt(if (closed) 0 else count - 1)
                filled += 1
            }
            return xs to ys
        }

        private fun segmentDistance(a: Corner, b: Corner, px: Double, py: Double): Double {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val squared = dx * dx + dy * dy
            val t = if (squared <= 0.0) 0.0 else max(0.0, min(1.0, ((px - a.x) * dx + (py - a.y) * dy) / squared))
            return hypot(px - a.x - dx * t, py - a.y - dy * t)
        }
    }
}
