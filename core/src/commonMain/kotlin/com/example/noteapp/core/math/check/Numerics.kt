package com.example.noteapp.core.math.check

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tanh

/**
 * Areas, limits and endless sums by numbers, each with how far off it may be. What does not settle to a value is
 * nothing at all rather than a guess, so that no line is called wrong because of it.
 */
internal object Numerics {
    // ------------------------------------------------------------------- limits

    /** @param isCounted for a letter that is a whole number, as n is. */
    fun limit(to: Measured, side: Int, isCounted: Boolean, f: (Measured) -> Measured): Measured {
        if (to.value.isNaN()) return Measured.NONE
        if (to.value.isInfinite()) {
            val sign = if (to.value > 0) 1 else -1
            val doubled = settled(LIMIT) { f(exactly(sign * 2.0.pow(it + 1))) }
            // `(-1)^n` is always 1 there, and `sin(pi x)` always 0.
            val between = settled(LIMIT) { f(exactly(sign * (if (isCounted) 2.0.pow(it + 1) + 1 else 1.3718 * 2.0.pow(it + 1)))) }
            return both(doubled, between)
        }
        fun from(sign: Int) = settled(LIMIT) { step -> f(Measured(to.value + sign * 2.0.pow(-step - 1), to.off + abs(to.value) * 1e-16)) }
        if (side != 0) return from(side)
        val (above, below) = from(1) to from(-1)
        // A root or a logarithm is there on one side only.
        if (above.value.isNaN()) return if (isUndefined(to, 1, f)) below else above
        if (below.value.isNaN()) return if (isUndefined(to, -1, f)) above else below
        return both(above, below)
    }

    private fun both(a: Measured, b: Measured): Measured = when {
        a.value.isInfinite() || b.value.isInfinite() -> if (a.value == b.value) a else Measured.NONE
        a isAt b -> if (a.off < b.off) a else b
        else -> Measured.NONE
    }

    private fun isUndefined(at: Measured, sign: Int, f: (Measured) -> Measured) = listOf(1e-2, 1e-3, 1e-4).all { near -> try { !f(exactly(at.value + sign * near)).isThere } catch (_: OutOfReach) { false } }

    private fun exactly(x: Double) = Measured(x, abs(x) * 1e-16)

    /** What the [of]s come to: a number, more and more without end, or nothing that can be told. */
    private fun settled(most: Int, of: (Int) -> Measured): Measured {
        val seen = ArrayList<Measured>()
        for (i in 0 until most) {
            val value = try { of(i) } catch (_: OutOfReach) {
                // So small that it is nothing, or so large that there is no end to it.
                val last = seen.takeLast(3).map { abs(it.value) }
                if (last.size < 3) return Measured.NONE
                if (last[2] < last[1] && last[1] < last[0] && last[2] < 1e-3) return Measured(0.0, 1e-12)
                if (last[2] > last[1] && last[1] > last[0] && last[2] > 1e3) return endless(seen.last().value)
                break
            }
            if (!value.isThere) { if (seen.size < 3) { seen.clear(); continue } else break }
            // From here on it says less than what was there already.
            if (value.off > 1e-7 * (1 + abs(value.value)) && seen.size >= 6) break
            seen += value
            // A sum of `1 / k!` is there after twenty terms, and need not go on to thousands.
            if (seen.size >= 8 && seen.takeLast(5).let { near -> near.all { abs(it.value - value.value) <= 1e-15 * (1 + abs(value.value)) } }) break
        }
        if (seen.size < 6) return Measured.NONE
        val values = seen.map { it.value }
        val steps = values.zipWithNext { a, b -> b - a }
        val rounding = seen.takeLast(4).maxOf { it.off }
        if (steps.takeLast(4).all { abs(it) <= 1e-14 * (1 + abs(values.last())) }) return Measured(values.last(), max(1e-13 * (1 + abs(values.last())), rounding))
        // As large a step each time, or a larger one: a logarithm grows like that, slower than anything that is of use here.
        val last = steps.takeLast(12)
        // What follows would give even `1 + 2 + 4 + ...` a value.
        if (last.size >= 5 && (last.all { it > 0 } || last.all { it < 0 }) && abs(last.last()) > 0.98 * abs(last.first())) return if (last.size < 12) Measured.NONE else endless(last.last())
        if (abs(last.last()) > 2 * abs(last.first())) return Measured.NONE
        val (guess, off) = speeded(values)
        if (off + rounding < 1e-7 * (1 + abs(guess))) return Measured(guess, 4 * off + rounding + 1e-8 * (1 + abs(guess)))
        return Measured.NONE
    }

    private fun endless(sign: Double) = Measured(if (sign > 0) Double.POSITIVE_INFINITY else Double.NEGATIVE_INFINITY, 0.0)

    /** Where [values] are going, by the epsilon algorithm, and how much its last guesses differ. */
    private fun speeded(values: List<Double>): Pair<Double, Double> {
        var best = values.last() to Double.MAX_VALUE
        var before = List(values.size + 1) { 0.0 }
        var now = values
        var column = 0
        while (now.size > 3) {
            if (column % 2 == 0) for (i in 2 until now.size) {
                val off = max(abs(now[i] - now[i - 1]), abs(now[i - 1] - now[i - 2]))
                if (off < best.second) best = now[i] to off
            }
            val same = (0 until now.size - 1).lastOrNull { now[it] == now[it + 1] }
            // There already, or the same twice by chance: `ln x / x` at 2 and at 4.
            if (same != null) return if (same < now.size - 2) speeded(values.drop(same + 1)).let { if (it.second < best.second) it else best } else if (column % 2 == 0) now.last() to 1e-15 * abs(now.last()) else best
            val next = List(now.size - 1) { i -> before[i + 1] + 1 / (now[i + 1] - now[i]) }
            if (next.any { !it.isFinite() }) break
            before = now
            now = next
            column++
        }
        return best
    }

