package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.abs
import kotlin.math.hypot

/** How much of a stroke has to be inside the lasso for it to be selected. */
@kotlinx.serialization.Serializable
enum class SelectionCoverage {
    /**
     * The whole stroke, or as good as: see [LassoSelection.WHOLE_FRACTION]. The default, and what
     * a note app wants: a loop drawn round a word should take that word and not the underline
     * running past it on both sides.
     */
    CONTAINS,

    /** Any part of it: gone round, crossed by the loop, or touched by a line that is no loop. */
    TOUCHES,
}

/**
 * A closed region the user drew, and the question "what is inside it".
 *
 * ## Why the winding rule, and why that matters here
 *
 * Containment uses the non-zero winding rule, the same rule the ink renderer fills with. A lasso
 * that doubles back over itself - which happens constantly, because people loop round a word and
 * overshoot - has a self-overlapping outline, and under the even-odd rule the overlap would count
 * as *outside*. The selection would then have a hole in it exactly where the user was most
 * emphatic. Winding counts the crossings with their direction, so an overlap is still inside.
 *
 * (The same rule, chosen for the same reason, is what stops a calligraphy stroke punching a hole in
 * itself - see [StrokeOutline.windingNumberAt].)
 */
class LassoPath(
    val x: FloatArray,
    val y: FloatArray,
    /** True for a shape that is closed whatever its ends look like, as a dragged rectangle is. */
    private val alwaysClosed: Boolean = false,
) {
    init {
        require(x.size == y.size) { "lasso x and y must be the same length" }
    }

    val size: Int get() = x.size

    val bounds: RectPt = RectPt.ofPoints(x, y)

    /** Twice the signed area, which is also a cheap measure of whether the loop encloses anything. */
    val doubleSignedArea: Float
        get() {
            var total = 0f
            for (index in 0 until size) {
                val next = (index + 1) % size
                total += x[index] * y[next] - x[next] * y[index]
            }
            return total
        }

    /**
     * Whether this is a loop at all.
     *
     * A tap, or a short flick, is not a selection - and treating one as an empty lasso would make
     * tapping the page clear the selection *and* select nothing, which reads as the tap being
     * ignored. The caller handles a tap as a tap instead.
     */
    val enclosesAnything: Boolean get() = encloses(MIN_AREA_POINTS)

    /**
     * [enclosesAnything] against another smallest area, in square points. Zoomed in, a loop round
     * one small letter is a big movement on the glass and a tiny one on the page.
     */
    fun encloses(minAreaPoints: Float): Boolean =
        size >= 3 && abs(doubleSignedArea) / 2f >= minAreaPoints

    /** How far the pen travelled, not counting the closing edge. */
    val lengthPoints: Float by lazy {
        var total = 0f
        for (index in 1 until size) total += hypot(x[index] - x[index - 1], y[index] - y[index - 1])
        total
    }

    /**
     * Whether this is a line rather than a loop: its ends are nowhere near each other.
     *
     * Joining the ends of an L-shaped line up would take in a triangle nobody drew round. A loop
     * left a little open - most are - is still a loop.
     */
    val isLine: Boolean
        get() = !alwaysClosed && size >= 2 &&
            hypot(x[size - 1] - x[0], y[size - 1] - y[0]) > lengthPoints * LINE_GAP_FRACTION

    /** How much of [rect] is inside, 0 to 1, by looking at a grid of points on it. */
    fun shareOf(rect: RectPt): Float {
        if (!bounds.intersects(rect)) return 0f
        var inside = 0
        for (row in 0 until SHARE_GRID) for (column in 0 until SHARE_GRID) {
            val px = rect.left + rect.width * (column + 0.5f) / SHARE_GRID
            val py = rect.top + rect.height * (row + 0.5f) / SHARE_GRID
            if (contains(px, py)) inside += 1
        }
        return inside.toFloat() / (SHARE_GRID * SHARE_GRID)
    }

    /** How much of the stroke's length is inside, 0 to 1. Not of its samples: a pen held still piles those up. */
    fun shareOf(points: StrokePoints): Float {
        val count = points.size
        if (count == 0) return 0f
        // A straightened line is two points far apart, so each piece is looked at in steps.
        val steps = (SHARE_STEPS / count).coerceIn(1, SHARE_STEPS)
        var total = 0f
        var inside = 0f
        for (index in 1 until count) {
            val fromX = points.x[index - 1]
            val fromY = points.y[index - 1]
            val dx = points.x[index] - fromX
            val dy = points.y[index] - fromY
            val piece = hypot(dx, dy) / steps
            if (piece <= 0f) continue
            for (step in 0 until steps) {
                val at = (step + 0.5f) / steps
                total += piece
                if (contains(fromX + dx * at, fromY + dy * at)) inside += piece
            }
        }
        if (total <= 0f) return if (contains(points.x[0], points.y[0])) 1f else 0f
        return inside / total
    }

    /**
     * Whether this loop touches [rect] at all: overlaps it, crosses it, or lies inside it.
     *
     * The question a *placed object* is picked by, and deliberately not the question a stroke is
     * picked by. A stroke is a line, so "did the loop go round it" is meaningful and
     * [SelectionCoverage.CONTAINS] is the right default. A table is a block the size of half a
     * page: requiring the loop to enclose all of it means circling a table selects nothing, which
     * is what a device reported. Clipping a corner is unambiguous about which object was meant.
     */
    fun touches(rect: RectPt): Boolean {
        if (!bounds.intersects(rect)) return false
        // Any corner of the rectangle inside the loop, or any point of the loop inside the
        // rectangle. Between them these cover every overlap except one: a loop that crosses the
        // rectangle without either, which needs the rectangle's own edges tested.
        if (contains(rect.left, rect.top) ||
            contains(rect.right, rect.top) ||
            contains(rect.left, rect.bottom) ||
            contains(rect.right, rect.bottom)
        ) {
            return true
        }
        for (index in 0 until size) {
            if (rect.contains(x[index], y[index])) return true
        }
        for (index in 0 until size) {
            val next = (index + 1) % size
            if (segmentCrossesRect(x[index], y[index], x[next], y[next], rect)) return true
        }
        return false
    }

    private fun segmentCrossesRect(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        rect: RectPt,
    ): Boolean {
        // Against each of the four edges. A segment that crosses the rectangle enters and leaves
        // through one of them, whichever way round the loop was drawn.
        val corners = listOf(
            rect.left to rect.top,
            rect.right to rect.top,
            rect.right to rect.bottom,
            rect.left to rect.bottom,
        )
        for (index in corners.indices) {
            val (cx, cy) = corners[index]
            val (dxEdge, dyEdge) = corners[(index + 1) % corners.size]
            if (segmentsCross(fromX, fromY, toX, toY, cx, cy, dxEdge, dyEdge)) return true
        }
        return false
    }

    private fun segmentsCross(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        cx: Float,
        cy: Float,
        dx: Float,
        dy: Float,
    ): Boolean {
        fun side(px: Float, py: Float, qx: Float, qy: Float, rx: Float, ry: Float): Int {
            val cross = (qx - px) * (ry - py) - (qy - py) * (rx - px)
            return when {
                cross > 0f -> 1
                cross < 0f -> -1
                else -> 0
            }
        }
        val d1 = side(ax, ay, bx, by, cx, cy)
        val d2 = side(ax, ay, bx, by, dx, dy)
        val d3 = side(cx, cy, dx, dy, ax, ay)
        val d4 = side(cx, cy, dx, dy, bx, by)
        return d1 != d2 && d3 != d4
    }

    fun contains(pointX: Float, pointY: Float): Boolean {
        if (!bounds.contains(pointX, pointY)) return false
        return windingNumberAt(pointX, pointY) != 0
    }

    /** Winding number of the closed loop about a point. Zero means outside. */
    fun windingNumberAt(pointX: Float, pointY: Float): Int {
        var winding = 0
        for (index in 0 until size) {
            val next = (index + 1) % size
            val x1 = x[index]
            val y1 = y[index]
            val x2 = x[next]
            val y2 = y[next]
            if (y1 <= pointY) {
                if (y2 > pointY && isLeft(x1, y1, x2, y2, pointX, pointY) > 0f) winding += 1
            } else {
                if (y2 <= pointY && isLeft(x1, y1, x2, y2, pointX, pointY) < 0f) winding -= 1
            }
        }
        return winding
    }

    private fun isLeft(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        px: Float,
        py: Float,
    ): Float = (x2 - x1) * (py - y1) - (px - x1) * (y2 - y1)

    companion object {
        /** About 3 mm square. Below this the loop is a tap, not a selection. */
        const val MIN_AREA_POINTS: Float = 64f

        /** Ends further apart than this share of the way travelled, and it is a line. */
        const val LINE_GAP_FRACTION: Float = 0.5f

        private const val SHARE_GRID = 10
        private const val SHARE_STEPS = 64

        fun of(points: StrokePoints): LassoPath = LassoPath(points.x.copyOf(), points.y.copyOf())

        /** The rectangle-select tool: a four-cornered lasso. */
        fun rectangle(left: Float, top: Float, right: Float, bottom: Float): LassoPath {
            val l = minOf(left, right)
            val r = maxOf(left, right)
            val t = minOf(top, bottom)
            val b = maxOf(top, bottom)
            return LassoPath(
                x = floatArrayOf(l, r, r, l),
                y = floatArrayOf(t, t, b, b),
                alwaysClosed = true,
            )
        }
    }
}

