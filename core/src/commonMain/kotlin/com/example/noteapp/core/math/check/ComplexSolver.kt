package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** A complex number of two fractions, exactly. */
internal class Gauss(val re: Rational, val im: Rational = Rational.ZERO) {
    operator fun plus(o: Gauss) = Gauss(re + o.re, im + o.im)
    operator fun minus(o: Gauss) = Gauss(re - o.re, im - o.im)
    operator fun times(o: Gauss) = Gauss(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Gauss) = (this * o.mirrored).let { over -> o.square.let { Gauss(over.re / it, over.im / it) } }
    val mirrored get() = Gauss(re, -im)
    /** Of its length. */
    val square get() = re * re + im * im
    val isReal get() = im.isZero
    val isZero get() = re.isZero && im.isZero
    override fun equals(other: Any?) = other is Gauss && re == other.re && im == other.im
    override fun hashCode() = re.hashCode() * 31 + im.hashCode()

    fun written(): MathExpr = Polynomial.sum(listOfNotNull(re.takeIf { !it.isZero }?.let { it.sign to it.written() }, im.takeIf { !it.isZero }?.let { it.sign to Polynomial.times(if (it.sign < 0) -it else it, ComplexMeaning.I) }))

    /** `2 + i` of `3 + 4i`, when it comes out. */
    fun root(): Gauss? {
        if (isReal) return if (re.sign < 0) (-re).root(2)?.let { Gauss(Rational.ZERO, it) } else re.root(2)?.let { Gauss(it) }
        val size = square.root(2) ?: return null
        val a = ((size + re) / TWO).root(2) ?: return null
        return Gauss(a, im / (TWO * a))
    }

    private companion object { val TWO = Rational.of(2) }
}

/** Works out complex numbers and solves equations for them, a line for each step. */
internal object ComplexSolver {
    /** Null when nothing is asked, or it does not know how. [lines] is what is given and one thing to be done. */
    fun solve(lines: List<MathExpr>): List<SolvedStep>? = try { Run().solve(lines) } catch (_: Unclear) { null } catch (_: ArithmeticException) { null }

    /** `z^2 + 2z + 5 = 0`: whoever calls it z does not mind that no real number solves it. */
    fun isMeant(line: MathExpr): Boolean = try {
        ComplexFunctions.isMeant(line) || line is MathExpr.Relation && line.first != null && (line.links.size == 1 && Run().polynomial(line)?.let { (name, all) -> name == "z" && (all.size > 3 || all.size == 3 && all.all { it.isReal } && Run.discriminant(all).re.sign < 0) } == true || ComplexSets.of(line, 0, ComplexMeaning(false)) != null)
    } catch (_: Unclear) { false } catch (_: ArithmeticException) { false }

    /** The first line there is something to be done with, and what was given above it. */
    fun problem(lines: List<MathExpr>): List<MathExpr> {
        val functions = ComplexFunctions()
        val defined = lines.filter(functions::define)
        if (defined.isNotEmpty() && defined.size < lines.size) return defined + problem(lines - defined.toSet())
        val at = lines.indexOfFirst { !(it is MathExpr.Relation && it.links.size == 1 && isLetter(it.first) && literal(it.links[0].body) != null) }
        if (at < 0) return lines.takeLast(1)
        val line = lines[at]
        val given = lines.take(at).mapNotNullTo(HashSet()) { (it as MathExpr.Relation).first?.let(MathPrinter::latex) }
        // Nothing to look for in it: it is worked out, whatever is said to come out.
        fun isSum(of: MathExpr) = !of.has { isLetter(it) && MathPrinter.latex(it) !in given }
        val task = if (line !is MathExpr.Relation || ComplexSets.of(line, 0, ComplexMeaning(false)) != null) line else if (isLetter(line.first)) MathExpr.Relation(line.first, line.links.take(1)) else if (line.first != null && (line.links.size > 1 || isSum(line))) line.first else line
        return lines.take(at) + task
    }

