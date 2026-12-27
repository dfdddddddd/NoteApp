package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.*

/** What is written can be read in more than one way, or is something that cannot be worked out here. */
internal class Unclear : Exception()

/** Too large or too small to be told from infinity or nothing: says nothing either way. */
internal class OutOfReach : Exception()

/** A number and by how much it may be off after all that was done to get it. */
internal class Measured(val value: Double, val off: Double) {
    infix fun isAt(other: Measured): Boolean = abs(value - other.value) <= 8 * (off + other.off) + 1e-12 * max(abs(value), abs(other.value))
    val isThere: Boolean get() = value.isFinite()
    companion object { val NONE = Measured(Double.NaN, 0.0) }
}

/** Something that can be worked out once the letters in it are known. */
internal sealed class Calc {
    class Num(val value: Rational) : Calc()
    /** [call] says of which function it is the value or the slope. */
    class Var(val name: String, /** x for x_1. */ val base: String? = null, val call: Call? = null) : Calc()
    class Fixed(val value: Double) : Calc()
    class Add(val terms: List<Calc>) : Calc()
    class Mul(val a: Calc, val b: Calc) : Calc()
    class Div(val a: Calc, val b: Calc) : Calc()
    class Pow(val a: Calc, val b: Calc) : Calc()
    class Root(val a: Calc, val degree: Int) : Calc()
    /** [slope] is null where it has none, or none that is of use. */
    class Fn(val a: Calc, val isWhole: Boolean = false, val slope: ((Calc) -> Calc)? = null, /** `sin`, and `abs` for a value in bars. */ val name: String? = null, val of: (Double) -> Double) : Calc()
    class Infinite(val sign: Int) : Calc()
    /** The slope of [of], as [worked] is. */
    class Derived(val of: Calc, val by: String, val worked: Calc) : Calc()
    /** All that have the slope [body]. Has no value, but a slope. */
    class Indefinite(val body: Calc, val by: Calc) : Calc()
    class Definite(val body: Calc, val by: String, val from: Calc, val to: Calc) : Calc()
    /** `[F]_a^b` */
    class Between(val of: Calc, val by: String, val from: Calc, val to: Calc) : Calc()
    class Limit(val body: Calc, val by: String, val to: Calc, /** 1 when it comes from above only, -1 from below. */ val side: Int) : Calc()
    class Series(val body: Calc, val by: String, val from: Calc, val to: Calc, val isProduct: Boolean) : Calc()

    val parts: List<Calc> get() = when (this) {
        is Num, is Var, is Fixed, is Infinite -> emptyList()
        is Add -> terms
        is Mul -> listOf(a, b)
        is Div -> listOf(a, b)
        is Pow -> listOf(a, b)
        is Root -> listOf(a)
        is Fn -> listOf(a)
        is Derived -> listOf(of, worked)
        is Indefinite -> listOf(body, by)
        is Definite -> listOf(body, from, to)
        is Between -> listOf(of, from, to)
        is Limit -> listOf(body, to)
        is Series -> listOf(body, from, to)
    }

    /** The letter that only counts through, and means nothing outside. */
    private val bound: String? get() = when (this) { is Definite -> by; is Between -> by; is Limit -> by; is Series -> by; else -> null }

    val vars: Set<String> by lazy {
        when (this) {
            is Var -> setOf(name)
            is Definite, is Between, is Limit, is Series -> (parts[0].vars - bound!!) + parts.drop(1).flatMap { it.vars }
            else -> parts.flatMapTo(LinkedHashSet()) { it.vars }
        }
    }

    /** With other things in the place of some letters. Null from [change] leaves one as it is. */
    fun replaced(change: (Var) -> Calc?): Calc {
        if (this is Var) return change(this) ?: this
        val inside = bound
        val (first, rest) = change to if (inside == null) change else { it: Var -> if (it.name == inside) null else change(it) }
        fun Calc.outer() = replaced(first)
        fun Calc.inner() = replaced(rest)
        return when (this) {
            is Num, is Fixed, is Infinite, is Var -> this
            is Add -> Add(terms.map { it.outer() })
            is Mul -> Mul(a.outer(), b.outer())
            is Div -> Div(a.outer(), b.outer())
            is Pow -> Pow(a.outer(), b.outer())
            is Root -> Root(a.outer(), degree)
            is Fn -> Fn(a.outer(), isWhole, slope, name, of)
            is Derived -> when (val other = change(Var(by))) { null -> Derived(of.outer(), by, worked.outer()); is Var -> Derived(of.outer(), other.name, worked.outer()); else -> worked.outer() }
            is Indefinite -> Indefinite(body.outer(), by.outer())
            is Definite -> Definite(body.inner(), by, from.outer(), to.outer())
            is Between -> Between(of.inner(), by, from.outer(), to.outer())
            is Limit -> Limit(body.inner(), by, to.outer(), side)
            is Series -> Series(body.inner(), by, from.outer(), to.outer(), isProduct)
        }
    }

    fun renamed(names: (Var) -> String): Calc = replaced { variable -> names(variable).let { if (it == variable.name) null else Var(it, variable.base, variable.call) } }

