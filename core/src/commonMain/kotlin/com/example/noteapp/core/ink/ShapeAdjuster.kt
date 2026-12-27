package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.StrokeTransform
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.round

/**
 * Resizes and turns a snapped shape while the pen that drew it is still down.
 *
 * Away from the middle of the shape makes it bigger and towards it smaller; to the side turns it.
 * Both at once, because a hand does both at once, with detents so that either can be had alone.
 *
 * A straight line has an end the pen is already on, and what its other end should do is stay where
 * it is: so a line is not turned about its middle but stretched to wherever the pen goes. An arrow
 * is turned about its tail for the same reason.
 *
 * Nothing moves until the pen has gone [START_POINTS]. A hand held still drifts, and lifting the
 * pen nudges it, and neither may spoil a shape that was right as it appeared.
 */
class ShapeAdjuster(private val snapped: SnapResult, private val heldX: Float, private val heldY: Float) {

    private val pivotX: Float
    private val pivotY: Float

    /** Where the pen counts as having been when the shape was its first size. */
    private var fromX = heldX
    private var fromY = heldY
    private var started = false

    init {
        val outline = snapped.outline
        if (outline.closed) {
            pivotX = (outline.x.min() + outline.x.max()) / 2f
            pivotY = (outline.y.min() + outline.y.max()) / 2f
        } else {
            pivotX = outline.x[0]
            pivotY = outline.y[0]
        }
        if (snapped.shape == SnapShape.LINE) {
            fromX = outline.x[outline.size - 1]
            fromY = outline.y[outline.size - 1]
        }
    }

    /** The shape with the pen at a point, or null while it has not moved enough to mean anything. */
    fun at(x: Float, y: Float): SnapResult? {
        if (!started) {
            if (hypot(x - heldX, y - heldY) < START_POINTS) return null
            started = true
            // From here, so that the shape does not jump by what it took to get going. A line's end
            // goes to the pen, which is where it is expected.
            if (snapped.shape != SnapShape.LINE) {
                fromX = x
                fromY = y
            }
        }
        // A pen near the middle would turn the shape right round with a tremble, so it is taken as
        // being some way out.
        val arm = hypot(fromX - pivotX, fromY - pivotY).coerceAtLeast(SHORTEST_ARM_POINTS)
        val scale = (1f + (hypot(x - pivotX, y - pivotY) - hypot(fromX - pivotX, fromY - pivotY)) / arm)
            .coerceIn(SMALLEST, LARGEST)
        val transform = StrokeTransform.rotateAbout(pivotX, pivotY, turn(x, y))
            .then(StrokeTransform.scaleAbout(pivotX, pivotY, if (abs(scale - 1f) < SIZE_DETENT) 1f else scale))
        val outline = snapped.outline
        val moved = ShapeOutline(
            FloatArray(outline.size) { transform.mapX(outline.x[it], outline.y[it]) },
            FloatArray(outline.size) { transform.mapY(outline.x[it], outline.y[it]) },
            outline.closed,
        )
        return SnapResult(snapped.shape, moved, moved.toStrokePoints(snapped.points))
    }

    private fun turn(x: Float, y: Float): Float {
        // Turning a circle does nothing but make its samples crawl.
        if (snapped.shape == SnapShape.CIRCLE) return 0f
        if (hypot(x - pivotX, y - pivotY) < 1f || hypot(fromX - pivotX, fromY - pivotY) < 1f) return 0f
        val before = ShapeGeometry.degreesOf(fromX - pivotX, fromY - pivotY)
        val after = ShapeGeometry.degreesOf(x - pivotX, y - pivotY)
        // A line's own direction is what is wanted in even steps; of anything else, how far it is turned.
        if (snapped.shape == SnapShape.LINE) return detent(after) - before
        return detent(after - before)
    }

    private fun detent(degrees: Float): Float {
        val nearest = round(degrees / TURN_STEP_DEGREES) * TURN_STEP_DEGREES
        return if (abs(degrees - nearest) <= TURN_DETENT_DEGREES) nearest else degrees
    }

    companion object {
        /** About 3.5 mm: more than a held hand drifts. */
        const val START_POINTS: Float = 10f

        const val TURN_STEP_DEGREES: Float = 15f
        private const val TURN_DETENT_DEGREES = 3f
        private const val SIZE_DETENT = 0.03f
        private const val SHORTEST_ARM_POINTS = 14f
        private const val SMALLEST = 0.1f
        private const val LARGEST = 20f
    }
}
