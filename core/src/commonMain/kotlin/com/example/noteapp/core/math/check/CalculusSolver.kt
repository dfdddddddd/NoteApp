package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.check.Form.Companion.bracketed

/**
 * Works out slopes, integrals, limits and sums, a line for each step. Whatever it comes to is given to the
 * [WorkingChecker], and only what that calls right is shown.
 */
internal object CalculusSolver {
    /** Null for what it does not know how to work out. */
    fun solve(expr: MathExpr): List<SolvedStep>? = try {
        val (given, of) = ((expr as? MathExpr.Relation)?.links?.singleOrNull()?.takeIf { it.sign == Sign.EQUAL }?.body ?: expr).let { it to Meaning.reading(isRadian = true).of(it) }
        val steps = Work(of, given.has { it is MathExpr.Differential && it.partial }, (given as? MathExpr.Integral)?.more?.isNotEmpty() == true).steps()
        steps?.let { stood(SolvedStep(Step.GIVEN, given), it) }?.let { left -> listOf(SolvedStep(Step.GIVEN, expr)) + left }
    } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** Those the checker has nothing against, if the last is one of them. */
    private fun stood(given: SolvedStep, steps: List<SolvedStep>): List<SolvedStep>? {
        val lines = ArrayList<MathExpr?>()
        val of = ArrayList<SolvedStep?>()
        for (step in listOf(given) + steps) {
            step.by?.takeIf { step.step in NOTED }?.let { lines += it; of += null }
            lines += step.line
            of += step
        }
        val checks = WorkingChecker().check(lines)
        val good = of.zip(checks).filter { (step, check) -> step != null && step !== given && (check.verdict == Verdict.RIGHT || step.step == Step.WITHOUT_BOUNDS && check.verdict == Verdict.START) }.map { it.first!! }
        return good.takeIf { it.isNotEmpty() && it.last() === steps.last() }
    }

    private val NOTED = setOf(Step.SUBSTITUTE_FOR)

