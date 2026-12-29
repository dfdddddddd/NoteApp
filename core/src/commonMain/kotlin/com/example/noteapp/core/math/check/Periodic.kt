package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/** `x = pi/6 + 2k pi`, also with several of them in a line or with something still done to the x: numbers that come again after every turn. */
internal class Periodic private constructor(private val all: List<One>, private val off: Double, /** Once round is so many times 2 pi. */ private val size: Double) {
    private class One(val start: Double, val turn: Double)

    /** Those near zero, where the solutions of the equation are known. */
    val points: List<Double> = all.flatMap { one -> (ceil((-FAR * size - one.start) / one.turn).toInt()..floor((FAR * size - one.start) / one.turn).toInt()).map { one.start + it * one.turn } }

    fun has(x: Double) = points.any { abs(it - x) <= off + 1e-6 * size }

    /** `pi/6 + 2k pi < x < 5 pi/6 + 2k pi`, or several of them, and single points among them. */
    class Ranges(all: List<Statement.Compare>, private val unknown: String, private val letter: String, /** One in the last place that is written. */ private val off: Double, private val size: Double) {
        val isOfPoints = all.all { it.isEquation }
        /** Where one of them may begin or end near zero, for the few turns nearest to it. */
        private val near = all.map { part -> (-LAST..LAST).map { times -> Statement.Compare(part.first?.let { of -> put(of, times) }, part.links.map { it.first to put(it.second, times) }, part.places) } }
        private fun put(of: Calc, times: Int) = of.replaced { if (it.name == letter) Calc.Num(Rational.of(times.toLong())) else null }
        private val edges: List<Double> = near.flatten().flatMap { it.turns(unknown).points }.map { it.value }.filter { abs(it) <= MOST * size }

        /** Whether it says the same as [says] wherever that can be told. */
        fun isSame(says: Statement.Compare): Boolean {
            val whole = says.replaced { if (it.name == unknown) Calc.Mul(Calc.Fixed(size), it) else null }
            val turns = whole.turns(unknown).points.map { it.value * size }.filter { abs(it) <= MOST * size }
            val all = (edges + turns).sorted().fold(emptyList<Double>()) { all, it -> if (all.isNotEmpty() && it - all.last() < 1e-6 * size) all else all + it }
            fun isIn(x: Measured) = near.any { part -> part.any { try { it.holds(mapOf(unknown to x)) } catch (_: OutOfReach) { false } } }
            fun isSo(x: Measured) = try { says.holds(mapOf(unknown to x)) } catch (_: OutOfReach) { false }
            // Rounded, an edge is only as good as it is written.
            val inside = all.zipWithNext().filter { (a, b) -> b - a > 2.1 * off + 1e-5 * size }.map { (a, b) -> a + (b - a) * 0.4142 }
            return all.isNotEmpty() && inside.isNotEmpty() && inside.all { x -> Measured(x, 0.0).let { isIn(it) == isSo(it) } } && (off > 0 || all.all { x -> Measured(x, 1e-13 * size).let { isIn(it) == isSo(it) } })
        }
    }

