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
 * Solves differential equations, a line for each step: those that can be separated, or can be once something else is put for y, those of
 * the first order with y to the first power, those of a higher one with numbers or letters for numbers before y, and two that hold together. What the checker has something against is not shown.
 */
internal object DifferentialSolver {
    /** Null for what it does not know how to solve. [lines] is the equation, and values of the solution. */
    fun solve(lines: List<MathExpr>): List<SolvedStep>? = try {
        (Flow.find(lines)?.let { flow -> together(flow, lines) } ?: Slopes.find(lines, isAlone = true)?.let { Run(it, lines).solve() })?.takeIf { steps -> WorkingChecker().check(steps.map { it.line }).none { it.verdict == Verdict.WRONG || it.verdict == Verdict.UNCLEAR } }
    } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** The equation in [lines], and the values that are given. */
    fun problem(lines: List<MathExpr>): List<MathExpr> {
        Flow.find(lines)?.let { return it.problem(lines) }
        val slopes = Slopes.find(lines, isAlone = true) ?: return emptyList()
        val all = lines.flatMap { if (it is MathExpr.Listing) it.items else listOf(it) }
        fun isValue(line: MathExpr) = line is MathExpr.Relation && slopes.called(line.first) != null && line.links.size == 1 && try { slopes.of(line.links[0].body).vars.none { it == slopes.x || it == slopes.y } && constants(line).isEmpty() } catch (_: Unclear) { false }
        return listOfNotNull(all.firstOrNull { line -> !isValue(line) && line.has { (slopes.order(it) ?: 0) > 0 } }) + all.filter(::isValue)
    }

