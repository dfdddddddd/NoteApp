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

    companion object {
        private const val FAR = 18.0
        private val COUNTED = setOf("k", "n", "m", "l")

        /** Null for a line that says nothing of the kind about [unknown]. */
        fun of(expr: MathExpr, unknown: String, meaning: Meaning, size: Double): Periodic? {
            // `x = ..., k in Z`
            val line = if (expr is MathExpr.Listing) expr.items.filterNot { it is MathExpr.Relation && it.links[0].sign == Sign.IN && (it.first as? MathExpr.Symbol)?.name in COUNTED }.let { it.singleOrNull() ?: if (it.isEmpty()) return null else MathExpr.Listing(it) } else expr
            val says = Statement.of(line, meaning)
            val letter = (says.vars - unknown).singleOrNull()?.takeIf { it in COUNTED } ?: return null
            if (unknown !in says.vars) return null
            fun parts(of: Statement): List<One>? = when (of) {
                is Statement.AnyOf -> of.of.flatMap { parts(it) ?: return null }
                is Statement.Compare -> if (of.links.size != 1 || of.links[0].first != Sign.EQUAL && of.links[0].first != Sign.ABOUT || of.first == null) null else one(of.difference, unknown, letter)?.let(::listOf)
                else -> null
            }
            var place = 0.0
            line.has { if (it is MathExpr.Number && '.' in it.digits) place = maxOf(place, 10.0.pow(-it.digits.substringAfter('.').length)); false }
            return Periodic(parts(says) ?: return null, place, size)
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
        fun solutions(says: Statement.Compare, unknown: String, size: Double): List<Double> {
            fun near(of: Calc) = of.replaced { if (it.name == unknown) Calc.Mul(Calc.Fixed(size), it) else null }
            val near = Statement.Compare(says.first?.let(::near), says.links.map { it.first to near(it.second) }, says.places)
            return near.turns(unknown).points.filter { abs(it.value) <= FAR && try { near.holds(mapOf(unknown to it), unknown) } catch (_: OutOfReach) { false } }.map { it.value * size }
        }

        /** 1 for radians, and 180 / pi where `sin x` is the sine of so many degrees. */
        fun size(says: Statement.Compare, unknown: String): Double {
            var slope = 1.0
            fun at(of: Calc, x: Double) = try { of.at(mapOf(unknown to Measured(x, 0.0))).value } catch (_: OutOfReach) { Double.NaN }
            says.sides.forEach { side -> side.any { if (it is Calc.Fn && it.name in MoreWays.WAVES) slope = abs(at(it.a, 1.0) - at(it.a, 0.0)); false } }
            // Nobody writes `sin 0.1x` and means its solutions in radians to be found by hand.
            return if (slope < 0.1 && abs(slope * 180 / PI * 12 - kotlin.math.round(slope * 180 / PI * 12)) < 1e-6) 180 / PI else 1.0
        }

        fun hasWave(says: Statement): Boolean = says is Statement.Compare && says.sides.any { side -> side.any { it is Calc.Fn && it.name in MoreWays.WAVES && it.a.vars.isNotEmpty() } }
    }
}
