package com.example.noteapp.core.ink

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Cuts a stroke into evenly spaced dashes and dots.
 *
 * Measured along the line as it is drawn, from where the stroke began, so the marks are the same
 * distance apart however fast the pen went and however the line bends. The samples stay as the pen
 * reported them; only the drawing is broken up, and so the pattern can be changed, and selecting and
 * erasing work in the gaps as well.
 *
 * Every mark is found from its own distance rather than from the one before it. A slice of a stroke
 * is therefore cut exactly as the whole one is, given how far along it starts - which is what the
 * stroke under the pen needs, for it is drawn a few samples at a time.
 */
object LineDasher {

    /** One mark, or the part of one that lies in the slice it was cut from. */
    class Piece(
        val stroke: RenderStroke,
        /** Whether the mark itself begins here, rather than going on from the slice before. */
        val starts: Boolean,
        val ends: Boolean,
    )

    /** How far along the line each sample is, starting from [before]. */
    fun distances(stroke: RenderStroke, before: Float = 0f): FloatArray {
        val along = FloatArray(stroke.size)
        var total = before
        for (index in along.indices) {
            if (index > 0) total += hypot(stroke.x[index] - stroke.x[index - 1], stroke.y[index] - stroke.y[index - 1])
            along[index] = total
        }
        return along
    }

    fun distanceTo(stroke: RenderStroke, index: Int): Float {
        var total = 0f
        for (i in 1..index) total += hypot(stroke.x[i] - stroke.x[i - 1], stroke.y[i] - stroke.y[i - 1])
        return total
    }

    /**
     * @param before how far along its stroke this slice starts, in points.
     * @param last whether the stroke ends with this slice. A mark exactly on the seam between two
     *   slices belongs to the later one, and after the last there is none.
     */
    fun cut(stroke: RenderStroke, brush: BrushSpec, before: Float = 0f, last: Boolean = true): List<Piece> {
        val pattern = brush.line ?: return listOf(Piece(stroke, starts = true, ends = true))
        if (stroke.isEmpty) return emptyList()
        val along = distances(stroke, before)
        val from = along[0]
        val to = along[along.size - 1]
        // A tap is a dot whatever the pattern.
        if (to - from <= 0f) return if (before == 0f) listOf(Piece(stroke, starts = true, ends = true)) else emptyList()

        val marks = marksOf(pattern, brush.sizePoints)
        val period = marks.last().let { it.from + it.length } + gapOf(pattern, brush.sizePoints)
        val pieces = ArrayList<Piece>()
        var round = floor((from - marks.last().let { it.from + it.length }) / period).toInt().coerceAtLeast(0)
        while (round * period <= to) {
            for (mark in marks) {
                val start = round * period + mark.from
                val end = start + mark.length
                if (mark.length <= 0f) {
                    if (start >= from && (start < to || (last && start <= to))) {
                        pieces += Piece(between(stroke, along, start, start), starts = true, ends = true)
                    }
                    continue
                }
                if (end <= from || start >= to) continue
                pieces += Piece(
                    between(stroke, along, maxOf(start, from), minOf(end, to)),
                    starts = start >= from,
                    // The stroke's own end closes a mark that is cut short by it.
                    ends = end <= to || last,
                )
            }
            round += 1
        }
        return pieces
    }

    /** Whether the gaps can be seen at [scale] pixels to the point. Closer than this it is a line. */
    fun isVisibleAt(brush: BrushSpec, scale: Float): Boolean =
        brush.line?.let { it.gapPoints * scale >= SMALLEST_GAP_PX } ?: false

    private class Mark(val from: Float, val length: Float)

    /**
     * The marks of one round of the pattern, as the pen's middle goes along them. The round nib adds
     * half its width at either end, so that much is taken off: a dash is as long as it says.
     */
    private fun marksOf(pattern: LinePattern, width: Float): List<Mark> {
        val dash = (pattern.dashPoints - width).coerceAtLeast(width * 0.5f)
        return when (pattern.kind) {
            LineKind.DOTS -> listOf(Mark(0f, 0f))
            LineKind.DASHES -> listOf(Mark(0f, dash))
            LineKind.DASH_DOT -> listOf(Mark(0f, dash), Mark(dash + gapOf(pattern, width), 0f))
        }
    }

    private fun gapOf(pattern: LinePattern, width: Float): Float = pattern.gapPoints.coerceAtLeast(LinePattern.MIN_POINTS) + width

    /** The part of [stroke] between two distances, with samples made at both ends. */
    private fun between(stroke: RenderStroke, along: FloatArray, from: Float, to: Float): RenderStroke {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val widths = ArrayList<Float>()
        val alphas = if (stroke.alpha == null) null else ArrayList<Float>()
        fun add(at: Float) {
            var index = along.binarySearch(at)
            if (index < 0) index = -index - 1
            val next = index.coerceIn(1, along.size - 1)
            val previous = next - 1
            val length = along[next] - along[previous]
            val t = if (length <= 0f) 0f else ((at - along[previous]) / length).coerceIn(0f, 1f)
            fun mix(values: FloatArray) = values[previous] + (values[next] - values[previous]) * t
            xs += mix(stroke.x)
            ys += mix(stroke.y)
            widths += mix(stroke.widthPoints)
            alphas?.add(mix(stroke.alpha!!))
        }
        add(from)
        if (to > from) {
            for (index in along.indices) {
                if (along[index] <= from || along[index] >= to) continue
                xs += stroke.x[index]
                ys += stroke.y[index]
                widths += stroke.widthPoints[index]
                alphas?.add(stroke.alpha!![index])
            }
            add(to)
        }
        return RenderStroke(xs.toFloatArray(), ys.toFloatArray(), widths.toFloatArray(), alphas?.toFloatArray())
    }

    private const val SMALLEST_GAP_PX = 1.5f

    private fun FloatArray.binarySearch(value: Float): Int {
        var low = 0
        var high = size - 1
        while (low <= high) {
            val middle = (low + high) ushr 1
            when {
                this[middle] < value -> low = middle + 1
                this[middle] > value -> high = middle - 1
                else -> return middle
            }
        }
        return -(low + 1)
    }
}
