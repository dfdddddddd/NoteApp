package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** `f(z) = z^2 + 1` and then `f(1 + i)`, and what e, ln, sin and the angle of a complex number are worked out by. */
internal class ComplexFunctions {
    private val defined = HashMap<String, Pair<MathExpr, MathExpr>>()

    /** Whether [line] says what a function is, which is kept. */
    fun define(line: MathExpr): Boolean {
        val relation = (line as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.links[0].sign == Sign.EQUAL } ?: return false
        val (name, letter) = call(relation.first ?: return false) ?: return false
        if (letter !is MathExpr.Symbol || letter.name in setOf("i", "e", "pi") || !relation.links[0].body.has { it == letter }) return false
        defined[name] = letter to relation.links[0].body
        return true
    }

    private fun call(of: MathExpr): Pair<String, MathExpr>? = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING }?.let { (name, inside) ->
        val group = (inside.body as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND && it.close == Bracket.ROUND && it.body !is MathExpr.Listing } ?: return null
        if (name.body is MathExpr.Symbol && name.body.name in setOf("f", "g", "h", "F", "G", "w")) name.body.name to group.body else null
    }

    /** With what each function is in the place of it. The same where there is none. */
    fun put(of: MathExpr): MathExpr {
        if (defined.isEmpty()) return of
        call(of)?.let { (name, argument) -> defined[name]?.let { (letter, body) -> return into(body, letter, put(argument)) } }
        return of.rebuilt(::put)
    }

    private fun into(body: MathExpr, letter: MathExpr, argument: MathExpr): MathExpr {
        if (body == letter) return argument
        val needsBrackets = argument is Sum || argument is MathExpr.Fraction || argument is MathExpr.Product
        return body.rebuilt { part -> if (part == letter && needsBrackets && (body is MathExpr.Product || body is MathExpr.Power || body is Sum && argument is Sum)) MathExpr.Group(Bracket.ROUND, argument, Bracket.ROUND) else into(part, letter, argument) }
    }

    /** Null for what is no e, ln, sin or turn by itself, perhaps with a number before it. */
    fun worked(of: MathExpr, name: MathExpr?): List<SolvedStep>? {
        val (size, body) = sized(of)
        return when {
            body is MathExpr.Power && body.base == MathExpr.Symbol("e") && body.exponent.has { it == ComplexMeaning.I } -> euler(size, body, name)
            body is MathExpr.FunctionCall && body.lower == null && body.power == null && size == null && body.argument != null -> when (body.name) {
                "ln" -> logarithm(body, name)
                "sin", "cos" -> if (body.argument.has { it == ComplexMeaning.I }) wave(body, name) else null
                else -> null
            }
            else -> turn(of, name)
        }
    }

    private fun sized(of: MathExpr): Pair<MathExpr?, MathExpr> = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && (it[1].times == Times.NOTHING || it[1].times == Times.DOT) && !it[0].body.has { part -> part == ComplexMeaning.I } }?.let { it[0].body to it[1].body } ?: (null to of)

    private class Parts(val re: MathExpr?, val im: MathExpr?)

    private fun euler(size: MathExpr?, of: MathExpr.Power, name: MathExpr?): List<SolvedStep>? {
        val parts = parts(of.exponent) ?: return null
        val im = parts.im ?: return null
        val turned = group(turned(im))
        val length = parts.re?.let { MathExpr.Power(MathExpr.Symbol("e"), it) }
        val steps = arrayListOf(line(Step.EULER, name, times(size, times(length, if (size == null && length == null) turned.body else turned))))
        val angle = value(im).re
        val by = (size?.let { value(it).re } ?: 1.0)
        val exact = exact(by, angle)
        val whole = by * exp(parts.re?.let { value(it).re } ?: 0.0)
        if (exact != null && length == null) steps += line(Step.RESULT, name, exact)
        else if (exact != null) {
            steps += line(Step.RESULT, name, if (exact is Sum && exact.terms.size == 1) Sum(listOf(Sum.Term(exact.terms[0].sign, times(exact.terms[0].body.takeIf { it != ONE }, length!!)))) else if (exact == ONE) length!! else times(length, group(exact)))
            steps += about(name, Complex(whole * cos(angle), whole * sin(angle)))
        } else steps += about(name, Complex(whole * cos(angle), whole * sin(angle)))
        return steps
    }

    private fun logarithm(of: MathExpr.FunctionCall, name: MathExpr?): List<SolvedStep>? {
        val inside = ungrouped(of.argument!!)
        val value = ComplexSolver.literal(inside) ?: return null
        if (value.isZero || value.isReal && value.re.sign > 0) return null
        val (size, angle) = length(value) to angle(value)
        val steps = arrayListOf(line(Step.COMPLEX_LOGARITHM, name, sum(MathExpr.FunctionCall("ln", bars(inside)), if (angle.isExact) times(MathExpr.Symbol("i"), angle.written) else withI(angle.written))))
        val exact = sum(MathExpr.FunctionCall("ln", size).takeIf { size != ONE }, withI(angle.written))
        steps += line(Step.RESULT, name, exact, angle.isExact)
        steps += about(name, value(exact))
        return steps
    }

    private fun wave(of: MathExpr.FunctionCall, name: MathExpr?): List<SolvedStep>? {
        val parts = parts(of.argument!!) ?: return null
        val b = parts.im ?: return null
        fun call(name: String, of: MathExpr) = MathExpr.FunctionCall(name, if (of is Sum || of is MathExpr.Product && of.factors.size > 2) group(of) else of)
        val isSine = of.name == "sin"
        val a = parts.re ?: return listOf(line(Step.COMPLEX_WAVE, name, if (isSine) times(ComplexMeaning.I, call("sinh", b)) else call("cosh", b))).let { it + about(name, value((it[0].line as MathExpr.Relation).links[0].body)) }
        val first = times(call(if (isSine) "sin" else "cos", a), call("cosh", b), Times.DOT)
        val second = MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Symbol("i")), Factor(Times.NOTHING, call(if (isSine) "cos" else "sin", a)), Factor(Times.DOT, call("sinh", b))))
        val steps = arrayListOf(line(Step.COMPLEX_WAVE, name, Sum(listOf(Sum.Term(null, first), Sum.Term(if (isSine) Sum.Sign.PLUS else Sum.Sign.MINUS, second)))))
        return steps + about(name, value(steps[0].line.let { (it as MathExpr.Relation).links[0].body }))
    }

    /** `2 (cos 30° + i sin 30°)`, and a power of it. */
    private fun turn(of: MathExpr, name: MathExpr?): List<SolvedStep>? {
        val steps = ArrayList<SolvedStep>()
        var (size, body) = sized(of)
        if (of is MathExpr.Power || body is MathExpr.Power) {
            val power = body as MathExpr.Power
            val up = (power.exponent as? MathExpr.Number)?.digits?.toLongOrNull()?.takeIf { it in 2..60 } ?: return null
            val (inner, turn) = sized((power.base as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND }?.body ?: return null)
            val angle = angleOf(turn) ?: return null
            if (size != null) return null
            val more = multiple(angle, up) ?: return null
            size = inner?.let { MathExpr.Power(if (it is MathExpr.Number) it else group(it), power.exponent) }
            body = group(turned(more))
            steps += line(Step.MOIVRE, name, times(size, if (size == null) body.body else body))
        }
        val angle = angleOf(body) ?: return null
        val (by, turn) = (size?.let { value(it).re } ?: 1.0) to value(angle).re
        return steps + (exact(by, turn)?.let { line(Step.RESULT, name, it) } ?: about(name, Complex(by * cos(turn), by * sin(turn))))
    }

    /** The phi of `cos phi + i sin phi`. */
    private fun angleOf(of: MathExpr): MathExpr? {
        val sum = ungrouped(of) as? Sum ?: return null
        if (sum.terms.size != 2 || sum.terms[0].sign != null || sum.terms[1].sign != Sum.Sign.PLUS) return null
        val angle = (sum.terms[0].body as? MathExpr.FunctionCall)?.takeIf { it.name == "cos" && it.power == null }?.argument ?: return null
        val second = (sum.terms[1].body as? MathExpr.Product)?.factors?.takeIf { it.size == 2 }?.map { it.body } ?: return null
        val sine = second.firstOrNull { it is MathExpr.FunctionCall } as? MathExpr.FunctionCall ?: return null
        if (ComplexMeaning.I !in second || sine.name != "sin" || sine.power != null || sine.argument?.let(MathPrinter::latex) != MathPrinter.latex(angle)) return null
        // `cos 30` is 30 degrees to one and 30 radians to another.
        return angle.takeIf { ungrouped(it).has { part -> part == MathExpr.Symbol("pi") || part is MathExpr.Postfix } || value(it).re == 0.0 }?.let(::ungrouped)
    }

    private fun multiple(angle: MathExpr, by: Long): MathExpr? {
        val number = (angle as? MathExpr.Postfix)?.takeIf { it.sign == MathExpr.Postfix.Sign.DEGREE }?.body as? MathExpr.Number
        if (number != null) return MathExpr.Postfix((Rational.of(number.digits) ?: return null).times(Rational.of(by)).written(decimals = true), MathExpr.Postfix.Sign.DEGREE)
        val part = value(angle).re / PI
        return (1L..180L).firstOrNull { abs(part * it - (part * it).roundToLong()) < 1e-9 }?.let { ofPi(Rational.of((part * it).roundToLong() * by, it)) }
    }

    /** `2 + i pi/3` as 2 and pi/3. */
    private fun parts(of: MathExpr): Parts? {
        val terms = (ungrouped(of) as? Sum)?.terms ?: listOf(Sum.Term(null, ungrouped(of)))
        if (terms.any { it.sign != null && it.sign != Sum.Sign.PLUS && it.sign != Sum.Sign.MINUS }) return null
        val (im, re) = terms.partition { term -> term.body.has { it == ComplexMeaning.I } }
        val bare = im.map { Sum.Term(it.sign, withoutI(it.body) ?: return null) }
        fun together(of: List<Sum.Term>) = when { of.isEmpty() -> null; of.size == 1 && of[0].sign != Sum.Sign.MINUS -> of[0].body; of[0].sign == Sum.Sign.PLUS -> Sum(listOf(Sum.Term(null, of[0].body)) + of.drop(1)); else -> Sum(of) }
        val made = Parts(together(re), together(bare))
        val whole = value(of)
        fun real(it: MathExpr?) = it?.let(::value) ?: Complex.ZERO
        val back = Complex(real(made.re).re, real(made.im).re)
        return made.takeIf { real(it.re).isReal && real(it.im).isReal && (back - whole).size < 1e-9 * (1 + whole.size) }
    }

    private fun withoutI(of: MathExpr): MathExpr? = when {
        of == ComplexMeaning.I -> ONE
        of is MathExpr.Group && of.open == Bracket.ROUND -> withoutI(of.body)
        of is MathExpr.Fraction -> withoutI(of.over)?.let { MathExpr.Fraction(it, of.under) }
        of is MathExpr.Product -> of.factors.indexOfFirst { it.body.has { part -> part == ComplexMeaning.I } }.let { at ->
            val inner = withoutI(of.factors[at].body)
            if (inner == null) null else if (inner != ONE) MathExpr.Product(of.factors.mapIndexed { i, it -> if (i == at) Factor(it.times, inner) else it })
            else (of.factors.take(at) + of.factors.drop(at + 1)).let { rest -> if (rest.size == 1) rest[0].body else MathExpr.Product(listOf(Factor(Times.NOTHING, rest[0].body)) + rest.drop(1)) }
        }
        else -> null
    }

    companion object {
        private val ONE = MathExpr.Number("1")
        private val ZERO = MathExpr.Number("0")
        private val meaning = ComplexMeaning(isUnitKnown = true)
        /** The sine of `1 + 2i`: nobody means degrees by that. */
        fun isWaved(line: MathExpr) = line.has { it is MathExpr.FunctionCall && it.name in setOf("sin", "cos") && it.argument?.has { part -> part == ComplexMeaning.I } == true || it is MathExpr.Power && it.base == MathExpr.Symbol("e") && it.exponent.has { part -> part == ComplexMeaning.I } }
        /** `ln(-1)` and `e^z = -2`, which no real number is. */
        fun isMeant(line: MathExpr): Boolean = line is MathExpr.FunctionCall && line.name == "ln" && line.lower == null && line.argument?.let { ComplexSolver.literal(ungrouped(it)) }?.let { it.isReal && it.re.sign < 0 } == true ||
            line is MathExpr.Relation && (line.first as? MathExpr.Power)?.let { it.base == MathExpr.Symbol("e") && it.exponent == MathExpr.Symbol("z") } == true && line.links.singleOrNull()?.takeIf { it.sign == Sign.EQUAL }?.let { ComplexSolver.literal(it.body) }?.let { it.isReal && it.re.sign < 0 } == true

        private fun value(of: MathExpr) = meaning.of(of, emptyMap())
        private fun ungrouped(of: MathExpr): MathExpr = if (of is MathExpr.Group && of.open == Bracket.ROUND && of.close == Bracket.ROUND) ungrouped(of.body) else of
        private fun group(of: MathExpr) = if (of is MathExpr.Group && of.open == Bracket.ROUND) of else MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND)
        private fun bars(of: MathExpr) = MathExpr.Group(Bracket.BAR, of, Bracket.BAR)
        private fun line(step: Step, name: MathExpr?, of: MathExpr, isExact: Boolean = true) = SolvedStep(step, MathExpr.Relation(name, listOf(Link(if (isExact) Sign.EQUAL else Sign.ABOUT, of))))
        private fun times(a: MathExpr?, b: MathExpr, how: Times = Times.NOTHING): MathExpr = if (a == null || a == ONE && b !is MathExpr.FunctionCall) b else MathExpr.Product(((a as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, if (a is Sum) group(a) else a))) + if (b is MathExpr.Product && how == Times.NOTHING) b.factors else listOf(Factor(how, if (b is Sum) group(b) else b)))
        private fun sum(a: MathExpr?, b: MathExpr): MathExpr = if (a == null) b else Sum(((a as? Sum)?.terms ?: listOf(Sum.Term(null, a))) + if (b is Sum && b.terms.size == 1) b.terms[0] else Sum.Term(Sum.Sign.PLUS, b))
        private fun turned(angle: MathExpr): Sum {
            val plain = if (angle is Sum || angle is MathExpr.Product && angle.factors.any { it.body is Sum || it.body is MathExpr.Fraction }) group(angle) else angle
            return Sum(listOf(Sum.Term(null, MathExpr.FunctionCall("cos", plain)), Sum.Term(Sum.Sign.PLUS, MathExpr.Product(listOf(Factor(Times.NOTHING, ComplexMeaning.I), Factor(Times.NOTHING, MathExpr.FunctionCall("sin", plain)))))))
        }
        /** `-2` as a sum of one term, any other just so. */
        private fun withI(of: MathExpr): MathExpr = if (of is Sum && of.terms.size == 1) Sum(listOf(Sum.Term(of.terms[0].sign, withI(of.terms[0].body)))) else if (of == ONE) ComplexMeaning.I else
            MathExpr.Product(((of as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, of))) + Factor(Times.NOTHING, ComplexMeaning.I))

        private fun decimal(of: Double): MathExpr = Comparison.decimal(Measured((of * 10_000).roundToLong() / 10_000.0, 1e-12))
        private fun about(name: MathExpr?, of: Complex) = SolvedStep(Step.ABOUT, MathExpr.Relation(name, listOf(Link(Sign.ABOUT, decimals(of)))))
        private fun decimals(of: Complex): MathExpr {
            val im = if (abs(of.im) < 5e-5) null else withI(decimal(of.im))
            return if (im == null) decimal(of.re) else if (abs(of.re) < 5e-5) im else sum(decimal(of.re), im)
        }

        /** The root of a fraction, with its sign, that [of] is. Null when it is none with small numbers. */
        fun surd(of: Double): MathExpr? {
            if (abs(of) < 1e-9) return ZERO
            val square = of * of
            val under = (1L..144L).firstOrNull { abs(square * it - (square * it).roundToLong()) < 1e-10 * maxOf(1.0, square * it) } ?: return null
            val exact = Rational.of((square * under).roundToLong(), under)
            if (exact.over > 1_000_000) return null
            val (outside, inside) = MathSolver.squareOut(exact.over * exact.under)
            val by = Rational.of(outside, exact.under)
            val written = if (inside == 1L) by.written() else MathExpr.Root(MathExpr.Number("$inside")).let { root -> if (by.over == 1L) root else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number("${by.over}")), Factor(Times.NOTHING, root))) }.let { if (by.isWhole) it else MathExpr.Fraction(it, MathExpr.Number("${by.under}")) }
            return Polynomial.sum(listOf((if (of < 0) -1 else 1) to written))
        }

        /** `sqrt(3) + i`, where the angle is one whose sine everyone knows. */
        private fun exact(size: Double, angle: Double): MathExpr? {
            val twelfths = angle / (PI / 12)
            val whole = twelfths.roundToLong()
            if (abs(twelfths - whole) > 1e-9 || whole % 2 != 0L && whole % 3 != 0L) return null
            val (a, b) = size * cos(whole * PI / 12) to size * sin(whole * PI / 12)
            val (re, im) = (surd(a) ?: return null) to (surd(b) ?: return null)
            return if (re == ZERO) if (im == ZERO) ZERO else withI(im) else if (im == ZERO) re else sum(re, withI(im))
        }

        private class Angle(val written: MathExpr, val isExact: Boolean)
        private fun ofPi(times: Rational): MathExpr = Polynomial.sum(listOf(times.sign to MathExpr.Symbol("pi").let { pi ->
            val over = times.over.let { if (it < 0) -it else it }
            if (over == 0L) ZERO else (if (over == 1L) pi else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number("$over")), Factor(Times.NOTHING, pi)))).let { if (times.isWhole) it else MathExpr.Fraction(it, MathExpr.Number("${times.under}")) }
        }))
        private fun angle(of: Gauss): Angle {
            val at = Complex(of.re.toDouble(), of.im.toDouble()).angle / PI * 12
            val whole = at.roundToLong()
            return if (abs(at - whole) < 1e-9) Angle(ofPi(Rational.of(whole, 12)), true) else Angle(decimal(at * PI / 12), false)
        }
        private fun length(of: Gauss): MathExpr = of.square.let { surd(sqrt(it.toDouble())) ?: MathExpr.Root(it.written()) }

        /** All n of them: its length and angle, one line for all roots, and then each. */
        fun roots(name: MathExpr, of: Gauss, n: Int): List<SolvedStep> {
            fun number(of: Int) = MathExpr.Number("$of")
            val w = of.written()
            val steps = arrayListOf(SolvedStep(Step.MODULUS, MathExpr.Relation(bars(w), listOf(Link(Sign.EQUAL, length(of))))))
            val size = of.square.toDouble().pow(0.5 / n)
            val degrees = Complex(of.re.toDouble(), of.im.toDouble()).angle * 180 / PI.let { it }
            val turn = if (degrees < -1e-9) degrees + 360 else degrees
            val isExact = abs(turn / 15 - (turn / 15).roundToLong()) < 1e-9
            fun degree(of: Double) = MathExpr.Postfix(Rational.of((of * 100).roundToLong(), 100).written(decimals = true), MathExpr.Postfix.Sign.DEGREE)
            steps += SolvedStep(Step.ARGUMENT, MathExpr.Relation(MathExpr.Symbol("varphi"), listOf(Link(if (isExact) Sign.EQUAL else Sign.ABOUT, degree(turn)))))
            val k = MathExpr.Symbol("k")
            val angle = MathExpr.Fraction(Sum(listOf(Sum.Term(null, degree(turn)), Sum.Term(Sum.Sign.PLUS, MathExpr.Product(listOf(Factor(Times.NOTHING, k), Factor(Times.DOT, degree(360.0))))))), number(n))
            val root = MathExpr.Root(length(of), if (n == 2) null else number(n))
            val short = surd(size)
            steps += SolvedStep(Step.ALL_ROOTS, MathExpr.Relation(MathExpr.Subscript(name, k), listOf(Link(if (isExact) Sign.EQUAL else Sign.ABOUT, times(if (short == ONE) null else root, if (short == ONE) turned(angle) else group(turned(angle)))))))
            val found = (0 until n).map { i ->
                val at = (turn + 360.0 * i) / n * PI / 180
                val exact = if (isExact && short != null) exact(size, at) else null
                MathExpr.Relation(MathExpr.Subscript(name, number(i + 1)), listOf(if (exact != null) Link(Sign.EQUAL, exact) else Link(Sign.ABOUT, decimals(Complex(size * cos(at), size * sin(at))))))
            }
            steps += SolvedStep(if (found.all { it.links[0].sign == Sign.EQUAL }) Step.RESULT else Step.ABOUT, MathSolver.list(found))
            return steps
        }

        /** `e^z = w` has a solution for each turn. */
        fun exponential(line: MathExpr.Relation): List<SolvedStep>? {
            val power = (line.first as? MathExpr.Power)?.takeIf { it.base == MathExpr.Symbol("e") && it.exponent is MathExpr.Symbol && it.exponent != ComplexMeaning.I } ?: return null
            val value = ComplexSolver.literal(line.links.singleOrNull()?.body ?: return null)?.takeIf { !it.isZero } ?: return null
            val (size, angle) = length(value) to angle(value)
            val steps = arrayListOf(SolvedStep(Step.MODULUS, MathExpr.Relation(bars(value.written()), listOf(Link(Sign.EQUAL, size)))))
            steps += SolvedStep(Step.ARGUMENT, MathExpr.Relation(MathExpr.Symbol("varphi"), listOf(Link(if (angle.isExact) Sign.EQUAL else Sign.ABOUT, angle.written))))
            val turns = MathExpr.Product(listOf(MathExpr.Number("2"), MathExpr.Symbol("k"), MathExpr.Symbol("pi")).map { Factor(Times.NOTHING, it) })
            val all = if (angle.written == ZERO) turns else sum(angle.written, turns)
            steps += SolvedStep(Step.RESULT, MathExpr.Relation(power.exponent, listOf(Link(if (angle.isExact) Sign.EQUAL else Sign.ABOUT, sum(MathExpr.FunctionCall("ln", size).takeIf { size != ONE }, MathExpr.Product(listOf(Factor(Times.NOTHING, ComplexMeaning.I), Factor(Times.NOTHING, if (all is Sum) group(all) else all))))))))
            return steps
        }
    }
}
