package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.sqrt

/**
 * Distance and intersection tests against a stroke's centre line.
 *
 * Everything an eraser, a tap or a lasso needs reduces to "how far is this stroke from that
 * point/circle/rectangle". Strokes are treated as polylines with a width: a hit must account for
 * the width, or tapping the middle of a thick marker stroke would miss it.
 *
 * All of it is plain float arithmetic on the stored arrays, with no allocation, because these run
 * per stroke per eraser sample - hundreds of times a second while the eraser moves.
 */
object StrokeGeometry {

    /** Squared distance from a point to a segment. Squared to avoid a square root per segment. */
    fun segmentDistanceSquared(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        px: Float,
        py: Float,
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val lengthSquared = abx * abx + aby * aby
        if (lengthSquared == 0f) {
            val dx = px - ax
            val dy = py - ay
            return dx * dx + dy * dy
        }
        // Projection of ap onto ab, clamped to the segment.
        var t = ((px - ax) * abx + (py - ay) * aby) / lengthSquared
        if (t < 0f) t = 0f else if (t > 1f) t = 1f
        val dx = px - (ax + t * abx)
        val dy = py - (ay + t * aby)
        return dx * dx + dy * dy
    }

    /** Distance from [px],[py] to the stroke's centre line. [Float.MAX_VALUE] if it has no points. */
    fun distanceToCentreLine(points: StrokePoints, px: Float, py: Float): Float {
        val squared = distanceToCentreLineSquared(points, px, py)
        return if (squared == Float.MAX_VALUE) squared else sqrt(squared)
    }

    fun distanceToCentreLineSquared(points: StrokePoints, px: Float, py: Float): Float {
        val count = points.size
        if (count == 0) return Float.MAX_VALUE
        if (count == 1) {
            val dx = px - points.x[0]
            val dy = py - points.y[0]
            return dx * dx + dy * dy
        }
        var best = Float.MAX_VALUE
        for (index in 0 until count - 1) {
            val distance = segmentDistanceSquared(
                points.x[index], points.y[index],
                points.x[index + 1], points.y[index + 1],
                px, py,
            )
            if (distance < best) best = distance
        }
        return best
    }

    /**
     * Whether a circle of [radius] at [cx],[cy] touches the stroke.
     *
     * [strokeHalfWidth] is half the drawn width, so a thick stroke is hit from further away - which
     * is what makes erasing a marker line feel the same as erasing a thin pen line.
     */
    fun intersectsCircle(
        points: StrokePoints,
        cx: Float,
        cy: Float,
        radius: Float,
        strokeHalfWidth: Float = 0f,
    ): Boolean {
        val reach = radius + strokeHalfWidth
        return distanceToCentreLineSquared(points, cx, cy) <= reach * reach
    }

    /** Whether any part of the stroke's centre line falls inside [rect]. */
    fun intersectsRect(points: StrokePoints, rect: RectPt): Boolean {
        val count = points.size
        for (index in 0 until count) {
            if (rect.contains(points.x[index], points.y[index])) return true
        }
        // A long segment can cross the rectangle without either endpoint being inside it.
        for (index in 0 until count - 1) {
            if (segmentIntersectsRect(
                    points.x[index], points.y[index],
                    points.x[index + 1], points.y[index + 1],
                    rect,
                )
            ) {
                return true
            }
        }
        return false
    }

    private fun segmentIntersectsRect(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        rect: RectPt,
    ): Boolean {
        if (maxOf(ax, bx) < rect.left || minOf(ax, bx) > rect.right) return false
        if (maxOf(ay, by) < rect.top || minOf(ay, by) > rect.bottom) return false
        return segmentsCross(ax, ay, bx, by, rect.left, rect.top, rect.right, rect.top) ||
            segmentsCross(ax, ay, bx, by, rect.right, rect.top, rect.right, rect.bottom) ||
            segmentsCross(ax, ay, bx, by, rect.right, rect.bottom, rect.left, rect.bottom) ||
            segmentsCross(ax, ay, bx, by, rect.left, rect.bottom, rect.left, rect.top) ||
            // Fully contained: the bounding-box test above already passed.
            rect.contains(ax, ay)
    }

    /**
     * Whether two line segments properly cross.
     *
     * Public because the lasso needs it: a long stroke can pass straight through a selection loop
     * without a single one of its samples landing inside, so "touching" cannot be answered by
     * testing points alone.
     */
    fun segmentsIntersect(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float,
    ): Boolean = segmentsCross(ax, ay, bx, by, cx, cy, dx, dy)

    private fun segmentsCross(
        ax: Float, ay: Float, bx: Float, by: Float,
        cx: Float, cy: Float, dx: Float, dy: Float,
    ): Boolean {
        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)
        return ((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
    }

    private fun cross(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Float =
        (bx - ax) * (py - ay) - (by - ay) * (px - ax)

    /** Tight bounds of the centre line, grown by half the drawn width. */
    fun bounds(points: StrokePoints, strokeHalfWidth: Float = 0f): RectPt {
        val base = RectPt.ofPoints(points.x, points.y)
        return if (strokeHalfWidth > 0f) base.inflate(strokeHalfWidth) else base
    }

    /** Total length of the centre line, for dash patterns and for length-based tapering. */
    fun length(points: StrokePoints): Float {
        var total = 0f
        for (index in 0 until points.size - 1) {
            val dx = points.x[index + 1] - points.x[index]
            val dy = points.y[index + 1] - points.y[index]
            total += sqrt(dx * dx + dy * dy)
        }
        return total
    }
}