    private val ONE = Rational.ONE
    private fun rational(over: Long, under: Long = 1) = Rational.of(over, under)
    private fun equal(line: MathExpr, sign: Sign = Sign.EQUAL): MathExpr = MathExpr.Relation(null, listOf(Link(sign, line)))
    private fun equation(a: MathExpr, b: MathExpr) = MathExpr.Relation(a, listOf(Link(Sign.EQUAL, b)))
    private fun add(terms: List<MathExpr>): MathExpr = Sum(terms.flatMapIndexed { i, it ->
        if (it is Sum) it.terms.mapIndexed { j, term -> if (j == 0) Sum.Term(term.sign ?: if (i == 0) null else Sum.Sign.PLUS, term.body) else term } else listOf(Sum.Term(if (i == 0) null else Sum.Sign.PLUS, it))
    }).let { it.terms.singleOrNull()?.takeIf { term -> term.sign == null }?.body ?: it }
    private fun take(a: MathExpr, b: MathExpr): MathExpr = Sum(((a as? Sum)?.terms ?: listOf(Sum.Term(null, a))) + Sum.Term(Sum.Sign.MINUS, if (b is Sum) bracketed(b) else b))
    private fun times(vararg of: MathExpr): MathExpr = of.filter { it != MathExpr.Number("1") }.flatMap { if (it is MathExpr.Product && it.factors.none { one -> one.times == Times.DIVIDED || one.times == Times.COLON || one.times == Times.SLASH }) it.factors.map { one -> one.body } else listOf(it) }.let { all -> if (all.isEmpty()) MathExpr.Number("1") else all.singleOrNull() ?: MathExpr.Product(all.mapIndexed { i, it -> Factor(if (i > 0 && (all[i - 1] is MathExpr.FunctionCall || it is MathExpr.Number || it is MathExpr.Fraction)) Times.DOT else Times.NOTHING, if (it is Sum) bracketed(it) else it) }) }
    private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)
    private fun one(name: String) = MathSolver.name(name)

    private class Work(val of: Calc, /** Written with the round d. */ private val isPartial: Boolean = false, /** With one sign for several. */ private val isSeveral: Boolean = false) {
        private val steps = ArrayList<SolvedStep>()
        private fun add(step: Step, line: MathExpr, by: MathExpr? = null, sign: Sign = Sign.EQUAL) {
            if (steps.lastOrNull()?.line?.let { same(it, equal(line, sign)) } != true) steps += SolvedStep(step, equal(line, sign), by)
        }

        fun steps(): List<SolvedStep>? {
            when (of) {
                is Calc.Derived -> derived(of)
                is Calc.Indefinite -> integral(of)
                is Calc.Definite -> area(of)
                is Calc.Between -> between(of.of, of.by, of)
                is Calc.Limit -> limit(of)
                is Calc.Series -> series(of)
                else -> rest(of)
            }
            return steps.takeIf { it.isNotEmpty() }
        }

        // ---------------------------------------------------------------------- slopes

        private fun marked(of: MathExpr, x: String, isAlone: Boolean): MathExpr {
            val group = if (of is MathExpr.Group && of.open == Bracket.ROUND) of else MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND)
            return if (isAlone) MathExpr.Postfix(group, MathExpr.Postfix.Sign.PRIME)
            else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Fraction(MathExpr.Differential(null, partial = isPartial), MathExpr.Differential(one(x), partial = isPartial))), Factor(Times.NOTHING, group)))
        }

        private fun derived(of: Calc.Derived) {
            var body = of.of
            val along = arrayListOf(of.by)
            while (body is Calc.Derived) { along += body.by; body = body.of }
            var now = body
            val isAlone = !isPartial && body.vars.size == 1
            for (left in along.lastIndex downTo 0) {
                val by = along[left]
                fun outside(line: MathExpr) = along.take(left).foldRight(line) { it, all -> marked(all, it, isAlone) }
                if (by !in now.vars && now.vars.isNotEmpty() && !isPartial) throw Unclear()
                rule(now, by)?.let { (step, line) -> add(step, outside(line)) }
                val slope = Form.of(now).slope(by).let { all -> all.parted().let { (over, under) -> if (under != Form.ONE && over.polynomial(by) != null) over.expanded() / under else all } }
                val written = slope.written()
                add(Step.DERIVE, outside(written))
                if (left == 0) cancelled(slope, by)?.let { add(Step.CANCEL, it) } ?: factored(slope, by)?.takeIf { !same(it, written) }?.let { add(Step.FACTOR, it) }
                now = Meaning.reading(isRadian = true).of(written)
            }
        }

        /** The rule that is to be used first, and what it makes of [of]. Null when it is a matter of the table alone. */
        private fun rule(of: Calc, x: String): Pair<Step, MathExpr>? {
            fun written(part: Calc) = Form.of(part).written()
            fun prime(part: Calc) = marked(written(part), x, part.vars.size == 1)
            fun number(part: Calc) = x !in part.vars
            return when (of) {
                is Calc.Add -> {
                    val parts = of.terms.filter { !number(it) }
                    if (parts.size < 2 || parts.all { rule(it, x) == null }) null
                    else Step.SUM_RULE to add(parts.map { prime(it) })
                }
                is Calc.Mul -> if (number(of.a)) rule(of.b, x)?.let { (step, line) -> step to times(written(of.a), line) } else if (number(of.b)) rule(of.a, x)?.let { (step, line) -> step to times(written(of.b), line) }
                    else if (Form.of(of).polynomial(x) != null && Form.of(of).terms.size == 1) null
                    else Step.PRODUCT_RULE to add(listOf(times(prime(of.a), written(of.b)), times(written(of.a), prime(of.b))))
                is Calc.Div -> if (number(of.b)) rule(of.a, x)?.let { (step, line) -> step to MathExpr.Fraction(line, written(of.b)) } else if (number(of.a) || Form.of(of).terms.all { term -> term.of.size <= 1 }) null
                    else Step.QUOTIENT_RULE to MathExpr.Fraction(take(times(prime(of.a), written(of.b)), times(written(of.a), prime(of.b))), Form.of(of.b).let { if (it.terms.size == 1) it.power(rational(2)).written() else MathExpr.Power(bracketed(it.written()), MathExpr.Number("2")) })
                is Calc.Pow -> when {
                    !number(of.a) && !number(of.b) -> null
                    number(of.b) -> if (of.a is Calc.Var) null else Form.of(of.b).let { up -> Step.CHAIN_RULE to times((up * Form.raised(Form.of(of.a), up - Form.ONE)).written(), prime(of.a)) }
                    else -> if (of.b is Calc.Var) null else Step.CHAIN_RULE to times((Form.of(of).let { if (of.a.let { base -> base is Calc.Fixed }) it else it * Form.function("ln", Form.of(of.a)) }).written(), prime(of.b))
                }
                is Calc.Root -> if (of.a is Calc.Var || of.degree != 2) null else Step.CHAIN_RULE to times((Form.of(of).power(rational(-1)) * rational(1, 2)).written(), prime(of.a))
                is Calc.Fn -> if (of.a is Calc.Var || of.name == null) null else {
                    val slope = Form.function(of.name, Form.letter(HELPER)).slope(HELPER).with(HELPER, Form.of(of.a))
                    Step.CHAIN_RULE to times(slope.written(), prime(of.a))
                }
                else -> null
            }
        }

        /** Without what a polynomial above and one below the line have in common. */
        private fun cancelled(of: Form, x: String): MathExpr? {
            val (a, b) = of.parted().let { (over, under) -> (over.polynomial(x) ?: return null) to (under.polynomial(x) ?: return null) }
            val shared = a.common(b).takeIf { it.degree > 0 } ?: return null
            val (over, by) = a.dividedBy(shared).first.tidied()
            val (under, size) = b.dividedBy(shared).first.tidied()
            val left = (size / by).let { if (it.sign < 0) -it else it }
            val name = one(x)
            fun written(all: Polynomial, number: Long) = (all * rational(number)).let { MathSolver.factored(it, name) ?: it.written(name) }
            val all = if (under.degree == 0 && left.under * under.lead.over == 1L) written(over, left.over) else MathExpr.Fraction(written(over, left.over), written(under, left.under))
            return if ((size / by).sign < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, if (all is Sum) bracketed(all) else all))) else all
        }

        /** With what is in every term before the bracket. */
        private fun factored(of: Form, x: String): MathExpr? {
            of.polynomial(x)?.let { return null }
            val (above, below) = of.parted()
            if (above.terms.size < 2) return null
            var shared = above.terms[0].of.keys.filter { atom -> above.terms.all { atom in it.of } }.associateWith { atom -> above.terms.minOf { it.of.getValue(atom) } }.let { Term(ONE, it).form() }
            // e^x and e^(2x) have none in common that one would look for.
            if (shared == Form.ONE) return null
            val content = above.terms.map { it.by }.takeIf { all -> all.all { it.isWhole } }?.fold(0L) { all, it -> Rational.common(all, it.over) }?.let { if (it < 0) -it else it } ?: 1L
            if (content > 1) shared *= rational(content)
            val left = (above / shared).written()
            return times(shared.written(), bracketed(left)).let { if (below == Form.ONE) it else MathExpr.Fraction(it, below.written()) }
        }

        // ------------------------------------------------------------------- integrals

        private fun integral(of: Calc.Indefinite) {
            val x = (of.by as? Calc.Var)?.name ?: throw Unclear()
            val constant = one(if ("C" in of.vars) "K" else "C")
            val way = Integrals(of.vars).integrate(Form.of(of.body), x) ?: throw Unclear()
            for (step in way.steps) add(step.step, if (step.isWhole) step.line.let { add(listOf(it, constant)) } else step.line, step.by)
            add(if (way.steps.any { it.isWhole }) Step.SUBSTITUTE_BACK else Step.INTEGRATE, add(listOf(way.of.written(), constant)))
        }

        private fun value(): Measured = of.at(emptyMap()).also { if (it.value.isNaN()) throw Unclear() }

        private fun area(of: Calc.Definite) {
            // Between the bounds it may well have no value: that is seen before anything else is said.
            val isNumber = of.vars.isEmpty()
            if (isNumber) value()
            if (of.body.any { it is Calc.Definite }) return inside(of)
            val way = try { Integrals(of.vars + of.body.vars).integrate(Form.of(of.body), of.by) } catch (_: Unclear) { null }
            if (way == null) return found()
            if (way.steps.isNotEmpty()) {
                val constant = one("C")
                steps += SolvedStep(Step.WITHOUT_BOUNDS, integral(Form.of(of.body), of.by))
                for (step in way.steps) add(step.step, if (step.isWhole) add(listOf(step.line, constant)) else step.line, step.by)
                add(if (way.steps.any { it.isWhole }) Step.SUBSTITUTE_BACK else Step.INTEGRATE, add(listOf(way.of.written(), constant)))
                val group = bounded(way.of.written(), of.from, of.to)
                // From here on it is about the area again.
                steps += SolvedStep(Step.WITH_BOUNDS, equation(MathExpr.Integral(MathExpr.Integral.Sign.ONE, edge(of.from), edge(of.to), Form.of(of.body).written(), MathExpr.Differential(one(of.by))), group))
            } else add(Step.INTEGRATE, bounded(way.of.written(), of.from, of.to))
            values(way.of, of.by, of.from, of.to)
        }

        /** The inner integral first, and the outer one of what comes of it. */
        private fun inside(of: Calc.Definite) {
            fun around(all: Calc.Definite, line: MathExpr) = MathExpr.Integral(MathExpr.Integral.Sign.ONE, edge(all.from), edge(all.to), line.takeIf { it != MathExpr.Number("1") }?.let { if (it is Sum) bracketed(it) else it }, MathExpr.Differential(one(all.by)))
            fun iterated(all: Calc): MathExpr = if (all is Calc.Definite) around(all, iterated(all.body)) else Form.of(all).written()
            if (isSeveral) add(Step.ONE_BY_ONE, iterated(of))
            fun worked(all: Calc, wrap: (MathExpr) -> MathExpr): Form = when (all) {
                is Calc.Definite -> {
                    val body = worked(all.body) { wrap(around(all, it)) }
                    val curve = Integrals(of.vars + of.body.vars + body.terms.flatMap { term -> term.of.keys.filterIsInstance<Atom.Letter>().map { it.name } }).integrate(body, all.by)?.of ?: throw Unclear()
                    fun at(edge: MathExpr) = MathExpr.Relation(one(all.by), listOf(Link(Sign.EQUAL, edge)))
                    add(Step.INNER, wrap(MathExpr.Power(MathExpr.Subscript(MathExpr.Group(Bracket.SQUARE, curve.written(), Bracket.SQUARE), at(edge(all.from))), at(edge(all.to)))))
                    val (high, low) = curve.with(all.by, Form.of(all.to)) to curve.with(all.by, Form.of(all.from))
                    if (!low.isZero) add(Step.BOUNDS, wrap(take(high.written(), if (low.terms[0].by.sign < 0) MathExpr.Group(Bracket.ROUND, low.written(), Bracket.ROUND) else low.written())))
                    (high - low).also { add(Step.SIMPLIFY, wrap(it.written())) }
                }
                // What does not change with the inner letter may stand before its integral.
                is Calc.Mul -> if (all.a.any { it is Calc.Definite } == all.b.any { it is Calc.Definite }) { if (all.isTask) throw Unclear() else Form.of(all) } else {
                    val (plain, task) = if (all.a.isTask) all.b to all.a else all.a to all.b
                    val before = Form.of(plain)
                    before * worked(task) { wrap(times(before.written(), it)) }
                }
                else -> if (all.isTask) throw Unclear() else Form.of(all)
            }
            val body = try { worked(of.body) { around(of, it) } } catch (thrown: Unclear) { if (of.vars.isEmpty()) { steps.clear(); return found() } else throw thrown }
            val inner = Work(Calc.Definite(Meaning.reading(isRadian = true).of(body.written()), of.by, of.from, of.to))
            steps += inner.steps().orEmpty()
        }

        private fun edge(of: Calc): MathExpr = if (of is Calc.Infinite) MathExpr.Symbol("infty").let { if (of.sign < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, it))) else it } else Form.of(of).written()
        private fun bounded(of: MathExpr, from: Calc, to: Calc): MathExpr = MathExpr.Power(MathExpr.Subscript(MathExpr.Group(Bracket.SQUARE, of, Bracket.SQUARE), edge(from)), edge(to))

        private fun between(body: Calc, x: String, of: Calc.Between) = values(Form.of(body), x, of.from, of.to)

        /** Both bounds put in, and what that comes to. */
        private fun values(curve: Form, x: String, from: Calc, to: Calc) {
            val (high, low) = try { curve.with(x, Form.of(to)) to curve.with(x, Form.of(from)) } catch (_: Unclear) { return found() } catch (_: OutOfReach) { return found() } catch (_: ArithmeticException) { return found() }
            val written = low.written()
            add(Step.BOUNDS, take(high.written(), if (low.terms.firstOrNull()?.by?.let { it.sign < 0 } == true) MathExpr.Group(Bracket.ROUND, written, Bracket.ROUND) else written))
            val result = high - low
            add(Step.RESULT, result.written())
            if (of.vars.isEmpty() && result.number == null) add(Step.ABOUT, Comparison.decimal(value()), sign = Sign.ABOUT)
        }

        /** By numbers alone, where there is no other way to it. */
        private fun found() {
            if (of.vars.isNotEmpty()) throw Unclear()
            val value = value()
            if (value.value.isInfinite()) add(Step.RESULT, MathExpr.Symbol("infty").let { if (value.value < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, it))) else it })
            else written(value).let { (line, isAll) -> if (isAll) add(Step.RESULT, line) else add(Step.NUMERICALLY, line, sign = Sign.ABOUT) }
        }

        /** As a fraction, or one times pi, e or a root of a small number, when it is that. */
        private fun written(value: Measured): Pair<MathExpr, Boolean> {
            val nice = Comparison.nice(value)
            if (nice != null && nice.under <= 60) return Form.number(nice).written() to true
            val half = rational(1, 2)
            for (other in listOf(Form.PI_, Form.PI_.power(half), Form.PI_ * Form.PI_, Form.raised(null, Form.ONE), Form.raised(null, -Form.ONE), Form.raised(null, Form.number(2)), Form.number(2).power(half), Form.number(3).power(half), Form.function("ln", Form.number(2)), Form.function("ln", Form.number(3)))) {
                val size = Meaning.reading(isRadian = true).of(other.written()).at(emptyMap())
                val part = Measured(value.value / size.value, (value.off + 1e-15 * kotlin.math.abs(value.value)) / size.value)
                Comparison.nice(part)?.takeIf { it.under <= 24 && it.over in -60..60 && !it.isZero && part.off < 1e-6 }?.let { return (other * it).written() to true }
            }
            return Comparison.decimal(value) to false
        }

        // ---------------------------------------------------------------------- limits

        private fun limited(of: Calc.Limit, body: MathExpr): MathExpr {
            val to = edge(of.to).let { if (of.side == 0) it else MathExpr.Postfix(it, if (of.side > 0) MathExpr.Postfix.Sign.FROM_ABOVE else MathExpr.Postfix.Sign.FROM_BELOW) }
            return MathExpr.Large(MathExpr.Large.Sign.LIMIT, MathExpr.Relation(one(of.by), listOf(Link(Sign.TO, to))), null, if (body is Sum) bracketed(body) else body)
        }

        private fun limit(of: Calc.Limit) {
            val x = of.by
            if (of.vars.isEmpty()) value()
            var form = Form.of(of.body)
            var fraction = (of.body as? Calc.Div)?.let { Form.of(it.a) to Form.of(it.b) }
            fun isThere(): Boolean = try {
                val result = if (!form.has(x)) form else if (of.to is Calc.Infinite) null else form.with(x, Form.of(of.to))
                if (result == null) false else { add(Step.PUT_IN, result.written()); true }
            } catch (_: OutOfReach) { false } catch (_: Unclear) { false } catch (_: ArithmeticException) { false }
            // Put in at once, unless both are nothing there.
            if (isThere()) return
            // `((x + h)^2 - x^2) / h` needs its brackets multiplied out.
            val plain = form.expanded()
            if (plain != form && !(plain.parted().second.has(x))) { form = plain; add(Step.SIMPLIFY, limited(of, form.written())); if (isThere()) return }
            val (over, under) = form.parted().let { (a, b) -> a.polynomial(x) to b.polynomial(x) }
            if (over != null && under != null && under.degree > 0) {
                if (of.to is Calc.Infinite) {
                    val high = under.degree
                    fun divided(all: Polynomial): MathExpr = Polynomial.sum(all.coefficients.indices.reversed().filter { !all[it].isZero }.map { up -> all[up].sign to (Form.letter(x).power(rational((up - high).toLong())) * all[up].let { if (it.sign < 0) -it else it }).written() })
                    add(Step.DIVIDE_BY_HIGHEST, limited(of, MathExpr.Fraction(divided(over), divided(under))), Form.letter(x).power(rational(high.toLong())).written())
                    return found()
                }
                val shared = over.common(under)
                if (shared.degree > 0) {
                    val (a, b) = over.dividedBy(shared).first to under.dividedBy(shared).first
                    val name = one(x)
                    MathSolver.factored(over, name)?.let { top -> add(Step.FACTOR, limited(of, MathExpr.Fraction(top, MathSolver.factored(under, name) ?: under.written(name)))) }
                    val left = a.written(name).let { top -> if (b.degree == 0) (a * b.lead.inverse()).written(name) else MathExpr.Fraction(top, b.written(name)) }
                    add(Step.CANCEL, limited(of, left))
                    form = Form.of(Meaning.reading(isRadian = true).of(left))
                    if (isThere()) return
                }
                return found()
            }
            if (fraction == null) fraction = form.parted().takeIf { it.second != Form.ONE }
            repeat(4) {
                val (a, b) = fraction ?: return found()
                fun end(of: Form): Double = try { Numerics.limit(this.of.let { it as Calc.Limit }.to.at(emptyMap()), of_(), false) { at -> Meaning.reading(isRadian = true).of(of.written()).at(mapOf(x to at)) }.value } catch (_: Unclear) { Double.NaN } catch (_: OutOfReach) { Double.NaN }
                val (top, bottom) = end(a) to end(b)
                val isOpen = kotlin.math.abs(top) < 1e-7 && kotlin.math.abs(bottom) < 1e-7 || top.isInfinite() && bottom.isInfinite()
                if (!isOpen) return found()
                val (up, down) = a.slope(x) to b.slope(x)
                val line = limited(of, if (down == Form.ONE) up.written() else MathExpr.Fraction(up.written(), down.written()))
                // No one would go on by hand from there.
                if (MathPrinter.latex(line).length > LONGEST) return found()
                add(Step.L_HOPITAL, line)
                form = up / down
                if (isThere()) return
                fraction = form.parted().let { if (it.second.has(x)) it else up to down }
            }
            found()
        }
        private fun of_() = (of as Calc.Limit).side

        // ------------------------------------------------------------------------ sums

        private fun series(of: Calc.Series) {
            val (from, to) = of.from.number() to of.to.number()
            if (from != null && to != null && from.isWhole && to.isWhole) {
                val count = to.over - from.over + 1
                if (count in 2..12) {
                    val terms = (from.over..to.over).map { k -> Form.of(of.body).with(of.by, Form.number(rational(k))) }
                    val written = terms.map { it.written() }
                    if (of.isProduct) add(Step.ADD_UP, MathExpr.Product(written.mapIndexed { i, it -> Factor(if (i == 0) Times.NOTHING else Times.DOT, if (it is Sum) bracketed(it) else it) }))
                    else add(Step.ADD_UP, add(written))
                    val result = if (of.isProduct) terms.reduce(Form::times) else Form.sum(terms)
                    add(Step.RESULT, result.written())
                    if (of.vars.isEmpty() && result.number?.isWhole != true) add(Step.ABOUT, Comparison.decimal(value()), sign = Sign.ABOUT)
                    return
                }
                if (of.vars.isEmpty()) { of.number()?.let { return add(Step.RESULT, Form.number(it).written()) } }
                return found()
            }
            // Of a polynomial it is one that is higher by one: so many values tell which.
            val n = (of.to as? Calc.Var)?.name
            val degree = try { Form.of(of.body).polynomial(of.by)?.degree } catch (_: Unclear) { null }
            if (n != null && from != null && from.isWhole && degree != null && !of.isProduct && degree <= 6) {
                val points = (0..degree + 1).map { rational(from.over + it) }
                var sum = Rational.ZERO
                val values = points.map { k -> sum += of.body.number(mapOf(of.by to k)) ?: throw Unclear(); sum }
                var all = Polynomial.ZERO
                for ((i, at) in points.withIndex()) {
                    var part = Polynomial.of(values[i])
                    for (other in points) if (other != at) part = part * (Polynomial.UNKNOWN - Polynomial.of(other)) * (at - other).inverse()
                    all += part
                }
                val (whole, by) = all.tidied()
                val name = one(n)
                val factored = by.inverse()
                val top = MathSolver.factored(whole * rational(factored.over), name) ?: (whole * rational(factored.over)).written(name)
                add(Step.SUM_FORMULA, if (factored.under == 1L) top else MathExpr.Fraction(top, MathExpr.Number("${factored.under}")))
                return
            }
            // `1 + q + q^2 + ...`
            val term = try { Form.of(of.body).terms.singleOrNull() } catch (_: Unclear) { null }
            val raised = term?.of?.keys?.singleOrNull { it.has(of.by) } as? Atom.Raised
            if (n != null && from != null && !of.isProduct && raised?.base != null && !raised.base.has(of.by) && raised.up.slope(of.by).number != null) {
                val ratio = Form.raised(raised.base, raised.up.slope(of.by))
                val start = raised.up.with(of.by, Form.ZERO)
                val rest = Term(term.by, term.of - raised).form() * Form.raised(raised.base, start + raised.up.slope(of.by) * from)
                val count = Form.letter(n) + Form.number(Rational.ONE - from)
                val high = Form.raised(ratio, count)
                val isFalling = ratio.number?.let { it < Rational.ONE } == true
                val sum = if (isFalling) high.written().let { take(MathExpr.Number("1"), it) } to (Form.ONE - ratio) else take(high.written(), MathExpr.Number("1")) to (ratio - Form.ONE)
                return add(Step.SUM_FORMULA, times(rest.written(), if (sum.second == Form.ONE) sum.first else MathExpr.Fraction(sum.first, sum.second.written())))
            }
            found()
        }

        // -------------------------------------------------------------------------- others

        /** `x e^x - int e^x dx`: whatever is still to be worked out in it. */
        private fun rest(of: Calc) {
            if (!of.isTask) throw Unclear()
            fun worked(part: Calc): Form = if (!part.isTask) Form.of(part) else when (part) {
                is Calc.Add -> Form.sum(part.terms.map(::worked))
                is Calc.Mul -> worked(part.a) * worked(part.b)
                is Calc.Div -> worked(part.a) / worked(part.b)
                is Calc.Derived -> Form.of(part)
                is Calc.Indefinite -> Integrals(of.vars).integrate(Form.of(part.body), (part.by as? Calc.Var)?.name ?: throw Unclear())?.of ?: throw Unclear()
                is Calc.Between -> Form.of(part.of).let { it.with(part.by, Form.of(part.to)) - it.with(part.by, Form.of(part.from)) }
                is Calc.Definite -> (Integrals(part.vars + part.body.vars).integrate(Form.of(part.body), part.by)?.of ?: throw Unclear()).let { it.with(part.by, Form.of(part.to)) - it.with(part.by, Form.of(part.from)) }
                else -> throw Unclear()
            }
            val result = try { worked(of) } catch (thrown: Unclear) { if (of.vars.isEmpty() && !of.hasIndefinite) return found() else throw thrown }
            val written = result.written()
            if (of.hasIndefinite) return add(Step.INTEGRATE, add(listOf(written, one(if ("C" in of.vars) "K" else "C"))))
            add(if (of.any { it is Calc.Derived }) Step.DERIVE else Step.RESULT, written)
            if (of.vars.isEmpty() && result.number == null) add(Step.ABOUT, Comparison.decimal(value()), sign = Sign.ABOUT)
        }
    }

    fun integral(of: Form, x: String): MathExpr = MathExpr.Integral(MathExpr.Integral.Sign.ONE, null, null, of.written().let { if (it is Sum) bracketed(it) else it }.takeIf { of != Form.ONE }, MathExpr.Differential(MathSolver.name(x)))

    private const val HELPER = "w"
    private const val LONGEST = 90
}
