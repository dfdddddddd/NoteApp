package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.check.Form.Companion.bracketed

/** Finds what has a given slope, in the ways taught at school and in the first year after it. */
internal class Integrals(private val taken: Set<String>) {
    /** One line on the way. @param isWhole a result in another letter, that wants its constant. */
    class Line(val step: Step, val line: MathExpr, val by: MathExpr? = null, val isWhole: Boolean = false)
    class Way(val of: Form, val steps: List<Line> = emptyList())

    private val half = Rational.of(1, 2)
    private fun r(over: Long, under: Long = 1) = Rational.of(over, under)
    private fun ln(of: Form) = Form.function("ln", Form.function("abs", of))

    fun integrate(of: Form, x: String, deep: Int = 0): Way? {
        if (deep > MOST_DEEP) return null
        val terms = of.terms.map { parted(it, x) }
        val direct = terms.map { (constant, rest) -> direct(rest, x)?.let { constant * it } }
        if (direct.all { it != null }) return Way(Form.sum(direct.map { it!! }))
        if (of.terms.size == 1) return single(terms[0].first, terms[0].second, x, deep)
        // All of it together, as `(x + 1) / (x^2 + 2x)`, or else each for itself.
        substituted(of, x, deep, isWhole = true)?.let { return it }
        fraction(of, x, deep)?.let { return it }
        val ways = terms.mapIndexed { i, (constant, rest) -> direct[i]?.let { Way(it) } ?: single(constant, rest, x, deep) ?: return null }
        val split = Polynomial.sum(of.terms.map { term -> term.by.sign to CalculusSolver.integral(Term(if (term.by.sign < 0) -term.by else term.by, term.of).form(), x) })
        return Way(Form.sum(ways.map { it.of }), listOf(Line(Step.TERM_BY_TERM, split)))
    }

    /** What does not change with [x], and what does. */
    private fun parted(term: Term, x: String): Pair<Form, Form> = Term(term.by, term.of.filterKeys { !it.has(x) }).form() to Term(Rational.ONE, term.of.filterKeys { it.has(x) }).form()

    private fun scaled(way: Way, by: Form) = if (by == Form.ONE) way else Way(way.of * by, way.steps)

    private fun single(constant: Form, rest: Form, x: String, deep: Int): Way? {
        val whole = constant * rest
        substituted(whole, x, deep)?.let { return it }
        fraction(whole, x, deep)?.let { return it }
        parts(constant, rest, x, deep)?.let { return it }
        turnedRound(whole, x, deep)?.let { return it }
        rewritten(rest)?.let { other -> integrate(constant * other, x, deep + 1)?.let { way -> return Way(way.of, listOf(Line(Step.SIMPLIFY, CalculusSolver.integral(constant * other, x))) + way.steps) } }
        val expanded = whole.expanded()
        if (expanded != whole) return integrate(expanded, x, deep + 1)?.let { way -> Way(way.of, listOf(Line(Step.SIMPLIFY, CalculusSolver.integral(expanded, x))) + way.steps) }
        return null
    }

    // ---------------------------------------------------------------------- the table

    /** a of `a x + b`. */
    private fun linear(of: Form, x: String): Form? = try { of.slope(x).takeIf { !it.has(x) && !it.isZero } } catch (_: Unclear) { null }

