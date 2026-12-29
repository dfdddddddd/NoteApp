package com.example.noteapp.core.math.graph

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The part of the plane that is shown. */
data class GraphWindow(val left: Double, val right: Double, val bottom: Double, val top: Double) {
    val width: Double get() = right - left
    val height: Double get() = top - bottom
}

/**
 * The curve as lines to draw: each line is x, y, x, y ... in the numbers of the axes, and nothing of
 * it is outside the [GraphWindow] it was made for.
 */
class GraphCurve(val lines: List<DoubleArray>) {
    val isEmpty: Boolean get() = lines.isEmpty()

    companion object {
        /** How many places a curve is worked out at, along its axis. */
        private const val STEPS = 360
        /** And along each side, for one that has to be looked for. */
        private const val CELLS = 110
        private const val HALVINGS = 40

        fun of(equation: GraphEquation, values: Map<String, Double>, window: GraphWindow): GraphCurve {
            if (!(window.width > 0) || !(window.height > 0)) return GraphCurve(emptyList())
            val f = equation.with(values)
            return GraphCurve(
                when (equation.kind) {
                    GraphEquation.Kind.Y_OF_X -> along(window.left, window.right, window.bottom, window.top) { f(it, 0.0) }
                    GraphEquation.Kind.X_OF_Y -> along(window.bottom, window.top, window.left, window.right) { f(0.0, it) }
                        .onEach { line -> for (i in line.indices step 2) line[i].let { line[i] = line[i + 1]; line[i + 1] = it } }
                    GraphEquation.Kind.BOTH -> found(window, f)
                },
            )
        }

        /** The graph of [f] between [from] and [to], as far as it is between [low] and [high]. */
        private fun along(from: Double, to: Double, low: Double, high: Double, f: (Double) -> Double): List<DoubleArray> {
            val pen = Pen(low, high)
            var x = from
            var y = f(x)
            if (y.isFinite()) pen.go(x, y)
            for (step in 1..STEPS) {
                val nextX = from + (to - from) * step / STEPS
                val nextY = f(nextX)
                when {
                    y.isFinite() && nextY.isFinite() -> if (abs(nextY - y) > (high - low) / 50 && isTorn(x, y, nextX, nextY, f)) { pen.lift(); pen.go(nextX, nextY) } else pen.go(nextX, nextY)
                    // Right up to where it ends: a half circle reaches the axis.
                    y.isFinite() -> { edge(x, nextX, f).let { pen.go(it, f(it)) }; pen.lift() }
                    nextY.isFinite() -> { pen.lift(); edge(nextX, x, f).let { pen.go(it, f(it)) }; pen.go(nextX, nextY) }
                }
                x = nextX
                y = nextY
            }
            return pen.done()
        }

        /** Whether it jumps between two places rather than being steep: looked at closer, a jump stays as high. */
        private fun isTorn(x0: Double, y0: Double, x1: Double, y1: Double, f: (Double) -> Double): Boolean {
            var (a, ya) = x0 to y0
            var (b, yb) = x1 to y1
            val first = abs(y1 - y0)
            repeat(HALVINGS) {
                val middle = (a + b) / 2
                val y = f(middle)
                if (!y.isFinite()) return true
                if (abs(y - ya) > abs(yb - y)) { b = middle; yb = y } else { a = middle; ya = y }
                if (abs(yb - ya) < first / 2) return false
            }
            return true
        }

        /** The last place with a value on the way from [inside], which has one, to [outside]. */
        private fun edge(inside: Double, outside: Double, f: (Double) -> Double): Double {
            var (good, bad) = inside to outside
            repeat(HALVINGS) { ((good + bad) / 2).let { if (f(it).isFinite()) good = it else bad = it } }
            return good
        }

        /** Where [f] is nothing: looked for square by square. */
        private fun found(window: GraphWindow, f: (Double, Double) -> Double): List<DoubleArray> {
            // Not quite on the round numbers, where a curve would run exactly through the corners.
            fun x(i: Int) = window.left + window.width * (i + if (i == 0 || i == CELLS) 0.0 else 0.0137) / CELLS
            fun y(j: Int) = window.bottom + window.height * (j + if (j == 0 || j == CELLS) 0.0 else 0.0171) / CELLS
            val at = Array(CELLS + 1) { i -> DoubleArray(CELLS + 1) { j -> f(x(i), y(j)) } }
            val lines = ArrayList<DoubleArray>()
            val crossings = DoubleArray(8)
            for (i in 0 until CELLS) for (j in 0 until CELLS) {
                val corners = doubleArrayOf(at[i][j], at[i + 1][j], at[i + 1][j + 1], at[i][j + 1])
                if (corners.any { !it.isFinite() } || corners.all { it > 0 } || corners.all { it < 0 }) continue
                var count = 0
                for (side in 0..3) {
                    val next = (side + 1) % 4
                    if (corners[side] < 0 == corners[next] < 0) continue
                    val x0 = x(i + CORNER_X[side]); val y0 = y(j + CORNER_Y[side])
                    val x1 = x(i + CORNER_X[next]); val y1 = y(j + CORNER_Y[next])
                    val share = root(corners[side], corners[next]) { f(x0 + (x1 - x0) * it, y0 + (y1 - y0) * it) }
                    if (share.isNaN()) continue
                    crossings[count * 2] = x0 + (x1 - x0) * share
                    crossings[count * 2 + 1] = y0 + (y1 - y0) * share
                    count++
                }
                if (count >= 2) lines += crossings.copyOfRange(0, 4)
                if (count == 4) lines += crossings.copyOfRange(4, 8)
            }
            return lines
        }

        private val CORNER_X = intArrayOf(0, 1, 1, 0)
        private val CORNER_Y = intArrayOf(0, 0, 1, 1)

        /** How far along it is nothing, or not a number where it only changes its sign by jumping: 1/x. */
        private inline fun root(start: Double, end: Double, f: (Double) -> Double): Double {
            var (a, b) = 0.0 to 1.0
            repeat(12) { ((a + b) / 2).let { val y = f(it); if (!y.isFinite()) return Double.NaN; if (y < 0 == start < 0) a = it else b = it } }
            return ((a + b) / 2).takeIf { abs(f(it)) <= maxOf(abs(start), abs(end)) } ?: Double.NaN
        }
    }

