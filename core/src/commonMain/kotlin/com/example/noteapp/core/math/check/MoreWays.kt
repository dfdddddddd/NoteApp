package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Ways through an equation that is no sum of powers of its unknown: absolute values, another letter for a part of it,
 * rules for logarithms and powers, sines. Each is a try. What it found is held against the numbers that solve the
 * equation, and if one of those is missing, nothing is left of it.
 */
internal class MoreWays(private val of: MathSolver.OneUnknown) {
    private val x = of.unknown!!
    private val steps = of.steps

    fun solve(): Boolean {
        val all = try { Form.of(of.says.difference) } catch (_: Unclear) { return false } catch (_: OutOfReach) { return false }
        for (way in listOf(::absolute, ::exponents, ::logarithms, ::substitution, ::waves)) {
            val before = steps.size
            of.found = null
            if (try { way(all) && isComplete() } catch (_: Unclear) { false } catch (_: OutOfReach) { false } catch (_: ArithmeticException) { false }) return true
            while (steps.size > before) steps.removeAt(steps.size - 1)
        }
        return false
    }

    /** Every number that solves it, as far as they can be found by trying, is among those that came out. */
    private fun isComplete(): Boolean {
        val found = of.found ?: return false
        return of.says.turns(x).points.filter { try { of.holds(it) } catch (_: OutOfReach) { false } }.all { point -> found(point) }
    }

    private fun Term.atoms() = this.of.keys.filter { it.has(x) }
    private fun atoms(all: Form) = all.terms.flatMap { it.atoms() }.distinct()
    private fun whole(of: Polynomial) = Quotient(of)
    private fun root(value: Double, written: MathExpr, isExact: Boolean = true) = MathSolver.Root(value, written, isExact)
    private fun valueOf(expr: MathExpr) = Meaning.reading(isRadian = false, isUnitKnown = true).of(expr).at(emptyMap()).value
    private fun rootOf(form: Form): MathSolver.Root = form.number?.let(MathSolver::root) ?: form.written().let { root(valueOf(it), it) }

    // --------------------------------------------------------------- absolute values

    private fun isBars(atom: Atom) = atom is Atom.Of && atom.name == "abs"

    private fun absolute(all: Form): Boolean {
        val bars = all.terms.filter { term -> term.atoms().any(::isBars) }
        if (bars.isEmpty() || bars.any { it.of.size != 1 || it.of.values.single() != Rational.ONE }) return false
        val rest = Form.of(all.terms - bars.toSet()).polynomial(x) ?: return false
        fun inside(term: Term) = (term.of.keys.single() as Atom.Of).of.polynomial(x)
        fun inBars(what: Polynomial) = MathExpr.Group(Bracket.BAR, what.written(of.name, of.decimals), Bracket.BAR)
        val u = inside(bars[0]) ?: return false
        val v = when {
            bars.size == 1 -> rest * -bars[0].by.inverse()
            bars.size == 2 && rest.isZero && bars[0].by == -bars[1].by -> inside(bars[1]) ?: return false
            else -> return false
        }
        if (bars[0].by.sign < 0) of.now = MathSolver.TURNED[of.now] ?: of.now
        fun line(a: Polynomial, sign: Sign, b: Polynomial) = MathSolver.relation(a.written(of.name, of.decimals), sign, b.written(of.name, of.decimals))
        // Which side it stands on is no step.
        val isThere = of.given.first is MathExpr.Group || of.given.links[0].body is MathExpr.Group && of.sign == Sign.EQUAL
        if (!isThere) of.add(Step.COLLECT, MathSolver.relation(inBars(u), of.now, if (bars.size == 2) inBars(v) else v.written(of.name, of.decimals)))
        val minus = v * -Rational.ONE
        val edges = (MathSolver.roots(u - v, of.decimals) + MathSolver.roots(u - minus, of.decimals)).distinctBy { round(it.value) }.sortedBy { it.value }
        if (of.sign == Sign.EQUAL) {
            if (bars.size == 1 && v.degree < 1 && v[0].sign < 0) { of.none(); of.found = { true }; return true }
            // `|x - 1| = x - 1` wherever that is not negative.
            if ((u - v).isZero || (u - minus).isZero) {
                steps += SolvedStep(Step.CASES, line(u, if ((u - v).isZero) Sign.AT_LEAST else Sign.AT_MOST, Polynomial.ZERO))
                of.found = { true }
                return of.ranges(MathSolver.roots(u, of.decimals)) != null
            }
            if (edges.any { !it.isExact }) return false
            steps += SolvedStep(Step.CASES, if (v.isZero) line(u, Sign.EQUAL, v) else MathExpr.Listing(listOf(line(u, Sign.EQUAL, v), line(u, Sign.EQUAL, minus))))
            of.results(edges, null)
            return true
        }
        if (bars.size != 1 || v.degree != 0 || v[0].sign <= 0) return false
        steps += SolvedStep(Step.CASES, if (of.now == Sign.LESS || of.now == Sign.AT_MOST) MathExpr.Relation(minus.written(of.name, of.decimals), listOf(Link(of.now, u.written(of.name, of.decimals)), Link(of.now, v.written(of.name, of.decimals))))
            else MathExpr.Listing(listOf(line(u, MathSolver.TURNED.getValue(of.now), minus), line(u, of.now, v))))
        of.found = { true }
        return of.ranges(edges) != null
    }

    private fun round(value: Double) = kotlin.math.round(value * 1e9)

    // --------------------------------------------------------------------- powers

    /** `2^(3x + 1)` as base 2 and what stands over it; 4 is 2 squared. Null for what is no such power. */
    private class Raised(val base: Long?, val up: Polynomial)

    private fun raised(atom: Atom): Raised? {
        val power = atom as? Atom.Raised ?: return null
        val up = power.up.polynomial(x)?.takeIf { it.degree in 1..2 } ?: return null
        val number = (power.base ?: return Raised(null, up)).number ?: return null
        val (size, sign) = if (number.isWhole) number.over to 1L else if (number.over == 1L) number.under to -1L else return null
        if (size < 2) return null
        val (base, times) = primitive(size)
        return Raised(base, up * Rational.of(sign * times))
    }

