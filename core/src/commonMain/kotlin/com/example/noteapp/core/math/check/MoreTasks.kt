package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs

/** What can be asked besides an equation with one unknown: exact roots, several letters, a formula turned round, what a function looks like. */
internal object MoreTasks {
    private val ZERO = MathExpr.Number("0")
    private const val MOST_UNKNOWNS = 3
    private fun number(of: Int) = MathExpr.Number("$of")
    private fun goesOn(line: MathExpr, sign: Sign = Sign.EQUAL) = MathExpr.Relation(null, listOf(Link(sign, line)))
    private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)
    private fun product(of: List<MathExpr>) = of.singleOrNull() ?: MathExpr.Product(of.mapIndexed { i, it -> Factor(if (i > 0 && (it is MathExpr.Number || it is MathExpr.Power && it.base is MathExpr.Number)) Times.DOT else Times.NOTHING, it) })
    private fun raised(base: MathExpr, up: Int) = if (up == 1) base else MathExpr.Power(base, number(up))

    // ------------------------------------------------------------------- whole numbers

    private fun primes(of: Long): Map<Long, Int> {
        val all = LinkedHashMap<Long, Int>()
        var left = of
        var by = 2L
        while (by * by <= left) if (left % by == 0L) { all[by] = (all[by] ?: 0) + 1; left /= by } else by++
        if (left > 1) all[left] = (all[left] ?: 0) + 1
        return all
    }
    private fun written(of: Map<Long, Int>) = if (of.isEmpty()) number(1) else MathExpr.Product(listOf(Factor(Times.NOTHING, ZERO)) + of.map { (prime, up) -> Factor(Times.DOT, raised(MathExpr.Number("$prime"), up)) }).factors.drop(1).let { all -> all.singleOrNull()?.body ?: MathExpr.Product(listOf(Factor(Times.NOTHING, all[0].body)) + all.drop(1)) }
    private fun whole(of: MathExpr): Long? = (of as? MathExpr.Number)?.digits?.takeIf { '.' !in it && it.length <= 12 }?.toLongOrNull()?.takeIf { it > 1 }

    /** `360` as its primes, `gcd(84, 36)` by way of them. */
    fun wholeNumbers(problem: MathExpr): List<SolvedStep>? {
        whole(problem)?.let { size ->
            val primes = primes(size)
            return if (primes.values.sum() < 2) null else listOf(SolvedStep(Step.GIVEN, problem), SolvedStep(Step.PRIME_FACTORS, goesOn(written(primes))))
        }
        val call = problem as? MathExpr.FunctionCall ?: return null
        if (call.name != "gcd" || call.power != null || call.lower != null) return null
        val items = ((call.argument as? MathExpr.Group)?.body as? MathExpr.Listing)?.items?.map { whole(it) ?: return null } ?: return null
        val all = items.map(::primes)
        val shared = all[0].keys.mapNotNull { prime -> all.minOf { it[prime] ?: 0 }.takeIf { it > 0 }?.let { prime to it } }.toMap()
        val lines = items.zip(all) { item, primes -> MathSolver.relation(MathExpr.Number("$item"), Sign.EQUAL, written(primes)) }
        return listOf(SolvedStep(Step.GIVEN, problem), SolvedStep(Step.PRIME_FACTORS, MathSolver.list(lines)), SolvedStep(Step.COMMON_PRIMES, goesOn(written(shared))),
            SolvedStep(Step.RESULT, goesOn(MathExpr.Number("${items.reduce(Rational::common)}")))).let { steps -> if (same(steps[2].line, steps[3].line)) steps - steps[2] else steps }
    }

    // --------------------------------------------------------------- exact values and letters

    private fun form(of: Calc): Form? = try { Form.of(of) } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** `sqrt 72` is `6 sqrt 2`. Null where nothing shorter than a decimal number is known. */
    fun exact(expr: MathExpr, of: Calc): List<SolvedStep>? {
        val steps = ArrayList<SolvedStep>()
        var form = form(of) ?: return null
        val (over, under) = try { form.parted() } catch (_: Unclear) { return null }
        // One over `sqrt 3 - 1`
        val bracket = under.terms.singleOrNull()?.of?.entries?.singleOrNull { (atom, up) -> atom is Atom.Whole && atom.of.terms.size == 2 && up == Rational.ONE }?.key as? Atom.Whole
        if (bracket != null) {
            val other = Form.of(listOf(bracket.of.terms[0], Term(-bracket.of.terms[1].by, bracket.of.terms[1].of)))
            val below = (bracket.of * other).expanded().number ?: return null
            if (below.isZero) return null
            val rest = Form.of(under.terms.map { Term(it.by, it.of - bracket) })
            fun both(vararg of: Form) = of.map { it.written() }.filter { !same(it, number(1)) }.let { it.singleOrNull() ?: product(it.map(MathSolver::grouped)) }
            steps += SolvedStep(Step.TIMES_OTHER_SIGN, goesOn(MathExpr.Fraction(both(over, other), both(rest, bracket.of, other))))
            form = (over * other).expanded() * below.inverse() / rest
        }
        val written = overOne(form.changed { null }.let(::joined))
        val isShort = written.count() <= 24 && !written.has { it is MathExpr.Number && it.digits.length > 9 }
        if (!isShort || same(written, expr) || !isThere(written, of)) return null
        return steps + SolvedStep(Step.RESULT, goesOn(written))
    }

    /** `(sqrt 3 + 1) / 2` rather than two halves. */
    private fun overOne(form: Form): MathExpr {
        val parts = form.terms.fold(1L) { all, it -> all / Rational.common(all, it.by.under) * it.by.under }
        return if (parts > 1 && form.terms.size > 1 && form.terms.all { term -> term.of.all { it.value.sign > 0 } }) MathExpr.Fraction((form * Rational.of(parts)).written(), MathExpr.Number("$parts")) else form.written()
    }

    /** `sqrt 2 sqrt 3` under one root. */
    private fun joined(form: Form): Form = Form.sum(form.terms.map { term ->
        val roots = term.of.filter { (atom, up) -> up == Rational.of(1, 2) && atom is Atom.Whole && atom.of.number != null }.keys
        if (roots.size < 2) Form.of(listOf(term)) else Form.of(listOf(Term(term.by, term.of - roots))) * Form.number(roots.fold(Rational.ONE) { all, it -> all * (it as Atom.Whole).of.number!! }).power(Rational.of(1, 2))
    })

    private fun MathExpr.count(): Int = 1 + parts.sumOf { it.count() }
    private fun isThere(written: MathExpr, of: Calc) = try { Comparison.equality(of, Meaning.reading(isRadian = false, isUnitKnown = true).of(written)) == Equality.ALWAYS } catch (_: Unclear) { false }

    /** `(x^3 + 2x^2 - 5) / (x + 1)` as a sum of powers and what is left over. */
    fun dividedOut(quotient: Quotient, name: MathExpr): MathExpr? {
        if (quotient.under.degree < 1 || quotient.over.degree < quotient.under.degree) return null
        val (result, rest) = quotient.over.dividedBy(quotient.under)
        if (rest.isZero) return null
        val (over, by) = rest.tidied()
        val (under, less) = quotient.under.tidied()
        val left = less / by
        val top = over * Rational.of(left.over)
        val isMinus = top.lead.sign < 0
        val fraction = MathExpr.Fraction((if (isMinus) top * -Rational.ONE else top).written(name), (under * Rational.of(left.under)).written(name))
        val written = result.written(name)
        return Sum((if (written is Sum) written.terms else listOf(Sum.Term(null, written))) + Sum.Term(if (isMinus) Sum.Sign.MINUS else Sum.Sign.PLUS, fraction))
    }

    /** `(a + b)^2`, `(a^2 - b^2) / (a - b)`, `sin^2 x + cos^2 x` */
    fun letters(expr: MathExpr, of: Calc): List<SolvedStep>? {
        val steps = arrayListOf(SolvedStep(Step.GIVEN, expr))
        fun goOn(step: Step, line: MathExpr) { if (!same(line, (steps.last().line as? MathExpr.Relation)?.links?.last()?.body ?: steps.last().line) && isThere(line, of)) steps += SolvedStep(step, goesOn(line)) }
        val form = form(of) ?: return null
        val (over, under) = form.parted().let { (a, b) -> a.expanded() to b.expanded() }
        if (listOf(over, under).any { part -> part.terms.any { term -> term.of.any { (atom, up) -> atom !is Atom.Letter || !up.isWhole || up.sign < 0 } } }) {
            val plain = form.expanded().written()
            if (plain.count() < expr.count()) goOn(Step.SIMPLIFY, plain)
            return steps.takeIf { it.size > 1 }
        }
        var (above, below) = over to under
        if (below.number == null) {
            val unders = ArrayList<Form>()
            expr.has { part -> if (part is MathExpr.Fraction) unders += Form.of(Meaning.of(part.under)).expanded(); false }
            val nowhere = (unders.filter { under -> under.number == null && under.terms.all { term -> term.of.keys.all { it is Atom.Letter } } }.flatMap(::factors) + factors(below)).map { it.first.written() }.distinctBy(MathPrinter::latex)
            steps += SolvedStep(Step.NOT_ALLOWED, MathSolver.list(nowhere.map { MathSolver.relation(it, Sign.NOT_EQUAL, ZERO) }))
            for ((factor, times) in factors(below)) repeat(times) { divided(above, factor)?.let { less -> above = less; below = divided(below, factor)!! } }
            val number = below.number
            val line = if (number != null) (above * number.inverse()).written() else MathExpr.Fraction(above.written(), below.written())
            if (!same(line, expr)) goOn(if (expr is MathExpr.Fraction) Step.CANCEL else Step.SIMPLIFY, line)
            return steps.takeIf { it.last().step != Step.NOT_ALLOWED }
        }
        val plain = (above * below.number!!.inverse())
        goOn(Step.SIMPLIFY, plain.written())
        val factors = factors(plain)
        // Multiplied out just now: nobody wants it back.
        if (expr is Sum && factors.sumOf { it.second } > 1) goOn(Step.FACTOR, written(factors, plain))
        return steps.takeIf { it.size > 1 }
    }

    private fun written(factors: List<Pair<Form, Int>>, of: Form): MathExpr {
        val rest = factors.fold(of) { left, (factor, times) -> (0 until times).fold(left) { it, _ -> divided(it, factor)!! } }.number!!
        val all = factors.map { (factor, times) -> raised(MathSolver.grouped(factor.written()), times) }
        val size = if (rest.sign < 0) -rest else rest
        val made = product((if (size == Rational.ONE) emptyList() else listOf(size.written())) + all)
        return if (rest.sign < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, made))) else made
    }

    private fun Term.up(letter: Atom) = of[letter]?.over?.toInt() ?: 0

    /** What it is a product of, without the number before it. */
    private fun factors(of: Form): List<Pair<Form, Int>> {
        if (of.isZero) return emptyList()
        val letters = of.terms.flatMap { it.of.keys }.distinct().sortedBy { it.key }
        val shared = letters.associateWith { letter -> of.terms.minOf { it.up(letter) } }.filterValues { it > 0 }
        val single = shared.map { (letter, up) -> Form.letter((letter as Atom.Letter).name) to up }
        var rest = Form.of(of.terms.map { term -> Term(term.by, term.of.mapValues { (atom, up) -> up - Rational.of((shared[atom] ?: 0).toLong()) }.filterValues { !it.isZero }) })
        if (rest.terms.size < 2) return single
        rest = (rest * content(rest).inverse())
        return single + (squares(rest) ?: byOne(rest) ?: listOf(rest to 1))
    }

    private fun content(of: Form) = Rational.of(of.terms.fold(0L) { all, it -> Rational.common(all, it.by.over) }, of.terms.fold(1L) { all, it -> all / Rational.common(all, it.by.under) * it.by.under }).let { if (lead(of).by.sign < 0) -it else it }

    private fun root(of: Term): Form? {
        if (of.of.values.any { it.over % 2 != 0L }) return null
        return Form.of(listOf(Term(of.by.root(2) ?: return null, of.of.mapValues { it.value * Rational.of(1, 2) })))
    }

    /** `4a^2 - 9b^4` */
    private fun squares(of: Form): List<Pair<Form, Int>>? {
        val (plus, minus) = of.terms.takeIf { it.size == 2 }?.partition { it.by.sign > 0 } ?: return null
        val (a, b) = (root(plus.singleOrNull() ?: return null) ?: return null) to (root(minus.single().let { Term(-it.by, it.of) }) ?: return null)
        return listOf(a + b to 1, a - b to 1)
    }

    /** All its terms of the same degree in two letters, or in one: found by letting the second one be 1. */
    private fun byOne(of: Form): List<Pair<Form, Int>>? {
        val letters = of.terms.flatMap { it.of.keys }.distinct().sortedBy { it.key }
        if (letters.size !in 1..2) return null
        val degree = of.terms.maxOf { term -> letters.sumOf { term.up(it) } }
        if (letters.size == 2 && of.terms.any { term -> letters.sumOf { term.up(it) } != degree } || degree > 12) return null
        val (a, b) = Form.letter((letters[0] as Atom.Letter).name) to (letters.getOrNull(1)?.let { Form.letter((it as Atom.Letter).name) } ?: Form.ONE)
        val (roots, rest) = Polynomial(List(degree + 1) { up -> of.terms.filter { it.up(letters[0]) == up }.fold(Rational.ZERO) { sum, it -> sum + it.by } }).exactRoots()
        if (roots.isEmpty()) return null
        fun back(from: Polynomial) = Form.sum(from.coefficients.mapIndexed { up, by -> if (by.isZero) Form.ZERO else a.power(Rational.of(up.toLong())) * b.power(Rational.of((from.degree - up).toLong())) * by }.reversed())
        // The highest power first.
        return roots.groupingBy { it }.eachCount().map { (root, times) -> back(Polynomial(listOf(-root, Rational.ONE)).tidied().first) to times } + if (rest.degree > 0) listOf(back(rest) to 1) else emptyList()
    }

    /** The first one, were all the terms in the order of a dictionary. */
    private fun lead(of: Form): Term {
        val letters = of.terms.flatMap { it.of.keys }.distinct().sortedBy { it.key }
        return of.terms.maxWith { a, b -> letters.firstNotNullOfOrNull { (a.up(it) - b.up(it)).takeIf { apart -> apart != 0 } } ?: 0 }
    }

    /** What [by] has to be multiplied with for [of], if there is anything. */
    private fun divided(of: Form, by: Form): Form? {
        val all = (of.terms + by.terms).flatMap { it.of.keys }.distinct().sortedBy { it.key }
        fun first(form: Form) = form.terms.maxWith { a, b -> all.firstNotNullOfOrNull { (a.up(it) - b.up(it)).takeIf { apart -> apart != 0 } } ?: 0 }
        var rest = of
        var result = Form.ZERO
        repeat(100) {
            if (rest.isZero) return result
            val next = Form.of(listOf(first(rest))) / Form.of(listOf(first(by)))
            if (next.terms.single().of.values.any { it.sign < 0 }) return null
            result += next
            rest -= next * by
        }
        return null
    }

    // ------------------------------------------------------------------ equations with letters

    /** `ax + b = 0` for x, and `S = pi r^2` for each letter that is not alone already. */
    fun rearranged(given: MathExpr.Relation, says: Statement.Compare): List<SolvedStep>? {
        if (!says.isEquation || says.vars.size < 2) return null
        val alone = (says.first as? Calc.Var)?.name?.takeIf { it !in says.links[0].second.vars }
        val steps = arrayListOf(SolvedStep(Step.GIVEN, given))
        if (alone == null) {
            val unknown = UNKNOWNS.firstOrNull { it in says.vars }
            if (unknown == null) {
                for (letter in says.vars.sorted().take(MOST)) stands(letter, says, steps, isShown = false)
                return steps.takeIf { it.size > 1 }
            }
            // `x + y = 3` has two of them, and neither is just a letter.
            if (says.vars.count { it in UNKNOWNS } > 1) return null
            return if (stands(unknown, says, steps, isShown = true)) steps else null
        }
        for (letter in says.links[0].second.vars.sorted().take(MOST)) stands(letter, says, steps, isShown = false)
        return steps.takeIf { it.size > 1 }
    }

    /** Gets [letter] to stand alone. */
    private fun stands(letter: String, says: Statement.Compare, steps: MutableList<SolvedStep>, isShown: Boolean): Boolean {
        val name = MathSolver.name(letter)
        val all = (form(says.difference) ?: return false).parted().first.expanded()
        val of = Atom.Letter(letter)
        val powers = all.terms.groupBy { it.of[of] ?: Rational.ZERO }
        if (powers.keys.any { !it.isWhole || it.sign < 0 } || all.terms.any { term -> term.of.keys.any { it != of && it.has(letter) } }) return false
        fun part(up: Int) = Form.of(powers[Rational.of(up.toLong())].orEmpty().map { Term(it.by, it.of - of) })
        val ups = powers.keys.filter { !it.isZero }.map { it.over.toInt() }
        fun add(step: Step, line: MathExpr, by: MathExpr? = null) { if (!same(steps.last().line, line)) steps += SolvedStep(step, line, by) }
        fun hasMinus(form: Form) = form.terms.count { it.by.sign < 0 } * 2 > form.terms.size
        fun fraction(over: Form, under: Form): MathExpr {
            val (a, b) = if (hasMinus(under)) -over to -under else over to under
            return if (b.terms.size == 1) overOne(a / b) else MathExpr.Fraction(a.written(), b.written())
        }
        fun result(line: MathExpr): Boolean {
            val relation = MathSolver.relation(name, Sign.EQUAL, line)
            if (!isRight(letter, line, says)) return false
            if (isShown) add(Step.RESULT, relation) else steps += SolvedStep(Step.REARRANGE, relation, name)
            return true
        }
        if (ups.size == 1) {
            val up = ups[0]
            var (by, rest) = part(up) to -part(0)
            if (hasMinus(by)) { by = -by; rest = -rest }
            val before = steps.size
            if (isShown) add(Step.COLLECT, MathSolver.relation(product(listOf(by.written()).filter { !same(it, number(1)) }.map(MathSolver::grouped) + raised(name, up)), Sign.EQUAL, rest.written()))
            if (up == 1) {
                if (isShown && by.number == null) steps += SolvedStep(Step.NOT_ALLOWED, MathSolver.relation(by.written(), Sign.NOT_EQUAL, ZERO))
                return result(fraction(rest, by)).also { if (!it) while (steps.size > before) steps.removeAt(steps.size - 1) }
            }
            if (rest.isZero) return false
            val inside = MathExpr.Root(fraction(rest, by), if (up == 2) null else number(up))
            // Only a formula in which everything is a size knows which of the two it is.
            val whole = (rest / by).takeIf { by.terms.size == 1 && it.terms.size == 1 && isShown }?.power(Rational.of(1, up.toLong()))?.takeIf { root -> root.terms.single().of.all { (atom, times) -> times.isWhole && (atom is Atom.Letter || atom is Atom.Of && atom.name == "abs") } }?.changed { (it as? Atom.Of)?.takeIf { bars -> bars.name == "abs" }?.of }?.written()
            val line = if (up % 2 == 0 && isShown) Sum(listOf(Sum.Term(Sum.Sign.PLUS_MINUS, whole ?: inside))) else whole ?: inside
            return result(line).also { if (!it) while (steps.size > before) steps.removeAt(steps.size - 1) }
        }
        if (!isShown || ups.toSet() != setOf(1, 2)) return false
        val (a, b, c) = Triple(part(2), part(1), part(0))
        val before = steps.size
        add(Step.TO_ZERO, MathSolver.relation(all.written(), Sign.EQUAL, ZERO))
        val discriminant = (b * b - (a * c).expanded() * Rational.of(4)).expanded()
        steps += SolvedStep(Step.DISCRIMINANT, MathSolver.relation(MathExpr.Symbol("D"), Sign.EQUAL, discriminant.written()))
        val surd = if (discriminant.terms.size == 1) discriminant.power(Rational.of(1, 2)).written() else MathExpr.Root(discriminant.written())
        val line = MathExpr.Fraction(Sum((-b).written().let { if (it is Sum) it.terms else listOf(Sum.Term(null, it)) } + Sum.Term(Sum.Sign.PLUS_MINUS, surd)), (a * Rational.of(2)).written())
        if (!discriminant.isZero && isRight(letter, line, says)) { steps += SolvedStep(Step.FORMULA, MathSolver.relation(name, Sign.EQUAL, line)); return true }
        while (steps.size > before) steps.removeAt(steps.size - 1)
        return false
    }

    /** Whether the equation holds with [line] for [letter], whatever the others are. */
    private fun isRight(letter: String, line: MathExpr, says: Statement.Compare): Boolean = try {
        val value = Statement.of(MathSolver.relation(MathSolver.name(letter), Sign.EQUAL, line), Meaning.reading(isRadian = false, isUnitKnown = true))
        (if (value is Statement.AnyOf) value.of else listOf(value)).all { one ->
            val put = (one as Statement.Compare).links[0].second
            Comparison.equality(says.first!!.replaced { if (it.name == letter) put else null }, says.links[0].second.replaced { if (it.name == letter) put else null }).let { it == Equality.ALWAYS || it == Equality.WHERE_POSITIVE }
        }
    } catch (_: Unclear) { false }

    // ----------------------------------------------------------------------- two unknowns

    /**
     * Equations with a curve in them, for as many unknowns: one letter by way of the others, put into the rest, until there
     * is one left. Null when no letter can be got to stand alone without a root or without losing a solution.
     */
    fun system(problem: List<MathExpr>, equations: List<Statement.Compare>): List<SolvedStep>? {
        val names = equations.flatMap { it.vars }.distinct().sorted()
        val steps = arrayListOf(SolvedStep(Step.GIVEN, together(problem)))
        val points = points(problem, equations, names, steps) ?: return null
        if (points.isEmpty()) return steps
        for (point in points) steps += SolvedStep(Step.RESULT, MathExpr.Listing(names.map { MathSolver.relation(MathSolver.name(it), Sign.EQUAL, point.getValue(it).written) }))
        return steps
    }

    /** Every point where all of [equations] are so. Null when they cannot be found, and empty when there is none. */
    fun points(equations: List<Pair<MathExpr, Statement.Compare>>): List<Map<String, MathSolver.Root>>? =
        try { points(equations.map { it.first }, equations.map { it.second }, equations.flatMap { it.second.vars }.distinct().sorted(), ArrayList()) } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    private fun together(problem: List<MathExpr>) = problem.singleOrNull() ?: MathExpr.Matrix(problem.map { listOf(it) }, MathExpr.Matrix.Kind.CASES)

    private fun points(problem: List<MathExpr>, equations: List<Statement.Compare>, names: List<String>, steps: MutableList<SolvedStep>): List<Map<String, MathSolver.Root>>? {
        if (names.size !in 2..MOST_UNKNOWNS || equations.size != names.size || problem.size != names.size || equations.any { !it.isEquation || it.vars.isEmpty() }) return null
        // The simplest first: a letter that stands alone, then one that can be got to.
        val ways = equations.indices.flatMap { i -> names.reversed().mapNotNull { name ->
            val all = form(equations[i].difference)?.parted()?.first?.expanded() ?: return@mapNotNull null
            val of = Atom.Letter(name)
            val with = all.terms.filter { of in it.of }
            if (with.isEmpty() || with.any { it.of[of] != Rational.ONE }) return@mapNotNull null
            val by = Form.of(with.map { Term(it.by, it.of - of) })
            if (by.terms.size != 1) return@mapNotNull null
            // `xy = x` is so for x = 0 too, and dividing would lose that.
            if (by.number == null && by.terms[0].of.keys.any { other -> (all.terms - with.toSet()).all { other in it.of } }) return@mapNotNull null
            // With more letters, both may be 0 at once.
            if (by.number == null && names.size > 2) return@mapNotNull null
            Triple(i, name, -(Form.of(all.terms - with.toSet())) / by)
        } }.sortedBy { (_, _, value) -> value.terms.size + (if (value.terms.any { term -> term.of.values.any { it != Rational.ONE } }) 10 else 0) }
        val before = steps.size
        for ((i, name, value) in ways) {
            while (steps.size > before) steps.removeAt(steps.size - 1)
            try { without(name, value, i, problem, equations, names, steps)?.let { return it } } catch (_: Unclear) { continue } catch (_: OutOfReach) { continue }
        }
        return null
    }

    /** With [value] in the place of [name], which equation [i] says it is. */
    private fun without(name: String, value: Form, i: Int, problem: List<MathExpr>, equations: List<Statement.Compare>, names: List<String>, steps: MutableList<SolvedStep>): List<Map<String, MathSolver.Root>>? {
        val left = names - name
        val written = value.written()
        val alone = MathSolver.relation(MathSolver.name(name), Sign.EQUAL, written)
        if (!same(alone, problem[i])) steps += SolvedStep(Step.EXPRESS, alone, MathSolver.name(name))
        fun put(expr: MathExpr): MathExpr = if (expr == MathSolver.name(name)) (if (written is MathExpr.Symbol || written is MathExpr.Number) written else MathExpr.Group(Bracket.ROUND, written, Bracket.ROUND))
            else expr.rebuilt { part -> put(part).let { made -> if (made !== part && made is MathExpr.Number && expr is MathExpr.Product) MathExpr.Group(Bracket.ROUND, made, Bracket.ROUND) else made } }
        val lines = (problem.indices - i).map { (problem[it] as MathExpr.Relation).let { relation -> MathExpr.Relation(relation.first?.let { bare(put(it)) }, relation.links.map { Link(it.sign, bare(put(it.body))) }) } }
        steps += SolvedStep(Step.SUBSTITUTE, together(lines), MathSolver.name(name))
        val says = lines.map { Statement.of(it, Meaning.fit(it)) as? Statement.Compare ?: return null }
        val found: List<Map<String, MathSolver.Root>> = if (left.size == 1) {
            if (says[0].vars != left.toSet()) return null
            val one = MathSolver.OneUnknown(lines[0] as MathExpr.Relation, says[0], Meaning.fit(lines[0]))
            val inner = one.solve() ?: return null
            val roots = one.roots ?: if (inner.last().step == Step.NO_SOLUTION) emptyList() else return null
            steps += inner.drop(1).filter { it.step != Step.ABOUT }
            roots.map { mapOf(left[0] to it) }
        } else {
            // One that says nothing any more leaves a whole curve of them.
            if (says.any { it.vars.isEmpty() } || says.flatMap { it.vars }.toSet() != left.toSet()) return null
            val inner = ArrayList<SolvedStep>()
            val point = LinearSystem.solution(says)
            if (point != null) {
                inner += MathSolver.solve(lines) ?: return null
                inner.removeAt(0)
                steps += inner
                listOf(point.mapValues { MathSolver.root(it.value) })
            } else (points(lines, says, left, inner) ?: return null).also { points ->
                steps += inner
                for (at in points) steps += SolvedStep(Step.RESULT, MathExpr.Listing(left.map { MathSolver.relation(MathSolver.name(it), Sign.EQUAL, at.getValue(it).written) }))
            }
        }
        return found.map { point ->
            val at = point.entries.fold(value) { form, (letter, root) -> form.with(letter, Form.of(Meaning.of(root.written))) }.expanded()
            val known = point.mapValues { it.value.measured }
            val all = point + (name to MathSolver.Root(Meaning.of(written).at(known).value, at.written(), point.values.all { it.isExact }))
            // Not what solves it, or not so that it could be told.
            if (equations.any { !it.holds(all.mapValues { root -> root.value.measured }) }) return null
            all
        }
    }

    private fun bare(expr: MathExpr) = if (expr is MathExpr.Group && expr.open == Bracket.ROUND) expr.body else expr

    // --------------------------------------------------------------------------- functions

    /** `f(x, y) = x^2 y`: its slopes along each letter, and the slopes of those. */
    private fun field(problem: MathExpr): List<SolvedStep>? {
        val (name, letters) = Meaning.field(problem) ?: return null
        val body = (problem as MathExpr.Relation).links.singleOrNull()?.body ?: return null
        val form = try { Form.of(Meaning.reading(isRadian = true).of(body)) } catch (_: Unclear) { return null }
        if (form.isZero || letters.size > MOST_UNKNOWNS || letters.none { form.has(it) }) return null
        fun d(of: MathExpr?, order: Int = 1) = MathExpr.Differential(of, if (order == 1) null else number(order), partial = true)
        val steps = arrayListOf(SolvedStep(Step.GIVEN, problem))
        val function = MathExpr.Symbol(name)
        val slopes = letters.map { letter -> letter to form.slope(letter) }
        for ((letter, slope) in slopes) steps += SolvedStep(Step.PARTIAL, MathSolver.relation(MathExpr.Fraction(d(function), d(MathSolver.name(letter))), Sign.EQUAL, slope.written()), MathSolver.name(letter))
        // The order makes no difference, so each pair of letters once.
        for ((i, one) in slopes.withIndex()) for (other in letters.drop(i)) {
            val under = if (other == one.first) MathExpr.Power(d(MathSolver.name(other)), number(2)) else MathExpr.Product(listOf(Factor(Times.NOTHING, d(MathSolver.name(one.first))), Factor(Times.NOTHING, d(MathSolver.name(other)))))
            steps += SolvedStep(Step.PARTIAL, MathSolver.relation(MathExpr.Fraction(d(function, 2), under), Sign.EQUAL, one.second.slope(other).written()), MathSolver.name(other))
        }
        return steps
    }

    /** `f(x) = x^3 - 3x`: where it is zero, how it rises and falls, its highest and lowest points and where it bends the other way. */
    fun function(problem: MathExpr): List<SolvedStep>? {
        field(problem)?.let { return it }
        val relation = (problem as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.links[0].sign == Sign.EQUAL } ?: return null
        val first = relation.first
        val call = (first as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING }
        val function = (if (call != null) call[0].body else first) as? MathExpr.Symbol ?: return null
        val body = try { Meaning.reading(isRadian = true).of(relation.links[0].body) } catch (_: Unclear) { return null }
        val x = body.vars.singleOrNull() ?: return null
        val name = MathSolver.name(x)
        if (if (call != null) function.name !in setOf("f", "g", "h", "F") || (call[1].body as? MathExpr.Group)?.body != name else function.name != "y") return null
        val quotient = body.quotient(x) ?: return null
        if (call == null && quotient.under.degree < 1 && quotient.over.degree < 2 || quotient.over.degree < 1 && quotient.under.degree < 1) return null
        fun at(primes: Int, of: MathExpr): MathExpr {
            val prime = (0 until primes).fold(function as MathExpr) { all, _ -> MathExpr.Postfix(all, MathExpr.Postfix.Sign.PRIME) }
            return if (call == null && of == name) prime else MathExpr.Product(listOf(Factor(Times.NOTHING, prime), Factor(Times.NOTHING, MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND))))
        }
        val steps = arrayListOf(SolvedStep(Step.GIVEN, problem))
        MathSolver.excluded(quotient, name)?.let { steps += SolvedStep(Step.NOT_ALLOWED, it) }
        val gaps = quotient.unders.flatMap { MathSolver.roots(it) }
        fun isIn(root: MathSolver.Root) = gaps.none { it.measured isAt root.measured }
        fun line(roots: List<MathSolver.Root>) = if (roots.isEmpty()) MathSolver.relation(name, Sign.IN, MathExpr.Symbol("emptyset")) else MathSolver.list(roots.map { MathSolver.relation(name, if (it.isExact) Sign.EQUAL else Sign.ABOUT, it.written) })
        fun slope(of: Quotient): Quotient = if (of.under.degree < 1) Quotient(of.over.slope() * of.under.lead.inverse(), unders = of.unders) else
            Quotient(of.over.slope() * of.under - of.over * of.under.slope(), of.under * of.under, of.unders).let { made -> made.over.common(made.under).let { shared -> if (shared.degree < 1) made else Quotient(made.over.dividedBy(shared).first, made.under.dividedBy(shared).first, made.unders) } }
        fun written(of: Quotient) = MathSolver.whole(of, false).let { (over, under) -> if (under.degree == 0 && under.lead == Rational.ONE) over.written(name) else if (over.degree == 0 && over.lead.sign < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, MathExpr.Fraction((-over.lead).written(), MathSolver.factored(under, name) ?: under.written(name))))) else MathExpr.Fraction(MathSolver.factored(over, name) ?: over.written(name), MathSolver.factored(under, name) ?: under.written(name)) }
        fun sign(of: Quotient, near: Double) = (of.over.at(near) / of.under.at(near)).compareTo(0.0)
        /** Before and after [root], nearer than anything else that happens. */
        fun turns(of: Quotient, root: MathSolver.Root): Pair<Int, Int> {
            val others = (MathSolver.roots(of.over) + gaps).map { abs(it.value - root.value) }.filter { it > 1e-9 }
            val step = minOf(others.minOrNull() ?: 1.0, 1.0) / 2
            return sign(of, root.value - step) to sign(of, root.value + step)
        }
        fun point(root: MathSolver.Root): MathExpr {
            val value = Measured(quotient.over.at(root.value) / quotient.under.at(root.value), 1e-13)
            val exact = if (!root.isExact) null else try { form(body)?.with(x, Form.of(Meaning.of(root.written)))?.expanded()?.written()?.takeIf { it.count() < 12 } } catch (_: Unclear) { null }
            return MathSolver.relation(at(0, root.written).let { if (call == null) MathExpr.Product(listOf(Factor(Times.NOTHING, function), Factor(Times.NOTHING, MathExpr.Group(Bracket.ROUND, root.written, Bracket.ROUND)))) else it }, if (exact != null) Sign.EQUAL else Sign.ABOUT, exact ?: Comparison.written(value).first)
        }
        steps += SolvedStep(Step.ZEROS, line(MathSolver.roots(quotient.over).filter(::isIn)))
        val rises = slope(quotient)
        steps += SolvedStep(Step.DERIVE, MathSolver.relation(at(1, name), Sign.EQUAL, written(rises)))
        if (rises.over.degree < 1) return steps.takeIf { call != null || rises.under.degree > 0 }.also { if (rises.under.degree > 0) steps += SolvedStep(Step.STATIONARY, line(emptyList())) }
        val flat = MathSolver.roots(rises.over).filter(::isIn)
        steps += SolvedStep(Step.STATIONARY, line(flat))
        val (high, low) = flat.filter { turns(rises, it) == 1 to -1 } to flat.filter { turns(rises, it) == -1 to 1 }
        if (high.isNotEmpty()) steps += SolvedStep(Step.MAXIMUM, MathSolver.list(high.map(::point)))
        if (low.isNotEmpty()) steps += SolvedStep(Step.MINIMUM, MathSolver.list(low.map(::point)))
        val bends = slope(rises)
        steps += SolvedStep(Step.DERIVE, MathSolver.relation(at(2, name), Sign.EQUAL, written(bends)))
        if (bends.over.degree < 1) return steps
        val other = MathSolver.roots(bends.over).filter(::isIn).filter { turns(bends, it).let { (a, b) -> a != b } }
        if (other.isNotEmpty()) steps += SolvedStep(Step.INFLECTION, MathSolver.list(other.map(::point)))
        return steps
    }

    private val UNKNOWNS = listOf("x", "y", "z")
    private const val MOST = 5
}