    private fun direct(rest: Form, x: String): Form? {
        val by = rest.terms.single().by
        if (by != Rational.ONE) return direct(rest * by.inverse(), x)?.times(by)
        if (rest == Form.ONE) return Form.letter(x)
        // `sin x / cos x`
        rest.terms.single().of.takeIf { it.size == 2 }?.entries?.sortedBy { it.value }?.let { (under, over) ->
            val (one, other) = (over.key as? Atom.Of ?: return@let) to (under.key as? Atom.Of ?: return@let)
            if (over.value == Rational.ONE && under.value == r(-1) && one.of == other.of) when (one.name to other.name) { "sin" to "cos" -> return direct(Form.function("tan", one.of), x); "cos" to "sin" -> return direct(Form.function("cot", one.of), x) }
        }
        val (atom, up) = rest.terms.single().of.entries.singleOrNull() ?: return null
        return when (atom) {
            is Atom.Letter -> if (up == r(-1)) ln(Form.letter(x)) else Form.letter(x).power(up + Rational.ONE) * (up + Rational.ONE).inverse()
            is Atom.Whole -> linear(atom.of, x)?.let { a -> (if (up == r(-1)) ln(atom.of) else atom.of.power(up + Rational.ONE) * (up + Rational.ONE).inverse()) / a } ?: square(atom.of, up, x)
            is Atom.Raised -> if (up != Rational.ONE || atom.base?.has(x) == true) null else linear(atom.up, x)?.let { a -> rest / a / (atom.base?.let { Form.function("ln", it) } ?: Form.ONE) }
            is Atom.Of -> {
                val a = linear(atom.of, x) ?: return null
                fun f(name: String) = Form.function(name, atom.of)
                when (atom.name to up) {
                    "sin" to Rational.ONE -> -f("cos")
                    "cos" to Rational.ONE -> f("sin")
                    "cos" to r(-2) -> f("tan")
                    "cos" to r(-1) -> ln(f("cos").power(r(-1)) + f("tan"))
                    "sin" to r(-1) -> ln(Form.function("tan", atom.of * Rational.of(1, 2)))
                    "sin" to r(-2) -> -f("cot")
                    "tan" to Rational.ONE, "tg" to Rational.ONE -> -ln(f("cos"))
                    "cot" to Rational.ONE, "cotg" to Rational.ONE -> ln(f("sin"))
                    "sinh" to Rational.ONE -> f("cosh")
                    "cosh" to Rational.ONE -> f("sinh")
                    "cosh" to r(-2) -> f("tanh")
                    "sinh" to r(-2) -> -(f("cosh") / f("sinh"))
                    else -> null
                }?.div(a)
            }
            Atom.Pi -> null
        }
    }

    /** `1 / (x^2 + 4)`, `1 / sqrt(4 - x^2)`, `sqrt(4 - x^2)`. */
    private fun square(of: Form, up: Rational, x: String): Form? {
        val all = of.polynomial(x)?.takeIf { it.degree == 2 && it[1].isZero && !it[0].isZero } ?: run {
            // `x^2 + a^2`, where it makes no difference which sign a has.
            val rest = (of - Form.letter(x) * Form.letter(x)).terms.singleOrNull()?.takeIf { !it.has(x) && it.by.sign > 0 && up == r(-1) } ?: return null
            val a = Form.number(rest.by).power(half) * rest.of.entries.fold(Form.ONE) { sum, (atom, power) -> sum * Term(Rational.ONE, mapOf(atom to power * half)).form() }
            return Form.function("arctan", Form.letter(x) / a) / a
        }
        val (p, q) = all[2] to all[0]
        val letter = Form.letter(x)
        fun root(of: Rational) = Form.number(of).power(half)
        return when {
            up == r(-1) && p.sign * q.sign > 0 -> Form.function("arctan", letter * root(p / q)) / root(p * q) * r(p.sign.toLong())
            up == r(-1, 2) && p.sign < 0 && q.sign > 0 -> Form.function("arcsin", letter * root(-p / q)) / root(-p)
            up == r(-1, 2) && p == Rational.ONE -> ln(letter + of.power(half))
            up == half && p.sign < 0 && q.sign > 0 -> (letter * of.power(half) + Form.function("arcsin", letter * root(-p / q)) * q / root(-p)) * half
            else -> null
        }
    }

    // ------------------------------------------------------------------- substitution

    private fun free(x: String) = listOf("t", "u", "s", "z", "p").first { it !in taken && it != x }

