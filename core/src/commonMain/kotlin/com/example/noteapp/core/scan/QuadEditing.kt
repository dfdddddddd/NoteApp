package com.example.noteapp.core.scan

import kotlin.math.hypot

/**
 * What dragging a corner of the crop outline does.
 *
 * Kept here and not in the UI because the rules are the part worth testing: a corner may not leave
 * the photo, and may not be dragged to a place that folds the outline into a bow-tie or a dent,
 * because there is no page shaped like that and the flattening would produce nonsense. A move that
 * would break either is *refused*, leaving the outline where it was - which feels like a corner
 * that stops at an obstacle, where the alternative (snapping it somewhere else) feels like the app
 * is fighting the finger.
 */
object QuadEditing {

    /** [quad] with corner [index] moved towards [to], or [quad] unchanged if that is not allowed. */
    fun moveCorner(quad: Quad, index: Int, to: ScanPoint, width: Float, height: Float): Quad {
        val inside = ScanPoint(to.x.coerceIn(0f, width), to.y.coerceIn(0f, height))
        val moved = quad.withCorner(index, inside)
        return if (moved.isConvex) moved else quad
    }

    /** The index of the corner within [reach] of [point], nearest first, or null if none is. */
    fun cornerNear(quad: Quad, point: ScanPoint, reach: Float): Int? =
        quad.corners.withIndex()
            .map { (i, c) -> i to hypot(c.x - point.x, c.y - point.y) }
            .filter { it.second <= reach }
            .minByOrNull { it.second }
            ?.first

    /** True when the outline is worth flattening: convex and not a sliver. */
    fun isUsable(quad: Quad, width: Float, height: Float): Boolean =
        quad.isConvex && quad.area >= width * height * MIN_USABLE_FRACTION

    private const val MIN_USABLE_FRACTION = 0.02f
}
