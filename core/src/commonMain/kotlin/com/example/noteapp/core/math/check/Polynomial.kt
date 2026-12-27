package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Sum
import kotlin.math.abs

/** A polynomial of one unknown with exact coefficients: the first is the one without the unknown. */
internal class Polynomial(coefficients: List<Rational>) {
    val coefficients: List<Rational> = coefficients.dropLastWhile { it.isZero }
    /** -1 for nothing at all. */
    val degree: Int get() = coefficients.size - 1
    val isZero: Boolean get() = coefficients.isEmpty()
    val lead: Rational get() = coefficients.last()
    operator fun get(power: Int): Rational = coefficients.getOrElse(power) { Rational.ZERO }

    operator fun plus(other: Polynomial) = Polynomial(List(maxOf(coefficients.size, other.coefficients.size)) { this[it] + other[it] })
    operator fun minus(other: Polynomial) = this + other * -Rational.ONE
    operator fun times(by: Rational) = Polynomial(coefficients.map { it * by })
    operator fun times(other: Polynomial): Polynomial {
        if (isZero || other.isZero) return ZERO
        if (degree + other.degree > HIGHEST) throw TooLarge()
        val all = MutableList(degree + other.degree + 1) { Rational.ZERO }
        for ((i, a) in coefficients.withIndex()) for ((j, b) in other.coefficients.withIndex()) all[i + j] += a * b
        return Polynomial(all)
    }

    fun power(exponent: Int): Polynomial = (0 until exponent).fold(ONE) { all, _ -> all * this }

    /** What is left is of a lower degree than [by]. */
    fun dividedBy(by: Polynomial): Pair<Polynomial, Polynomial> {
        var rest = this
        val result = MutableList(maxOf(degree - by.degree + 1, 0)) { Rational.ZERO }
        while (!rest.isZero && rest.degree >= by.degree) {
            val at = rest.degree - by.degree
            result[at] = rest.lead / by.lead
            rest = Polynomial((rest - by * Polynomial(List(at) { Rational.ZERO } + result[at])).coefficients.take(rest.degree))
        }
        return Polynomial(result) to rest
    }

    fun common(other: Polynomial): Polynomial {
        var (a, b) = this to other
        while (!b.isZero) { val rest = a.dividedBy(b).second; a = b; b = if (rest.isZero) rest else rest * rest.lead.inverse() }
        return if (a.isZero) a else a * a.lead.inverse()
    }

    fun slope() = Polynomial(coefficients.drop(1).mapIndexed { i, it -> it * Rational.of(i + 1L) })

    fun at(x: Rational): Rational = coefficients.foldRight(Rational.ZERO) { it, sum -> sum * x + it }
    fun at(x: Double): Double = coefficients.foldRight(0.0) { it, sum -> sum * x + it.toDouble() }

    override fun equals(other: Any?) = other is Polynomial && coefficients == other.coefficients
    override fun hashCode() = coefficients.hashCode()
    override fun toString() = coefficients.withIndex().reversed().joinToString(" + ") { (i, it) -> "$it x^$i" }

    /** With whole coefficients that share nothing, and the first positive. And by what it was multiplied. */
    fun tidied(): Pair<Polynomial, Rational> {
        if (isZero) return this to Rational.ONE
        val under = coefficients.fold(1L) { all, it -> Rational.product(all / Rational.common(all, it.under), it.under) }
        val over = coefficients.fold(0L) { all, it -> Rational.common(all, Rational.product(it.over, under / it.under)) }
        val by = Rational.of(if (lead.sign < 0) -under else under, over)
        return this * by to by
    }

    /** The roots that are fractions, each as often as it is one, and what is left without them. */
    fun exactRoots(): Pair<List<Rational>, Polynomial> {
        val roots = ArrayList<Rational>()
        var rest = tidied().first
        while (rest.degree > 0) {
            val root = if (rest[0].isZero) Rational.ZERO else rest.anExactRoot() ?: break
            roots += root
            rest = rest.dividedBy(Polynomial(listOf(-root, Rational.ONE))).first.tidied().first
        }
        return roots.sorted() to rest
    }

    private fun anExactRoot(): Rational? {
        if (degree == 1) return -this[0] / this[1]
        val (overs, unders) = (divisors(abs(this[0].over)) ?: return null) to (divisors(abs(lead.over)) ?: return null)
        for (under in unders) for (over in overs) for (sign in listOf(1L, -1L)) {
            val root = Rational.of(sign * over, under)
            if (runCatching { at(root).isZero }.getOrDefault(false)) return root
        }
        return null
    }

