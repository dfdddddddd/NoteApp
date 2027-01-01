package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Which of a note's cover tapes are lifted at the moment.
 *
 * A tape hides what is under it until it is tapped. That is a way of looking at the note and not
 * something in it: nothing is written, there is nothing to undo, and a note opened again has all its
 * answers covered, which is what covering them was for.
 */
class CoverTapes {

    private val _changes = MutableStateFlow<Set<ObjectId>>(emptySet())

    /** The lifted tapes as they change, for whoever has to draw the page again. */
    val changes: StateFlow<Set<ObjectId>> = _changes

    val lifted: Set<ObjectId> get() = _changes.value

    fun isLifted(id: ObjectId): Boolean = id in lifted

    fun toggle(id: ObjectId) {
        _changes.update { if (id in it) it - id else it + id }
    }

    fun lift(ids: Collection<ObjectId>) {
        _changes.update { it + ids }
    }

    fun coverAll() {
        _changes.value = emptySet()
    }

    /** Whether [stroke] is a tape that hides what is under it right now. */
    fun hides(stroke: LoadedStroke): Boolean = stroke.brush.isTape && stroke.id !in lifted

    /** The topmost tape at a point of the page, lifted or not. */
    fun at(strokesInDrawOrder: List<LoadedStroke>, x: Float, y: Float): LoadedStroke? =
        strokesInDrawOrder.lastOrNull { it.brush.isTape && covers(it, x, y) }

    /** Whether what is at a point of the page is hidden. */
    fun isHidden(strokes: List<LoadedStroke>, x: Float, y: Float): Boolean =
        strokes.any { hides(it) && covers(it, x, y) }

    companion object {
        /** A box smaller than this across, in points, is still this wide: a line would cover nothing. */
        const val MIN_RECTANGLE_POINTS: Float = 4f

        /** A drag shorter than this is a tap, and leaves no tape. */
        const val MIN_DRAG_POINTS: Float = 4f

        /** Whether the tape [stroke] lies over a point, square corners and all. */
        fun covers(stroke: LoadedStroke, x: Float, y: Float): Boolean {
            if (!stroke.bounds.contains(x, y)) return false
            val points = stroke.points
            if (!isRectangle(points)) {
                return (stroke.brush.isFilledTape && isInside(points, x, y)) ||
                    StrokeGeometry.distanceToCentreLine(points, x, y) <= stroke.halfWidth
            }
            val dx = points.x[1] - points.x[0]
            val dy = points.y[1] - points.y[0]
            val length = hypot(dx, dy)
            if (length <= 0f) return false
            val fromX = x - points.x[0]
            val fromY = y - points.y[0]
            val along = (fromX * dx + fromY * dy) / length
            val across = abs(fromX * dy - fromY * dx) / length
            return across <= stroke.halfWidth && along >= -stroke.halfWidth && along <= length + stroke.halfWidth
        }

        /** Whether a point is inside the shape that [points] go round. */
        fun isInside(points: StrokePoints, x: Float, y: Float): Boolean = StrokeOutline(points.x, points.y).windingNumberAt(x, y) != 0

        /** Whether an eraser swept along [eraser] meets the rectangle [stroke] anywhere, not just at its middle line. */
        fun isMetBy(stroke: LoadedStroke, eraser: EraserPath): Boolean {
            val points = stroke.points
            val dx = points.x[1] - points.x[0]
            val dy = points.y[1] - points.y[0]
            val length = hypot(dx, dy)
            if (length <= 0f) return false
            val radius = eraser.radiusPoints
            fun meets(x: Float, y: Float): Boolean {
                val fromX = x - points.x[0]
                val fromY = y - points.y[0]
                val along = (fromX * dx + fromY * dy) / length
                val across = abs(fromX * dy - fromY * dx) / length
                val outsideAlong = maxOf(-stroke.halfWidth - along, along - length - stroke.halfWidth, 0f)
                val outsideAcross = (across - stroke.halfWidth).coerceAtLeast(0f)
                return hypot(outsideAlong, outsideAcross) <= radius
            }
            if (meets(eraser.x[0], eraser.y[0])) return true
            for (index in 1 until eraser.size) {
                val stepX = eraser.x[index] - eraser.x[index - 1]
                val stepY = eraser.y[index] - eraser.y[index - 1]
                val steps = ceil(hypot(stepX, stepY) / (radius / 2f)).toInt().coerceIn(1, MAX_STEPS)
                for (step in 1..steps) {
                    val at = step.toFloat() / steps
                    if (meets(eraser.x[index - 1] + stepX * at, eraser.y[index - 1] + stepY * at)) return true
                }
            }
            return false
        }

        /**
         * A tape of exactly two samples is a rectangle: the line through its middle, as thick as its
         * shorter side is long, with square ends half a thickness past the samples.
         *
         * Kept as a line and not as four corners because a line is what everything else understands:
         * it is picked by the lasso, moved, turned, resized and copied like any other stroke.
         */
        fun isRectangle(points: StrokePoints): Boolean = points.size == 2

        /** The tape over the box between two corners, or null for a tap. */
        fun rectangle(brush: BrushSpec, fromX: Float, fromY: Float, toX: Float, toY: Float, startTimeMillis: Long = 0L): Pair<StrokePoints, BrushSpec>? {
            if (hypot(toX - fromX, toY - fromY) < MIN_DRAG_POINTS) return null
            val width = abs(toX - fromX).coerceAtLeast(MIN_RECTANGLE_POINTS)
            val height = abs(toY - fromY).coerceAtLeast(MIN_RECTANGLE_POINTS)
            val middleX = (fromX + toX) / 2f
            val middleY = (fromY + toY) / 2f
            val thickness = minOf(width, height)
            // Never nothing, not even after the file has rounded it: a square needs a direction to have ends in.
            val half = ((maxOf(width, height) - thickness) / 2f).coerceAtLeast(SQUARE_HALF_LENGTH)
            val level = width >= height
            val points = StrokePoints(
                if (level) floatArrayOf(middleX - half, middleX + half) else floatArrayOf(middleX, middleX),
                if (level) floatArrayOf(middleY, middleY) else floatArrayOf(middleY - half, middleY + half),
                startTimeMillis = startTimeMillis,
            )
            return points to brush.copy(sizePoints = thickness, filled = false)
        }

        private const val SQUARE_HALF_LENGTH = 0.1f
        private const val MAX_STEPS = 4_096
    }
}
