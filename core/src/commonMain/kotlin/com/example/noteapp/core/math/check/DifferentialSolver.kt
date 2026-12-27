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
import com.example.noteapp.core.math.check.Form.Companion.bracketed

/**
 * Solves differential equations, a line for each step: those that can be separated, those of the first order with y to the first power,
 * and those of the second with numbers before y. What the checker has something against is not shown.
 */
internal object DifferentialSolver {
    /** Null for what it does not know how to solve. [lines] is the equation, and values of the solution. */
    fun solve(lines: List<MathExpr>): List<SolvedStep>? = try {
        Slopes.find(lines, isAlone = true)?.let { Run(it, lines).solve() }?.takeIf { steps -> WorkingChecker().check(steps.map { it.line }).none { it.verdict == Verdict.WRONG || it.verdict == Verdict.UNCLEAR } }
    } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** The equation in [lines], and the values that are given. */
    fun problem(lines: List<MathExpr>): List<MathExpr> {
        val slopes = Slopes.find(lines, isAlone = true) ?: return emptyList()
        val all = lines.flatMap { if (it is MathExpr.Listing) it.items else listOf(it) }
        fun isValue(line: MathExpr) = line is MathExpr.Relation && slopes.called(line.first) != null && line.links.size == 1 && try { slopes.of(line.links[0].body).vars.isEmpty() } catch (_: Unclear) { false }
        return listOfNotNull(all.firstOrNull { line -> !isValue(line) && line.has { (slopes.order(it) ?: 0) > 0 } }) + all.filter(::isValue)
    }

    fun isWorkedOut(lines: List<MathExpr>, checks: List<LineCheck>): Boolean {
        val slopes = Slopes.find(lines, isAlone = true) ?: return false
        val last = lines.last() as? MathExpr.Relation ?: return false
        return checks.none { it.verdict == Verdict.WRONG } && checks.last().verdict == Verdict.RIGHT && slopes.bare(last.first) == slopes.function && !last.links.last().body.has { it is MathExpr.Integral || slopes.order(it) != null } &&
            (problem(lines).size == 1 || solve(problem(lines))?.last()?.line?.let { constants(it) == constants(last) } != false)
    }
    private fun constants(line: MathExpr): Set<String> = HashSet<String>().also { all -> line.has { if (it is MathExpr.Symbol && it.name in setOf("C", "K", "D") || it is MathExpr.Subscript) all += MathPrinter.latex(it); false } }