    private fun isLetter(of: MathExpr?) = of is MathExpr.Symbol && of.name !in setOf("i", "e", "pi") || of is MathExpr.Subscript

    /** What is written as one number already: `3 - 4i`, `(1/2)i`. */
    fun literal(of: MathExpr): Gauss? = when {
        of == ComplexMeaning.I -> Gauss(Rational.ZERO, Rational.ONE)
        of is MathExpr.Number -> Rational.of(of.digits)?.let(::Gauss)
        of is MathExpr.Fraction && of.over is MathExpr.Number && of.under is MathExpr.Number -> Rational.of(of.over.digits)?.let { a -> Rational.of(of.under.digits)?.let { b -> Gauss(a / b) } }?.takeIf { !it.re.isWhole && it.written() == of }
        of is MathExpr.Product && of.factors.size == 2 && of.factors[1] == Factor(Times.NOTHING, ComplexMeaning.I) && of.factors[0].body != ComplexMeaning.I -> literal(of.factors[0].body)?.takeIf { it.isReal && of.factors[0].body !is Sum }?.let { Gauss(Rational.ZERO, it.re) }
        of is Sum -> of.terms.map { literal(it.body)?.let { one -> if (it.sign == Sum.Sign.MINUS) Gauss(-one.re, -one.im) else if (it.sign == null || it.sign == Sum.Sign.PLUS) one else null } }.let { all ->
            if (all.size == 1) all[0] else if (all.size == 2 && all[0] != null && all[1] != null && all[0]!!.isReal && all[1]!!.re.isZero) all[0]!! + all[1]!! else null
        }
        else -> null
    }

    /** Ends with one number, or with what [solution] ends with. */
    fun isWorkedOut(line: MathExpr?, solution: List<SolvedStep>?): Boolean {
        fun end(of: MathExpr) = if (of is MathExpr.Relation) of.links.last().body else of
        fun isNumber(of: MathExpr) = ComplexMeaning.choices(end(of)).all { literal(it) != null }
        return line != null && (if (line is MathExpr.Listing) line.items.all(::isNumber) else isNumber(line)) || line != null && solution != null && MathPrinter.latex(end(line)) == MathPrinter.latex(end(solution.last().line))
    }