    /** @param isWhole only what is worth it for a sum of several terms. */
    private fun substituted(of: Form, x: String, deep: Int, isWhole: Boolean = false): Way? {
        val candidates = LinkedHashSet<Form>()
        fun look(form: Form) { for (term in form.terms) for ((atom, _) in term.of) if (atom.has(x)) when (atom) {
            is Atom.Whole -> { candidates += atom.of; if (!isWhole) look(atom.of) }
            is Atom.Of -> { if (atom.of != Form.letter(x)) candidates += atom.of; candidates += Term(Rational.ONE, mapOf(atom to Rational.ONE)).form(); if (atom.name == "sin") candidates += Form.function("cos", atom.of) else if (atom.name == "cos") candidates += Form.function("sin", atom.of); look(atom.of) }
            is Atom.Raised -> { candidates += atom.up; candidates += Form.raised(atom.base, atom.up); look(atom.up) }
            is Atom.Letter, Atom.Pi -> Unit
        } }
        look(of)
        val t = free(x)
        for (g in candidates) {
            if (g == Form.letter(x) || linear(g, x) != null && g.terms.size == 1) continue
            val slope = try { g.slope(x) } catch (_: Unclear) { continue }
            if (slope.isZero || slope.terms.size > 1 && slope.polynomial(x) == null && !isWhole) continue
            val left = (if (slope.terms.size == 1) of / slope else divided(of, slope, x) ?: continue)
            val other = swapped(left, g, t, x) ?: continue
            if (other.has(x)) continue
            val way = integrate(other, t, deep + 1) ?: continue
            val back = way.of.with(t, g)
            val line = MathExpr.Relation(MathSolver.name(t), listOf(Link(Sign.EQUAL, g.written())))
            return Way(back, listOf(Line(Step.SUBSTITUTE_FOR, CalculusSolver.integral(other, t), line)) + way.steps.filter { !it.isWhole } + Line(Step.INTEGRATE, way.of.written(), isWhole = true))
        }
        return null
    }

