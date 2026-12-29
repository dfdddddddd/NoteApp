package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Sum
import kotlin.math.abs

/**
 * What each `20 °C` in an expression means. It says how warm something is (293.15 K) or how much warmer than something else (20 K), and
 * nobody writes which. `T = 20 °C` is the first and `Delta T = 20 °C` the second. In a sum it depends on what is beside it:
 * `T_1 + 20 °C` is again how warm something is, so the 20 °C must be a step, and in `T_2 - 20 °C`, asked how much, they are not.
 */
internal class Warmth(expr: MathExpr, isPoint: Boolean, private val isWarmth: Boolean) {
    private val points = ArrayList<Pair<MathExpr, Double>>()
    /** A row of temperatures that are weighed: `(2 kg * 80 °C + 3 kg * 20 °C) / 5 kg`. */
    private val isAverage = isWarmth && terms(expr).none { it.number != null || isLetter(it.body) }

    init { if (expr.has { it is Postfix }) read(expr, isPoint) }

    fun above(of: MathExpr): Double = points.firstOrNull { it.first === of }?.second ?: 0.0

    /** `t + 273.15` and `T - 273.15` say how warm the same thing is, on the other scale. */
    fun converted(expr: MathExpr): MathExpr? {
        val two = (expr as? Sum)?.terms?.takeIf { it.size == 2 } ?: return null
        val at = two.indexOfFirst { isZero(it.body) }
        val other = two[1 - at.coerceAtLeast(0)]
        if (at < 0 || at == 0 && two[0].sign == Sum.Sign.MINUS || other.sign == Sum.Sign.MINUS) return null
        return other.body.takeIf { isLetter(it) || celsius(it) != null && isWarmth }
    }

    private class Term(val body: MathExpr, val isMinus: Boolean, /** The degrees, when it is so many degrees Celsius. */ val number: Postfix?, val isBelow: Boolean)

    private fun terms(expr: MathExpr): List<Term> {
        celsius(expr)?.let { (postfix, _) -> return listOf(Term(expr, false, postfix, isBelow(expr))) }
        val body = if (expr is MathExpr.Group && expr.open == MathExpr.Bracket.ROUND) expr.body else expr
        return (body as? Sum)?.terms?.flatMap { term -> terms(term.body).map { Term(it.body, it.isMinus != (term.sign == Sum.Sign.MINUS), it.number, it.isBelow) } } ?: listOf(Term(expr, false, null, false))
    }

    private fun read(expr: MathExpr, isPoint: Boolean) {
        val terms = terms(expr)
        if (terms.any { it.number != null }) {
            val isMean = isAverage && terms.size > 1 && terms.none { it.isMinus }
            var count = terms.count { isLetter(it.body) && !it.isMinus } - terms.count { isLetter(it.body) && it.isMinus }
            // `20 °C + 273 K` is a kelvin for each degree.
            val wanted = if (isPoint) 1 else 0
            for (term in terms.sortedBy { it.isMinus }) {
                val number = term.number ?: continue
                if (isMean || !term.isMinus && count < wanted || term.isMinus && count > wanted) {
                    points += number to if (term.isBelow) -ZERO else ZERO
                    count += if (term.isMinus) -1 else 1
                }
            }
        }
        // Behind a factor it is a step, unless a warmth is to come out of it.
        for (term in terms) if (term.number == null) lone(term.body)
    }

    private fun lone(expr: MathExpr) {
        val factors = (expr as? MathExpr.Product)?.factors
        if (factors != null) for (i in factors.indices) if (Units.isCelsius(factors, i) && isAverage) points += factors[i].body to ZERO
        for (part in expr.parts) if (terms(part).let { it.size > 1 || it[0].number != null }) read(part, isAverage && celsius(part) != null) else lone(part)
    }

    companion object {
        const val ZERO = 273.15
        private val LETTERS = setOf("T", "t", "vartheta", "theta", "Theta")

        /** `20 °C` and `-5 °C`: the degrees, and the number of them. */
        fun celsius(expr: MathExpr): Pair<Postfix, MathExpr.Number>? {
            if (expr is MathExpr.Group && expr.open == MathExpr.Bracket.ROUND) return celsius(expr.body)
            if (expr is Sum) return expr.terms.singleOrNull()?.let { celsius(it.body) }
            val factors = (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && Units.isCelsius(it, 0) } ?: return null
            return (factors[0].body as Postfix).let { it to it.body as MathExpr.Number }
        }
        private fun isBelow(expr: MathExpr): Boolean = when (expr) {
            is MathExpr.Group -> isBelow(expr.body)
            is Sum -> expr.terms.single().sign == Sum.Sign.MINUS
            else -> false
        }

        /** `T_1`, but not `Delta T`. */
        fun isLetter(expr: MathExpr): Boolean = (expr is MathExpr.Symbol || expr is MathExpr.Subscript && expr.index != MathExpr.Symbol("Delta")) && QuantityMeaning.base(expr) in LETTERS
        /** Of the name of a letter. */
        fun isChange(name: String): Boolean = "Delta" in name
        private fun isZero(expr: MathExpr): Boolean = ((expr as? MathExpr.Number) ?: (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING && (it[1].body == MathExpr.Symbol("K") || it[1].body == MathExpr.Word("K")) }?.get(0)?.body as? MathExpr.Number)
            ?.digits?.toDoubleOrNull()?.let { abs(it - ZERO) < 0.2 } == true

        /** Whether what [expr] comes to is how warm something is, as `T`, `20 °C` and `20 °C + 5 °C`, and not a difference. */
        fun isPoint(expr: MathExpr): Boolean {
            if (expr is MathExpr.Product && QuantityMeaning.base(expr) != null) return false
            if (expr is MathExpr.Group) return isPoint(expr.body)
            if (expr !is Sum) return true
            if (celsius(expr) != null) return true
            fun counts(of: MathExpr) = celsius(of) != null || isLetter(of)
            return expr.terms.sumOf { if (!counts(it.body)) 0 else if (it.sign == Sum.Sign.MINUS) -1 else 1.toInt() } != 0
        }

        /** So many degrees Celsius. */
        fun written(of: Double): MathExpr {
            val plain = MathExpr.Product(listOf(Factor(Times.NOTHING, Postfix(Quantities.rounded(of), Postfix.Sign.DEGREE)), Factor(Times.NOTHING, MathExpr.Symbol("C"))))
            return if (of < -0.005) Sum(listOf(Sum.Term(Sum.Sign.MINUS, plain))) else plain
        }
    }
}