/** Which strokes a lasso has caught. */
object LassoSelection {

    fun select(
        lasso: LassoPath,
        strokes: List<LoadedStroke>,
        coverage: SelectionCoverage = SelectionCoverage.CONTAINS,
    ): List<ObjectId> = strokes.filter { matches(lasso, it, coverage) }.map { it.id }

    fun matches(
        lasso: LassoPath,
        stroke: LoadedStroke,
        coverage: SelectionCoverage = SelectionCoverage.CONTAINS,
    ): Boolean {
        if (!lasso.bounds.inflate(stroke.halfWidth + TOUCH_REACH_POINTS).intersects(stroke.bounds)) return false
        val points = stroke.points
        if (points.size == 0) return false

        return when (coverage) {
            // Not "every sample": a loop drawn by hand clips the tail of a letter all the time, and
            // one sample outside used to be enough for the whole letter to be left behind.
            SelectionCoverage.CONTAINS -> lasso.shareOf(points) >= WHOLE_FRACTION

            SelectionCoverage.TOUCHES -> {
                // Small, and drawn in the middle of a filled tape, it is nowhere near the line.
                if (stroke.brush.isFilledTape && (0 until lasso.size).any { CoverTapes.isInside(points, lasso.x[it], lasso.y[it]) }) return true
                if (lasso.isLine) return crosses(lasso, stroke, closed = false)
                for (index in 0 until points.size) {
                    if (lasso.contains(points.x[index], points.y[index])) return true
                }
                // A long stroke can pass clean through the loop without a single sample landing
                // inside it - an underline crossed by a small lasso is exactly that - so the
                // segments have to be tested against the loop's own edges too.
                crosses(lasso, stroke, closed = true)
            }
        }
    }