    /**
     * `x = a sin t` for a `sqrt(a^2 - x^2)`, and likewise `a sinh t` and `a cosh t` for the other two signs, and `a tan t`
     * for a power of `x^2 + a^2` below the line: by what follows from `sin^2 + cos^2 = 1` the root is gone.
     */
    private fun turnedRound(of: Form, x: String, deep: Int): Way? {
        if (deep > 2) return null
        val (under, isRoot) = of.terms.flatMap { it.of.entries }.firstNotNullOfOrNull { (atom, up) -> (atom as? Atom.Whole)?.takeIf { it.has(x) && (up.under == 2L || up.isWhole && up.over <= -2) }?.let { it.of to (up.under == 2L) } } ?: return null
        val all = under.polynomial(x)?.takeIf { it.degree == 2 && it[1].isZero && !it[0].isZero } ?: return null
        val (p, c) = all[2] to all[0]
        if (p.sign < 0 && c.sign < 0 || !isRoot && p.sign * c.sign < 0) return null
        fun root(it: Rational) = Form.number(if (it.sign < 0) -it else it).power(half)
        val t = free(x)
        val (letter, angle) = Form.letter(x) to Form.letter(t)
        val a = root(c / p)
        val name = if (!isRoot) "tan" else if (p.sign < 0) "sin" else if (c.sign > 0) "sinh" else "cosh"
        // What the root is, and what `dx` is.
        val (rooted, slope) = when (name) { "sin" -> Form.function("cos", angle).let { root(c) * it to a * it }; "sinh" -> Form.function("cosh", angle).let { root(c) * it to a * it }; "cosh" -> Form.function("sinh", angle).let { root(c) * it to a * it }; else -> Form.function("cos", angle).let { root(c) / it to a * it.power(r(-2)) } }
        val put = a * (if (name == "tan") Form.function("sin", angle) / Form.function("cos", angle) else Form.function(name, angle))
        val other = Form.sum(of.terms.map { term -> term.of.entries.fold(Form.number(term.by)) { made, (atom, up) ->
            made * (if (atom is Atom.Whole && atom.of == under) rooted.power(up * r(2)) else if (atom is Atom.Letter && atom.name == x) put.power(up) else if (!atom.has(x)) Term(ONE, mapOf(atom to up)).form() else return null)
        } }) * slope
        val way = integrate(other, t, deep + 1) ?: return null
        // And back: the triangle with x and the root for its sides.
        val whole = under.power(half)
        val (sine, cosine) = when (name) { "sin", "sinh" -> letter / a to whole / root(c); "cosh" -> whole / root(c) to letter / a; else -> (letter / a * root(c) / whole) to root(c) / whole }
        fun turns(name: String, times: Long): Form = when {
            times == 1L -> if (name.startsWith("sin")) sine else cosine
            times % 2 == 1L || times < 1 -> throw Unclear()
            name.startsWith("sin") -> turns(name, times / 2) * turns(if (name == "sin") "cos" else "cosh", times / 2) * r(2)
            else -> turns(name, times / 2).let { it * it } * r(2) - Form.ONE
        }
        val back = try { way.of.changed { atom -> when {
            atom is Atom.Letter && atom.name == t -> when (name) { "sin" -> Form.function("arcsin", letter / a); "tan" -> Form.function("arctan", letter / a); else -> Form.function("ln", (letter + whole / root(p)).let { if (name == "cosh") Form.function("abs", it) else it }) }
            atom is Atom.Of && atom.of.has(t) -> {
                val times = atom.of.polynomial(t)?.takeIf { it.degree == 1 && it[0].isZero && it[1].isWhole }?.get(1)?.over
                when (atom.name) {
                    "sin", "cos", "sinh", "cosh" -> turns(atom.name, times ?: throw Unclear())
                    "tan", "tanh" -> turns("sin", times ?: throw Unclear()) / turns("cos", times)
                    "cot" -> turns("cos", times ?: throw Unclear()) / turns("sin", times)
                    else -> null
                }
            }
            else -> null
        } } } catch (_: Unclear) { return null }
        if (back.has(t)) return null
        val line = MathExpr.Relation(MathSolver.name(x), listOf(Link(Sign.EQUAL, (a * Form.function(name, angle)).written())))
        return Way(back, listOf(Line(Step.SUBSTITUTE_FOR, CalculusSolver.integral(other, t), line)) + way.steps.filter { !it.isWhole } + Line(Step.INTEGRATE, way.of.written(), isWhole = true))
    }

    /** [of] by [slope], where that is a number times it or goes into it without rest. */
    private fun divided(of: Form, slope: Form, x: String): Form? {
        val (over, under) = of.parted()
        val (a, b) = (over.polynomial(x) ?: return null) to (slope.polynomial(x) ?: return null)
        val (whole, rest) = a.dividedBy(b)
        if (!rest.isZero || whole.degree > 0) return null
        return Form.number(whole[0]) / under
    }

    private fun swapped(of: Form, g: Form, t: String, x: String): Form? {
        val term = g.terms.singleOrNull()
        val key = term?.of?.entries?.singleOrNull()
        val letter = Form.letter(t)
        fun changed(form: Form): Form = when {
            form == g -> letter
            // `x^4` is `t^2` where t is `x^2`.
            key?.key is Atom.Letter -> Form.sum(form.terms.map { part ->
                val up = part.of[key.key]
                val times = up?.let { it / key.value }
                Term(part.by, if (times?.isWhole == true) part.of - key.key else part.of).form().let { rest -> inside(rest, g, letter, ::changed) } * (if (times?.isWhole == true) (letter * term.by.inverse()).power(times) else Form.ONE)
            })
            else -> inside(form, g, letter, ::changed)
        }
        val made = changed(of)
        // sin^2 is 1 - cos^2
        val other = when ((key?.key as? Atom.Of)?.name) { "sin" -> "cos"; "cos" -> "sin"; else -> return made }
        val u = (key!!.key as Atom.Of).of
        return Form.sum(made.terms.map { part ->
            val atom = part.of.keys.firstOrNull { it is Atom.Of && it.name == other && it.of == u } ?: return@map part.form()
            val up = part.of.getValue(atom)
            if (!up.isWhole || up.over % 2 != 0L) return null
            Term(part.by, part.of - atom).form() * (Form.ONE - letter * letter).power(r(up.over / 2)).expanded()
        })
    }