    /** Every real root once, in order. */
    fun roots(): List<Double> {
        if (degree < 1) return emptyList()
        val (exact, rest) = exactRoots()
        if (rest.degree < 1) return exact.distinct().map { it.toDouble() }
        // A root that is there twice only touches zero, and is hard to find by its sign.
        val single = runCatching { rest.dividedBy(rest.common(rest.slope())).first }.getOrDefault(rest)
        return (exact.distinct().map { it.toDouble() } + single.crossings()).sorted()
    }

    private fun crossings(): List<Double> {
        if (degree < 1) return emptyList()
        if (degree == 1) return listOf((-this[0] / this[1]).toDouble())
        val far = 1 + coefficients.maxOf { abs((it / lead).toDouble()) }
        val turns = listOf(-far) + slope().crossings() + far
        return turns.zipWithNext().mapNotNull { (a, b) -> if (at(a) == 0.0) a else if (at(a) * at(b) < 0) RootFinder.between(a, b, ::at) else null }.distinct()
    }

    /** As a sum of [name]'s powers, the highest first. */
    fun written(name: MathExpr, decimals: Boolean = false): MathExpr = sum(coefficients.indices.reversed().filter { !this[it].isZero }.map { power ->
        val unknown = when (power) { 0 -> null; 1 -> name; else -> MathExpr.Power(name, MathExpr.Number("$power")) }
        this[power].sign to times(this[power], unknown, decimals)
    })

    companion object {
        const val HIGHEST = 24
        val ZERO = Polynomial(emptyList())
        val ONE = Polynomial(listOf(Rational.ONE))
        val UNKNOWN = Polynomial(listOf(Rational.ZERO, Rational.ONE))
        fun of(value: Rational) = Polynomial(listOf(value))

        private fun divisors(of: Long): List<Long>? {
            if (of > 1_000_000L) return null
            return (1..of).takeWhile { it * it <= of }.filter { of % it == 0L }.flatMap { listOf(it, of / it) }.distinct().sorted()
        }

        /** [size] of [what], without its sign; one of something is not written. */
        fun times(size: Rational, what: MathExpr?, decimals: Boolean = false): MathExpr {
            val number = size.written(decimals)
            return if (what == null) number else if (size.over in -1..1 && size.isWhole) what else MathExpr.Product(listOf(Factor(Times.NOTHING, number), Factor(Times.NOTHING, what)))
        }

        /** Terms with their signs, 0 when there are none. */
        fun sum(terms: List<Pair<Int, MathExpr>>): MathExpr = when {
            terms.isEmpty() -> MathExpr.Number("0")
            terms.size == 1 && terms[0].first >= 0 -> terms[0].second
            else -> Sum(terms.mapIndexed { i, (sign, body) -> Sum.Term(if (sign < 0) Sum.Sign.MINUS else if (i == 0) null else Sum.Sign.PLUS, body) })
        }
    }
}

/** One polynomial over another, as it came about: [unders] are all that were divided by on the way, and none may be zero. */
internal class Quotient(val over: Polynomial, val under: Polynomial = Polynomial.ONE, val unders: List<Polynomial> = emptyList()) {
    operator fun plus(other: Quotient): Quotient {
        if (under == other.under) return Quotient(over + other.over, under, unders + other.unders)
        val shared = under.common(other.under)
        val (mine, its) = other.under.dividedBy(shared).first to under.dividedBy(shared).first
        return Quotient(over * mine + other.over * its, under * mine, unders + other.unders)
    }
    operator fun times(other: Quotient) = Quotient(over * other.over, under * other.under, unders + other.unders).reduced()
    operator fun div(other: Quotient) = if (other.over.isZero) throw ArithmeticException("nothing to divide by") else
        Quotient(over * other.under, under * other.over, unders + other.unders + listOf(other.over).filter { it.degree > 0 }).reduced()
    fun power(exponent: Int): Quotient = if (exponent < 0) Quotient(Polynomial.ONE) / power(-exponent) else Quotient(over.power(exponent), under.power(exponent), unders)
    operator fun unaryMinus() = Quotient(over * -Rational.ONE, under, unders)

    private fun reduced(): Quotient {
        if (over.isZero) return Quotient(over, Polynomial.ONE, unders)
        val shared = if (under.degree == 0) under else over.common(under)
        return Quotient(over.dividedBy(shared).first, under.dividedBy(shared).first, unders).let { if (it.under.degree == 0 && it.under.lead != Rational.ONE) Quotient(it.over * it.under.lead.inverse(), Polynomial.ONE, unders) else it }
    }
}