    private fun primitive(of: Long): Pair<Long, Long> {
        for (degree in 40 downTo 2) Rational.of(of).root(degree)?.let { return it.over to degree.toLong() }
        return of to 1L
    }

    /** What [base] has to be raised to for [value], when it is a fraction. */
    private fun powerFor(base: Long?, value: Rational): Rational? = when {
        value == Rational.ONE -> Rational.ZERO
        base == null || value.sign <= 0 -> null
        else -> Comparison.nice(Measured(ln(value.toDouble()) / ln(base.toDouble()), 1e-15))?.takeIf { it.isWhole && it.over in -40..40 && Rational.of(base).power(it.over.toInt()) == value }
    }

    private fun logarithm(base: Long?, inside: MathExpr): MathExpr {
        val argument = if (inside is MathExpr.Number || inside is MathExpr.Symbol || inside is MathExpr.Fraction) inside else MathExpr.Group(Bracket.ROUND, inside, Bracket.ROUND)
        return if (base == null) MathExpr.FunctionCall("ln", argument) else MathExpr.FunctionCall("log", argument, lower = if (base == 10L) null else MathExpr.Number("$base"))
    }

    /** `2^(x + 1) = 4^(x - 3)`, `2^x = 3^(x - 1)` */
    private fun exponents(all: Form): Boolean {
        if (of.sign != Sign.EQUAL) return false
        fun side(calc: Calc): Pair<Rational, List<Raised>>? = Form.of(calc).terms.singleOrNull()?.takeIf { it.by.sign > 0 }?.let { term ->
            term.by to term.of.map { (atom, up) -> raised(atom)?.let { Raised(it.base, it.up * up) } ?: return null }
        }
        val (left, right) = (side(of.says.first!!) ?: return false) to (side(of.says.links[0].second) ?: return false)
        val powers = left.second + right.second
        if (powers.isEmpty()) return false
        val base = powers[0].base
        fun sum(of: Pair<Rational, List<Raised>>) = powerFor(base, of.first)?.let { more -> of.second.fold(Polynomial.of(more)) { all, it -> all + it.up } }
        if (powers.all { it.base == base }) {
            val (a, b) = (sum(left) ?: return false) to (sum(right) ?: return false)
            steps += SolvedStep(Step.COMPARE_EXPONENTS, MathSolver.relation(a.written(of.name), Sign.EQUAL, b.written(of.name)))
            of.rational(whole(a), whole(b))
            return true
        }
        if (left.second.isEmpty() || right.second.isEmpty() || powers.any { it.up.degree != 1 } || left.second.size > 1 || right.second.size > 1) return false
        fun log(of: Long?) = if (of == null) Form.ONE else Form.function("ln", Form.number(Rational.of(of)))
        fun written(side: Pair<Rational, List<Raised>>): MathExpr {
            val power = side.second.single()
            val up = power.up.written(of.name)
            val main = if (power.base == null) up else MathExpr.Product(listOf(Factor(Times.NOTHING, MathSolver.grouped(up)), Factor(Times.NOTHING, log(power.base).written())))
            return if (side.first == Rational.ONE) main else MathExpr.Sum(listOf(MathExpr.Sum.Term(null, logarithm(null, side.first.written())), MathExpr.Sum.Term(MathExpr.Sum.Sign.PLUS, main)))
        }
        steps += SolvedStep(Step.LOGARITHM, MathSolver.relation(written(left), Sign.EQUAL, written(right)))
        fun parts(side: Pair<Rational, List<Raised>>) = side.second.single().let { log(it.base) * it.up[1] to log(it.base) * it.up[0] + Form.function("ln", Form.number(side.first)) }
        val (a, b) = parts(left) to parts(right)
        val (by, rest) = a.first - b.first to b.second - a.second
        if (by.isZero) return false
        // Fewer signs, where all of them can be turned.
        val isTurned = rest.terms.count { it.by.sign < 0 } * 2 > rest.terms.size || rest.terms.size == 1 && rest.terms[0].by.sign < 0
        val (over, under) = if (isTurned) -rest to -by else rest to by
        fun value(form: Form) = if (form.isZero) 0.0 else valueOf(form.written())
        of.results(listOf(root(value(over) / value(under), if (over.isZero) MathExpr.Number("0") else MathExpr.Fraction(over.written(), under.written()))), null)
        return true
    }

    // ----------------------------------------------------------------- logarithms