    /** Whether the drawn line itself meets the stroke, whose drawn thickness counts. */
    private fun crosses(lasso: LassoPath, stroke: LoadedStroke, closed: Boolean): Boolean {
        val points = stroke.points
        val edges = if (closed) lasso.size else lasso.size - 1
        val reach = stroke.halfWidth + TOUCH_REACH_POINTS
        for (index in 0 until points.size) {
            for (edge in 0 until edges) {
                val next = (edge + 1) % lasso.size
                val squared = StrokeGeometry.segmentDistanceSquared(
                    lasso.x[edge], lasso.y[edge], lasso.x[next], lasso.y[next], points.x[index], points.y[index],
                )
                if (squared <= reach * reach) return true
            }
        }
        for (index in 0 until points.size - 1) {
            val ax = points.x[index]
            val ay = points.y[index]
            val bx = points.x[index + 1]
            val by = points.y[index + 1]
            // On a wide line the loop can stay to one side of its middle and still be on it.
            if (hypot(bx - ax, by - ay) > reach) {
                for (at in 0 until lasso.size) {
                    if (StrokeGeometry.segmentDistanceSquared(ax, ay, bx, by, lasso.x[at], lasso.y[at]) <= reach * reach) return true
                }
            }
            for (edge in 0 until edges) {
                val next = (edge + 1) % lasso.size
                if (StrokeGeometry.segmentsIntersect(
                        ax, ay, bx, by,
                        lasso.x[edge], lasso.y[edge], lasso.x[next], lasso.y[next],
                    )
                ) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * The topmost stroke under a tap, or null.
     *
     * Topmost, because strokes overlap constantly and the one a user means is the one they can
     * see. The reach is widened by half the stroke's drawn width for the same reason the eraser
     * does it: tapping the middle of a thick marker line has to hit it.
     */
    fun strokeAt(
        strokesInDrawOrder: List<LoadedStroke>,
        x: Float,
        y: Float,
        tolerancePoints: Float = TAP_TOLERANCE_POINTS,
    ): LoadedStroke? {
        for (index in strokesInDrawOrder.indices.reversed()) {
            val stroke = strokesInDrawOrder[index]
            if (stroke.brush.isFilledTape && CoverTapes.covers(stroke, x, y)) return stroke
            if (StrokeGeometry.intersectsCircle(
                    points = stroke.points,
                    cx = x,
                    cy = y,
                    radius = tolerancePoints,
                    strokeHalfWidth = stroke.halfWidth,
                )
            ) {
                return stroke
            }
        }
        return null
    }

    /**
     * How much of a stroke has to be inside for the loop to have gone round it: most, not all. A
     * loop that clips the tail of a "g" still went round the "g"; an underline that runs past the
     * word it is under is nowhere near this.
     */
    const val WHOLE_FRACTION: Float = 0.8f

    /** How near a line has to pass to have touched a stroke, beyond the stroke's own thickness. */
    private const val TOUCH_REACH_POINTS = 1f

    /** About 3 mm, so a tap near a thin line still catches it. */
    const val TAP_TOLERANCE_POINTS: Float = 9f
}