    fun any(what: (Calc) -> Boolean): Boolean = what(this) || parts.any { it.any(what) }
    val hasIndefinite: Boolean by lazy { any { it is Indefinite } }
    /** Says "work this out", so that what is put equal to it is a claim and no equation. */
    val isTask: Boolean by lazy { any { it is Derived || it is Indefinite || it is Definite || it is Between || it is Limit || it is Series } }

    fun at(known: Map<String, Measured>): Measured = worked(known).also { if (it.value.isInfinite() && !mayBeInfinite) throw OutOfReach() }

    private val mayBeInfinite: Boolean get() = this is Infinite || this is Limit || this is Definite || this is Between || this is Series

    private fun worked(known: Map<String, Measured>): Measured = when (this) {
        is Num -> value.toDouble().let { Measured(it, abs(it) * TINY) }
        is Fixed -> Measured(value, abs(value) * TINY)
        is Var -> known[name] ?: Measured.NONE
        is Add -> terms.map { it.at(known) }.let { all -> Measured(all.sumOf { it.value }, all.sumOf { it.off + abs(it.value) * TINY }) }
        is Mul -> { val (x, y) = a.at(known) to b.at(known); Measured(x.value * y.value, abs(x.value) * y.off + abs(y.value) * x.off + abs(x.value * y.value) * TINY) }
        is Div -> {
            val (x, y) = a.at(known) to b.at(known)
            if (!(abs(y.value) > 8 * y.off)) Measured.NONE
            else (x.value / y.value).let { Measured(it, (x.off + abs(it) * y.off) / abs(y.value) + abs(it) * TINY) }
        }
        is Pow -> {
            val (x, y) = a.at(known) to b.at(known)
            // 0^0 and the like are nothing at all.
            if (abs(x.value) <= 8 * x.off && y.value <= 8 * y.off) Measured.NONE
            else around(x) { base -> base.pow(y.value) }.let { if (it.value == 0.0 && abs(x.value) > 8 * x.off) throw OutOfReach() else it + around(y) { up -> x.value.pow(up) }.off }
        }
        is Root -> around(a.at(known)) { if (it < 0 && degree % 2 == 1) -(-it).pow(1.0 / degree) else if (degree == 2) sqrt(it) else it.pow(1.0 / degree) }
        is Fn -> if (isWhole) a.at(known).let { x -> if (!x.isThere) Measured.NONE else x.value.roundToLong().toDouble().let { if (abs(it - x.value) <= 8 * x.off + 1e-9) Measured(of(it), abs(of(it)) * TINY) else Measured.NONE } } else around(a.at(known), of)
        is Infinite -> Measured(sign * Double.POSITIVE_INFINITY, 0.0)
        is Derived -> worked.at(known)
        is Indefinite -> throw Unclear()
        is Definite -> Numerics.integral(from.at(known), to.at(known), function(body, by, known))
        is Between -> {
            val f = function(of, by, known)
            val (a, b) = from.at(known) to to.at(known)
            // At an edge where it has no value it is what it goes to: `[x ln x]_0^1`.
            fun edge(at: Measured, side: Int) = (if (at.value.isInfinite()) Measured.NONE else try { f(at) } catch (_: OutOfReach) { Measured.NONE }).let { if (it.isThere) it else Numerics.limit(at, side, false, f) }
            val (low, high) = edge(a, if (a.value < b.value) 1 else -1) to edge(b, if (a.value < b.value) -1 else 1)
            Measured(high.value - low.value, high.off + low.off)
        }
        is Limit -> Numerics.limit(to.at(known), side, by in COUNTED, function(body, by, known))
        is Series -> Numerics.series(from.at(known), to.at(known), isProduct, function(body, by, known))
    }

    private fun function(of: Calc, by: String, known: Map<String, Measured>): (Measured) -> Measured {
        val all = HashMap(known)
        return { x -> if (x.value.isInfinite()) throw Unclear(); all[by] = x; of.at(all) }
    }

    private operator fun Measured.plus(more: Double) = Measured(value, off + if (more.isFinite()) more else 0.0)

    /** [of] where [x] is, and how much it changes as far as [x] may be off. A root of what should be zero is zero. */
    private inline fun around(x: Measured, of: (Double) -> Double): Measured {
        if (!x.isThere) return Measured.NONE
        val near = listOf(of(x.value - 8 * x.off), of(x.value + 8 * x.off)).filter { it.isFinite() }
        val value = of(x.value).let { if (it.isFinite()) it else if (abs(x.value) <= 8 * x.off) near.minByOrNull(::abs)?.takeIf { edge -> isCalm(edge, of(4 * x.off), of(-4 * x.off)) } ?: it else it }
        return Measured(value, (near.maxOfOrNull { abs(it - value) } ?: 0.0) + abs(value) * TINY)
    }

    /** Not as a logarithm, which has no value at the edge of where it is defined. */
    private fun isCalm(edge: Double, vararg nearer: Double) = nearer.any { it.isFinite() && abs(it - edge) < 1e-2 * (1 + abs(edge)) }