    /** `log_2 x + log_2 (x - 2) = 3` */
    private fun logarithms(all: Form): Boolean {
        if (of.sign != Sign.EQUAL) return false
        val (logs, rest) = all.terms.partition { it.atoms().isNotEmpty() }
        if (logs.size < 2) return false
        val base = baseOf(logs, 1) ?: return false
        val parts = logs.map { term -> (term.of.entries.single { it.key.has(x) }.takeIf { it.key.let { atom -> atom is Atom.Of && atom.name == "ln" } && it.value == Rational.ONE } ?: return false).let { (atom, _) -> ((atom as Atom.Of).of.polynomial(x) ?: return false) to term.by } }
        val number = Form.of(rest).number ?: return false
        val under = parts.fold(1L) { shared, (_, by) -> shared / Rational.common(shared, by.under) * by.under }
        val ups = parts.map { (inside, by) -> inside to (by * Rational.of(under)).over.toInt() }
        if (ups.any { abs(it.second) > 4 }) return false
        fun product(sign: Int) = ups.filter { it.second * sign > 0 }.fold(Polynomial.ONE) { all, (inside, up) -> all * inside.power(abs(up)) }
        fun written(sign: Int): MathExpr = ups.filter { it.second * sign > 0 }.map { (inside, up) -> MathSolver.grouped(inside.written(of.name)).let { if (abs(up) == 1) it else MathExpr.Power(it, MathExpr.Number("${abs(up)}")) } }
            .let { factors -> if (factors.isEmpty()) MathExpr.Number("1") else factors.singleOrNull()?.let { (it as? MathExpr.Group)?.body ?: it } ?: MathExpr.Product(factors.map { Factor(Times.NOTHING, it) }) }
        val value = -number * Rational.of(under)
        if (value.isZero && ups.any { it.second < 0 } && ups.any { it.second > 0 }) {
            steps += SolvedStep(Step.LOG_RULES, MathSolver.relation(logarithm(base.of, written(1)), Sign.EQUAL, logarithm(base.of, written(-1))))
            steps += SolvedStep(Step.EXPONENTIAL, MathSolver.relation(written(1), Sign.EQUAL, written(-1)))
            of.rational(whole(product(1)), whole(product(-1)))
            return true
        }
        val to = if (value.isZero) Rational.ONE else base.of?.takeIf { value.isWhole && abs(value.over) <= 40 }?.let { Rational.of(it).power(value.over.toInt()) } ?: return false
        val inside = if (ups.none { it.second < 0 }) written(1) else MathExpr.Fraction(written(1), written(-1))
        steps += SolvedStep(Step.LOG_RULES, MathSolver.relation(logarithm(base.of, inside), Sign.EQUAL, MathSolver.number(value)))
        steps += SolvedStep(Step.EXPONENTIAL, MathSolver.relation(inside, Sign.EQUAL, MathSolver.number(to)))
        of.rational(Quotient(product(1)) / Quotient(product(-1)), whole(Polynomial.of(to)))
        return true
    }

    private class Base(val of: Long?)

    /** `log_2 x` is `ln x / ln 2`: the 2, the same in all of them. e for nothing under it. */
    private fun baseOf(logs: List<Term>, most: Int): Base? = logs.map { term ->
        val up = term.of.entries.singleOrNull { it.key.has(x) }?.value?.takeIf { it.isWhole && it.over in 1..most } ?: return null
        val others = term.of.filterKeys { !it.has(x) }
        if (others.isEmpty()) null else others.entries.singleOrNull()?.takeIf { it.value == -up }?.let { ((it.key as? Atom.Of)?.takeIf { atom -> atom.name == "ln" }?.of?.number)?.takeIf { size -> size.isWhole && size.over > 1 }?.over } ?: return null
    }.distinct().let { if (it.size == 1) Base(it[0]) else null }

    // -------------------------------------------------------------- another letter

    /** [equation] is the whole with the new letter for [what], and [back] what x is for one of its roots. */
    private class Instead(val what: MathExpr, val equation: Polynomial, val back: (MathSolver.Root) -> List<MathSolver.Root>?)

    private fun substitution(all: Form): Boolean {
        if (of.sign != Sign.EQUAL) return false
        val instead = powers(all) ?: logarithm(all) ?: halves(all) ?: return false
        if (instead.equation.degree < 1 || instead.equation.degree == 1 && all.terms.count { it.atoms().isNotEmpty() } < 2) return false
        val roots = throughLetter(instead.what, instead.equation) ?: return false
        val found = roots.flatMap { instead.back(it) ?: return false }.distinctBy { round(it.value) }.sortedBy { it.value }
        if (found.isEmpty()) { of.none(); of.found = { false }; return true }
        of.results(found, null)
        return true
    }

    /** Solves [equation] with a new letter for [what] and puts back what it stood for. Null when its roots have no exact form. */
    private fun throughLetter(what: MathExpr, equation: Polynomial): List<MathSolver.Root>? {
        val letter = MathExpr.Symbol(if (x == "t") "u" else "t")
        val tidy = equation.tidied().first
        steps += SolvedStep(Step.SUBSTITUTE_FOR, MathSolver.relation(letter, Sign.EQUAL, what))
        val line = MathSolver.relation(tidy.written(letter), Sign.EQUAL, MathExpr.Number("0"))
        steps += SolvedStep(Step.SIMPLIFY, line)
        val inner = MathSolver.solve(line) ?: return null
        steps += inner.drop(1).filter { it.step != Step.ABOUT }
        val roots = MathSolver.roots(tidy)
        if (roots.any { !it.isExact }) return null
        if (roots.isNotEmpty()) steps += SolvedStep(Step.SUBSTITUTE_BACK, MathSolver.list(roots.map { MathSolver.relation(what, Sign.EQUAL, it.written) }))
        return roots
    }

    /** `x^4 - 5x^2 + 6 = 0`, by way of the square. Not where fractions solve it: a product shows more there. */
    fun inPowers(all: Polynomial): Boolean {
        if (all[0].isZero || all.exactRoots().first.isNotEmpty()) return false
        val step = all.coefficients.indices.filter { it > 0 && !all[it].isZero }.reduce { a, b -> Rational.common(a.toLong(), b.toLong()).toInt() }
        if (step < 2 || all.degree / step < 2) return false
        val before = steps.size
        val roots = try { throughLetter(MathExpr.Power(of.name, MathExpr.Number("$step")), Polynomial(List(all.degree / step + 1) { all[it * step] })) } catch (_: Unclear) { null }
        val found = roots?.flatMap { t ->
            val size = abs(t.value).pow(1.0 / step)
            val body = if (t.value < 0) MathExpr.Sum(listOf(MathExpr.Sum.Term(MathExpr.Sum.Sign.MINUS, MathSolver.grouped(t.written)))) else t.written
            val written = MathExpr.Root(body, if (step == 2) null else MathExpr.Number("$step"))
            when {
                step % 2 == 0 && t.value < 0 -> emptyList()
                t.value == 0.0 -> listOf(root(0.0, MathExpr.Number("0")))
                step % 2 == 1 -> listOf(root(if (t.value < 0) -size else size, written))
                else -> written.let { plain -> try { rootOf(Form.of(Meaning.of(plain))).written.takeIf { it.has { part -> part is MathExpr.Root } || it is MathExpr.Number } } catch (_: Unclear) { null } ?: plain }.let { listOf(root(-size, MathSolver.negative(it)), root(size, it)) }
            }
        }?.sortedBy { it.value }
        if (found == null) { while (steps.size > before) steps.removeAt(steps.size - 1); return false }
        if (found.isEmpty()) { of.none(); of.roots = emptyList() } else of.results(found, null)
        return true
    }