    companion object {
        /** As far as ranges are compared, and how many turns that may be. */
        private const val MOST = 9.0
        private const val LAST = 40

        /** Null for a line that names no stretch that comes again. */
        fun ranges(expr: MathExpr, unknown: String, meaning: Meaning, size: Double): Ranges? {
            val items = (if (expr is MathExpr.Listing) expr.items else listOf(expr)).filterNot(::isCounting)
            val all = items.map { Statement.of(it, meaning) as? Statement.Compare ?: return null }
            val letter = all.flatMap { it.vars }.filter { it != unknown }.distinct().singleOrNull()?.takeIf { it in COUNTED } ?: return null
            if (all.any { unknown !in it.vars || it.first == null } || all.any { of -> of.links.size > 2 || of.links.any { it.first == Sign.NOT_EQUAL } }) return null
            return Ranges(all, unknown, letter, place(expr), size)
        }

        private fun isCounting(it: MathExpr) = it is MathExpr.Relation && it.links[0].sign == Sign.IN && (it.first as? MathExpr.Symbol)?.name in COUNTED
        private fun place(line: MathExpr): Double {
            var place = 0.0
            line.has { if (it is MathExpr.Number && '.' in it.digits) place = maxOf(place, 10.0.pow(-it.digits.substringAfter('.').length)); false }
            return place
        }

        private const val FAR = 18.0
        private val COUNTED = setOf("k", "n", "m", "l")

        /** Null for a line that says nothing of the kind about [unknown]. */
        fun of(expr: MathExpr, unknown: String, meaning: Meaning, size: Double): Periodic? {
            // `x = ..., k in Z`
            val line = if (expr is MathExpr.Listing) expr.items.filterNot(::isCounting).let { it.singleOrNull() ?: if (it.isEmpty()) return null else MathExpr.Listing(it) } else expr
            val says = Statement.of(line, meaning)
            val letter = (says.vars - unknown).singleOrNull()?.takeIf { it in COUNTED } ?: return null
            if (unknown !in says.vars) return null
            fun parts(of: Statement): List<One>? = when (of) {
                is Statement.AnyOf -> of.of.flatMap { parts(it) ?: return null }
                is Statement.Compare -> if (of.links.size != 1 || of.links[0].first != Sign.EQUAL && of.links[0].first != Sign.ABOUT || of.first == null) null else one(of.difference, unknown, letter)?.let(::listOf)
                else -> null
            }
            return Periodic(parts(says) ?: return null, place(line), size)
        }

        /** `a x - b k - c`, where each stands by itself. */
        private fun one(of: Calc, x: String, k: String): One? {
            fun at(first: Double, second: Double) = of.at(mapOf(x to Measured(first, 0.0), k to Measured(second, 0.0))).value
            val rest = at(0.0, 0.0)
            val (a, b) = at(1.0, 0.0) - rest to at(0.0, 1.0) - rest
            val isStraight = listOf(2.0 to 3.0, -1.0 to 2.0, 0.5 to -4.0).all { (first, second) -> abs(at(first, second) - (rest + a * first + b * second)) < 1e-9 * (1 + abs(rest) + abs(a) + abs(b)) }
            if (!isStraight || abs(a) < 1e-12 || abs(b) < 1e-12) return null
            return One(-rest / a, abs(b / a)).takeIf { it.turn > 1e-3 }
        }

        /** The solutions of [says] near zero. */
        fun solutions(says: Statement, unknown: String, size: Double): List<Double> {
            val near = says.replaced { if (it.name == unknown) Calc.Mul(Calc.Fixed(size), it) else null }
            return near.turns(unknown).points.filter { abs(it.value) <= FAR && try { near.holds(mapOf(unknown to it), unknown) } catch (_: OutOfReach) { false } }.map { it.value * size }
        }

        /** 1 for radians, and 180 / pi where `sin x` is the sine of so many degrees. */
        fun size(says: Statement, unknown: String): Double {
            var slope = 1.0
            fun at(of: Calc, x: Double) = try { of.at(mapOf(unknown to Measured(x, 0.0))).value } catch (_: OutOfReach) { Double.NaN }
            sides(says).forEach { side -> side.any { if (it is Calc.Fn && it.name in MoreWays.WAVES) slope = abs(at(it.a, 1.0) - at(it.a, 0.0)); false } }
            // Nobody writes `sin 0.1x` and means its solutions in radians to be found by hand.
            return if (slope < 0.1 && abs(slope * 180 / PI * 12 - kotlin.math.round(slope * 180 / PI * 12)) < 1e-6) 180 / PI else 1.0
        }

        /** `cos x = -1/2, cos x = 1` has them too. */
        private fun sides(says: Statement): List<Calc> = when (says) { is Statement.Compare -> says.sides; is Statement.AnyOf -> says.of.flatMap(::sides); else -> emptyList() }
        fun hasWave(says: Statement): Boolean = sides(says).any { side -> side.any { it is Calc.Fn && it.name in MoreWays.WAVES && it.a.vars.isNotEmpty() } }
    }
}