    /** Exactly, as a fraction of polynomials of [unknown], when it is one. */
    fun quotient(unknown: String?, known: Map<String, Rational> = emptyMap()): Quotient? = try { exact(unknown, known) } catch (_: ArithmeticException) { null }

    private fun exact(x: String?, known: Map<String, Rational>): Quotient? = when (this) {
        is Num -> Quotient(Polynomial.of(value))
        is Var -> if (name == x) Quotient(Polynomial.UNKNOWN) else known[name]?.let { Quotient(Polynomial.of(it)) }
        is Add -> terms.fold(Quotient(Polynomial.ZERO) as Quotient?) { all, it -> all?.let { sum -> it.exact(x, known)?.let(sum::plus) } }
        is Mul -> a.exact(x, known)?.let { first -> b.exact(x, known)?.let(first::times) }
        is Div -> a.exact(x, known)?.let { first -> b.exact(x, known)?.let(first::div) }
        is Pow -> b.number(known)?.takeIf { it.isWhole && abs(it.over) <= Polynomial.HIGHEST }?.let { up ->
            a.exact(x, known)?.let { base -> if (base.over.isZero && up.sign <= 0) throw ArithmeticException("nothing to divide by") else base.power(up.over.toInt()) }
        }
        is Root -> a.number(known)?.root(degree)?.let { Quotient(Polynomial.of(it)) }
        is Derived -> worked.exact(x, known)
        is Definite -> body.exact(by, known - by)?.takeIf { it.under.degree == 0 && it.unders.isEmpty() }?.let { body ->
            val sum = Polynomial(listOf(Rational.ZERO) + (body.over * body.under.lead.inverse()).coefficients.mapIndexed { i, it -> it / Rational.of(i + 1L) })
            from.exact(x, known)?.let { low -> to.exact(x, known)?.let { high -> sum.of(high) + -sum.of(low) } }
        }
        is Between -> of.exact(by, known - by)?.takeIf { it.under.degree == 0 && it.unders.isEmpty() }?.let { body ->
            val whole = body.over * body.under.lead.inverse()
            from.exact(x, known)?.let { low -> to.exact(x, known)?.let { high -> whole.of(high) + -whole.of(low) } }
        }
        is Limit -> to.number(known)?.let { at -> body.exact(by, known - by)?.let { if (it.under.at(at).isZero) null else Quotient(Polynomial.of(it.over.at(at) / it.under.at(at))) } }
        is Series -> from.number(known)?.let { low -> to.number(known)?.let { high ->
            if (!low.isWhole || !high.isWhole || high.over - low.over !in 0..MOST_TERMS) null else (low.over..high.over).fold(Quotient(if (isProduct) Polynomial.ONE else Polynomial.ZERO) as Quotient?) { all, k ->
                all?.let { sum -> body.exact(x, known + (by to Rational.of(k)))?.let { if (isProduct) sum * it else sum + it } }
            }
        } }
        is Fn, is Fixed, is Infinite, is Indefinite -> null
    }

    private fun Polynomial.of(x: Quotient): Quotient = coefficients.foldRight(Quotient(Polynomial.ZERO)) { it, sum -> sum * x + Quotient(Polynomial.of(it)) }

    /** Its exact value, where it has one. */
    fun number(known: Map<String, Rational> = emptyMap()): Rational? = quotient(null, known)?.let { it.over[0] / it.under[0] }