    /** `e^(2x)` is `e^x` twice. */
    private fun times(atom: Atom.Raised, g: Form): Rational? {
        val other = g.terms.singleOrNull()?.takeIf { it.by == Rational.ONE }?.of?.keys?.singleOrNull() as? Atom.Raised ?: return null
        return if (other.base == atom.base) (atom.up / other.up).number else null
    }

    private fun inside(form: Form, g: Form, letter: Form, change: (Form) -> Form): Form = form.changed { atom -> when (atom) {
        is Atom.Of -> if (Term(Rational.ONE, mapOf(atom to Rational.ONE)).form() == g) letter else Form.function(atom.name, change(atom.of))
        is Atom.Raised -> times(atom, g)?.let { letter.power(it) } ?: Form.raised(atom.base, change(atom.up))
        is Atom.Whole -> change(atom.of)
        else -> null
    } }

    // --------------------------------------------------------------------------- parts

    private fun parts(constant: Form, rest: Form, x: String, deep: Int): Way? {
        val factors = rest.terms.single().of.entries.map { (atom, up) -> Term(Rational.ONE, mapOf(atom to up)).form() to atom }
        fun product(of: List<Pair<Form, Atom>>) = of.fold(Form.ONE) { all, it -> all * it.first }
        // The logarithm and the arcs go when they are derived, and so does the polynomial, in the end.
        val inverse = factors.filter { (_, atom) -> atom is Atom.Of && (atom.name == "ln" || atom.name.startsWith("arc")) }
        val waves = factors.filter { (form, atom) -> (atom is Atom.Raised || atom is Atom.Of && atom.name in listOf("sin", "cos", "sinh", "cosh")) && direct(form, x) != null }
        val (u, slope) = when {
            inverse.size == 1 -> product(inverse) to product(factors - inverse.toSet())
            inverse.isEmpty() && waves.size == 1 && factors.size > 1 -> (product(factors - waves.toSet()).takeIf { it.polynomial(x) != null } ?: return null) to product(waves)
            waves.size == 2 && factors.size == 2 -> return circular(constant, waves, x)
            else -> return null
        }
        val v = integrate(slope, x, deep + 1)?.of ?: return null
        val (first, left) = constant * u * v to constant * u.slope(x) * v
        val note = MathExpr.Listing(listOf(equation(MathExpr.Symbol("u"), (constant * u).written()), equation(MathExpr.Postfix(MathExpr.Symbol("v"), MathExpr.Postfix.Sign.PRIME), slope.written())))
        val way = integrate(left, x, deep + 1) ?: return null
        return Way(first - way.of, listOf(Line(Step.BY_PARTS, minus(first, left, x), note)) + way.steps.filter { it.step == Step.BY_PARTS }.map { Line(it.step, take(first.written(), it.line), it.by) })
    }

    private fun minus(first: Form, left: Form, x: String): MathExpr = left.terms.all { it.by.sign < 0 }.let { isTurned -> joined(first.written(), if (isTurned) Sum.Sign.PLUS else Sum.Sign.MINUS, CalculusSolver.integral(if (isTurned) -left else left, x)) }
    private fun joined(a: MathExpr, sign: Sum.Sign, b: MathExpr): MathExpr = Sum(((a as? Sum)?.terms ?: listOf(Sum.Term(null, a))) + Sum.Term(sign, if (b is Sum) bracketed(b) else b))
    private fun take(a: MathExpr, b: MathExpr) = joined(a, Sum.Sign.MINUS, b)
    private fun equation(a: MathExpr, b: MathExpr) = MathExpr.Relation(a, listOf(Link(Sign.EQUAL, b)))