    private val ONE = Rational.ONE
    private fun number(of: Long) = Form.number(Rational.of(of))
    private fun equation(a: MathExpr, b: MathExpr) = MathExpr.Relation(a, listOf(Link(Sign.EQUAL, b)))
    private fun plus(a: MathExpr, b: MathExpr): MathExpr = Sum(((a as? Sum)?.terms ?: listOf(Sum.Term(null, a))) + ((b as? Sum)?.terms ?: listOf(Sum.Term(null, b))).mapIndexed { i, it -> if (i == 0) Sum.Term(it.sign ?: Sum.Sign.PLUS, it.body) else it })
    private fun product(vararg of: MathExpr): MathExpr {
        // A minus goes before all of it.
        (of[0] as? Sum)?.terms?.singleOrNull()?.takeIf { it.sign == Sum.Sign.MINUS }?.let { return Sum(listOf(Sum.Term(Sum.Sign.MINUS, product(it.body, *of.drop(1).toTypedArray())))) }
        return of.filter { it != MathExpr.Number("1") }.flatMap { if (it is MathExpr.Product && it.factors.all { one -> one.times == Times.NOTHING }) it.factors else listOf(Factor(Times.NOTHING, if (it is MathExpr.Fraction) it else bracketed(it))) }.let { it.singleOrNull()?.body ?: MathExpr.Product(it) }
    }
    private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)

    private class Run(val slopes: Slopes, val lines: List<MathExpr>) {
        private val x = slopes.x
        private val y = slopes.y
        private val task = lines.first { line -> slopes.called((line as? MathExpr.Relation)?.first) == null } as MathExpr.Relation
        private val of = SlopeEquation(slopes, 0, task)
        /** `y(1) = 2`: which slope, where, and what it is. */
        private val values = (lines - task).map { line -> (line as MathExpr.Relation).let { slopes.called(it.first)!!.let { (order, at) -> Triple(order, form(at), form(it.links[0].body)) } } }
        private val steps = (listOf<MathExpr>(task) + (lines - task)).mapTo(ArrayList()) { SolvedStep(Step.GIVEN, it) }
        private val taken = of.difference.vars
        private val function = slopes.function
        private fun letter(name: String) = MathSolver.name(name)
        private val c = if ("C" in taken) "K" else "C"
        private val k = if ("C" in taken) "C" else "K"

        private fun form(of: MathExpr) = Form.of(slopes.of(of))
        private fun add(step: Step, line: MathExpr, by: MathExpr? = null) { if (!same(steps.last().line, line) && !(step != Step.RESULT && same(task, line))) steps += SolvedStep(step, line, by) }
        private fun found(of: MathExpr) = equation(function, of)
        /** With the constant behind it. */
        private fun open(of: Form, name: String = c) = if (of.isZero) letter(name) else plus(of.written(), letter(name))
        private fun integral(of: Form, by: String): Form = Integrals(taken).integrate(of, by)?.of ?: throw Unclear()

        /** As it was written in the equation. */
        private fun slope(order: Int): MathExpr {
            var written: MathExpr? = null
            fun look(expr: MathExpr) { if (slopes.order(expr) == order && written == null) written = expr else expr.parts.forEach(::look) }
            look(task)
            return written ?: (1..order).fold(function as MathExpr) { all, _ -> Postfix(all, Postfix.Sign.PRIME) }
        }

        fun solve(): List<SolvedStep>? {
            if (values.isNotEmpty() && values.size != of.order || values.any { it.first >= of.order }) return null
            if (of.order == 2) second() else if (of.order == 1) first() else return null
            return steps
        }

        /** What the highest slope is. */
        private fun highest(): Form {
            val all = Form.of(of.difference)
            fun at(p: Long) = all.with(slopes.name(of.order), number(p)).expanded()
            val rest = at(0)
            val by = (at(1) - rest).expanded()
            if (by.isZero || !(at(2) - rest - by * Rational.of(2)).expanded().isZero) throw Unclear()
            return (-rest / by).expanded()
        }

        /** `e` to [up], where `e^(2 ln x)` is `x^2`. */
        private fun exponential(up: Form): Form = up.expanded().terms.fold(Form.ONE) { all, term ->
            val ln = term.of.entries.singleOrNull()?.takeIf { (it.key as? Atom.Of)?.name == "ln" && it.value == ONE }?.key as? Atom.Of
            // Which sign it has goes into the constant.
            val inside = ln?.of?.let { of -> (of.terms.singleOrNull()?.of?.entries?.singleOrNull()?.key as? Atom.Of)?.takeIf { it.name == "abs" && of.terms[0].by == ONE }?.of ?: of }
            all * if (inside != null) inside.power(term.by) else Form.raised(null, Form.of(listOf(term)))
        }

        // ------------------------------------------------------------------------- the first order

        private fun first() {
            val f = highest()
            if (!f.has(y)) {
                add(Step.REARRANGE, equation(slope(1), f.written()))
                add(Step.INTEGRATE_BOTH, found(CalculusSolver.integral(f, x)))
                val general = integral(f, x)
                add(Step.INTEGRATE, found(plus(general.written(), letter(c))))
                return values.singleOrNull()?.let { (_, at, value) -> linear(general, Form.ONE, c, at, value) } ?: Unit
            }
            val rest = try { f.with(y, Form.ZERO).expanded() } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }
            val by = rest?.let { (f.with(y, Form.ONE) - it).expanded() }
            if (by != null && !by.has(y) && (f - rest - by * Form.letter(y)).expanded().isZero) return if (rest.isZero) separated(by, Form.letter(y)) else withFactor(by, rest)
            val (g, h) = parted(f) ?: throw Unclear()
            val number = h.terms.first().by
            separated(g * number, h * number.inverse())
        }

        /** g(x) and h(y) with [f] = g h. */
        private fun parted(f: Form): Pair<Form, Form>? {
            f.terms.singleOrNull()?.let { term ->
                // `e^(x + y)`
                val both = term.of.entries.singleOrNull { it.key.has(x) && it.key.has(y) }
                if (both != null) {
                    val up = (both.key as? Atom.Raised)?.takeIf { it.base == null }?.up?.times(both.value)?.expanded() ?: return null
                    if (up.terms.any { it.has(x) && it.has(y) }) return null
                    val rest = parted(Form.of(listOf(Term(term.by, term.of - both.key)))) ?: return null
                    val (ofY, ofX) = up.terms.partition { it.has(y) }
                    return rest.first * Form.raised(null, Form.of(ofX)) to rest.second * Form.raised(null, Form.of(ofY))
                }
                return Form.of(listOf(Term(term.by, term.of.filterKeys { !it.has(y) }))) to Form.of(listOf(Term(ONE, term.of.filterKeys { it.has(y) })))
            }
            if (!f.has(x)) return Form.ONE to f
            for (b in TRIED) for (a in TRIED) {
                fun value(of: () -> Form) = try { of().expanded().takeIf { !it.isZero } } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }
                val g = value { f.with(y, number(b)) } ?: continue
                val under = value { g.with(x, number(a)) } ?: continue
                val h = value { f.with(x, number(a)) / under } ?: continue
                if ((g * h - f).expanded().isZero) return g to h
            }
            return null
        }

        /** `h^-1 dy` */
        private fun with(of: Form, by: MathExpr): MathExpr {
            val (over, under) = of.parted()
            val d = MathExpr.Differential(by)
            return if (under == Form.ONE) product(over.written(), d) else if (over == Form.ONE) MathExpr.Fraction(d, under.written()) else product(of.written(), d)
        }

        private fun separated(g: Form, h: Form) {
            val under = h.power(-ONE)
            add(Step.SEPARATE, equation(with(under, function), with(g, slopes.along)))
            add(Step.INTEGRATE_BOTH, equation(CalculusSolver.integral(under, y), CalculusSolver.integral(g, x)))
            val (left, right) = integral(under, y) to integral(g, x)
            add(Step.INTEGRATE, equation(left.written(), plus(right.written(), letter(c))))
            val value = values.singleOrNull()
            val term = left.terms.singleOrNull()
            val (atom, up) = term?.of?.entries?.singleOrNull()?.toPair() ?: (null to ONE)
            val inside = (atom as? Atom.Of)?.of?.takeIf { up == ONE }
            val logarithm = inside?.takeIf { atom.name == "ln" }?.let { (it.terms.singleOrNull()?.of?.keys?.singleOrNull() as? Atom.Of)?.takeIf { of -> of.name == "abs" }?.of ?: it }
            if (logarithm != null) {
                val a = (logarithm.with(y, Form.ONE) - logarithm.with(y, Form.ZERO)).expanded()
                val b = logarithm.with(y, Form.ZERO)
                if (!a.has(y) && (logarithm - a * Form.letter(y) - b).expanded().isZero) {
                    val by = exponential(right * (term?.by ?: ONE).inverse()) / a
                    val rest = -b / a
                    add(Step.EXPONENTIAL, found(general(rest, by, k)), null)
                    return value?.let { (_, at, value) -> linear(rest, by, k, at, value) } ?: Unit
                }
            }
            // It is found from this line, in which the number stands alone.
            val constant = value?.let { (_, at, value) ->
                val worth = (left.with(y, value) - right.with(x, at)).expanded()
                add(Step.PUT_IN_VALUES, equation(left.with(y, value).written(), open(right.with(x, at).expanded())))
                add(Step.CONSTANT, equation(letter(c), worth.written()))
                worth
            }
            val whole = right + (constant ?: Form.letter(c))
            val inverse = term?.by?.inverse()
            if (atom is Atom.Letter && inverse != null) {
                when {
                    up == -ONE -> add(Step.REARRANGE, found((number(1) / (whole * inverse).expanded()).written()))
                    up.isWhole -> add(Step.REARRANGE, equation(Form.letter(y).power(up).written(), if (constant != null) (whole * inverse).expanded().written() else plus((right * inverse).written(), letter(k))))
                    up.inverse().let { it.isWhole && it.sign > 0 } -> add(Step.REARRANGE, found((whole * inverse).expanded().power(up.inverse()).written()))
                }
            } else if (inside == Form.letter(y) && inverse != null && (atom.name == "arctan" || atom.name == "arcsin")) add(Step.REARRANGE, found(Form.function(atom.name.drop(3), whole * inverse).written()))
            else if (constant != null) add(Step.RESULT, equation(left.written(), whole.written()))
        }

        /** `y' + p y = q`, times what makes the left side one slope. */
        private fun withFactor(by: Form, q: Form) {
            val p = -by
            val term = product(p.written(), function)
            val sum = if (p.terms.size == 1 && p.terms[0].by.sign < 0) Sum(listOf(Sum.Term(null, slope(1)), Sum.Term(Sum.Sign.MINUS, product(by.written(), function)))) else plus(slope(1), term)
            add(Step.REARRANGE, equation(sum, q.written()))
            val factor = exponential(integral(p, x))
            val whole = factor.parted().let { (over, under) -> if (over == Form.ONE && under != Form.ONE) MathExpr.Fraction(function, under.written()) else product(function, factor.written()) }
            val right = (q * factor).expanded()
            add(Step.INTEGRATING_FACTOR, equation(Postfix(MathExpr.Group(Bracket.ROUND, whole, Bracket.ROUND), Postfix.Sign.PRIME), right.written()), factor.written())
            add(Step.INTEGRATE_BOTH, equation(whole, CalculusSolver.integral(right, x)))
            val made = integral(right, x)
            add(Step.INTEGRATE, equation(whole, plus(made.written(), letter(c))))
            // `tan x cos x` is `sin x`.
            val plain = made.changed { atom -> (atom as? Atom.Of)?.takeIf { it.name == "tan" }?.let { Form.function("sin", it.of) / Form.function("cos", it.of) } }
            val (rest, times) = listOf(made, plain).map { (it / factor).expanded() }.minBy { MathPrinter.latex(it.written()).length } to factor.power(-ONE)
            add(Step.REARRANGE, found(general(rest, times, c)))
            values.singleOrNull()?.let { (_, at, value) -> linear(rest, times, c, at, value) }
        }

        /** `rest + C by` */
        private fun general(rest: Form, by: Form, name: String): MathExpr {
            val (over, under) = by.parted()
            // `C / x`, and `C e^(-x)`.
            val times = if (under != Form.ONE && over == Form.ONE) MathExpr.Fraction(letter(name), under.written()) else if (by == Form.ONE) letter(name) else product(letter(name), by.written())
            return if (rest.isZero) times else plus(rest.written(), times)
        }

        /** The constant [name] in `y = rest + C by`, and the solution with it. */
        private fun linear(rest: Form, by: Form, name: String, at: Form, value: Form) {
            val (there, times) = rest.with(x, at).expanded() to by.with(x, at).expanded()
            val left = general(there, times, name)
            if (left != letter(name)) add(Step.PUT_IN_VALUES, equation(value.written(), left))
            val constant = ((value - there) / times).expanded()
            add(Step.CONSTANT, equation(letter(name), constant.written()))
            add(Step.RESULT, found((rest + constant * by).written()))
        }

        // ------------------------------------------------------------------------ the second order

        private val names = listOf("C_{1}", "C_{2}")

        private fun second() {
            val constants = of.constants
            if (constants == null || constants[0].isZero && constants[1].isZero) {
                val f = highest()
                if (f.has(y) || f.has(slopes.name(1))) throw Unclear()
                add(Step.REARRANGE, equation(slope(2), f.written()))
                val one = integral(f, x)
                add(Step.INTEGRATE, equation(prime(), plus(one.written(), letter(names[0]))))
                val two = integral(one, x)
                add(Step.INTEGRATE, found(plus(plus(two.written(), product(letter(names[0]), slopes.along)), letter(names[1]))))
                return values(two, Form.letter(x), Form.ONE)
            }
            // a y'' + b y' + c y = r
            val r = -Form.of(of.difference).let { all -> (listOf(y) + (1..2).map(slopes::name)).fold(all) { now, name -> now.with(name, Form.ZERO) } }.expanded()
            val all = Polynomial(constants)
            if (all.degree != 2) throw Unclear()
            val lambda = letter(if ("\\lambda" in taken) "r" else "\\lambda")
            val ways = roots(all, lambda)
            val name = if (r.isZero) function else MathExpr.Subscript(function, MathExpr.Symbol("h"))
            val solution = plus(product(letter(names[0]), ways[0].written()), product(letter(names[1]), ways[1].written()))
            add(if (r.isZero) Step.FROM_ROOTS else Step.WITHOUT_RIGHT_SIDE, equation(name, solution))
            var part = Form.ZERO
            if (!r.isZero) {
                part = particular(all, r)
                add(Step.PARTICULAR, equation(MathExpr.Subscript(function, MathExpr.Symbol("p")), part.written()))
                add(Step.ADD_BOTH, found(plus(solution, part.written())))
            }
            values(part, ways[0], ways[1])
        }

        private fun prime(): MathExpr = when (val it = slope(2)) {
            is MathExpr.Accent -> MathExpr.Accent(MathExpr.Accent.Kind.DOT, function)
            is MathExpr.Fraction -> MathExpr.Fraction(MathExpr.Differential(function), MathExpr.Differential(slopes.along))
            else -> (it as? Postfix)?.body ?: Postfix(function, Postfix.Sign.PRIME)
        }

        /** The two solutions, by way of the equation for [lambda]. */
        private fun roots(all: Polynomial, lambda: MathExpr): List<Form> {
            add(Step.CHARACTERISTIC, equation(all.written(lambda), MathExpr.Number("0")))
            val discriminant = all[1] * all[1] - Rational.of(4) * all[2] * all[0]
            val middle = Form.number(-all[1] / (Rational.of(2) * all[2]))
            val half = Form.number(if (discriminant.sign < 0) -discriminant else discriminant).power(Rational.of(1, 2)) * (Rational.of(2) * all[2]).inverse().let { if (it.sign < 0) -it else it }
            add(Step.DISCRIMINANT, equation(MathExpr.Symbol("D"), MathSolver.number(discriminant)))
            val at = Form.letter(x)
            fun e(of: Form) = Form.raised(null, of * at)
            fun numbered(i: Int, of: Form) = equation(MathExpr.Subscript(lambda, MathExpr.Number("$i")), of.written())
            return when {
                discriminant.isZero -> { add(Step.FORMULA, equation(lambda, middle.written())); listOf(e(middle), at * e(middle)) }
                discriminant.sign > 0 -> {
                    val (one, two) = (middle + half) to (middle - half)
                    add(Step.FORMULA, MathExpr.Listing(listOf(numbered(1, one), numbered(2, two))))
                    listOf(e(one), e(two))
                }
                else -> {
                    val i = if (half == Form.ONE) ComplexMeaning.I else product(half.written(), ComplexMeaning.I)
                    add(Step.FORMULA, equation(lambda, Sum(listOfNotNull(middle.number!!.let { Sum.Term(if (it.sign < 0) Sum.Sign.MINUS else null, (if (it.sign < 0) -middle else middle).written()) }.takeIf { !middle.isZero }, Sum.Term(Sum.Sign.PLUS_MINUS, i)))))
                    listOf("cos", "sin").map { e(middle) * Form.function(it, half * at) }
                }
            }
        }

        /** One solution with [r] on the right: of what [r] is made of and its slopes, with numbers that fit. */
        private fun particular(all: Polynomial, r: Form): Form {
            fun left(of: Form) = of.slope(x).let { one -> of * all[0] + one * all[1] + one.slope(x) * all[2] }.expanded()
            val parts = LinkedHashMap<String, Form>()
            fun gather(of: Form) { for (term in of.expanded().terms) Term(ONE, term.of).form().let { one -> if (one.key !in parts) { if (parts.size > MOST) throw Unclear(); parts[one.key] = one; gather(one.slope(x)) } } }
            gather(r)
            var tries = parts.values.toList()
            // What solves it with 0 on the right is of no use, and goes on with an x before it.
            repeat(3) {
                fit(tries.map(::left), r)?.let { by -> return Form.sum(tries.zip(by).map { (of, by) -> of * by }) }
                tries = tries.map { (it * Form.letter(x)).expanded() }
            }
            throw Unclear()
        }

        /** Numbers that make [of] together [r]. */
        private fun fit(of: List<Form>, r: Form): List<Rational>? {
            fun Form.by() = expanded().terms.associate { it.key to it.by }
            val (columns, right) = of.map { it.by() } to r.by()
            val rows = (columns.flatMapTo(LinkedHashSet()) { it.keys } + right.keys).map { key -> (columns.map { it[key] ?: Rational.ZERO } + (right[key] ?: Rational.ZERO)).toMutableList() }.toMutableList()
            val leads = ArrayList<Int>()
            for (column in of.indices) {
                val at = (leads.size until rows.size).firstOrNull { !rows[it][column].isZero } ?: continue
                val row = rows.removeAt(at).let { row -> row.map { it / row[column] }.toMutableList() }
                rows.add(leads.size, row)
                for ((i, other) in rows.withIndex()) if (i != leads.size && !other[column].isZero) other[column].let { by -> for (j in other.indices) other[j] = other[j] - row[j] * by }
                leads += column
            }
            if (rows.drop(leads.size).any { !it.last().isZero }) return null
            return of.indices.map { column -> leads.indexOf(column).let { if (it < 0) Rational.ZERO else rows[it].last() } }
        }

        /** Both constants, from two values. */
        private fun values(rest: Form, one: Form, two: Form) {
            if (values.size != 2) return
            val all = listOf(rest, one, two)
            val slope = all.map { it.slope(x) }
            fun sum(of: List<Form>) = of[0] + Form.letter(names[0]) * of[1] + Form.letter(names[1]) * of[2]
            if (values.any { it.first == 1 }) add(Step.DERIVE, equation(prime(), sum(slope).written()))
            val rows = values.map { (order, at, value) -> (if (order == 0) all else slope).map { it.with(x, at).expanded() }.also { add(Step.PUT_IN_VALUES, equation(value.written(), sum(it).written())) }.let { listOf(it[1], it[2], (value - it[0]).expanded()) } }
            val (a, b) = rows
            val under = (a[0] * b[1] - a[1] * b[0]).expanded()
            if (under.isZero) throw Unclear()
            val found = listOf((a[2] * b[1] - a[1] * b[2]) / under, (a[0] * b[2] - a[2] * b[0]) / under).map { it.expanded() }
            add(Step.CONSTANT, MathExpr.Listing(found.zip(names).map { (of, name) -> equation(letter(name), of.written()) }))
            add(Step.RESULT, found((rest + found[0] * one + found[1] * two).written()))
        }
    }

    private val TRIED = listOf(1L, 0L, 2L, -1L)
    private const val MOST = 12
}
