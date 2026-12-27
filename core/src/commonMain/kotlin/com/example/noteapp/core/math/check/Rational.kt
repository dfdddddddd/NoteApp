package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import kotlin.math.abs

/** Numbers that no longer fit. Whoever works with them has to do without an exact answer. */
internal class TooLarge : ArithmeticException("too large")

/** An exact fraction, in lowest terms and with a positive [under]. */
internal class Rational private constructor(val over: Long, val under: Long) : Comparable<Rational> {
    operator fun plus(other: Rational) = of(sum(product(over, other.under), product(other.over, under)), product(under, other.under))
    operator fun minus(other: Rational) = this + -other
    operator fun unaryMinus() = of(product(-1, over), under)
    operator fun times(other: Rational): Rational {
        // First what cancels, or numbers that fit would seem not to.
        val (a, b) = common(over, other.under) to common(other.over, under)
        return of(product(over / a, other.over / b), product(under / b, other.under / a))
    }
    operator fun div(other: Rational): Rational = this * other.inverse()
    fun inverse(): Rational = if (over == 0L) throw ArithmeticException("nothing to divide by") else of(under, over)

    fun power(exponent: Int): Rational {
        if (exponent < 0) return inverse().power(-exponent)
        var result = ONE
        repeat(exponent) { result *= this }
        return result
    }

    /** The exact root, or null when it is none of these numbers. */
    fun root(degree: Int): Rational? {
        if (over < 0) return if (degree % 2 == 1) (-this).root(degree)?.let { -it } else null
        return of(wholeRoot(over, degree) ?: return null, wholeRoot(under, degree) ?: return null)
    }

    val isWhole: Boolean get() = under == 1L
    val isZero: Boolean get() = over == 0L
    val sign: Int get() = over.compareTo(0L)
    fun toDouble(): Double = over.toDouble() / under

    override fun compareTo(other: Rational): Int = (this - other).sign
    override fun equals(other: Any?) = other is Rational && over == other.over && under == other.under
    override fun hashCode() = over.hashCode() * 31 + under.hashCode()
    override fun toString() = if (isWhole) "$over" else "$over/$under"

    /** As it is written: with a point if [decimals] and it ends, else as a fraction. Without its sign. */
    fun written(decimals: Boolean = false): MathExpr {
        val size = if (over < 0) -this else this
        if (size.isWhole) return MathExpr.Number("${size.over}")
        if (decimals) size.decimal()?.let { return MathExpr.Number(it) }
        return MathExpr.Fraction(MathExpr.Number("${size.over}"), MathExpr.Number("${size.under}"))
    }

    private fun decimal(): String? {
        var scale = 1L
        for (digits in 1..6) {
            scale *= 10
            if (scale % under == 0L) return product(over, scale / under).toString().padStart(digits + 1, '0').let { it.dropLast(digits) + "." + it.takeLast(digits) }
        }
        return null
    }

    companion object {
        val ZERO = Rational(0, 1)
        val ONE = Rational(1, 1)

        fun of(over: Long, under: Long = 1): Rational {
            if (under == 0L) throw ArithmeticException("nothing to divide by")
            if (over == Long.MIN_VALUE || under == Long.MIN_VALUE) throw TooLarge()
            val shared = common(over, under).coerceAtLeast(1) * if (under < 0) -1 else 1
            return Rational(over / shared, under / shared)
        }

        /** From digits with or without a point. Null when there are more than fit. */
        fun of(digits: String): Rational? {
            val after = digits.substringAfter('.', "")
            if (digits.length > 17) return null
            var scale = 1L
            repeat(after.length) { scale *= 10 }
            return of(digits.replace(".", "").toLong(), scale)
        }

        fun common(a: Long, b: Long): Long {
            var (x, y) = abs(a) to abs(b)
            while (y != 0L) { val rest = x % y; x = y; y = rest }
            return x
        }

        fun product(a: Long, b: Long): Long {
            if (a == 0L || b == 0L) return 0
            val result = a * b
            if (a == Long.MIN_VALUE || b == Long.MIN_VALUE || result == Long.MIN_VALUE || result / b != a) throw TooLarge()
            return result
        }

        fun sum(a: Long, b: Long): Long = (a + b).also { if ((a xor it) and (b xor it) < 0) throw TooLarge() }

        private fun wholeRoot(value: Long, degree: Int): Long? {
            if (value < 2) return value
            var (low, high) = 1L to value
            while (low <= high) {
                val middle = low + (high - low) / 2
                var power = 1L
                var isMore = false
                for (i in 0 until degree) { if (power > value / middle) { isMore = true; break }; power *= middle }
                if (!isMore && power == value) return middle
                if (isMore || power > value) high = middle - 1 else low = middle + 1
            }
            return null
        }
    }
}