    private class Run {
        private val steps = ArrayList<SolvedStep>()
        private val known = HashMap<String, Gauss>()
        private fun equal(of: MathExpr, isExact: Boolean = true) = Link(if (isExact) Sign.EQUAL else Sign.ABOUT, of)
        private fun grouped(of: MathExpr) = if (of is Sum) MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND) else of
        private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)
        private fun number(of: Long) = MathExpr.Number("$of")

        fun solve(all: List<MathExpr>): List<SolvedStep>? {
            val functions = ComplexFunctions()
            val lines = all.dropLast(1).filterNot(functions::define) + all.last()
            for (line in lines.dropLast(1)) (line as MathExpr.Relation).let { known[MathPrinter.latex(it.first!!)] = literal(it.links[0].body)!! }
            val written = lines.last()
            val task = functions.put(written)
            steps += SolvedStep(Step.GIVEN, written)
            ComplexSets.solve(task)?.let { return steps + it }
            if (task !is MathExpr.Relation) {
                functions.worked(task, null)?.let { return steps + it }
                if (task !== written) steps += SolvedStep(Step.PUT_IN, MathExpr.Relation(null, listOf(equal(task))))
                return worked(task, null)
            }
            val body = task.links.singleOrNull()?.body ?: return null
            if (isLetter(task.first)) functions.worked(body, task.first)?.let { return steps + it }
            if (isLetter(task.first) && MathPrinter.latex(task.first!!) !in letters(body)) return literal(body)?.let { polar(task.first, it) } ?: if ((letters(body) - known.keys).isEmpty()) worked(body, task.first) else null
            if (task.first == null) return null
            return equation(task)
        }

        private fun letters(of: MathExpr): Set<String> = if (isLetter(of)) setOf(MathPrinter.latex(of)) else if (of is MathExpr.Subscript) emptySet() else of.parts.flatMapTo(LinkedHashSet(), ::letters)

        /** `z = 5(cos 53.13° + i sin 53.13°)` */
        private fun polar(name: MathExpr, of: Gauss): List<SolvedStep>? {
            if (of.isZero) return null
            val length = length(of)
            fun bars(it: MathExpr) = MathExpr.Group(Bracket.BAR, it, Bracket.BAR)
            steps += SolvedStep(Step.MODULUS, MathExpr.Relation(bars(name), listOf(equal(underRoot(of))) + equal(length.first, length.second)))
            val degrees = atan2(of.im.toDouble(), of.re.toDouble()) * 180 / PI
            val isExact = kotlin.math.abs(degrees / 15 - (degrees / 15).roundToLong()) < 1e-9
            val angle = decimal(if (degrees < -1e-9) degrees + 360 else degrees, if (isExact) 0 else 2).let { Postfix(it, Postfix.Sign.DEGREE) }
            steps += SolvedStep(Step.ARGUMENT, MathExpr.Relation(MathExpr.Symbol("varphi"), listOf(equal(angle, isExact))))
            val turn = Sum(listOf(Sum.Term(null, MathExpr.FunctionCall("cos", angle)), Sum.Term(Sum.Sign.PLUS, MathExpr.Product(listOf(Factor(Times.NOTHING, ComplexMeaning.I), Factor(Times.NOTHING, MathExpr.FunctionCall("sin", angle)))))))
            val whole = if (length.first == number(1)) turn else MathExpr.Product(listOf(Factor(Times.NOTHING, length.first), Factor(Times.NOTHING, grouped(turn))))
            return steps + SolvedStep(Step.RESULT, MathExpr.Relation(name, listOf(equal(whole, isExact && length.second))))
        }

        private fun decimal(of: Double, places: Int): MathExpr {
            val scale = 10.0.pow(places)
            val whole = (of * scale).roundToLong()
            return Rational.of(whole, scale.toLong()).written(decimals = true)
        }

        private fun underRoot(of: Gauss): MathExpr = MathExpr.Root(Sum(listOf(of.re, of.im).mapIndexed { i, it -> Sum.Term(if (i == 0) null else Sum.Sign.PLUS, MathExpr.Power(Polynomial.sum(listOf(it.sign to it.written())).let { part -> if (part is Sum || part is MathExpr.Fraction) MathExpr.Group(Bracket.ROUND, part, Bracket.ROUND) else part }, number(2))) }))

        /** And whether it is exact. */
        private fun length(of: Gauss): Pair<MathExpr, Boolean> = of.square.root(2)?.let { it.written() to true } ?: surd(of.square)?.let { it to true } ?: (decimal(sqrt(of.square.toDouble()), 4) to false)

        /** `2 sqrt(3)` */
        private fun surd(of: Rational): MathExpr? {
            if (!of.isWhole) return null
            val (outside, inside) = MathSolver.squareOut(of.over)
            val root = MathExpr.Root(number(inside))
            return if (inside == 1L) number(outside) else if (outside == 1L) root else MathExpr.Product(listOf(Factor(Times.NOTHING, number(outside)), Factor(Times.NOTHING, root)))
        }

        // -------------------------------------------------------------- working out

        private fun worked(of: MathExpr, name: MathExpr?): List<SolvedStep>? {
            fun line(it: MathExpr, isExact: Boolean = true) = MathExpr.Relation(name, listOf(equal(it, isExact)))
            var now = put(of)
            if (!same(now, of)) steps += SolvedStep(Step.SUBSTITUTE, line(now))
            repeat(MOST) {
                if (literal(now) != null || isDone) return if (steps.size > 1) steps else null
                val (step, next) = reduced(now) ?: return null
                now = next
                steps += SolvedStep(if (literal(now) != null && step == Step.SIMPLIFY) Step.RESULT else step, line(now, isExact))
            }
            return null
        }
        /** It has come to a root or a decimal number, and that is all there is to it. */
        private var isDone = false
        private var isExact = true

        private fun put(of: MathExpr): MathExpr = if (isLetter(of)) (known[MathPrinter.latex(of)] ?: throw Unclear()).written() else of.rebuilt { part ->
            val made = put(part)
            if (isLetter(part) && made is Sum && (of is MathExpr.Product || of is MathExpr.Power || of is Sum)) grouped(made)
            else if (isLetter(part) && of is MathExpr.Power && made !is MathExpr.Number && made != ComplexMeaning.I) MathExpr.Group(Bracket.ROUND, made, Bracket.ROUND) else made
        }.let(::tidied)

        /** The next thing to be done, as deep inside as there is one. */
        private fun reduced(of: MathExpr): Pair<Step, MathExpr>? {
            // Brackets round one number are no work to be done.
            val inside = of.parts.firstOrNull { part -> literal(part) == null && !(part is MathExpr.Group && part.open == Bracket.ROUND && literal(part.body) != null) && !(of is Sum && isPowerOfI(part)) && !(of is MathExpr.Product && isPowerOfI(part)) }
            if (inside != null && !(of is Sum && of.terms.all { gauss(it.body) != null }) && !(of is MathExpr.Fraction && gauss(of.under)?.isReal == false && gauss(of.over) == null)) {
                val (step, next) = reduced(inside) ?: return null
                if (isDone) return step to next.takeIf { of.parts.isEmpty() || same(of, inside) }.let { it ?: return null }
                val fits = if (next is Sum && (of is MathExpr.Product || of is MathExpr.Power || of is Sum)) grouped(next) else next
                return step to of.rebuilt { if (it === inside) fits else it }.let(::tidied)
            }
            return when (of) {
                is MathExpr.Group -> when (of.open) {
                    Bracket.BAR -> literal(of.body)?.let { value -> if (value.isReal) Step.SIMPLIFY to value.re.let { if (it.sign < 0) -it else it }.written() else lengthOf(value) }
                    Bracket.ROUND, Bracket.SQUARE -> literal(of.body)?.let { Step.SIMPLIFY to it.written() } ?: reduced(of.body)
                    else -> null
                }
                is MathExpr.Accent -> if (of.kind == MathExpr.Accent.Kind.BAR || of.kind == MathExpr.Accent.Kind.OVERLINE) gauss(of.body)?.let { Step.MIRROR to it.mirrored.written() } else null
                is MathExpr.Power -> power(of)
                is MathExpr.Fraction -> fraction(of)
                is MathExpr.Product -> product(of)
                is Sum -> of.terms.map { gauss(it.body)?.let { one -> if (it.sign == Sum.Sign.MINUS) Gauss(Rational.ZERO) - one else one } ?: return null }.reduce(Gauss::plus).let { (if (of.parts.any(::isPowerOfI)) Step.I_SQUARED else Step.SIMPLIFY) to it.written() }
                is MathExpr.Root -> null
                else -> null
            }
        }

        /** `3 i^2` */
        private fun isPowerOfI(of: MathExpr): Boolean = of is MathExpr.Power && of.base == ComplexMeaning.I && of.exponent is MathExpr.Number || of is MathExpr.Product && of.factors.size == 2 && of.factors[0].body is MathExpr.Number && isPowerOfI(of.factors[1].body)

        /** What stands there, brackets round it or not, with powers of i as well. */
        private fun gauss(of: MathExpr): Gauss? = when {
            of is MathExpr.Group && of.open == Bracket.ROUND -> literal(of.body)
            of is MathExpr.Power && isPowerOfI(of) -> of.exponent.let { (it as MathExpr.Number).digits.toIntOrNull() }?.let { up -> listOf(Gauss(Rational.ONE), Gauss(Rational.ZERO, Rational.ONE), Gauss(-Rational.ONE), Gauss(Rational.ZERO, -Rational.ONE))[up % 4] }
            of is MathExpr.Product && isPowerOfI(of) -> literal(of.factors[0].body)!! * gauss(of.factors[1].body)!!
            else -> literal(of)
        }

        private fun lengthOf(value: Gauss): Pair<Step, MathExpr> {
            steps += SolvedStep(Step.MODULUS, MathExpr.Relation(null, listOf(equal(underRoot(value)))))
            val (written, exact) = length(value)
            isDone = true
            isExact = exact
            return Step.RESULT to written
        }

        private fun power(of: MathExpr.Power): Pair<Step, MathExpr>? {
            val up = (of.exponent as? MathExpr.Number)?.digits?.toIntOrNull() ?: return null
            val base = gauss(of.base) ?: return null
            return when {
                isPowerOfI(of) -> Step.I_SQUARED to gauss(of)!!.written()
                up < 2 || up > 64 -> null
                up == 2 && !base.re.isZero && !base.im.isZero -> Step.MULTIPLY_OUT to multiplied(base, base)
                up == 2 -> Step.SIMPLIFY to (base * base).written()
                // As a power of the square, which is simpler.
                up % 2 == 0 -> Step.AS_SQUARES to MathExpr.Power(MathExpr.Group(Bracket.ROUND, MathExpr.Power(of.base, number(2)), Bracket.ROUND), number(up / 2L))
                else -> Step.AS_SQUARES to MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Power(of.base, number(up - 1L))), Factor(if (of.base is MathExpr.Group) Times.NOTHING else Times.DOT, of.base)))
            }
        }

        private fun product(of: MathExpr.Product): Pair<Step, MathExpr>? {
            if (of.factors.any { it.times == Times.DIVIDED || it.times == Times.COLON || it.times == Times.SLASH }) return reducedDivision(of)
            val all = of.factors.map { gauss(it.body) ?: return null }
            val (a, b) = all
            fun isWhole(it: Gauss) = !it.re.isZero && !it.im.isZero
            val made = if (isWhole(a) && isWhole(b)) multiplied(a, b) else (a * b).written()
            val step = if (isWhole(a) && isWhole(b)) Step.MULTIPLY_OUT else Step.SIMPLIFY
            return step to if (all.size == 2) made else MathExpr.Product(listOf(Factor(Times.NOTHING, grouped(made))) + of.factors.drop(2))
        }

        private fun reducedDivision(of: MathExpr.Product): Pair<Step, MathExpr>? = if (of.factors.size == 2) fraction(MathExpr.Fraction(bare(of.factors[0].body), bare(of.factors[1].body))) else null
        private fun bare(of: MathExpr) = if (of is MathExpr.Group && of.open == Bracket.ROUND) of.body else of

        /** `2 - 2i + 3i - 3i^2` */
        private fun multiplied(a: Gauss, b: Gauss): MathExpr {
            fun term(size: Rational, letter: MathExpr?) = size.sign to Polynomial.times(if (size.sign < 0) -size else size, letter)
            return Polynomial.sum(listOf(term(a.re * b.re, null), term(a.re * b.im, ComplexMeaning.I), term(a.im * b.re, ComplexMeaning.I), term(a.im * b.im, MathExpr.Power(ComplexMeaning.I, number(2)))))
        }

        private fun fraction(of: MathExpr.Fraction): Pair<Step, MathExpr>? {
            val under = gauss(of.under) ?: return null
            if (under.isZero) return null
            if (!under.isReal) {
                val mirrored = under.mirrored.written()
                fun times(it: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, grouped(bare(it))), Factor(if (under.re.isZero && bare(it) !is Sum) Times.DOT else Times.NOTHING, MathExpr.Group(Bracket.ROUND, mirrored, Bracket.ROUND))))
                return Step.CONJUGATE to MathExpr.Fraction(times(of.over), times(of.under))
            }
            return Step.RESULT to ((gauss(of.over) ?: return null) / under).written()
        }

        /** `(1 + 7i)/10` keeps no brackets, and a sum none round its first term. */
        private fun tidied(of: MathExpr): MathExpr = if (of is MathExpr.Fraction) MathExpr.Fraction(bare(of.over), bare(of.under)) else if (of is Sum && of.terms[0].sign == null && of.terms[0].body.let { it is MathExpr.Group && it.open == Bracket.ROUND && it.body is Sum })
            Sum(((of.terms[0].body as MathExpr.Group).body as Sum).terms + of.terms.drop(1)).takeIf { made -> made.terms.all { gauss(it.body) != null } } ?: of else of

        // -------------------------------------------------------------- equations

        fun polynomial(of: MathExpr.Relation): Pair<String, List<Gauss>>? {
            val name = (letters(of) - known.keys).singleOrNull() ?: return null
            val (a, b) = (coefficients(of.first!!, name) ?: return null) to (coefficients(of.links[0].body, name) ?: return null)
            return name to List(maxOf(a.size, b.size)) { (a.getOrNull(it) ?: ZERO) - (b.getOrNull(it) ?: ZERO) }.dropLastWhile { it.isZero }
        }

        private fun coefficients(of: MathExpr, x: String): List<Gauss>? = when {
            isLetter(of) -> MathPrinter.latex(of).let { name -> if (name == x) listOf(ZERO, ONE) else known[name]?.let(::listOf) }
            of is MathExpr.Number || of == ComplexMeaning.I -> literal(of)?.let(::listOf)
            of is MathExpr.Group && (of.open == Bracket.ROUND || of.open == Bracket.SQUARE) -> coefficients(of.body, x)
            of is Sum -> of.terms.fold(listOf(ZERO) as List<Gauss>?) { all, term ->
                val one = coefficients(term.body, x)
                if (all == null || one == null || term.sign != null && term.sign != Sum.Sign.PLUS && term.sign != Sum.Sign.MINUS) null
                else List(maxOf(all.size, one.size)) { (all.getOrNull(it) ?: ZERO).let { sum -> (one.getOrNull(it) ?: ZERO).let { more -> if (term.sign == Sum.Sign.MINUS) sum - more else sum + more } } }
            }
            of is MathExpr.Product -> if (of.factors.any { it.times == Times.DIVIDED || it.times == Times.COLON || it.times == Times.SLASH }) null else of.factors.fold(listOf(ONE) as List<Gauss>?) { all, it -> coefficients(it.body, x)?.let { one -> all?.let { a -> times(a, one) } } }
            of is MathExpr.Power -> (of.exponent as? MathExpr.Number)?.digits?.toIntOrNull()?.takeIf { it in 0..12 }?.let { up -> coefficients(of.base, x)?.let { base -> (0 until up).fold(listOf(ONE)) { all, _ -> times(all, base) } } }
            of is MathExpr.Fraction -> coefficients(of.under, x)?.singleOrNull()?.takeIf { !it.isZero }?.let { by -> coefficients(of.over, x)?.map { it / by } }
            else -> null
        }
        private fun times(a: List<Gauss>, b: List<Gauss>) = List(a.size + b.size - 1) { k -> a.indices.filter { k - it in b.indices }.fold(ZERO) { sum, i -> sum + a[i] * b[k - i] } }

        private fun equation(line: MathExpr.Relation): List<SolvedStep>? {
            val (key, all) = polynomial(line) ?: return ComplexFunctions.exponential(line)?.let { steps + it }
            val name = MathSolver.name(key)
            fun says(of: MathExpr, isExact: Boolean = true) = MathExpr.Relation(name, listOf(equal(of, isExact)))
            fun power(at: Int): MathExpr? = when (at) { 0 -> null; 1 -> name; else -> MathExpr.Power(name, number(at.toLong())) }
            fun term(of: Gauss, at: Int): Pair<Int, MathExpr> = if (of.isReal) of.re.sign to Polynomial.times(if (of.re.sign < 0) -of.re else of.re, power(at)) else
                of.written().let { written -> 1 to (power(at)?.let { MathExpr.Product(listOf(Factor(Times.NOTHING, grouped(written)), Factor(Times.NOTHING, it))) } ?: written) }
            fun side(from: Int) = Polynomial.sum(all.indices.reversed().filter { it >= from && !all[it].isZero }.flatMap { at -> if (at == 0 && !all[0].isReal && !all[0].re.isZero) listOf(term(Gauss(all[0].re), 0), all[0].im.sign to Polynomial.times(all[0].im.let { if (it.sign < 0) -it else it }, ComplexMeaning.I)) else if (at == 0 && !all[0].isReal) listOf(all[0].im.sign to Polynomial.times(all[0].im.let { if (it.sign < 0) -it else it }, ComplexMeaning.I)) else listOf(term(all[at], at)) })
            fun add(step: Step, line: MathExpr, by: MathExpr? = null) { if (!same(line, steps.last().line)) steps += SolvedStep(step, line, by) }
            val none = Gauss(Rational.ZERO)
            when {
                all.size > 3 && all.subList(1, all.size - 1).all { it.isZero } -> {
                    val value = (none - all[0]) / all.last()
                    add(Step.COLLECT, MathExpr.Relation(power(all.size - 1), listOf(equal(value.written()))))
                    return steps + if (value.isZero) listOf(SolvedStep(Step.RESULT, says(number(0)))) else ComplexFunctions.roots(name, value, all.size - 1)
                }
                all.size > 3 && all.all { it.isReal } -> return factored(name, all.map { it.re })?.let { found -> add(Step.TO_ZERO, MathExpr.Relation(side(0), listOf(equal(number(0))))); steps + found }
                all.size == 2 -> {
                    add(Step.COLLECT, MathExpr.Relation(side(1), listOf(equal((none - all[0]).written()))))
                    if (all[1] == ONE) return steps
                    val over = (none - all[0]).written()
                    val divided = MathExpr.Fraction(over, all[1].written())
                    steps += SolvedStep(Step.DIVIDE, says(divided), all[1].written())
                    val value = (none - all[0]) / all[1]
                    return if (same(divided, value.written())) steps else if (all[1].isReal || all[0].isZero) steps + SolvedStep(Step.RESULT, says(value.written())) else worked(divided, name)
                }
                all.size == 3 && all[1].isZero -> {
                    val square = (none - all[0]) / all[2]
                    add(Step.COLLECT, MathExpr.Relation(power(2), listOf(equal(square.written()))))
                    if (square.isZero) return steps + SolvedStep(Step.RESULT, says(number(0)))
                    val root = square.root()?.written() ?: if (square.isReal) Polynomial.sum(listOf(1 to withI(surd(if (square.re.sign < 0) -square.re else square.re) ?: return null, square.re.sign < 0))) else return steps + ComplexFunctions.roots(name, square, 2)
                    return steps + SolvedStep(Step.RESULT, says(double(null, root)))
                }
                all.size == 3 && all.all { it.isReal } -> {
                    add(Step.TO_ZERO, MathExpr.Relation(side(0), listOf(equal(number(0)))))
                    val (c, b, a) = all.map { it.re }
                    val d = discriminant(all).re
                    if (d.sign >= 0) return null
                    steps += SolvedStep(Step.DISCRIMINANT, MathExpr.Relation(MathExpr.Symbol("D"), listOf(equal(d.let { Polynomial.sum(listOf(it.sign to it.written())) }))))
                    val root = (-d).root(2)?.written() ?: surd(-d) ?: return null
                    val twice = a * Rational.of(2)
                    fun signed(it: Rational) = Polynomial.sum(listOf(it.sign to it.written()))
                    steps += SolvedStep(Step.FORMULA, says(MathExpr.Fraction(double(signed(-b), withI(root, true)), signed(twice))))
                    // Both parts over what is under them, where that comes out.
                    val exact = (-d).root(2)
                    if (exact != null) return steps + SolvedStep(Step.RESULT, says(double(signed(-b / twice), Polynomial.times((exact / twice).let { if (it.sign < 0) -it else it }, ComplexMeaning.I))))
                    val (outside, inside) = MathSolver.squareOut((-d).over)
                    val by = Rational.of(outside) / twice
                    val plain = if (by.sign < 0) -by else by
                    val last = MathExpr.Product(listOfNotNull(number(plain.over).takeIf { plain.over != 1L }, MathExpr.Root(number(inside)), ComplexMeaning.I).let { parts -> parts.mapIndexed { _, it -> Factor(Times.NOTHING, it) } })
                    val result = double(signed(-b / twice), if (plain.isWhole) last else MathExpr.Fraction(if (last.factors.size > 2) MathExpr.Product(last.factors.dropLast(1)) else last.factors[0].body, number(plain.under)).let { MathExpr.Product(listOf(Factor(Times.NOTHING, it), Factor(Times.NOTHING, ComplexMeaning.I))) })
                    return if (same((steps.last().line as MathExpr.Relation).links[0].body, result)) steps else steps + SolvedStep(Step.RESULT, says(result))
                }
                all.size == 3 -> {
                    add(Step.TO_ZERO, MathExpr.Relation(side(0), listOf(equal(number(0)))))
                    val d = discriminant(all)
                    steps += SolvedStep(Step.DISCRIMINANT, MathExpr.Relation(MathExpr.Symbol("D"), listOf(equal(d.written()))))
                    val root = d.root() ?: return null
                    val twice = all[2] * Gauss(Rational.of(2))
                    if (d.isZero) return steps + SolvedStep(Step.RESULT, says(((none - all[1]) / twice).written()))
                    steps += SolvedStep(Step.FORMULA, says(MathExpr.Fraction(double((none - all[1]).written(), root.written()), twice.written())))
                    val found = listOf((none - all[1] + root) / twice, (none - all[1] - root) / twice)
                    return steps + SolvedStep(Step.RESULT, MathExpr.Listing(found.mapIndexed { i, it -> MathExpr.Relation(MathExpr.Subscript(name, number(i + 1L)), listOf(equal(it.written()))) }))
                }
            }
            return null
        }

        /** By the roots that are fractions, until no more than a square is left. */
        private fun factored(name: MathExpr, all: List<Rational>): List<SolvedStep>? {
            val whole = Polynomial(all)
            val factors = MathSolver.factored(whole, name) ?: return null
            val (roots, rest) = whole.exactRoots()
            val found = roots.distinct().mapTo(ArrayList<MathExpr>()) { MathSolver.number(it) }
            if (rest.degree > 2) return null
            if (rest.degree > 0) {
                val equation = MathExpr.Relation(rest.written(name), listOf(equal(number(0))))
                val last = Run().solve(listOf(equation))?.last()?.line as? MathExpr.Relation ?: (MathSolver.solve(equation)?.lastOrNull { it.step == Step.RESULT }?.line ?: return null)
                val sides = (if (last is MathExpr.Listing) last.items else listOf(last)).map { (it as? MathExpr.Relation)?.links?.singleOrNull()?.body ?: return null }
                found += sides.flatMap(ComplexMeaning::choices)
            }
            return listOf(SolvedStep(Step.FACTOR, MathExpr.Relation(factors, listOf(equal(number(0))))), SolvedStep(Step.RESULT, MathSolver.list(found.mapIndexed { i, it -> MathExpr.Relation(if (found.size == 1) name else MathExpr.Subscript(name, number(i + 1L)), listOf(equal(it))) })))
        }

        private fun withI(of: MathExpr, isNeeded: Boolean): MathExpr = if (!isNeeded) of else if (of == number(1)) ComplexMeaning.I else MathExpr.Product(((of as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, of))) + Factor(Times.NOTHING, ComplexMeaning.I))
        private fun double(a: MathExpr?, b: MathExpr): MathExpr = Sum(((a as? Sum)?.terms ?: listOfNotNull(a?.let { Sum.Term(null, it) })).filter { it.body != number(0) } + Sum.Term(Sum.Sign.PLUS_MINUS, if (b is Sum && (b.terms.size > 1 || a != null)) grouped(b) else b))

        companion object {
            private const val MOST = 14
            private val ZERO = Gauss(Rational.ZERO)
            private val ONE = Gauss(Rational.ONE)
            fun discriminant(of: List<Gauss>) = of[1] * of[1] - Gauss(Rational.of(4)) * of[2] * of[0]
        }
    }
}
