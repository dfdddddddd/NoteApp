package com.example.noteapp.core.math.check

import kotlin.math.abs

/** Where something may change from true to false: roots, places it is not defined, edges. */
internal class Turns(val points: List<Measured>, /** None can have been missed. */ val isAll: Boolean)

/** Finds where a side of an equation less the other is zero, exactly for polynomials and by trying numbers for the rest. */
internal object RootFinder {
    fun turns(of: Calc, unknown: String, known: Map<String, Rational> = emptyMap()): Turns {
        val exact = of.quotient(unknown, known)
        if (exact != null) {
            val points = (listOf(exact.over) + exact.unders).flatMap { runCatching { it.roots() }.getOrNull() ?: return byTrying(of, unknown, known) }
            return Turns(points.distinct().map { Measured(it, 1e-14 + abs(it) * 1e-13) }, isAll = true)
        }
        return byTrying(of, unknown, known)
    }

    /** The numbers that are tried, close together where answers usually are. */
    private val TRIED: DoubleArray = run {
        val far = generateSequence(20.0) { it * 1.05 }.takeWhile { it < 1e5 }.toList()
        // Not on round numbers, where a root is often and the sign does not change but is gone.
        (far.map { -it }.reversed() + List(2001) { -20 + it * 0.02 + 0.0037 } + far.map { it + 0.0037 }).toDoubleArray()
    }

    private fun byTrying(of: Calc, unknown: String, known: Map<String, Rational>): Turns {
        val rest = known.mapValues { (_, it) -> it.toDouble().let { value -> Measured(value, abs(value) * 1e-15) } }
        val now = HashMap(rest)
        fun at(x: Double): Measured { now[unknown] = Measured(x, abs(x) * 1e-16); return try { of.at(now) } catch (_: OutOfReach) { Measured.NONE } }
        fun f(x: Double): Double = at(x).value
        /** As exactly as it can be told: near a root it is there three times, a whole stretch is as good as zero. */
        fun root(x: Double): Measured {
            var off = 1e-13 * (1 + abs(x))
            while (off < 1e-3 && listOf(x - off, x + off).all { near -> at(near).let { it.isThere && abs(it.value) <= 8 * it.off } }) off *= 10
            return Measured(x, off)
        }
        val found = ArrayList<Measured>()
        val values = DoubleArray(TRIED.size) { f(TRIED[it]) }
        for (i in 1 until TRIED.size) {
            val (a, b) = values[i - 1] to values[i]
            val (from, to) = TRIED[i - 1] to TRIED[i]
            when {
                a.isFinite() != b.isFinite() -> {
                    // The edge of where it is defined.
                    var (inside, outside) = if (a.isFinite()) from to to else to to from
                    repeat(60) { val middle = (inside + outside) / 2; if (f(middle).isFinite()) inside = middle else outside = middle }
                    found += Measured(inside, 1e-12 + abs(inside) * 1e-13)
                    val (there, end) = if (a.isFinite()) a to from else b to to
                    val last = f(inside)
                    if (last != 0.0 && there * last < 0) found += between(minOf(end, inside), maxOf(end, inside), ::f).let(::root)
                }
                a == 0.0 -> found += root(from)
                a * b < 0 -> found += between(from, to, ::f).let(::root)
                // It may only touch zero.
                i > 1 && a * values[i - 2] > 0 && abs(a) < abs(b) && abs(a) < abs(values[i - 2]) -> {
                    val lowest = lowest(TRIED[i - 2], to) { abs(f(it)) }
                    if (abs(f(lowest)) < 1e-9 * (1 + abs(a))) found += Measured(lowest, 1e-7 * (1 + abs(lowest)))
                }
            }
        }
        return Turns(found, isAll = false)
    }

    /** Where [f], of one sign at [from] and of the other at [to], changes it. */
    fun between(from: Double, to: Double, f: (Double) -> Double): Double {
        var (low, high) = from to to
        val sign = f(low) > 0
        repeat(200) {
            val middle = (low + high) / 2
            if (middle == low || middle == high) return middle
            val value = f(middle)
            if (value == 0.0) return middle
            if ((value > 0) == sign) low = middle else high = middle
        }
        return (low + high) / 2
    }

    private fun lowest(from: Double, to: Double, f: (Double) -> Double): Double {
        var (low, high) = from to to
        repeat(80) {
            val (a, b) = low + (high - low) * 0.382 to low + (high - low) * 0.618
            if (f(a) < f(b)) high = b else low = a
        }
        return (low + high) / 2
    }
}