    /** From powers of the new letter, some of them perhaps negative. */
    private fun polynomial(of: List<Pair<Int, Rational>>): Polynomial? {
        val least = minOf(of.minOf { it.first }, 0)
        val most = of.maxOf { it.first } - least
        if (most > Polynomial.HIGHEST) return null
        return Polynomial(List(most + 1) { up -> of.filter { it.first - least == up }.fold(Rational.ZERO) { sum, it -> sum + it.second } })
    }

    /** `4^x - 5 * 2^x + 4 = 0`, `e^x + e^(-x) = 2` */
    private fun powers(all: Form): Instead? {
        val terms = all.terms.map { term ->
            if (term.of.isEmpty()) return@map null to term.by
            val (atom, up) = term.of.entries.singleOrNull() ?: return null
            (raised(atom)?.takeIf { it.up.degree == 1 }?.let { Raised(it.base, it.up * up) } ?: return null) to term.by
        }
        val powers = terms.mapNotNull { it.first }
        val base = (powers.firstOrNull() ?: return null).base
        if (powers.any { it.base != base }) return null
        val step = powers.map { it.up[1] }.reduce { a, b -> Rational.of(Rational.common(a.over * b.under, b.over * a.under), a.under * b.under) }.let { if (it.sign < 0) -it else it }
        val equation = polynomial(terms.map { (power, by) ->
            if (power == null) 0 to by else {
                val more = power.up[0].let { if (it.isZero) Rational.ONE else if (base == null || !it.isWhole) return null else Rational.of(base).power(it.over.toInt()) }
                (power.up[1] / step).over.toInt() to by * more
            }
        }) ?: return null
        val up = Polynomial(listOf(Rational.ZERO, step)).written(of.name)
        val size = if (base == null) 1.0 else ln(base.toDouble())
        return Instead(MathExpr.Power(base?.let { MathExpr.Number("$it") } ?: MathExpr.Symbol("e"), up), equation) { t ->
            if (t.value <= 0) emptyList() else {
                val value = ln(t.value) / size / step.toDouble()
                listOf(Comparison.nice(Measured(value, abs(value) * 1e-15 + 1e-16))?.let(MathSolver::root) ?: logarithm(base, t.written).let { root(value, if (step == Rational.ONE) it else if (step.over == 1L) MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number("${step.under}")), Factor(Times.NOTHING, it))) else MathExpr.Fraction(if (step.isWhole) it else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number("${step.under}")), Factor(Times.NOTHING, it))), MathExpr.Number("${step.over}"))) })
            }
        }
    }

    /** `ln^2 x - 3 ln x + 2 = 0` */
    private fun logarithm(all: Form): Instead? {
        val (logs, rest) = all.terms.partition { it.atoms().isNotEmpty() }
        val atom = atoms(all).singleOrNull() as? Atom.Of ?: return null
        val inside = atom.of.polynomial(x)?.takeIf { atom.name == "ln" && it.degree == 1 } ?: return null
        val base = baseOf(logs, 6) ?: return null
        val equation = polynomial(logs.map { it.of.getValue(atom).over.toInt() to it.by } + (0 to (Form.of(rest).number ?: return null))) ?: return null
        return Instead(logarithm(base.of, inside.written(of.name)), equation) { t ->
            val value = (base.of?.toDouble() ?: kotlin.math.E).pow(t.value)
            val exact = Comparison.nice(Measured(value, value * 1e-15))
            fun power(): MathExpr = MathExpr.Power(base.of?.let { MathExpr.Number("$it") } ?: MathExpr.Symbol("e"), t.written)
            when {
                exact != null -> listOf(MathSolver.root((exact - inside[0]) / inside[1]))
                inside.coefficients == Polynomial.UNKNOWN.coefficients -> listOf(root(value, if (t.value == 1.0) (power() as MathExpr.Power).base else power()))
                else -> null
            }
        }
    }

    /** `x - 5 sqrt(x) + 4 = 0` */
    private fun halves(all: Form): Instead? {
        if (atoms(all).singleOrNull() !is Atom.Letter || all.terms.any { it.of.size > 1 }) return null
        val two = Rational.of(2)
        val equation = polynomial(all.terms.map { term -> ((term.of.values.singleOrNull() ?: Rational.ZERO) * two).takeIf { it.isWhole && it.sign >= 0 }.let { (it ?: return null).over.toInt() to term.by } }) ?: return null
        return Instead(MathExpr.Root(of.name), equation) { t ->
            if (t.value < 0) emptyList() else listOf(rootOf((Form.of(Meaning.of(t.written)) * Form.of(Meaning.of(t.written))).expanded()))
        }
    }

    // ----------------------------------------------------------------------- sines

    /** All of `start + k * turn`. */
    private class Family(val start: Form, val turn: Form)

    private val k = Form.letter(if (x == "k") "n" else "k")
    /** What came out of a sine, before anything is said of a range. */
    private var families = emptyList<Family>()

    private fun waves(all: Form): Boolean {
        if (of.sign != Sign.EQUAL || of.conditions.isNotEmpty() && !isBetween()) return false
        if (atoms(all).any { it !is Atom.Of || it.name !in WAVES }) return false
        fun waves(form: Form) = atoms(form).map { it as Atom.Of }
        var form = all.parted().first.expanded()
        val angles = waves(form).map { it.of }.distinct()
        if (angles.size > 2 || angles.isEmpty()) return false
        if (angles.size == 2) {
            // sin 2x and cos 2x, by way of x.
            val half = angles.firstOrNull { small -> angles.any { it == small * Rational.of(2) } } ?: return false
            fun wave(name: String) = Form.function(name, half)
            val names = waves(form).filter { it.of == half }.map { it.name }.toSet()
            form = form.changed { atom ->
                if (atom !is Atom.Of || atom.of == half) null else when (atom.name) {
                    "sin" -> wave("sin") * wave("cos") * Rational.of(2)
                    "cos" -> if ("sin" in names) Form.ONE - wave("sin") * wave("sin") * Rational.of(2) else wave("cos") * wave("cos") * Rational.of(2) - Form.ONE
                    else -> throw Unclear()
                }
            }.expanded()
            steps += SolvedStep(Step.WAVE_RULES, MathSolver.relation(form.written(), Sign.EQUAL, MathExpr.Number("0")))
        }
        val angle = waves(form).map { it.of }.distinct().singleOrNull() ?: return false
        val families = ArrayList<Family>()
        // What is in every term may be zero by itself.
        val shared = waves(form).filter { wave -> form.terms.all { (it.of[wave] ?: Rational.ZERO).sign > 0 } }
        if (shared.isNotEmpty() && waves(form).size > 1) {
            val factors = ArrayList<MathExpr>()
            var left = form
            for (wave in shared) { left = Form.of(left.terms.map { Term(it.by, it.of.mapNotNull { (atom, up) -> if (atom != wave) atom to up else if (up == Rational.ONE) null else atom to up - Rational.ONE }.toMap()) }); factors += MathExpr.FunctionCall(wave.name, wave.of.written().let(::argument)) }
            if (left.number == null) factors += MathSolver.grouped(left.written())
            of.add(Step.FACTOR, MathSolver.relation(MathExpr.Product(factors.map { Factor(Times.NOTHING, it) }), Sign.EQUAL, MathExpr.Number("0")))
            val lines = ArrayList<MathExpr>()
            for (wave in shared) { families += basic(wave.name, Form.ZERO, angle) ?: return false; lines += equation(wave.name, angle, Form.ZERO) }
            if (left.number == null) {
                // Only where what is left is as simple as that.
                val wave = waves(left).singleOrNull() ?: return false
                val (name, value) = linear(left, wave) ?: return false
                lines += equation(name, angle, value)
                families += basic(name, value, angle) ?: return false
            }
            steps += SolvedStep(Step.CASES, MathExpr.Listing(lines))
            return finish(families, angle)
        }
        together(form, angle)?.let { (value, shifted) -> return finish(basic("sin", value, shifted) ?: return false, angle) }
        val (name, values) = values(form, angle) ?: return false
        for (value in values) families += basic(name, value, angle) ?: return false
        return finish(families, angle)
    }

    private fun argument(of: MathExpr) = if (of is MathExpr.Sum) MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND) else of
    private fun equation(name: String, angle: Form, value: Form) = MathSolver.relation(MathExpr.FunctionCall(name, argument(angle.written())), Sign.EQUAL, value.written())

    /** `a sin u + b = 0`: which function and what it is. */
    private fun linear(form: Form, wave: Atom.Of): Pair<String, Form>? {
        val (with, rest) = form.terms.partition { wave in it.of }
        if (with.any { it.of.getValue(wave) != Rational.ONE }) return null
        val by = Form.of(with.map { Term(it.by, it.of - wave) })
        if (by.terms.size != 1) return null
        return wave.name to -(Form.of(rest) / by)
    }

    /** `sin x + cos x = 1` is `sqrt 2 sin(x + pi/4) = 1`: what that sine is, and of what. */
    private fun together(form: Form, angle: Form): Pair<Form, Form>? {
        val (sine, cosine) = Atom.Of("sin", angle) to Atom.Of("cos", angle)
        fun part(atom: Atom?) = Form.of(form.terms.filter { term -> if (atom == null) term.atoms().isEmpty() else term.of.any { (it, up) -> it == atom && up == Rational.ONE } && term.atoms().size == 1 }.map { Term(it.by, if (atom == null) it.of else it.of - atom) })
        var (a, b, c) = Triple(part(sine), part(cosine), part(null))
        if (listOf(a, b, c).any { it.isZero || it.terms.size != 1 } || form.terms.size != 3) return null
        if (value(a) < 0) { a = -a; b = -b; c = -c }
        val size = (a * a + b * b).takeIf { it.number != null }?.power(Rational.of(1, 2)) ?: return null
        val shifted = angle + Form.function("arctan", b / a)
        val value = -c / size
        val call = MathExpr.FunctionCall("sin", argument(shifted.written()))
        steps += SolvedStep(Step.WAVE_RULES, MathSolver.relation(if (size == Form.ONE) call else MathExpr.Product(listOf(Factor(Times.NOTHING, size.written()), Factor(Times.NOTHING, call))), Sign.EQUAL, (-c).written()))
        of.add(Step.COLLECT, MathSolver.relation(call, Sign.EQUAL, value.written()))
        return value to shifted
    }

    /** One of the functions of [angle], and all it may be. */
    private fun values(form: Form, angle: Form): Pair<String, List<Form>>? {
        val names = atoms(form).map { (it as Atom.Of).name }.distinct()
        if (names.size == 1) return values(form, Atom.Of(names[0], angle))
        if (names.toSet() != setOf("sin", "cos")) return null
        val (sine, cosine) = Atom.Of("sin", angle) to Atom.Of("cos", angle)
        fun up(term: Term, atom: Atom) = (term.of[atom] ?: Rational.ZERO).takeIf { it.isWhole && it.sign >= 0 }?.over?.toInt() ?: throw Unclear()
        // Of the same degree in both: divided by the cosine as often as that.
        val degree = form.terms.map { up(it, sine) + up(it, cosine) }.distinct().singleOrNull()
        if (degree != null) {
            val tangent = Atom.Of(if (of.given.has { it is MathExpr.FunctionCall && it.name == "tg" }) "tg" else "tan", angle)
            val divided = Form.of(form.terms.map { term -> Term(term.by, (term.of - sine - cosine) + if (up(term, sine) == 0) emptyMap() else mapOf(tangent to Rational.of(up(term, sine).toLong()))) })
            steps += SolvedStep(Step.DIVIDE, MathSolver.relation(divided.written(), Sign.EQUAL, MathExpr.Number("0")), Form.of(listOf(Term(Rational.ONE, mapOf(cosine to Rational.of(degree.toLong()))))).written())
            return values(divided, tangent)
        }
        for ((from, to) in listOf(sine to cosine, cosine to sine)) if (form.terms.all { up(it, from) % 2 == 0 }) {
            val square = Form.ONE - Form.of(listOf(Term(Rational.ONE, mapOf(to to Rational.of(2)))))
            val one = Form.sum(form.terms.map { term -> (0 until up(term, from) / 2).fold(Form.of(listOf(Term(term.by, term.of - from)))) { all, _ -> all * square } })
            steps += SolvedStep(Step.WAVE_RULES, MathSolver.relation(one.written(), Sign.EQUAL, MathExpr.Number("0")))
            return values(one, to)
        }
        return null
    }

    private fun values(form: Form, wave: Atom.Of): Pair<String, List<Form>>? {
        linear(form, wave)?.let { (name, value) ->
            // `sin(2x) = 0.3` is that already.
            val (a, b) = of.given.first!! to of.given.links[0].body
            if (steps.last().step != Step.GIVEN || listOf(a to b, b to a).none { (one, other) -> one is MathExpr.FunctionCall && one.power == null && !other.has { it is MathExpr.FunctionCall } }) of.add(Step.COLLECT, equation(name, wave.of, value))
            return name to listOf(value)
        }
        val equation = polynomial(form.terms.map { term -> if ((term.of - wave).isNotEmpty()) return null else (term.of[wave] ?: Rational.ZERO).let { if (!it.isWhole || it.sign < 0) return null else it.over.toInt() } to term.by }) ?: return null
        val roots = throughLetter(MathExpr.FunctionCall(wave.name, argument(wave.of.written())), equation) ?: return null
        return wave.name to roots.map { Form.of(Meaning.of(it.written)) }
    }

    /** All angles that have the sine [value]. Empty when none has. */
    private fun basic(name: String, value: Form, angle: Form): List<Family>? {
        val size = if (value.isZero) 0.0 else valueOf(value.written())
        val turn = Form.PI_ * Rational.of(2)
        val half = Form.PI_
        val quarter = Form.PI_ * Rational.of(1, 2)
        val isOver = abs(size) > 1 + 1e-12
        fun of(vararg all: Pair<Form, Form>) = all.map { (start, turn) -> Family(start, turn) }
        val found = when (name) {
            "sin" -> if (isOver) of() else if (value.isZero) of(Form.ZERO to half) else if (value.number == Rational.ONE) of(quarter to turn) else if (value.number == -Rational.ONE) of(-quarter to turn)
                else Form.function("arcsin", value).let { of(it to turn, half - it to turn) }
            "cos" -> if (isOver) of() else if (value.isZero) of(quarter to half) else if (value.number == Rational.ONE) of(Form.ZERO to turn) else if (value.number == -Rational.ONE) of(half to turn)
                else Form.function("arccos", value).let { of(it to turn, -it to turn) }
            "tan", "tg" -> of(Form.function(if (name == "tg") "arctg" else "arctan", value) to half)
            "cot", "cotg" -> if (value.isZero) of(quarter to half) else of(Form.function(if (name == "cotg") "arctg" else "arctan", Form.ONE / value) to half)
            else -> return null
        }
        // From the angle to the unknown.
        val parts = angle.terms.partition { term -> term.of.keys.any { it.has(x) } }
        val by = Form.of(parts.first.map { term -> if (term.of.entries.singleOrNull { it.key.has(x) }?.let { it.key is Atom.Letter && it.value == Rational.ONE } == true) Term(term.by, term.of.filterKeys { !it.has(x) }) else return null })
        if (by.terms.size != 1) return null
        val more = Form.of(parts.second)
        return found.map { Family((it.start - more) / by, (it.turn / by).let { turn -> if (turn.terms.single().by.sign < 0) -turn else turn }) }
    }

    /** The start first, whatever its sign. */
    private fun written(start: Form, turn: Form): MathExpr = if (start.isZero) turn.written() else start.written().let { first ->
        MathExpr.Sum((if (first is MathExpr.Sum) first.terms else listOf(MathExpr.Sum.Term(null, first))) + MathExpr.Sum.Term(MathExpr.Sum.Sign.PLUS, turn.written()))
    }

    private fun value(form: Form) = if (form.isZero) 0.0 else valueOf(form.written())

    private fun finish(all: List<Family>, angle: Form): Boolean {
        var families = all.distinctBy { it.start.key + " " + it.turn.key }
        // `pi/2 + 2k pi` and `-pi/2 + 2k pi` are `pi/2 + k pi`.
        merging@ while (true) {
            for (a in families) for (b in families) if (a !== b && a.turn == b.turn) {
                val apart = ((a.start - b.start) / a.turn).number ?: continue
                val whole = apart * Rational.of(2)
                if (!whole.isWhole) continue
                val first = listOf(a, b).minBy { family -> value(family.start).let { if (it < 0) 100 - it else it } }
                families = families.filter { it !== a && it !== b } + if (whole.over % 2 == 0L) first else Family(first.start, first.turn * Rational.of(1, 2))
                continue@merging
            }
            break
        }
        this.families = families
        if (families.isEmpty()) { of.none(); of.found = { false }; return true }
        // Where something was divided by, a solution may not be one.
        val held = families.groupBy { family -> (-3..3).map { of.says.holds(mapOf(x to measured(value(family.start) + it * value(family.turn)))) }.distinct().singleOrNull() ?: return false }
        families = held[true].orEmpty().sortedBy { value(it.start) }
        fun line(of: List<Family>) = MathSolver.list(of.map { family -> MathSolver.relation(this.of.name, Sign.EQUAL, written(family.start, family.turn * k)) })
        this.families = families
        held[false]?.let { steps += SolvedStep(Step.PERIODIC, line(families + it)); steps += SolvedStep(Step.THROWN_OUT, line(it)) }
        if (families.isEmpty()) { of.none(); of.found = { false }; return true }
        steps += SolvedStep(Step.PERIODIC, line(families))
        if (of.conditions.isNotEmpty()) return between()
        if (families.any { isArc(it.start) }) steps += SolvedStep(Step.ABOUT, MathSolver.list(families.map { MathSolver.relation(of.name, Sign.ABOUT, about(it.start, it.turn * k)) }))
        of.found = { point -> families.any { family -> ((point.value - value(family.start)) / value(family.turn)).let { abs(it - kotlin.math.round(it)) < 1e-6 } } }
        return true
    }

    /** An angle that has no other name than `arcsin 0.3`. */
    private fun isArc(form: Form) = form.terms.any { term -> term.of.keys.any { it is Atom.Of } }
    private fun measured(at: Double) = Measured(at, abs(at) * 1e-15 + 1e-15)
    private fun about(start: Form, turn: Form): MathExpr = value(start).let { at ->
        MathExpr.Sum(listOf(MathExpr.Sum.Term(if (at < 0) MathExpr.Sum.Sign.MINUS else null, Comparison.decimal(Measured(abs(at), 1e-15))), MathExpr.Sum.Term(MathExpr.Sum.Sign.PLUS, turn.written())))
    }

    // ------------------------------------------------------------------ sines in a range

    /** Whether the unknown has to be more than one number and less than another. */
    private fun isBetween() = of.conditions.map { it.links[0].first }.let { signs -> signs.any { it == Sign.LESS || it == Sign.AT_MOST } && signs.any { it == Sign.GREATER || it == Sign.AT_LEAST } }

    /** Each of [all] in the range, in order. Null when there are too many to write down. */
    private fun inRange(all: List<Family>): List<Form>? {
        val (low, high) = of.conditions.map { it.links[0].let { (sign, side) -> sign to side.at(emptyMap()).value } }.let { sides ->
            sides.filter { it.first == Sign.GREATER || it.first == Sign.AT_LEAST }.maxOf { it.second } to sides.filter { it.first == Sign.LESS || it.first == Sign.AT_MOST }.minOf { it.second }
        }
        val found = ArrayList<Pair<Double, Form>>()
        for (family in all) {
            val (start, turn) = value(family.start) to value(family.turn)
            if ((high - low) / turn > MANY) return null
            for (times in kotlin.math.floor((low - start) / turn).toInt()..kotlin.math.ceil((high - start) / turn).toInt()) {
                val at = start + times * turn
                if (of.conditions.all { it.holds(mapOf(x to measured(at))) } && found.none { abs(it.first - at) < 1e-9 * (1 + abs(at)) }) found += at to family.start + family.turn * Rational.of(times.toLong())
            }
        }
        return found.sortedBy { it.first }.map { it.second }.takeIf { it.size <= MANY }
    }

    private fun between(): Boolean {
        val all = (inRange(families) ?: return false).map { rootOf(it) to isArc(it) }
        if (all.isEmpty()) { of.none(); return true }
        steps += SolvedStep(Step.IN_RANGE, MathSolver.list(all.map { (root, _) -> MathSolver.relation(of.name, Sign.EQUAL, root.written) }))
        if (all.any { it.second }) steps += SolvedStep(Step.ABOUT, MathSolver.list(all.map { (root, isArc) -> MathSolver.relation(of.name, if (isArc) Sign.ABOUT else Sign.EQUAL, if (isArc) Comparison.decimal(Measured(root.value, 1e-15)) else root.written) }))
        of.roots = all.map { it.first }
        of.found = { point -> all.any { abs(it.first.value - point.value) < 1e-6 * (1 + abs(point.value)) } }
        return true
    }

    /**
     * `sin x > 1/2`. First where both sides are the same, which are the edges, and then which of the stretches in between
     * are meant: of one turn, since it is the same in each. Whatever comes of it is held against many numbers.
     */
    fun waveRanges(): Boolean = try { ranges() } catch (_: Unclear) { false } catch (_: OutOfReach) { false } catch (_: ArithmeticException) { false }

    private fun ranges(): Boolean {
        if (of.conditions.isNotEmpty() && !isBetween()) return false
        val says = of.says
        val equation = MathExpr.Relation(of.given.first, listOf(Link(Sign.EQUAL, of.given.links[0].body)))
        val equal = MoreWays(MathSolver.OneUnknown(equation, Statement.Compare(says.first, listOf(Sign.EQUAL to says.links[0].second), says.places), of.meaning))
        val form = Form.of(says.difference)
        if (!equal.waves(form)) return false
        alone(form.parted().first.expanded())
        val same = equal.families
        val gaps = atoms(form).filterIsInstance<Atom.Of>().flatMap { wave -> when (wave.name) { "tan", "tg" -> basic("cos", Form.ZERO, wave.of) ?: return false; "cot", "cotg" -> basic("sin", Form.ZERO, wave.of) ?: return false; else -> emptyList() } }
        fun holds(at: Double) = try { says.holds(mapOf(x to measured(at))) } catch (_: OutOfReach) { false }
        if (of.conditions.isNotEmpty()) {
            val (where, all) = (inRange(same) ?: return false).map(::rootOf) to (inRange(same + gaps) ?: return false)
            if (where.isNotEmpty()) steps += SolvedStep(Step.SAME_AT, MathSolver.list(where.map { MathSolver.relation(of.name, Sign.EQUAL, it.written) }))
            return of.ranges(all.map(::rootOf), Step.IN_RANGE, isRounded = all.any(::isArc)) != null
        }
        val everywhere = MathSolver.relation(of.name, Sign.IN, MathExpr.Symbol("R", MathExpr.Symbol.Style.BLACKBOARD))
        if (same.isEmpty() && gaps.isEmpty()) {
            // Far enough for degrees too.
            val tried = List(997) { it * 0.71828 - 357.1 }
            if (tried.all(::holds)) steps += SolvedStep(Step.ALWAYS, everywhere) else if (tried.none(::holds)) of.none() else return false
            return true
        }
        // A turn after which everything is as it was.
        val first = (same + gaps)[0].turn
        val shared = (same + gaps).fold(Rational.ONE) { all, family ->
            val by = (family.turn / first).number ?: return false
            Rational.of(all.over / Rational.common(all.over, by.over) * by.over, Rational.common(all.under, by.under))
        }
        val turn = (1L..12L).map { first * (shared * Rational.of(it)) }.firstOrNull { turn -> value(turn).let { by -> (0 until 400).all { i -> (i * by * 0.0025037 + by * 0.00091).let { holds(it) == holds(it + by) } } } } ?: return false
        val once = value(turn)
        val edges = (same + gaps).flatMap { family ->
            val (start, by) = value(family.start) to value(family.turn)
            (0..kotlin.math.round(once / by).toInt() + 1).map { times -> (times - kotlin.math.floor(start / by + 1e-9).toInt()).let { start + it * by to family.start + family.turn * Rational.of(it.toLong()) } }
        }.filter { it.first < once - 1e-9 * once }.sortedBy { it.first }.fold(emptyList<Pair<Double, Form>>()) { all, it -> if (all.isNotEmpty() && it.first - all.last().first < 1e-9 * once) all else all + it }
        if (edges.isEmpty() || edges.size > MANY) return false
        fun edge(i: Int) = edges[i.mod(edges.size)].let { (at, form) -> i.floorDiv(edges.size).let { at + it * once to form + turn * Rational.of(it.toLong()) } }
        val at = edges.map { holds(it.first) }
        val inside = edges.indices.map { holds((edge(it).first + edge(it + 1).first) / 2) }
        fun isAt(i: Int) = at[i.mod(at.size)]
        fun isInside(i: Int) = inside[i.mod(inside.size)]
        if (same.isNotEmpty()) steps += SolvedStep(Step.SAME_AT, MathSolver.list(same.map { MathSolver.relation(of.name, Sign.EQUAL, written(it.start, it.turn * k)) }))
        if (at.all { it } && inside.all { it }) { steps += SolvedStep(Step.ALWAYS, everywhere); return true }
        if (at.none { it } && inside.none { it }) { of.none(); return true }
        class Part(val low: Pair<Double, Form>, val withLow: Boolean, val high: Pair<Double, Form>, val withHigh: Boolean) { val middle get() = (low.first + high.first) / 2 }
        val parts = ArrayList<Part>()
        for (i in edges.indices) {
            // A single point by itself, and a stretch that begins here.
            if (isAt(i) && !isInside(i) && !isInside(i - 1)) parts += Part(edge(i), true, edge(i), true)
            if (!isInside(i) || isInside(i - 1) && isAt(i)) continue
            var end = i + 1
            while (isAt(end) && isInside(end)) end++
            parts += Part(edge(i), isAt(i), edge(end), isAt(end))
        }
        // The one nearest to zero stands for all of its turns.
        val near = parts.map { part ->
            val by = kotlin.math.ceil(-part.middle / once - 0.5 + 1e-9).toLong()
            fun moved(it: Pair<Double, Form>) = it.first + by * once to it.second + turn * Rational.of(by)
            Part(moved(part.low), part.withLow, moved(part.high), part.withHigh)
        }.sortedBy { it.middle }
        fun isIn(x: Double) = near.any { part -> (x - part.low.first).mod(once) < part.high.first - part.low.first }
        if ((0 until 997).map { once * (it * 0.00271828 - 1.31) }.any { x -> edges.none { abs((x - it.first + once / 2).mod(once) - once / 2) < 1e-6 * once } && isIn(x) != holds(x) }) return false
        fun line(write: (Form) -> MathExpr, equal: Sign) = MathSolver.list(near.map { part ->
            if (part.low.first == part.high.first) MathSolver.relation(of.name, equal, write(part.low.second))
            else MathExpr.Relation(write(part.low.second), listOf(Link(if (part.withLow) Sign.AT_MOST else Sign.LESS, of.name), Link(if (part.withHigh) Sign.AT_MOST else Sign.LESS, write(part.high.second))))
        })
        steps += SolvedStep(Step.PERIODIC, line({ written(it, turn * k) }, Sign.EQUAL))
        if (near.any { isArc(it.low.second) || isArc(it.high.second) }) steps += SolvedStep(Step.ABOUT, line({ about(it, turn * k) }, Sign.ABOUT))
        return true
    }

    /** `2 sin x - 1 > 0` is `sin x > 1/2`. */
    private fun alone(form: Form) {
        val wave = atoms(form).singleOrNull() as? Atom.Of ?: return
        val (name, value) = linear(form, wave) ?: return
        val by = Form.of(form.terms.filter { wave in it.of }.map { Term(it.by, it.of - wave) })
        val isTurned = value(by) < 0
        // `sin x > 0.5` is that already, and so is `1/2 < sin x`.
        if (listOf(of.given.first!! to of.given.links[0].body, of.given.links[0].body to of.given.first).any { (one, other) -> one is MathExpr.FunctionCall && one.power == null && !other.has { it is MathExpr.FunctionCall } }) return
        if (isTurned) of.now = MathSolver.TURNED.getValue(of.now)
        of.add(if (isTurned) Step.DIVIDE_AND_TURN else Step.COLLECT, of.related(MathExpr.FunctionCall(name, argument(wave.of.written())), value.written()), if (isTurned) by.written() else null)
    }

    companion object { private const val MANY = 24; val WAVES = setOf("sin", "cos", "tan", "tg", "cot", "cotg") }
}