    /** Draws from place to place, and only what is between [low] and [high]. */
    private class Pen(private val low: Double, private val high: Double) {
        private val lines = ArrayList<DoubleArray>()
        private val line = ArrayList<Double>()
        private var lastX = Double.NaN
        private var lastY = Double.NaN

        fun go(x: Double, y: Double) {
            if (!y.isFinite()) return lift()
            if (lastX.isNaN()) {
                if (y in low..high) add(x, y)
            } else {
                val wasIn = lastY in low..high
                val isIn = y in low..high
                fun crossing(level: Double) = lastX + (x - lastX) * ((level - lastY) / (y - lastY))
                when {
                    wasIn && isIn -> add(x, y)
                    wasIn -> { val level = if (y > high) high else low; add(crossing(level), level); end() }
                    isIn -> { val level = if (lastY > high) high else low; add(crossing(level), level); add(x, y) }
                    // Past the whole of it in one step.
                    lastY > high != y > high -> { val (first, second) = if (lastY > high) high to low else low to high; add(crossing(first), first); add(crossing(second), second); end() }
                }
            }
            lastX = x
            lastY = y
        }

        fun lift() { end(); lastX = Double.NaN; lastY = Double.NaN }
        fun done(): List<DoubleArray> { end(); return lines }

        private fun add(x: Double, y: Double) { line += x; line += y }
        private fun end() { if (line.size >= 4) lines += line.toDoubleArray(); line.clear() }
    }
}

/** The numbers along an axis. */
object GraphTicks {
    /** How far apart lines are so that there are about [wanted] of them: 1, 2 or 5 and noughts. */
    fun step(length: Double, wanted: Int): Double {
        if (!(length > 0) || !length.isFinite()) return 1.0
        val rough = length / wanted.coerceAtLeast(1)
        val ten = 10.0.pow(floor(log10(rough)))
        return ten * when { rough / ten < 1.5 -> 1.0; rough / ten < 3.5 -> 2.0; rough / ten < 7.5 -> 5.0; else -> 10.0 }
    }

    fun between(from: Double, to: Double, wanted: Int): List<Double> {
        val step = step(to - from, wanted)
        val first = kotlin.math.ceil(from / step - 1e-9).roundToLong()
        val last = floor(to / step + 1e-9).roundToLong()
        return if (last - first > 1000) emptyList() else (first..last).map { it * step }
    }

    /** [value] with as many places as numbers [step] apart need, and no more. */
    fun label(value: Double, step: Double): String {
        val places = if (step >= 1 || !(step > 0)) 0 else (-floor(log10(step) + 1e-9)).roundToInt().coerceIn(0, 9)
        return number(value, places)
    }

    fun number(value: Double, places: Int): String {
        if (!value.isFinite()) return "?"
        if (abs(value) >= 1e12) return value.toString()
        val scale = 10.0.pow(places)
        val whole = (abs(value) * scale).roundToLong()
        val digits = whole.toString().padStart(places + 1, '0')
        val text = if (places == 0) digits else (digits.dropLast(places) + "." + digits.takeLast(places)).trimEnd('0').trimEnd('.')
        return if (value < 0 && whole != 0L) "-$text" else text
    }
}
