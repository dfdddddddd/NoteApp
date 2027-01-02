package com.example.noteapp.core.ink

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A line of text as a highlighter has to cover it: a place on its middle, the direction it runs in, in radians,
 * and how high it is from the tallest letter to the lowest, with a little room round it.
 */
class TextLine(val x: Float, val y: Float, val angle: Float, val height: Float) {
    private val acrossX = -sin(angle)
    private val acrossY = cos(angle)

    /** How far [px], [py] is from the middle of the line, towards what is under it. */
    fun offset(px: Float, py: Float): Float = (px - x) * acrossX + (py - y) * acrossY

    /** [px], [py] moved by [by], from what is under the line towards what is above it. */
    fun raised(px: Float, py: Float, by: Float): Pair<Float, Float> = (px - acrossX * by) to (py - acrossY * by)

    companion object {
        /** The direction of a stroke as that of text, which is the same whichever way the pen went. */
        fun angleOf(x0: Float, y0: Float, x1: Float, y1: Float): Float {
            val angle = kotlin.math.atan2(y1 - y0, x1 - x0)
            val half = PI.toFloat() / 2f
            return if (angle > half) angle - 2 * half else if (angle < -half) angle + 2 * half else angle
        }
    }
}

/**
 * Finds the line of text that a stroke from one place to another runs along, from nothing but where there is ink.
 *
 * So it is the same for writing and for print, in a PDF and in a photograph, and needs no reading of the letters: along a
 * line of text there is much ink, most of it where the small letters are, and between two lines there is next to none.
 *
 * The ink is given to [fill] or [stroke], and [line] says what it comes to. All in page points.
 */
class TextLineFinder(x0: Float, y0: Float, x1: Float, y1: Float, private val angle: Float) {
    private val alongX = cos(angle)
    private val alongY = sin(angle)
    private val from: Float
    private val columnPoints: Float
    private val columns: Int

    /** The stroke's own distance from the page's corner, across the text. The rows are on either side of it. */
    private val aim: Float
    private val isAlong: Boolean
    private val marks: BooleanArray

    init {
        val a = x0 * alongX + y0 * alongY
        val b = x1 * alongX + y1 * alongY
        val across0 = -x0 * alongY + y0 * alongX
        val across1 = -x1 * alongY + y1 * alongX
        // What is beside the stroke belongs to the same line, and says more about it than a word or two.
        from = minOf(a, b) - BESIDE
        val length = abs(b - a) + 2 * BESIDE
        columnPoints = maxOf(STEP, length / MOST_COLUMNS)
        columns = ceil(length / columnPoints).toInt()
        aim = (across0 + across1) / 2f
        isAlong = hypot(x1 - x0, y1 - y0) < SHORT || abs(across1 - across0) <= STEEPEST * abs(b - a)
        marks = BooleanArray(if (isAlong) columns * ROWS else 0)
    }

    /** Takes the ink from wherever [isMarked] says there is some. */
    fun fill(isMarked: (x: Float, y: Float) -> Boolean) {
        if (!isAlong) return
        for (row in 0 until ROWS) {
            val across = aim + (row - MIDDLE) * STEP
            for (column in 0 until columns) {
                val along = from + (column + 0.5f) * columnPoints
                if (isMarked(along * alongX - across * alongY, along * alongY + across * alongX)) marks[row * columns + column] = true
            }
        }
    }

    /** Takes the ink of a pen line through these places. */
    fun stroke(x: FloatArray, y: FloatArray, halfWidth: Float) {
        if (!isAlong) return
        for (i in x.indices) {
            val next = minOf(i + 1, x.lastIndex)
            val steps = ceil(hypot(x[next] - x[i], y[next] - y[i]) / STEP).toInt().coerceIn(1, 400)
            for (step in 0 until steps) {
                val px = x[i] + (x[next] - x[i]) * step / steps
                val py = y[i] + (y[next] - y[i]) * step / steps
                val column = ((px * alongX + py * alongY - from) / columnPoints).toInt()
                if (column !in 0 until columns) continue
                val middle = (-px * alongY + py * alongX - aim) / STEP + MIDDLE
                val reach = halfWidth / STEP
                for (row in maxOf(0, (middle - reach).toInt())..minOf(ROWS - 1, (middle + reach).toInt())) marks[row * columns + column] = true
            }
        }
    }