    /** The slope along [x], or what it is taken for by someone who [forgets] a rule. */
    fun derivative(x: String, forgets: Forgotten? = null): Calc {
        fun Calc.slope() = derivative(x, forgets)
        if (this is Var) return if (name == x) ONE else if (call != null || base == x) throw Unclear() else NOTHING
        // An integral is one of all that have this slope, and what it goes by depends on x.
        if (this is Indefinite) return times(body, by.derivative(x))
        if (x !in vars) return NOTHING
        return when (this) {
            is Num, is Var, is Fixed, is Infinite -> NOTHING
            is Add -> sum(terms.map { it.slope() })
            is Mul -> if (x !in a.vars) times(a, b.slope()) else if (x !in b.vars) times(b, a.slope()) else
                if (forgets == Forgotten.PRODUCT) times(a.slope(), b.slope()) else sum(listOf(times(a.slope(), b), times(a, b.slope())))
            is Div -> when {
                x !in b.vars -> Div(a.slope(), b)
                forgets == Forgotten.QUOTIENT -> Div(a.slope(), b.slope())
                else -> {
                    // With a number on top there is nothing to put in the wrong order: that is a wrong sign.
                    if (x !in a.vars && (forgets == Forgotten.QUOTIENT_ORDER || forgets == Forgotten.QUOTIENT_PLUS)) throw Unclear()
                    val (first, second) = times(a.slope(), b) to times(a, b.slope())
                    val over = when (forgets) { Forgotten.QUOTIENT_ORDER -> difference(second, first); Forgotten.QUOTIENT_PLUS -> sum(listOf(first, second)); else -> sum(listOf(first, negative(second))) }
                    Div(over, if (forgets == Forgotten.QUOTIENT_UNDER) b else Mul(b, b))
                }
            }
            is Pow -> {
                // The slope of the base, or of the exponent.
                fun inner(of: Calc) = if (forgets == Forgotten.CHAIN) ONE else of.slope()
                val up = b.number()
                when {
                    x !in b.vars -> {
                        val less = when { forgets == Forgotten.EXPONENT -> b; up != null -> Num(up - Rational.ONE); else -> difference(b, ONE) }
                        val raised = if (less is Num && less.value.isZero) ONE else if (less is Num && less.value == Rational.ONE) a else Pow(a, less)
                        times(if (forgets == Forgotten.FACTOR) ONE else b, times(raised, inner(a)))
                    }
                    x !in a.vars -> if (forgets == Forgotten.EXPONENTIAL) times(b, times(Pow(a, difference(b, ONE)), inner(b))) else times(this, times(logarithm(a), inner(b)))
                    else -> times(this, sum(listOf(times(b.slope(), logarithm(a)), Div(times(b, a.slope()), a))))
                }
            }
            is Root -> Div(if (forgets == Forgotten.CHAIN) ONE else a.slope(), Mul(Num(Rational.of(degree.toLong())), if (degree == 2) this else Pow(this, Num(Rational.of(degree - 1L)))))
            is Fn -> times((slope ?: throw Unclear())(a), if (forgets == Forgotten.CHAIN) ONE else a.slope())
            is Derived -> worked.slope()
            is Definite -> sum(listOf(times(body.replaced { if (it.name == by) to else null }, to.slope()), negative(times(body.replaced { if (it.name == by) from else null }, from.slope())),
                if (x in body.vars && x != by) Definite(body.slope(), by, from, to) else NOTHING))
            is Series -> if (isProduct || x in from.vars || x in to.vars) throw Unclear() else Series(body.slope(), by, from, to, false)
            is Between, is Limit, is Indefinite -> throw Unclear()
        }
    }

    companion object {
        private const val TINY = 4e-16
        private const val MOST_TERMS = 2000L
        /** Letters for whole numbers. */
        private val COUNTED = setOf("n", "m", "k", "N")
        val ONE = Num(Rational.ONE)
        val NOTHING = Num(Rational.ZERO)
        private fun Calc.isNothing() = this is Num && value.isZero
        private fun Calc.isOne() = this is Num && value == Rational.ONE
        fun negative(of: Calc) = if (of is Infinite) Infinite(-of.sign) else if (of is Num) Num(-of.value) else Mul(Num(-Rational.ONE), of)
        fun difference(a: Calc, b: Calc): Calc = Add(listOf(a, negative(b)))
        /** Without what makes no difference: a zero at the edge of where it is defined would. */
        fun times(a: Calc, b: Calc): Calc = if (a.isNothing() || b.isNothing()) NOTHING else if (a.isOne()) b else if (b.isOne()) a else Mul(a, b)
        fun sum(of: List<Calc>): Calc = of.filter { !it.isNothing() }.let { it.singleOrNull() ?: if (it.isEmpty()) NOTHING else Add(it) }
        fun logarithm(of: Calc): Calc = if (of is Fixed && of.value == E) ONE else Fn(of, slope = { Div(ONE, it) }, name = "ln") { if (it > 0) ln(it) else Double.NaN }
    }
}

/** The [order]th slope of [of], at [at], or wherever it is. [along] is null where it is not said which way. */
internal class Call(val of: String, val order: Int, val at: Calc?, val along: String? = null)

/** Rules that are easily forgotten when a slope is worked out. */
internal enum class Forgotten {
    /** `(uv)' = u'v'` */
    PRODUCT,
    /** `(u/v)' = u'/v'` */
    QUOTIENT, QUOTIENT_ORDER, QUOTIENT_PLUS, QUOTIENT_UNDER,
    /** `(sin 2x)' = cos 2x` */
    CHAIN,
    /** `(x^3)' = 3x^3` */
    EXPONENT,
    /** `(x^3)' = x^2` */
    FACTOR,
    /** `(2^x)' = x 2^(x-1)` */
    EXPONENTIAL,
}