    // ------------------------------------------------------------------ areas

    fun integral(from: Measured, to: Measured, f: (Measured) -> Measured): Measured {
        val (a, b) = from.value to to.value
        if (a.isNaN() || b.isNaN()) return Measured.NONE
        if (a == b) return Measured(0.0, 1e-15)
        if (a > b) return integral(to, from, f).let { Measured(-it.value, it.off) }
        if (a.isInfinite() && b.isInfinite()) { val (left, right) = integral(from, Measured(0.0, 0.0), f) to integral(Measured(0.0, 0.0), to, f); return Measured(left.value + right.value, left.off + right.off) }
        if (a.isInfinite()) return integral(Measured(-b, to.off), Measured(Double.POSITIVE_INFINITY, 0.0)) { x -> f(Measured(-x.value, x.off)) }
        if (b.isInfinite()) {
            var sum = 0.0
            var off = 0.0
            return settled(ENDLESS) { i ->
                val part = piece(a + 2.0.pow(i) - 1, a + 2.0.pow(i + 1) - 1, f)
                sum += part.value
                off += part.off
                Measured(sum, off)
            }
        }
        // An edge that is off moves the area by as much as it is high there.
        val area = piece(a, b, f)
        val edges = listOf(from, to).sumOf { edge -> if (edge.off == 0.0) 0.0 else try { f(edge).let { if (it.isThere) abs(it.value) * edge.off else 0.0 } } catch (_: OutOfReach) { 0.0 } }
        return Measured(area.value, area.off + edges)
    }

    /** By the double exponential rule, which does not mind an edge where [f] has no value. */
    private fun piece(a: Double, b: Double, f: (Measured) -> Measured): Measured {
        val (middle, half) = (a + b) / 2 to (b - a) / 2
        var isWhole = true
        var size = 0.0
        var lost = 0.0
        val edges = doubleArrayOf(0.0, 0.0)
        fun one(t: Double): Double {
            val inner = PI / 2 * sinh(t)
            val weight = PI / 2 * cosh(t) / cosh(inner).let { it * it }
            // How far it still is from the edge, which is told exactly even close to it.
            val left = 2 / (1 + exp(2 * abs(inner)))
            val x = if (left < 0.5) (if (t < 0) a + half * left else b - half * left) else middle + half * tanh(inner)
            if (x <= a || x >= b) return 0.0
            val value = try { f(Measured(x, abs(x) * 1e-16)) } catch (_: OutOfReach) { return 0.0 }
            // Too close to an edge to be told. What is left out there is about as much as was there just before.
            if (!value.isThere) { if (weight > 1e-8) isWhole = false; lost += edges[if (t < 0) 0 else 1]; return 0.0 }
            lost += value.off * weight
            return (value.value * weight).also { size += abs(it); edges[if (t < 0) 0 else 1] = abs(it) }
        }
        var step = 0.5
        var sum = one(0.0) + generateSequence(1) { it + 1 }.takeWhile { it * step <= FAR }.sumOf { one(it * step) + one(-it * step) }
        var last = sum * step
        var off = Double.MAX_VALUE
        // What is left out beyond the last points counts as well.
        fun Double.withLost() = Measured(this * half, (off + 1e-15 * size * step + lost * step + 2 * (edges[0] + edges[1])) * abs(half))
        repeat(LEVELS) {
            step /= 2
            sum += generateSequence(1) { it + 2 }.takeWhile { it * step <= FAR }.sumOf { one(it * step) + one(-it * step) }
            val now = sum * step
            off = abs(now - last)
            last = now
            if (!isWhole) return Measured.NONE
            if (it > 1 && off <= 1e-14 * size * step) return now.withLost()
        }
        if (off > 1e-5 * (size * step + 1e-300)) return Measured.NONE
        return last.withLost()
    }

    // ------------------------------------------------------------------- sums

    fun series(from: Measured, to: Measured, isProduct: Boolean, f: (Measured) -> Measured): Measured {
        val low = kotlin.math.round(from.value)
        if (!from.isThere || abs(low - from.value) > 1e-9 || abs(low) > 1e6) return Measured.NONE
        var all = if (isProduct) 1.0 else 0.0
        var off = 0.0
        var k = low
        var last = 1.0
        var most = 0.0
        fun until(end: Double): Measured {
            while (k <= end) {
                // Too small to be written as a number adds nothing, too large has no end.
                val next = try { f(Measured(k, 0.0)) } catch (_: OutOfReach) { Measured(0.0, 1e-300).takeIf { !isProduct && k > low + 3 && last < 1e-30 } ?: throw OutOfReach() }
                last = abs(next.value)
                if (last > most) most = last
                if (!next.isThere) throw Unclear()
                if (isProduct) { off = off * abs(next.value) + abs(all) * next.off; all *= next.value } else { off += next.off + abs(next.value) * 1e-16; all += next.value }
                k++
            }
            return Measured(all, off)
        }
        if (to.value.isInfinite()) return if (to.value < 0) Measured.NONE else settled(DOUBLINGS) { until(low + 2.0.pow(it) - 1) }
            // `1 - 1 + 1 - 1` is 0 after every second one, and has no sum.
            .let { if (it.isThere && !isProduct && last > 1e-2 * most) Measured.NONE else it }
        val high = kotlin.math.round(to.value)
        if (!to.isThere || abs(high - to.value) > 1e-9 || high < low - 1 || high - low > 20_000) return Measured.NONE
        return until(high)
    }

    private const val LIMIT = 44
    private const val ENDLESS = 40
    private const val DOUBLINGS = 15
    private const val LEVELS = 7
    private const val FAR = 5.0
}