    /** The line of text nearest to the stroke, or null where there is none, or the stroke goes across it. */
    fun line(): TextLine? {
        if (!isAlong) return null
        val ink = IntArray(ROWS) { row -> (0 until columns).count { marks[row * columns + it] } }
        leaveOutRules(ink)
        val near = maxOf(0, MIDDLE - NEAR)..minOf(ROWS - 1, MIDDLE + NEAR)
        val most = near.maxOf { ink[it] }
        if (most * columnPoints < LEAST_INK) return null

        // Where the small letters are.
        val body = (most * BODY_SHARE).toInt().coerceAtLeast(1)
        val start = near.filter { ink[it] >= body }.minBy { abs(it - MIDDLE) }
        var top = start
        var bottom = start
        while (top > 0 && ink[top - 1] >= body) top--
        while (bottom < ROWS - 1 && ink[bottom + 1] >= body) bottom++
        val foot = bottom
        val high = bottom - top + 1
        // No end to it: a photograph, or something else that is not lines of text.
        if (top == 0 || bottom == ROWS - 1 || high * STEP < LEAST_BODY) return null

        // And what reaches above and below them, up to the gap between this line and the next.
        val least = most * GAP_SHARE
        val reach = (high * LONGEST_REACH).toInt()
        val highest = maxOf(0, top - reach)
        val lowest = minOf(ROWS - 1, bottom + reach)
        while (top > highest && ink[top - 1] > least && ink[top - 1] < body) top--
        while (bottom < lowest && ink[bottom + 1] > least && ink[bottom + 1] < body) bottom++
        // A word without a g or a p in it is marked like its neighbours.
        bottom = maxOf(bottom, minOf(ROWS - 1, foot + (high * LEAST_BELOW).toInt()))

        val across = aim + ((top + bottom) / 2f - MIDDLE) * STEP
        val along = from + columns * columnPoints / 2f
        return TextLine(along * alongX - across * alongY, along * alongY + across * alongX, angle, (bottom - top + 1) * STEP * ROOM)
    }

    /** The ruling of scanned paper, and the lines of a table: thin, and from one end to the other. */
    private fun leaveOutRules(ink: IntArray) {
        var row = 0
        while (row < ROWS) {
            if (ink[row] < columns * RULE_SHARE) { row++; continue }
            val start = row
            while (row < ROWS && ink[row] >= columns * RULE_SHARE) row++
            if ((row - start) * STEP <= THICKEST_RULE) {
                // The edge of it, where it is not quite as full.
                for (at in maxOf(0, start - 1)..minOf(ROWS - 1, row)) ink[at] = 0
            }
        }
    }

    private companion object {
        /** How fine it looks, in points. */
        const val STEP = 0.5f
        const val MIDDLE = 160
        const val ROWS = 2 * MIDDLE + 1
        const val MOST_COLUMNS = 300f
        const val BESIDE = 30f

        /** How many rows from the stroke a line can be and still be meant: 12 points. */
        const val NEAR = 24
        const val SHORT = 8f

        /** As a slope: about 25 degrees. */
        const val STEEPEST = 0.47f
        const val LEAST_INK = 1.5f
        const val LEAST_BODY = 1.5f
        const val BODY_SHARE = 0.35f
        const val GAP_SHARE = 0.012f
        const val LEAST_BELOW = 0.15f
        const val LONGEST_REACH = 0.7f
        const val ROOM = 1.12f
        const val RULE_SHARE = 0.85f
        const val THICKEST_RULE = 2.5f
    }
}