/** From what is written to what it means. Throws [Unclear] rather than guess. */
internal class Meaning private constructor(
    /** No one means degrees where there is a slope or an integral. */
    private val isRadian: Boolean,
    /** Letters that are functions here: `s` where there is an `s(t) = ...`. */
    private val functions: Set<String> = emptySet(),
    /** `i` is what a sum goes by, and not the root of -1. */
    private val isCounted: Boolean = false,
    /** Somebody said that plain numbers are radians too. */
    private val isUnitKnown: Boolean = false,
) {
    fun of(expr: MathExpr): Calc = when (expr) {
        is MathExpr.Number -> Calc.Num(Rational.of(expr.digits) ?: throw Unclear())
        is MathExpr.Symbol -> symbol(expr)
        is MathExpr.Subscript -> letter(expr.base)?.let { Calc.Var(MathPrinter.latex(expr), it) } ?: throw Unclear()
        is MathExpr.Fraction -> slope(expr) ?: Calc.Div(of(expr.over), of(expr.under))
        is MathExpr.Root -> {
            val degree = expr.degree?.let { of(it).let { by -> by.number() ?: return Calc.Pow(of(expr.body), Calc.Div(Calc.ONE, by)) } } ?: Rational.of(2)
            if (!degree.isWhole || degree.over !in 2..20) throw Unclear()
            Calc.Root(of(expr.body), degree.over.toInt())
        }
        is MathExpr.Power -> between(expr) ?: Calc.Pow(of(expr.base), of(expr.exponent))
        is MathExpr.Postfix -> when (expr.sign) {
            Postfix.Sign.PERCENT -> Calc.Div(of(expr.body), Calc.Num(Rational.of(100)))
            Postfix.Sign.DEGREE -> Calc.Mul(of(expr.body), Calc.Fixed(PI / 180))
            Postfix.Sign.FACTORIAL -> factorial(of(expr.body))
            Postfix.Sign.PRIME -> prime(expr)
            Postfix.Sign.FROM_ABOVE, Postfix.Sign.FROM_BELOW -> throw Unclear()
        }
        is MathExpr.Group -> group(expr)
        is Sum -> sum(expr.terms)
        is MathExpr.Product -> product(expr)
        is MathExpr.FunctionCall -> function(expr)
        is MathExpr.Integral -> integral(expr)
        is MathExpr.Large -> large(expr)
        // n over k, as in `n! / (k! (n - k)!)`.
        is MathExpr.Binomial -> (of(expr.over) to of(expr.under)).let { (n, k) -> Calc.Div(factorial(n), Calc.Mul(factorial(k), factorial(Calc.difference(n, k)))) }
        else -> throw Unclear()
    }

    private fun factorial(of: Calc): Calc = Calc.Fn(of, isWhole = true) { n -> if (n < 0) Double.NaN else if (n > 170) throw OutOfReach() else (1..n.toInt()).fold(1.0) { all, it -> all * it } }

    private fun letter(expr: MathExpr): String? = (expr as? MathExpr.Symbol)?.takeIf { it.style == MathExpr.Symbol.Style.PLAIN && (it.name.length == 1 || it.name in com.example.noteapp.core.math.MathSigns.GREEK) }?.let(MathPrinter::latex)

    private fun symbol(expr: MathExpr.Symbol): Calc = when (expr.name) {
        "pi" -> Calc.Fixed(PI)
        "e" -> Calc.Fixed(E)
        // Whose square is -1, or a current: with one it is right what with the other is wrong.
        "i" -> if (isCounted) Calc.Var("i") else throw Unclear()
        "infty" -> Calc.Infinite(1)
        else -> Calc.Var(letter(expr) ?: throw Unclear())
    }

    private fun sum(terms: List<Sum.Term>): Calc {
        // `lim x^2 + x` goes as far as there is an x, though it is only written before the first.
        val at = terms.indexOfFirst { (it.body as? MathExpr.Large)?.body != null }
        if (at in 0 until terms.lastIndex) {
            val large = terms[at].body as MathExpr.Large
            val by = (large.lower as? MathExpr.Relation)?.first?.let(::letter)
            val last = terms.indices.last { it == at || by != null && mentions(terms[it].body, by) }
            if (last > at) return sum(terms.take(at) + Sum.Term(terms[at].sign, MathExpr.Large(large.sign, large.lower, large.upper, Sum(listOf(Sum.Term(null, large.body!!)) + terms.subList(at + 1, last + 1)))) + terms.drop(last + 1))
        }
        // Whether `d/dx x^2 + x` goes on after the first is anyone's guess.
        if (terms.dropLast(1).any { isOpenSlope(it.body) }) throw Unclear()
        val all = terms.map { term -> when (term.sign) { null, Sum.Sign.PLUS -> of(term.body); Sum.Sign.MINUS -> Calc.negative(of(term.body)); else -> throw Unclear() } }
        return all.singleOrNull() ?: Calc.Add(all)
    }

    private fun mentions(expr: MathExpr, letter: String): Boolean = letter(expr) == letter || expr.parts.any { mentions(it, letter) }

    // ------------------------------------------------------------------ slopes and integrals

    private fun derived(of: Calc, by: String, order: Int = 1): Calc = (1..order).fold(of) { all, _ -> Calc.Derived(all, by, all.derivative(by)) }

    /** `(x^2)'`, `y''`, `f'` */
    private fun prime(expr: Postfix): Calc {
        var order = 0
        var body: MathExpr = expr
        while (body is Postfix && body.sign == Postfix.Sign.PRIME) { order++; body = body.body }
        letter(body)?.let { return Calc.Var(it + "'".repeat(order), call = Call(it, order, null)) }
        val of = of(body)
        return derived(of, along(of), order)
    }

    /** What a slope goes along where nobody says so. */
    private fun along(of: Calc): String = of.vars.singleOrNull() ?: "x".takeIf { it in of.vars || of.vars.isEmpty() } ?: throw Unclear()

    /** `d/dx` or `d^2/dx^2` with nothing over it: the letter and how often. With something over it, that as well. */
    private fun fractionOfSlopes(expr: MathExpr): Triple<MathExpr?, String, Int>? {
        val fraction = expr as? MathExpr.Fraction ?: return null
        val over = fraction.over as? MathExpr.Differential ?: return null
        val (under, times) = (fraction.under as? MathExpr.Power)?.let { it.base to (it.exponent as? MathExpr.Number)?.digits?.toIntOrNull() } ?: (fraction.under to 1)
        val order = (over.order ?: MathExpr.Number("1")).let { (it as? MathExpr.Number)?.digits?.toIntOrNull() }
        val by = (under as? MathExpr.Differential)?.takeIf { it.order == null }?.of?.let(::letter) ?: return null
        if (order == null || order != times || order !in 1..9) throw Unclear()
        return Triple(over.of, by, order)
    }

    /** `d/dx` of something that is not in brackets. */
    private fun isOpenSlope(expr: MathExpr): Boolean = expr is MathExpr.Product && expr.factors.size > 1 && expr.factors[1].body !is MathExpr.Group && fractionOfSlopes(expr.factors[0].body).let { it != null && it.first == null }

    /** `dy/dx` */
    private fun slope(expr: MathExpr.Fraction): Calc? {
        val (of, by, order) = fractionOfSlopes(expr) ?: return null
        val name = letter(of ?: throw Unclear())
        if (name != null) return Calc.Var(name + "'".repeat(order), call = Call(name, order, null, by))
        return derived(of(of), by, order)
    }

    /** `[F]_a^b` */
    private fun between(expr: MathExpr.Power): Calc? {
        val lowered = expr.base as? MathExpr.Subscript ?: return null
        val group = (lowered.base as? MathExpr.Group)?.takeIf { it.open == Bracket.SQUARE && it.close == Bracket.SQUARE } ?: return null
        val body = of(group.body)
        return Calc.Between(body, along(body), of(lowered.index), of(expr.exponent))
    }

    private fun integral(expr: MathExpr.Integral): Calc {
        if (expr.sign != MathExpr.Integral.Sign.ONE) throw Unclear()
        var by: MathExpr? = expr.variable?.of
        // `dx` may stand over the fraction, or anywhere among the factors.
        fun without(part: MathExpr): MathExpr = when {
            part is MathExpr.Differential && by == null && part.of != null && part.order == null -> { by = part.of; MathExpr.Number("1") }
            part is MathExpr.Fraction -> MathExpr.Fraction(without(part.over), part.under)
            part is MathExpr.Product -> MathExpr.Product(part.factors.map { MathExpr.Product.Factor(it.times, without(it.body)) })
            else -> part
        }
        val inside = (expr.body ?: MathExpr.Number("1")).let { if (by == null) without(it) else it }
        val along = of(by ?: throw Unclear())
        val body = productOf(inside)
        if (expr.lower == null && expr.upper == null) return Calc.Indefinite(body, along)
        val (from, to) = of(expr.lower ?: throw Unclear()) to of(expr.upper ?: throw Unclear())
        return Calc.Definite(body, (along as? Calc.Var)?.name ?: throw Unclear(), from, to)
    }

    /** Ones that stand where a `dx` was are no numbers written side by side. */
    private fun productOf(expr: MathExpr): Calc = if (expr is MathExpr.Product && expr.factors.any { it.body == MathExpr.Number("1") } && expr.factors.all { !it.times.divides })
        expr.factors.filter { it.body != MathExpr.Number("1") }.let { left -> if (left.isEmpty()) Calc.ONE else if (left.size == 1) of(left[0].body) else of(MathExpr.Product(listOf(MathExpr.Product.Factor(Times.NOTHING, left[0].body)) + left.drop(1))) }
    else of(expr)

    private fun large(expr: MathExpr.Large): Calc {
        val lower = expr.lower as? MathExpr.Relation ?: throw Unclear()
        val by = lower.first?.let(::letter) ?: throw Unclear()
        val link = lower.links.singleOrNull() ?: throw Unclear()
        val body = (if (by == "i") Meaning(isRadian, functions, isCounted = true, isUnitKnown) else this).of(expr.body ?: throw Unclear())
        return when (expr.sign) {
            MathExpr.Large.Sign.LIMIT -> {
                if (link.sign != MathExpr.Relation.Sign.TO) throw Unclear()
                val side = (link.body as? Postfix)?.sign.let { when (it) { Postfix.Sign.FROM_ABOVE -> 1; Postfix.Sign.FROM_BELOW -> -1; else -> 0 } }
                Calc.Limit(body, by, of(if (side == 0) link.body else (link.body as Postfix).body), side)
            }
            MathExpr.Large.Sign.SUM, MathExpr.Large.Sign.PRODUCT -> {
                if (link.sign != MathExpr.Relation.Sign.EQUAL) throw Unclear()
                Calc.Series(body, by, of(link.body), of(expr.upper ?: throw Unclear()), expr.sign == MathExpr.Large.Sign.PRODUCT)
            }
            else -> throw Unclear()
        }
    }

    private fun group(expr: MathExpr.Group): Calc {
        val body = of(expr.body)
        if (expr.open != expr.close) throw Unclear()
        return when (expr.open) {
            Bracket.ROUND, Bracket.SQUARE, Bracket.CURLY -> body
            Bracket.BAR -> Calc.Fn(body, slope = { Calc.Fn(it) { x -> if (x == 0.0) Double.NaN else sign(x) } }, name = "abs") { abs(it) }
            Bracket.FLOOR -> Calc.Fn(body) { floor(it) }
            Bracket.CEILING -> Calc.Fn(body) { ceil(it) }
            else -> throw Unclear()
        }
    }

    private fun product(expr: MathExpr.Product): Calc {
        val factors = expr.factors
        fractionOfSlopes(factors[0].body)?.let { (of, by, order) ->
            val rest = factors.drop(1)
            if (of == null) {
                val body = rest.singleOrNull()?.body ?: MathExpr.Product(listOf(MathExpr.Product.Factor(Times.NOTHING, rest[0].body)) + rest.drop(1))
                return derived(of(body), by, order)
            }
        }
        var all: Calc? = null
        var divided = false
        var i = 0
        while (i < factors.size) {
            val (times, body) = factors[i]
            val next = factors.getOrNull(i + 1)?.takeIf { it.times == Times.NOTHING }?.body
            // 1:2x is half of x to one and one by 2x to another.
            if (times == Times.NOTHING && divided || times.divides && next != null) throw Unclear()
            var value = when {
                called(body) != null && next is MathExpr.Group && next.open == Bracket.ROUND && (isRadian || body !is MathExpr.Symbol || next.body !is Sum || next.body.terms.size == 1) -> {
                    i++
                    val (name, order) = called(body)!!
                    Calc.Var(MathPrinter.latex(MathExpr.Product(listOf(MathExpr.Product.Factor(Times.NOTHING, body), factors[i]))), call = Call(name, order, of(next.body)))
                }
                // Two and a half.
                body is MathExpr.Number && '.' !in body.digits && next is MathExpr.Fraction && next.over is MathExpr.Number && next.under is MathExpr.Number -> {
                    i++
                    Calc.Add(listOf(of(body), of(next)))
                }
                else -> of(body)
            }
            if (body is MathExpr.Number && times == Times.NOTHING && i > 0 && factors[i - 1].body is MathExpr.Number) throw Unclear()
            all = all?.let { if (times.divides) Calc.Div(it, value) else Calc.Mul(it, value) } ?: value
            divided = divided || times.divides
            i++
        }
        return all!!
    }

    /** f, or f' and how many times. */
    private fun called(expr: MathExpr): Pair<String, Int>? {
        if (expr is MathExpr.Symbol) return if (expr.name in CALLED || expr.name in functions) expr.name to 0 else null
        if (expr is Postfix && expr.sign == Postfix.Sign.PRIME) return letterOfPrime(expr)
        return fractionOfSlopes(expr)?.let { (of, _, order) -> of?.let(::letter)?.let { it to order } }
    }
    private fun letterOfPrime(expr: MathExpr): Pair<String, Int>? = if (expr is Postfix && expr.sign == Postfix.Sign.PRIME) letterOfPrime(expr.body)?.let { it.first to it.second + 1 } else letter(expr)?.let { it to 0 }

    private val Times.divides get() = this == Times.DIVIDED || this == Times.COLON || this == Times.SLASH

    private fun function(expr: MathExpr.FunctionCall): Calc {
        val argument = of(expr.argument ?: throw Unclear())
        val inverse = (expr.power as? Sum)?.terms?.singleOrNull()?.let { it.sign == Sum.Sign.MINUS && it.body == MathExpr.Number("1") } == true
        var name = expr.name
        if (inverse) name = when (name) { "sin", "cos", "tan", "tg", "cot", "cotg" -> "arc$name"; else -> throw Unclear() }
        // The sine of 30 is of degrees to most who write it, and not to the rest.
        if (!isRadian && !isUnitKnown && name in ANGLED && argument.vars.isEmpty() && argument.number()?.isZero == false) throw Unclear()
        val value = when (name) {
            "log", "lg", "ln" -> {
                val base = expr.lower?.let(::of)
                if (base != null && name == "ln") throw Unclear()
                val log = Calc.logarithm(argument)
                if (name == "ln") log else Calc.Div(log, Calc.Fn(base ?: Calc.Num(Rational.of(10))) { if (it > 0 && it != 1.0) ln(it) else Double.NaN })
            }
            else -> {
                if (expr.lower != null) throw Unclear()
                Calc.Fn(argument, slope = SLOPES[name], name = name, of = FUNCTIONS[name] ?: throw Unclear())
            }
        }
        return if (expr.power == null || inverse) value else Calc.Pow(value, of(expr.power))
    }

    companion object {
        private val PLAIN = Meaning(false)
        private val PLAIN_RADIAN = Meaning(false, isUnitKnown = true)
        private val RADIAN = Meaning(true)
        fun of(expr: MathExpr): Calc = fit(expr).of(expr)
        fun fit(expr: MathExpr, isUnitKnown: Boolean = false) = reading(isCalculus(expr), isUnitKnown)
        fun reading(isRadian: Boolean, isUnitKnown: Boolean = false) = if (isRadian) RADIAN else if (isUnitKnown) PLAIN_RADIAN else PLAIN
        /** As the whole of a working wants it read. */
        fun fit(lines: List<MathExpr?>, isUnitKnown: Boolean = false): Meaning = if (lines.none { it != null && isCalculus(it) }) reading(false, isUnitKnown) else Meaning(true, lines.mapNotNullTo(HashSet()) { line ->
            ((line as? MathExpr.Relation)?.first as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING && (it[1].body as? MathExpr.Group)?.body is MathExpr.Symbol }?.let { (it[0].body as? MathExpr.Symbol)?.name }
        })

        /** Something in it is about slopes, areas or limits. */
        fun isCalculus(expr: MathExpr): Boolean = expr is MathExpr.Integral || expr is MathExpr.Differential || expr is MathExpr.Large || expr is Postfix && expr.sign == Postfix.Sign.PRIME || expr.parts.any(::isCalculus)

        /** Letters that call for what is in the brackets rather than being multiplied with it. */
        private val CALLED = setOf("f", "g", "h", "F")
        private val ANGLED = setOf("sin", "cos", "tan", "tg", "cot", "cotg", "sec", "csc")
        private fun over(of: (Double) -> Double): (Double) -> Double = { x -> of(x).let { if (abs(it) < 1e-13) Double.NaN else 1 / it } }
        private fun tangent(x: Double) = if (abs(cos(x)) < 1e-13) Double.NaN else tan(x)
        private val FUNCTIONS: Map<String, (Double) -> Double> = mapOf(
            "sin" to ::sin, "cos" to ::cos, "tan" to ::tangent, "tg" to ::tangent,
            "cot" to { x -> if (abs(sin(x)) < 1e-13) Double.NaN else cos(x) / sin(x) }, "cotg" to { x -> if (abs(sin(x)) < 1e-13) Double.NaN else cos(x) / sin(x) },
            "sec" to over(::cos), "csc" to over(::sin), "sinh" to ::sinh, "cosh" to ::cosh, "tanh" to ::tanh, "coth" to over(::tanh),
            "arcsin" to ::asin, "arccos" to ::acos, "arctan" to ::atan, "arctg" to ::atan, "arccot" to { PI / 2 - atan(it) }, "arccotg" to { PI / 2 - atan(it) },
            "argsinh" to ::asinh, "argcosh" to ::acosh, "argtanh" to ::atanh, "exp" to { x -> exp(x).let { if (it == 0.0) throw OutOfReach() else it } }, "sgn" to { x -> if (x == 0.0) 0.0 else sign(x) },
        )

        private fun fn(name: String, of: Calc) = Calc.Fn(of, slope = SLOPES[name], name = name, of = FUNCTIONS.getValue(name))
        private fun square(of: Calc) = Calc.Mul(of, of)
        private fun overSquare(of: Calc, sign: Int = 1) = Calc.Div(Calc.Num(Rational.of(sign.toLong())), square(of))
        private fun root(a: Int, b: Int, x: Calc) = Calc.Root(Calc.Add(listOf(Calc.Num(Rational.of(a.toLong())), if (b < 0) Calc.negative(square(x)) else square(x))), 2)
        private val SLOPES: Map<String, (Calc) -> Calc> = buildMap {
            put("sin") { fn("cos", it) }
            put("cos") { Calc.negative(fn("sin", it)) }
            for (tan in listOf("tan", "tg")) put(tan) { overSquare(fn("cos", it)) }
            for (cot in listOf("cot", "cotg")) put(cot) { overSquare(fn("sin", it), -1) }
            put("sec") { Calc.Mul(fn("sec", it), fn("tan", it)) }
            put("csc") { Calc.negative(Calc.Mul(fn("csc", it), fn("cot", it))) }
            put("sinh") { fn("cosh", it) }
            put("cosh") { fn("sinh", it) }
            put("tanh") { overSquare(fn("cosh", it)) }
            put("coth") { overSquare(fn("sinh", it), -1) }
            put("exp") { fn("exp", it) }
            put("arcsin") { Calc.Div(Calc.ONE, root(1, -1, it)) }
            put("arccos") { Calc.Div(Calc.Num(-Rational.ONE), root(1, -1, it)) }
            for (arc in listOf("arctan", "arctg")) put(arc) { Calc.Div(Calc.ONE, Calc.Add(listOf(Calc.ONE, square(it)))) }
            for (arc in listOf("arccot", "arccotg")) put(arc) { Calc.Div(Calc.Num(-Rational.ONE), Calc.Add(listOf(Calc.ONE, square(it)))) }
            put("argsinh") { Calc.Div(Calc.ONE, root(1, 1, it)) }
            put("argcosh") { Calc.Div(Calc.ONE, root(-1, 1, it)) }
            put("argtanh") { Calc.Div(Calc.ONE, Calc.Add(listOf(Calc.ONE, Calc.negative(square(it))))) }
        }
    }
}