    /** `e^x sin x` comes back after two rounds, and is found from that. */
    private fun circular(constant: Form, of: List<Pair<Form, Atom>>, x: String): Way? {
        val (raised, wave) = of.sortedBy { if (it.second is Atom.Raised) 0 else 1 }
        val atom = wave.second as? Atom.Of ?: return null
        if (raised.second !is Atom.Raised || atom.name !in listOf("sin", "cos")) return null
        val a = raised.first.slope(x) / raised.first
        val b = linear(atom.of, x) ?: return null
        val other = Form.function(if (atom.name == "sin") "cos" else "sin", atom.of)
        val result = raised.first * (a * wave.first + (if (atom.name == "sin") -b else b) * other) / (a * a + b * b)
        val v = raised.first / a
        val note = MathExpr.Listing(listOf(equation(MathExpr.Symbol("u"), (constant * wave.first).written()), equation(MathExpr.Postfix(MathExpr.Symbol("v"), MathExpr.Postfix.Sign.PRIME), raised.first.written())))
        return Way(constant * result, listOf(Line(Step.BY_PARTS, minus(constant * wave.first * v, constant * wave.first.slope(x) * v, x), note)))
    }

    // ------------------------------------------------------------------- other forms

    /** `sin^2 u = (1 - cos 2u) / 2`, `tan^2 u = 1 / cos^2 u - 1`. */
    private fun rewritten(rest: Form): Form? {
        val factors = rest.terms.single().of
        // sin a cos b = (sin(a + b) + sin(a - b)) / 2
        val waves = factors.entries.filter { (atom, up) -> atom is Atom.Of && (atom.name == "sin" || atom.name == "cos") && up == Rational.ONE }.map { it.key as Atom.Of }
        if (factors.size == 2 && waves.size == 2) {
            val (a, b) = waves.sortedByDescending { it.name }
            fun f(name: String, of: Form) = Form.function(name, of)
            return half.let { by -> when {
                a.name != b.name -> f("sin", a.of + b.of) + f("sin", a.of - b.of)
                a.name == "sin" -> f("cos", a.of - b.of) - f("cos", a.of + b.of)
                else -> f("cos", a.of - b.of) + f("cos", a.of + b.of)
            } * by }
        }
        val (atom, up) = factors.entries.firstOrNull { (atom, up) -> atom is Atom.Of && atom.name in listOf("sin", "cos", "sinh", "cosh", "tan", "tg", "cot", "cotg") && up.isWhole && up.over >= 2 && up.over % 2 == 0L } ?: return null
        val u = (atom as Atom.Of).of
        val other = when (atom.name) {
            "sin" -> (Form.ONE - Form.function("cos", u * r(2))) * half
            "cos" -> (Form.ONE + Form.function("cos", u * r(2))) * half
            "sinh" -> (Form.function("cosh", u * r(2)) - Form.ONE) * half
            "cosh" -> (Form.function("cosh", u * r(2)) + Form.ONE) * half
            "tan", "tg" -> Form.function("cos", u).power(r(-2)) - Form.ONE
            else -> Form.function("sin", u).power(r(-2)) - Form.ONE
        }
        val left = Term(Rational.ONE, factors - atom).form()
        return left * (1..(up.over / 2).toInt()).fold(Form.ONE) { all, _ -> all * other }
    }