    fun isWorkedOut(lines: List<MathExpr>, checks: List<LineCheck>): Boolean {
        Flow.find(lines)?.let { flow -> return checks.none { it.verdict == Verdict.WRONG } && checks.last().verdict == Verdict.RIGHT && flow.isWorkedOut(lines, solve(problem(lines))) }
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
            if (of.order == 1) first() else if (of.order > 1) higher() else return null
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
            val (g, h) = parted(f) ?: return if (!turned(f) && !powers(f)) throw Unclear() else Unit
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
            val plain = inWaves(made)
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

        // ---------------------------------------------------------------- something else put for y

        /** A letter that nothing in the equation has. */
        private fun free(vararg of: String) = MathExpr.Symbol(of.first { it !in taken && it != y && it != x })

        /** `y' = F(y/x)`: with `u = y/x` it can be separated. */
        private fun turned(f: Form): Boolean {
            val u = free("u", "v", "w")
            val g = try { f.with(y, Form.letter(u.name) * Form.letter(x)).expanded() } catch (_: OutOfReach) { return false }
            if (g.has(x)) return false
            val new = Slopes(u, slopes.along)
            val slope = plus(u, product(slopes.along, Postfix(u, Postfix.Sign.PRIME)))
            add(Step.SUBSTITUTE_FOR, equation(u, MathExpr.Fraction(function, slopes.along)))
            add(Step.DERIVE, equation(slope(1), slope))
            val back = Form.letter(y) / Form.letter(x)
            instead(new, equation(slope, g.written()), { at, value -> value / at }) { it.with(u.name, back) }
            return true
        }

        /** `y' = p y + q y^n`: with `z = y^(1 - n)` it is one of the first power. */
        private fun powers(f: Form): Boolean {
            val by = f.terms.groupBy { term -> term.of.entries.firstOrNull { (it.key as? Atom.Letter)?.name == y }?.value ?: Rational.ZERO }
            val n = by.keys.singleOrNull { it != ONE } ?: return false
            // With a root of y in it what comes out holds for some x only.
            if (n.isZero || !n.isWhole || by.size != 2) return false
            val (p, q) = listOf(ONE to 1, n to 1).map { (up, _) -> Form.of(by.getValue(up).map { term -> Term(term.by, term.of.filterKeys { (it as? Atom.Letter)?.name != y }) }) }
            if (p.has(y) || q.has(y)) return false
            val up = ONE - n
            val z = free("z", "u", "v")
            add(Step.SUBSTITUTE_FOR, equation(z, Form.letter(y).power(up).written()))
            add(Step.DERIVE, equation(Postfix(z, Postfix.Sign.PRIME), product((Form.letter(y).power(-n) * up).written(), slope(1))))
            val new = Slopes(z, slopes.along)
            val before = Form.letter(z.name)
            instead(new, equation(Postfix(z, Postfix.Sign.PRIME), ((p * before + q) * up).expanded().written()), { _, value -> value.power(up) }, isPower = up) { it.with(z.name, Form.letter(y).power(up)) }
            return true
        }

        /** Solves [line] for the new letter, and puts back what it stood for. */
        private fun instead(new: Slopes, line: MathExpr.Relation, value: (Form, Form) -> Form, isPower: Rational? = null, back: (Form) -> Form) {
            steps += SolvedStep(Step.NEW_EQUATION, line)
            val given = values.singleOrNull()?.let { (_, at, worth) -> equation(MathExpr.Product(listOf(Factor(Times.NOTHING, new.function), Factor(Times.NOTHING, MathExpr.Group(Bracket.ROUND, at.written(), Bracket.ROUND)))), value(at, worth).expanded().written()) }
            if (given != null) steps += SolvedStep(Step.PUT_IN_VALUES, given)
            val more = Run(new, listOfNotNull(line, given)).solve() ?: throw Unclear()
            steps += more.filter { it.step != Step.GIVEN }.map { if (it.step == Step.RESULT) SolvedStep(Step.REARRANGE, it.line) else it }
            val last = steps.last().line as MathExpr.Relation
            fun of(side: MathExpr) = Form.of(new.of(side))
            val right = of(last.links.single().body)
            steps += SolvedStep(Step.SUBSTITUTE_BACK, when {
                last.first != new.function -> equation(back(of(last.first!!)).written(), last.links[0].body)
                isPower == null -> found((right * Form.letter(x)).expanded().written())
                // Which sign a root has is not known.
                isPower.inverse().isWhole -> found(right.power(isPower.inverse()).written())
                else -> equation(Form.letter(y).power(if (isPower.sign < 0) -isPower else isPower).written(), (if (isPower.sign < 0) right.power(-ONE) else right).written())
            })
        }

        // ------------------------------------------------------------------------- a higher order

        private val names = List(of.order) { "C_{${it + 1}}" }

        private fun higher() {
            val n = of.order
            val (by, rest) = of.parts ?: throw Unclear()
            if (by.dropLast(1).all { it.isZero }) return straight()
            if (by.any { it.has(x) }) throw Unclear()
            // a y'' + b y' + c y = r
            val r = (-rest).expanded()
            val lambda = letter(if ("\\lambda" in taken) "r" else "\\lambda")
            val ways = if (n == 2 && by.all { it.isZero || it.number != null }) roots(Polynomial(by.map { it.number ?: Rational.ZERO }), lambda) else if (n == 2) lettered(by, lambda) else factored(Polynomial(by.map { if (it.isZero) Rational.ZERO else it.number ?: throw Unclear() }), lambda)
            val name = if (r.isZero) function else MathExpr.Subscript(function, MathExpr.Symbol("h"))
            fun solution() = ways.zip(names).map { (way, name) -> if (way == Form.ONE) letter(name) else product(letter(name), way.written()) }.reduce(::plus)
            fun solution(more: Form) = plus(solution(), more.written())
            add(if (r.isZero) Step.FROM_ROOTS else Step.WITHOUT_RIGHT_SIDE, equation(name, solution()))
            var part = Form.ZERO
            if (!r.isZero) {
                part = particular(by, r) ?: if (n == 2) varied((r / by[2]).expanded(), ways) else throw Unclear()
                add(Step.PARTICULAR, equation(MathExpr.Subscript(function, MathExpr.Symbol("p")), part.written()))
                add(Step.ADD_BOTH, found(solution(part)))
            }
            values(part, ways)
        }

        /** `y'' = 6x`, once for each slope. */
        private fun straight() {
            val n = of.order
            val f = highest()
            if ((0 until n).any { f.has(if (it == 0) y else slopes.name(it)) }) throw Unclear()
            add(Step.REARRANGE, equation(slope(n), f.written()))
            var now = f
            var ways = emptyList<Form>()
            for (k in n - 1 downTo 0) {
                now = integral(now, x)
                ways = ways.map { integral(it, x) } + Form.ONE
                val constants = ways.zip(names).map { (way, name) -> if (way == Form.ONE) letter(name) else product(letter(name), way.written()) }.reduce(::plus)
                add(Step.INTEGRATE, equation(if (k == 0) function else lower(k), if (now.isZero) constants else plus(now.written(), constants)))
            }
            values(now, ways)
        }

        /** The same way of writing a slope as in the equation, for one of a lower order. */
        private fun lower(k: Int): MathExpr = when (val it = slope(of.order)) {
            is MathExpr.Accent -> MathExpr.Accent(if (k == 1) MathExpr.Accent.Kind.DOT else MathExpr.Accent.Kind.TWO_DOTS, function)
            is MathExpr.Fraction -> if (k == 1) MathExpr.Fraction(MathExpr.Differential(function), MathExpr.Differential(slopes.along)) else (1..k).fold(function as MathExpr) { all, _ -> Postfix(all, Postfix.Sign.PRIME) }
            else -> (1..k).fold((it as? Postfix)?.let { inner -> var at: MathExpr = inner; while (at is Postfix) at = at.body; at } ?: function) { all, _ -> Postfix(all, Postfix.Sign.PRIME) }
        }

        /** The positive root of what is made of letters for sizes. */
        private fun positiveRoot(of: Form): Form = of.power(Rational.of(1, 2)).changed { (it as? Atom.Of)?.takeIf { one -> one.name == "abs" }?.of }

        /** `x'' + omega^2 x = 0`: letters are sizes, which are not negative. */
        private fun lettered(by: List<Form>, lambda: MathExpr): List<Form> {
            val (c, b, a) = by
            fun power(k: Int) = if (k == 1) lambda else MathExpr.Power(lambda, MathExpr.Number("$k"))
            fun part(of: Form, k: Int): MathExpr = if (k == 0) of.written() else if (of.terms.size > 1) product(MathExpr.Group(Bracket.ROUND, of.written(), Bracket.ROUND), power(k)) else if (of == -Form.ONE) Sum(listOf(Sum.Term(Sum.Sign.MINUS, power(k)))) else product(of.written(), power(k))
            add(Step.CHARACTERISTIC, equation(listOf(2, 1, 0).filter { !by[it].isZero }.map { part(by[it], it) }.reduce(::plus), MathExpr.Number("0")))
            val at = Form.letter(x)
            fun e(of: Form) = Form.raised(null, (of * at).expanded())
            val under = (b * b - a * c * Rational.of(4)).expanded()
            val middle = (-b / (a * Rational.of(2))).expanded()
            if (under.isZero) { add(Step.FORMULA, equation(lambda, middle.written())); return listOf(e(middle), at * e(middle)) }
            // Which sign more than one of them have together is not known.
            val sign = under.terms.singleOrNull()?.by?.sign ?: throw Unclear()
            val half = if (b.isZero) positiveRoot((if (sign < 0) c / a else -c / a).expanded()) else positiveRoot(if (sign < 0) -under else under) / (a * Rational.of(2))
            if (b.isZero) add(Step.REARRANGE, equation(power(2), (-c / a).expanded().written())) else add(Step.DISCRIMINANT, equation(MathExpr.Symbol("D"), under.written()))
            if (sign < 0) {
                val i = product(half.written(), ComplexMeaning.I)
                add(Step.FORMULA, equation(lambda, if (middle.isZero) Sum(listOf(Sum.Term(Sum.Sign.PLUS_MINUS, i))) else Sum(listOf(Sum.Term(null, middle.written()), Sum.Term(Sum.Sign.PLUS_MINUS, i)))))
                return listOf("cos", "sin").map { e(middle) * Form.function(it, half * at) }
            }
            val both = listOf(middle + half, middle - half).map { it.expanded() }
            add(Step.FORMULA, MathExpr.Listing(both.mapIndexed { i, it -> equation(MathExpr.Subscript(lambda, MathExpr.Number("${i + 1}")), it.written()) }))
            return both.map(::e)
        }

        /** Above the second order: by way of roots that are fractions, and of a square that is left. */
        private fun factored(all: Polynomial, lambda: MathExpr): List<Form> {
            add(Step.CHARACTERISTIC, equation(all.written(lambda), MathExpr.Number("0")))
            val (roots, rest) = all.exactRoots()
            // `x^4 + 5x^2 + 4` by way of `x^2`.
            val squares = when {
                rest.degree <= 0 -> emptyList()
                rest.degree == 2 -> listOf(rest)
                rest.degree == 4 && rest[1].isZero && rest[3].isZero -> Polynomial(listOf(rest[0], rest[2], rest[4])).exactRoots().first.takeIf { it.size == 2 }?.map { Polynomial(listOf(-it, Rational.ZERO, ONE)) } ?: throw Unclear()
                else -> throw Unclear()
            }
            val brackets = roots.map { Polynomial(listOf(-it, ONE)) } + squares
            val factors = brackets.groupBy { it }.map { (one, same) -> (if (one[0].isZero && one.degree == 1) lambda else MathExpr.Group(Bracket.ROUND, one.written(lambda), Bracket.ROUND)).let { if (same.size > 1) MathExpr.Power(it, MathExpr.Number("${same.size}")) else it } }
            if (factors.size > 1 || factors[0] is MathExpr.Power) add(Step.FACTOR, equation(factors.singleOrNull() ?: MathExpr.Product(factors.sortedBy { if (it is MathExpr.Group || it is MathExpr.Power && it.base is MathExpr.Group) 1 else 0 }.map { Factor(Times.NOTHING, it) }), MathExpr.Number("0")))
            val at = Form.letter(x)
            val found = ArrayList<MathExpr>()
            val ways = ArrayList<Form>()
            fun e(of: Form) = Form.raised(null, of * at)
            fun times(k: Int) = at.power(Rational.of(k.toLong()))
            for ((root, same) in roots.groupBy { it }) for (k in same.indices) { found += MathSolver.number(root); ways += times(k) * e(Form.number(root)) }
            for ((one, same) in squares.groupBy { it }) {
                val under = one[1] * one[1] - Rational.of(4) * one[2] * one[0]
                val middle = Form.number(-one[1] / (Rational.of(2) * one[2]))
                val half = Form.number(if (under.sign < 0) -under else under).power(Rational.of(1, 2)) * (Rational.of(2) * one[2]).inverse()
                for (k in same.indices) if (under.sign < 0) {
                    val i = if (half == Form.ONE) ComplexMeaning.I else product(half.written(), ComplexMeaning.I)
                    for (sign in listOf(Sum.Sign.PLUS, Sum.Sign.MINUS)) found += if (middle.isZero) (if (sign == Sum.Sign.PLUS) i else Sum(listOf(Sum.Term(sign, i)))) else Sum(((middle.written() as? Sum)?.terms ?: listOf(Sum.Term(null, middle.written()))) + Sum.Term(sign, i))
                    for (wave in listOf("cos", "sin")) ways += times(k) * e(middle) * Form.function(wave, half * at)
                } else for (one in listOf(middle + half, middle - half)) { found += one.written(); ways += times(k) * e(one) }
            }
            add(Step.FORMULA, MathExpr.Listing(found.mapIndexed { i, it -> equation(MathExpr.Subscript(lambda, MathExpr.Number("${i + 1}")), it) }))
            return ways
        }

        /** `tan x` as `sin x / cos x`. */
        private fun inWaves(of: Form) = of.changed { atom -> (atom as? Atom.Of)?.takeIf { it.name == "tan" }?.let { Form.function("sin", it.of) / Form.function("cos", it.of) } }

        /** `sin^2 x / cos x` as `1 / cos x - cos x`. */
        private fun withoutSquares(of: Form): Form = Form.sum(of.terms.map { term ->
            val (sine, up) = term.of.entries.firstOrNull { (atom, up) -> atom is Atom.Of && atom.name == "sin" && up.isWhole && up.over >= 2 } ?: return@map Form.of(listOf(term))
            val cos = Form.function("cos", (sine as Atom.Of).of)
            val rest = Form.of(listOf(Term(term.by, term.of + (sine to up - Rational.of(2)))))
            withoutSquares((rest - rest * cos * cos).expanded())
        })

        /** Lets the constants go along with x, for a right side whose slopes never come back. */
        private fun varied(r: Form, ways: List<Form>): Form {
            val (one, two) = ways
            val slope = ways.map { it.slope(x).expanded() }
            fun changing(i: Int) = Postfix(letter(names[i]), Postfix.Sign.PRIME)
            fun sum(of: List<Form>) = of.mapIndexed { i, it -> if (it == Form.ONE) changing(i) else product(changing(i), it.written()) }.reduce(::plus)
            steps += SolvedStep(Step.VARY_CONSTANTS, equation(sum(ways), MathExpr.Number("0")))
            steps += SolvedStep(Step.VARY_CONSTANTS, equation(if (slope[0].isZero) product(changing(1), slope[1].written()) else sum(slope), r.written()))
            val under = (one * slope[1] - two * slope[0]).expanded()
            val changes = listOf((-(two * r) / under).expanded(), (one * r / under).expanded())
            steps += SolvedStep(Step.CONSTANT_SLOPES, MathExpr.Listing(changes.mapIndexed { i, it -> equation(changing(i), it.written()) }))
            val found = changes.map { try { integral(it, x) } catch (_: Unclear) { integral(withoutSquares(inWaves(it)), x) } }
            steps += SolvedStep(Step.INTEGRATE, MathExpr.Listing(found.mapIndexed { i, it -> equation(letter(names[i]), it.written()) }))
            return (found[0] * one + found[1] * two).expanded()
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

        /** One solution with [r] on the right: of what [r] is made of and its slopes, with numbers that fit. Null when the slopes of [r] never come to an end. */
        private fun particular(by: List<Form>, r: Form): Form? {
            fun left(of: Form) = Form.sum((1 until by.size).runningFold(of) { last, _ -> last.slope(x).expanded() }.zip(by) { one, a -> one * a }).expanded()
            val parts = LinkedHashMap<String, Form>()
            fun gather(of: Form): Boolean = of.expanded().terms.all { term -> own(term).let { one -> one.key in parts || parts.size < MOST && run { parts[one.key] = one; gather(one.slope(x)) } } }
            if (!gather(r)) return null
            var tries = parts.values.toList()
            // What solves it with 0 on the right is of no use, and goes on with an x before it.
            repeat(by.size) {
                fit(tries.map(::left), r)?.let { found -> return Form.sum(tries.zip(found).map { (of, by) -> of * by }) }
                tries = tries.map { (it * Form.letter(x)).expanded() }
            }
            return null
        }

        /** What goes along with x in a term, without the numbers and letters before it. */
        private fun own(term: Term) = Form.of(listOf(Term(ONE, term.of.filterKeys { it.has(x) })))

        /** Numbers that make [of] together [r]. */
        private fun fit(of: List<Form>, r: Form): List<Form>? {
            fun Form.by() = expanded().terms.groupBy { own(it).key }.mapValues { (_, same) -> Form.of(same.map { term -> Term(term.by, term.of.filterKeys { !it.has(x) }) }) }
            val (columns, right) = of.map { it.by() } to r.by()
            return eliminated((columns.flatMapTo(LinkedHashSet()) { it.keys } + right.keys).map { key -> columns.map { it[key] ?: Form.ZERO } + (right[key] ?: Form.ZERO) }, of.size)
        }

        /** What solves the rows, with 0 for what may be anything. Null when nothing does. */
        private fun eliminated(of: List<List<Form>>, size: Int): List<Form>? {
            val rows = of.map { it.toMutableList() }.toMutableList()
            val leads = ArrayList<Int>()
            for (column in 0 until size) {
                val at = (leads.size until rows.size).firstOrNull { !rows[it][column].isZero } ?: continue
                val row = rows.removeAt(at).let { row -> row.map { (it / row[column]).expanded() }.toMutableList() }
                rows.add(leads.size, row)
                for ((i, other) in rows.withIndex()) if (i != leads.size && !other[column].isZero) other[column].let { by -> for (j in other.indices) other[j] = (other[j] - row[j] * by).expanded() }
                leads += column
            }
            if (rows.drop(leads.size).any { !it.last().isZero }) return null
            return (0 until size).map { column -> leads.indexOf(column).let { if (it < 0) Form.ZERO else rows[it].last() } }
        }

        /** The constants before [ways], from as many values. */
        private fun values(rest: Form, ways: List<Form>) {
            val n = of.order
            if (values.size != n) return
            val all = listOf(rest) + ways
            val slopesOf = (1 until n).runningFold(all) { last, _ -> last.map { it.slope(x) } }
            fun sum(of: List<Form>) = of.drop(1).zip(names).fold(of[0]) { made, (way, name) -> made + Form.letter(name) * way }
            for (k in 1..values.maxOf { it.first }) add(Step.DERIVE, equation(lower(k), sum(slopesOf[k]).written()))
            val rows = values.map { (order, at, value) -> slopesOf[order].map { it.with(x, at).expanded() }.also { add(Step.PUT_IN_VALUES, equation(value.written(), sum(it).written())) }.let { it.drop(1) + (value - it[0]).expanded() } }
            val found = eliminated(rows, n)?.takeIf { n > 2 || !(rows[0][0] * rows[1][1] - rows[0][1] * rows[1][0]).expanded().isZero } ?: throw Unclear()
            add(Step.CONSTANT, MathExpr.Listing(found.zip(names).map { (of, name) -> equation(letter(name), of.written()) }))
            add(Step.RESULT, found(ways.zip(found).fold(rest) { made, (way, by) -> made + by * way }.written()))
        }
    }

    // --------------------------------------------------------------------- two that hold together

    /** One of the two is put into the other, which leaves one equation of the second order. */
    private fun together(flow: Flow, lines: List<MathExpr>): List<SolvedStep>? {
        val (first, second) = flow.sides.let { (a, b) -> if (!a.across.isZero) a to b else b to a }
        val steps = flow.problem(lines).mapTo(ArrayList()) { SolvedStep(Step.GIVEN, it) }
        val whole = flow.eliminated(first, second)
        steps += SolvedStep(Step.ONE_FUNCTION, whole)
        val given = lines.flatMap(Flow::items).filter { flow.called(it) != null }
        val values = listOf(first, second).map { one -> given.singleOrNull { flow.called(it)!!.first == one.slopes.function } }
        val more = ArrayList<MathExpr>()
        if (given.isNotEmpty()) {
            val (at, other) = values.map { flow.called(it ?: return null)!!.second }
            if (given.size != 2 || MathPrinter.latex(at) != MathPrinter.latex(other)) return null
            val (x, y) = values.map { Form.of(first.slopes.of((it as MathExpr.Relation).links[0].body)) }
            val where = Form.of(first.slopes.of(at))
            val worth = (first.own * x + first.across * y + first.rest.with(first.slopes.x, where)).expanded()
            fun at(of: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, of), Factor(Times.NOTHING, MathExpr.Group(Bracket.ROUND, at, Bracket.ROUND))))
            more += values[0]!!
            more += equation(at(flow.written(first, 1)), worth.written())
            steps += SolvedStep(Step.PUT_IN_VALUES, more[1])
        }
        steps += (Run(first.slopes, listOf(whole) + more).solve() ?: return null).filter { it.step != Step.GIVEN }
        val x = (steps.last().line as MathExpr.Relation).takeIf { it.first == first.slopes.function }?.links?.single()?.body?.let { Form.of(first.slopes.of(it)) } ?: return null
        steps += SolvedStep(Step.OTHER_FUNCTION, equation(second.slopes.function, flow.expressed(first)))
        steps += SolvedStep(Step.RESULT, equation(second.slopes.function, ((x.slope(first.slopes.x) - first.own * x - first.rest) / first.across).expanded().written()))
        return steps
    }

    private val TRIED = listOf(1L, 0L, 2L, -1L)
    private const val MOST = 12
}