    /** A polynomial by a polynomial, taken apart. */
    private fun fraction(of: Form, x: String, deep: Int): Way? {
        val (a, b) = of.parted().let { (over, under) -> (over.polynomial(x) ?: return null) to (under.polynomial(x) ?: return null) }
        if (b.degree < 1) return null
        val (whole, rest) = a.dividedBy(b)
        val name = Form.letter(x)
        fun form(of: Polynomial) = Form.sum(of.coefficients.mapIndexed { i, it -> name.power(r(i.toLong())) * it }.reversed())
        if (whole.degree >= 0) {
            val apart = form(whole) + form(rest) / form(b)
            val way = integrate(form(rest) / form(b), x, deep + 1) ?: return null
            val known = integrate(form(whole), x, deep + 1) ?: return null
            return Way(known.of + way.of, listOf(Line(Step.PARTIAL_FRACTIONS, CalculusSolver.integral(apart, x))))
        }
        val (roots, left) = b.exactRoots()
        if (left.degree > 2 || left.degree == 1) return null
        val times = roots.groupingBy { it }.eachCount()
        // A over (x - r)^j each, and B x + D over what has no roots.
        val unders = ArrayList<Pair<Polynomial, Form>>()
        fun factor(root: Rational) = Polynomial(listOf(-root, Rational.ONE))
        for ((root, count) in times) for (j in 1..count) unders += factor(root).power(j) to form(factor(root)).power(r(-j.toLong()))
        val parts = unders.map { (under, written) -> Triple(b.dividedBy(under).first, written, Polynomial.ONE) } +
            if (left.degree == 2) listOf(Polynomial.UNKNOWN, Polynomial.ONE).map { Triple(b.dividedBy(left).first * it, form(left).power(r(-1)) * form(it), it) } else emptyList()
        val sizes = solved(parts.map { it.first }, rest, b.degree) ?: return null
        val apart = Form.sum(parts.mapIndexed { i, it -> it.second * sizes[i] })
        var result = Form.ZERO
        for ((i, part) in parts.withIndex()) if (i < unders.size) result += direct(part.second, x)!! * sizes[i]
        if (left.degree == 2) {
            val (p, q, c) = Triple(left[2], left[1], left[0])
            val (big, small) = sizes[parts.size - 2] to sizes[parts.size - 1]
            val size = r(4) * p * c - q * q
            val half = big / (r(2) * p)
            val more = small - half * q
            val root = Form.number(if (size.sign > 0) size else -size).power(this.half)
            val lineary = name * (r(2) * p) + Form.number(q)
            result += Form.function("ln", form(left).let { if (size.sign > 0) it else Form.function("abs", it) }) * half
            if (!more.isZero) result += if (size.sign > 0) Form.function("arctan", lineary / root) / root * (r(2) * more) else (ln(lineary - root) - ln(lineary + root)) / root * more
        }
        return Way(result, if (parts.count { (i, _, _) -> !i.isZero } > 1 && apart != of && sizes.count { !it.isZero } > 1) listOf(Line(Step.PARTIAL_FRACTIONS, CalculusSolver.integral(apart, x))) else emptyList())
    }

    /** How many of each of [of] make up [sum]. */
    private fun solved(of: List<Polynomial>, sum: Polynomial, count: Int): List<Rational>? {
        val rows = MutableList(count) { row -> MutableList(count + 1) { column -> if (column == count) sum[row] else of[column][row] } }
        for (i in 0 until count) {
            val pivot = (i until count).firstOrNull { !rows[it][i].isZero } ?: return null
            rows[i] = rows[pivot].also { rows[pivot] = rows[i] }
            val by = rows[i][i].inverse()
            for (j in 0..count) rows[i][j] = rows[i][j] * by
            for (k in 0 until count) if (k != i && !rows[k][i].isZero) { val times = rows[k][i]; for (j in 0..count) rows[k][j] = rows[k][j] - rows[i][j] * times }
        }
        return rows.map { it[count] }
    }

    private companion object { const val MOST_DEEP = 6; val ONE = Rational.ONE }
}
