package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathPrinter

/**
 * The lines of a working that are about slopes, integrals, limits and sums. There what stands on both sides of `=`
 * is claimed to be the same, and is no equation to be solved.
 *
 * An integral is judged by its slope, so an answer can be checked that this app could never have found.
 *
 * @param slip finds what went wrong where none of the slips known here fits.
 */
internal class Calculus(
    lines: List<MathExpr?>,
    private val meaning: Meaning,
    private val slip: (left: MathExpr?, a: Calc, sign: Sign, right: MathExpr, sameAs: (Calc, Calc) -> Boolean, of: (MathExpr) -> Calc) -> LineCheck,
) {
    sealed class Found {
        class Check(val check: LineCheck) : Found()
        /** The slope is put equal to a number, and that is to be solved. */
        class Equation(val says: Statement, val check: LineCheck) : Found()
    }

    /** What a letter stands for, and the letter it goes along: `y = x^2`. */
    private class Known(val body: Calc, val along: String?, /** `x, y` of an `f(x, y)`. */ val args: List<String> = emptyList())

    /** What is being worked out: the last thing it was said to be. */
    private class Thread(val at: Int, val expr: MathExpr, val now: Calc, /** The letter of an integral without bounds. */ val open: String?, /** The letter of any integral. */ val along: String?, /** `S` in `S = ...` */ val name: String?)

    private val known = HashMap<String, Known>()
    private var thread: Thread? = null
    /** Left for something worked out beside, and perhaps gone on with after that. */
    private var resting: Thread? = null

    /** `t = x^2` is often written beside, and read only after the line that needs it. */
    private val ahead: Map<String, Known> = buildMap {
        for (line in lines) for (part in (line as? MathExpr.Listing)?.items ?: listOfNotNull(line)) {
            val says = attempt { Statement.of(part, meaning) } as? Statement.Compare ?: continue
            if (says.isEquation) (says.first as? Calc.Var)?.let { name -> known(name, says.links[0].second)?.let { if (name.name !in this) put(name.name, it) } }
            if (says.isEquation && says.first is Calc.Var) turned(says.first.name, says.links[0].second)?.let { (letter, it) -> if (letter !in this) put(letter, it) }
        }
    }

    /** Null for a line that has nothing to do with any of this. */
    fun next(at: Int, expr: MathExpr, says: Statement): Found? {
        val before = thread
        if (before == null && says is Statement.Compare && says.first == null) return resting?.let { attempt { chain(at, it.expr, it.now, says, expr as MathExpr.Relation, it) } }.let { found ->
            // It may as well go on with what stands beside.
            if (found is Found.Check && found.check.verdict != Verdict.WRONG) found else { thread = null; null }
        }
        val found = judge(at, expr, says, before)
        if (thread != null) resting = null else if (before?.along != null) resting = before
        return found
    }

    private fun judge(at: Int, expr: MathExpr, says: Statement, before: Thread?): Found? {
        if (says is Statement.Value) return value(at, expr, says.of)
        if (says is Statement.AllOf && expr is MathExpr.Listing && before != null) return notes(expr)
        if (says !is Statement.Compare || expr !is MathExpr.Relation) { thread = null; return null }
        if (says.first == null) return if (before == null) null else chain(at, before.expr, before.now, says, expr, before)
        val name = says.first as? Calc.Var
        if (name != null && (name.call == null || name.call.order == 0 && (name.call.at is Calc.Var || name.call.args.isNotEmpty() && name.call.args.all { it is Calc.Var }))) return named(at, expr, says, name)
        if (name == null && !says.sides.any { it.isTask || it.isCall }) return compared(at, expr, says)
        val first = if (name != null) resolved(name) else resolved(says.first)
        // `v' = e^x` beside an integral, which is gone on with after that.
        if (before?.along != null && name != null && name.call?.at == null && says.links.size == 1 && says.isEquation && !second(says).isTask) return noted(expr, before.along)?.let(Found::Check)
        if (first is Calc.Var && first.call != null) {
            // Nothing is known of it but what stands here.
            note(first, says.sides.last())
            thread = null
            return if (says.links.size == 1) begun(at, expr.links[0].body, resolved(says.sides.last())).let { Found.Check(LineCheck(Verdict.START)) } else chain(at, expr.links[0].body, resolved(says.links[0].second), says, expr, null, from = 1)
        }
        val second = second(says)
        if (says.links.size == 1 && !first.hasIndefinite && letters(first).isNotEmpty() && isNumber(second) && (name != null || first !is Calc.Derived || second.number()?.isZero == true)) {
            thread = null
            return Found.Equation(Statement.Compare(first, says.links, says.places), LineCheck(Verdict.START))
        }
        // `f'(x) = 2x - 4 = 0`
        val sides = says.links.map { resolved(it.second) }
        if (says.links.size > 1 && isNumber(sides.last()) && letters(sides[sides.size - 2]).isNotEmpty() && !sides[sides.size - 2].hasIndefinite && attempt { Comparison.equality(sides[sides.size - 2], sides.last()) } != Equality.ALWAYS) {
            val found = chain(at, expr.first!!, first, Statement.Compare(says.first, says.links.dropLast(1), says.places.dropLast(1)), expr, null)
            if (name != null) note(name, says.links[0].second)
            thread = null
            return Found.Equation(Statement.Compare(sides[sides.size - 2], listOf(says.links.last()), says.places.takeLast(2)), found.check)
        }
        if (says.links.any { it.first !in EQUAL }) { thread = null; return if (says.sides.any { it.isTask }) throw Unclear() else null }
        val found = chain(at, expr.first!!, first, says, expr, null)
        // Later slopes are compared with what was written here, right or wrong.
        if (name != null) note(name, says.links[0].second)
        return found
    }

    private val Calc.isCall: Boolean get() = any { it is Calc.Var && it.call != null && (known(it.call) != null) }

    private fun second(says: Statement.Compare) = says.links[0].second
    private fun isNumber(of: Calc) = of.vars.isEmpty() && !of.isTask

    /** The letters it changes with. `(3x)'` has an x in it and does not. */
    private fun letters(of: Calc): Set<String> = if (of is Calc.Derived) letters(of.worked) else if (of.vars.isEmpty() || of.parts.isEmpty()) of.vars else if (of is Calc.Definite || of is Calc.Between || of is Calc.Limit || of is Calc.Series) of.vars else of.parts.flatMapTo(LinkedHashSet(), ::letters)

    // ------------------------------------------------------------------ what letters stand for

    private fun known(name: Calc.Var, body: Calc): Known? {
        // In `y' = 2y` it is not y that everything goes along.
        val inside = letters(body) - setOfNotNull(name.call?.of)
        if (name.name in body.vars || body.hasIndefinite && body.parts.isEmpty()) return null
        name.call?.args?.takeIf { it.isNotEmpty() }?.let { args -> return Known(body, null, args.map { (it as? Calc.Var)?.name ?: return null }) }
        return Known(body, (name.call?.at as? Calc.Var)?.name ?: name.call?.along ?: inside.singleOrNull() ?: "x".takeIf { it in inside })
    }

    /** What t is where `x = 2 sin t`, `x = t^2` or `x = e^t`, and there is an integral along x. */
    private fun turned(x: String, body: Calc): Pair<String, Known>? = attempt {
        val term = Form.of(body).terms.singleOrNull() ?: return@attempt null
        val (atom, up) = term.of.entries.singleOrNull { (atom, _) -> atom !is Atom.Letter || atom.name !in setOf("a", "b", "c", "r", "R") }?.toPair() ?: return@attempt null
        val left = Form.letter(x) / Term(term.by, term.of - atom).form()
        fun of(name: String) = MathExpr.FunctionCall(name, MathExpr.Group(MathExpr.Bracket.ROUND, left.written(), MathExpr.Bracket.ROUND))
        val (letter, inverse) = when {
            atom is Atom.Letter && up.isWhole && up.over in 2..6 -> atom.name to left.power(up.inverse()).written()
            up != Rational.ONE -> return@attempt null
            atom is Atom.Raised && atom.base == null -> ((atom.up.terms.singleOrNull()?.of?.keys?.singleOrNull() as? Atom.Letter)?.name?.takeIf { atom.up == Form.letter(it) } ?: return@attempt null) to of("ln")
            atom is Atom.Of -> ((atom.of.terms.singleOrNull()?.of?.keys?.singleOrNull() as? Atom.Letter)?.name?.takeIf { atom.of == Form.letter(it) } ?: return@attempt null) to of(TURNED[atom.name] ?: return@attempt null)
            else -> return@attempt null
        }
        if (letter == x) null else letter to Known(Meaning.reading(isRadian = true).of(inverse), x)
    }

    private fun note(name: Calc.Var, body: Calc) {
        val key = name.call?.let { if (it.path.isEmpty()) it.of + "'".repeat(it.order) else if (it.args.isEmpty()) key(it.of, it.path) else return } ?: name.name
        if (name.call?.at != null && name.call.at !is Calc.Var) return
        known(name, body)?.let { known[key] = it }
    }

    private fun key(of: String, path: List<String>) = "${of}_${path.joinToString("")}"

    /** `f_xy`, from f, from f_x or from f_y, whichever was written down last of all. */
    private fun partial(call: Call): Calc? {
        val all = known[call.of]
        val near = (listOf(call.path) + call.path.distinct().map { call.path - it }).firstOrNull { it.isNotEmpty() && key(call.of, it) in known }
        val from = (near?.let { known.getValue(key(call.of, it)) } ?: all ?: return null).body
        val left = near?.fold(call.path) { path, it -> path - it } ?: call.path
        val slope = left.fold(resolved(from)) { made, by -> Calc.Derived(made, by, made.derivative(by)) }
        return at(slope, all?.args.orEmpty(), call.args)
    }

    /** With the things in the brackets for the letters. */
    private fun at(of: Calc, letters: List<String>, args: List<Calc>): Calc? {
        if (args.isEmpty()) return of
        if (args.size != letters.size) return null
        return of.replaced { variable -> letters.indexOf(variable.name).takeIf { it >= 0 }?.let { resolved(args[it]) } }
    }

    private fun known(call: Call): Calc? {
        if (call.path.isNotEmpty()) return partial(call)
        if (call.args.isNotEmpty()) return known[call.of]?.let { at(resolved(it.body), it.args, call.args) }
        for (order in call.order downTo 0) {
            val from = known[call.of + "'".repeat(order)] ?: continue
            if (call.along != null && from.along != null && call.along != from.along) return null
            val more = call.order - order
            if (from.along == null && (more > 0 || call.at != null) && letters(from.body).isNotEmpty()) return null
            val along = from.along ?: "x"
            val body = resolved(from.body)
            val slope = (0 until more).fold(body) { all, _ -> Calc.Derived(all, along, all.derivative(along)) }
            return if (call.at == null || (call.at as? Calc.Var)?.name == along) slope else slope.replaced { if (it.name == along) resolved(call.at) else null }
        }
        return null
    }

    /** With what is known of functions put in, and in an integral what was put for a part of it. */
    private fun resolved(of: Calc, along: String? = thread?.open ?: openLetter(of)): Calc = of.replaced { variable ->
        if (variable.call != null) known(variable.call) else {
            val body = if (along == null || variable.name == along) null else (known[variable.name] ?: ahead[variable.name])?.body
            // Only what depends on the letter that it is integrated along.
            body?.takeIf { it.vars.isNotEmpty() && along!! in it.vars && variable.name !in it.vars }?.let { if (it.hasIndefinite || it.any { part -> part is Calc.Var && part.call != null }) resolved(it, along) else it }
        }
    }

    /** The one letter that integrals without bounds go along. */
    private fun openLetter(of: Calc): String? {
        val all = ArrayList<Set<String>>()
        fun look(part: Calc) { if (part is Calc.Indefinite) all += part.by.vars; part.parts.forEach(::look) }
        look(of)
        return all.distinct().singleOrNull()?.singleOrNull()
    }

    private fun anyLetter(of: Calc): String? = openLetter(of) ?: run {
        var found: String? = null
        fun look(part: Calc) { if (part is Calc.Definite && found == null) found = part.by; part.parts.forEach(::look) }
        look(of)
        found
    }

    // --------------------------------------------------------------------------- lines

    private fun begun(at: Int, expr: MathExpr, of: Calc, name: String? = null) { thread = Thread(at, expr, of, openLetter(of), anyLetter(of), name) }

    private fun value(at: Int, expr: MathExpr, of: Calc): Found? {
        val before = thread
        val now = resolved(of)
        // An integral without its bounds, under one that has some, is worked out beside it.
        if (before == null || now.hasIndefinite && before.open == null) {
            if (!now.isTask) return null
            begun(at, expr, now)
            return Found.Check(LineCheck(Verdict.START))
        }
        val check = compared(before.expr, before.now, Sign.EQUAL, expr, now, null, before)
        // Another exercise, and not what the one above comes to.
        if (check?.verdict == Verdict.WRONG && now.isTask) { begun(at, expr, now); return Found.Check(LineCheck(Verdict.START)) }
        thread = goneOn(before, at, expr, now)
        return Found.Check(check?.above(before.at) ?: constant(before.now, now, before.at))
    }

    /** `A = int ... = 8/3`, `t = x^2`, `f(x) = x^3 - 3x` */
    private fun named(at: Int, expr: MathExpr.Relation, says: Statement.Compare, name: Calc.Var): Found? {
        val before = thread
        val body = says.links[0].second
        // `x = 2 sin t` under an integral along x.
        if (before?.along == name.name && says.links.size == 1 && says.isEquation) turned(name.name, body)?.let { (letter, it) -> known[letter] = it; return Found.Check(LineCheck(Verdict.START)) }
        val isTask = says.sides.any { it.isTask || it.isCall }
        val key = name.call?.of ?: name.name
        val (slope, earlier) = known[key + "'"] to known[key]
        if (!isTask && slope != null && earlier == null && says.links.size == 1 && says.isEquation) {
            // y under y', or v beside v'
            note(name, body)
            val along = slope.along ?: known[key]?.along ?: "x"
            val right = resolved(slope.body).replaced { if (it.name == name.name) body else null }
            return Found.Check(when (judged(body.derivative(along), right)) {
                true -> LineCheck(Verdict.RIGHT)
                false -> LineCheck(Verdict.WRONG, part = expr.links[0].body)
                null -> LineCheck(Verdict.UNCLEAR)
            })
        }
        if (!isTask && before == null) {
            if (says.links.all { it.first in EQUAL }) note(name, says.sides.last())
            return null
        }
        if (says.links.any { it.first !in EQUAL }) { thread = null; return null }
        if (before != null && before.name == name.name) {
            // `S = int ...` and below it `S = [...]`, unless that is the next exercise.
            val found = chain(at, before.expr, before.now, says, expr, before)
            if (!body.isTask || found.check.verdict != Verdict.WRONG) return found
            thread = null
            return named(at, expr, says, name)
        }
        note(name, body)
        if (!isTask) {
            if (before!!.along != null && before.along in body.vars) return if (says.links.size > 1) throw Unclear() else Found.Check(LineCheck(Verdict.START))
            thread = null
            return null
        }
        val inner = before?.takeIf { name.name !in known || it.along != null && says.sides.any { side -> side.hasIndefinite } && earlier == null }
        val made = resolved(body)
        if (says.links.size == 1) { begun(at, expr.links[0].body, made, name.name); if (inner != null) thread = inner; return Found.Check(LineCheck(Verdict.START)) }
        val found = chain(at, expr.links[0].body, made, says, expr, null, from = 1)
        note(name, says.sides.last())
        thread = thread?.let { Thread(it.at, it.expr, it.now, it.open, it.along, name.name) }
        // What is worked out beside, `v = int e^x dx = e^x`, needs no constant.
        if (inner != null) { thread = inner; if (found.check.verdict == Verdict.NO_CONSTANT) return Found.Check(LineCheck(Verdict.RIGHT)) }
        return found
    }

    /** `dt = 2x dx`, `dx = dt / 2x`, `u = x, dv = cos x dx` under an integral. Null for any other line. */
    fun beside(expr: MathExpr): LineCheck? {
        val along = thread?.along ?: return null
        val items = (expr as? MathExpr.Listing)?.items ?: listOf(expr)
        fun isOfSlopes(item: MathExpr) = item is MathExpr.Relation && item.first?.let(::hasDifferential) == true && item.links.all { it.sign == Sign.EQUAL && hasDifferential(it.body) }
        if (items.none(::isOfSlopes)) return null
        return worst(items.map { if (isOfSlopes(it)) differentials(it as MathExpr.Relation, along) else noted(it, along) ?: throw Unclear() })
    }

    /** `u = x, v' = e^x`, `u' = 1, v = e^x` */
    private fun notes(expr: MathExpr.Listing): Found? {
        val along = thread?.along ?: "x"
        return Found.Check(worst(expr.items.map { noted(it, along) ?: return null }))
    }

    private fun worst(checks: List<LineCheck>) = checks.firstOrNull { it.verdict == Verdict.WRONG } ?: checks.firstOrNull { it.verdict != Verdict.RIGHT && it.verdict != Verdict.START } ?: checks.firstOrNull { it.verdict == Verdict.RIGHT } ?: checks[0]

    private fun checked(isRight: Boolean?, part: MathExpr, slip: Slip? = null) = when (isRight) {
        true -> LineCheck(Verdict.RIGHT, above = thread?.at)
        false -> LineCheck(Verdict.WRONG, slip, part, above = thread?.at)
        null -> LineCheck(Verdict.UNCLEAR, above = thread?.at)
    }

    /** One of several things that are written beside an integral. */
    private fun noted(expr: MathExpr, along: String): LineCheck? {
        val says = (Statement.of(expr, meaning) as? Statement.Compare)?.takeIf { it.isEquation } ?: return null
        val (name, body) = (says.first as? Calc.Var ?: return null) to says.links[0].second
        val part = (expr as MathExpr.Relation).links[0].body
        val isSlope = name.call != null && name.call.order > 0
        val right = if (isSlope) known(name.call!!) else known[name.name + "'"]?.body
        note(name, body)
        if (right == null) return LineCheck(Verdict.START)
        val isRight = judged(right, if (isSlope) body else body.derivative(along))
        return checked(isRight, part, if (isSlope && isRight == false) forgotten(right, body) else null)
    }

    private fun differentials(expr: MathExpr.Relation, along: String): LineCheck {
        val sides = listOf(expr.first!!, expr.links.singleOrNull()?.body ?: throw Unclear())
        val name = when (val first = sides[0]) {
            is MathExpr.Differential -> first.of!!
            is MathExpr.Product -> if (first.factors.size == 2 && isPair(first.factors, 0)) first.factors[1].body else null
            else -> null
        }?.let(MathPrinter::latex)
        if (name != null && name != along && name !in known) {
            known[name + "'"] = Known(resolved(meaning.of(withoutDifferential(sides[1], along)), along), along)
            return LineCheck(Verdict.START)
        }
        val (a, b) = sides.map { resolved(meaning.of(withoutDifferential(it, along)), along) }
        if ((a.vars + b.vars - along).any { it.endsWith("'") }) throw Unclear()
        return checked(judged(a, b), sides[1])
    }

    private fun isPair(factors: List<Factor>, i: Int) = factors[i].body == MathExpr.Symbol("d") && factors.getOrNull(i + 1)?.let { it.times == Times.NOTHING && it.body is MathExpr.Symbol } == true
    /** `cos x dx` is read as the cosine of `x dx`. */
    private fun drawnOut(expr: MathExpr): MathExpr {
        if (expr is MathExpr.Product && expr.factors.last().body is MathExpr.FunctionCall) return drawnOut(expr.factors.last().body).let { if (it is MathExpr.Product) MathExpr.Product(expr.factors.dropLast(1) + Factor(expr.factors.last().times, it.factors[0].body) + it.factors.drop(1)) else expr }
        val inside = (expr as? MathExpr.FunctionCall)?.argument as? MathExpr.Product ?: return expr
        val count = if (inside.factors.last().body is MathExpr.Differential) 1 else if (inside.factors.size > 2 && isPair(inside.factors, inside.factors.size - 2)) 2 else return expr
        val left = inside.factors.dropLast(count)
        return MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.FunctionCall(expr.name, left.singleOrNull()?.body ?: MathExpr.Product(left), expr.lower, expr.power))) + inside.factors.takeLast(count))
    }

    private fun hasDifferential(expr: MathExpr): Boolean = when (expr) {
        is MathExpr.FunctionCall -> drawnOut(expr) !== expr
        is MathExpr.Differential -> expr.of != null
        is MathExpr.Product -> expr.factors.indices.any { isPair(expr.factors, it) } || expr.factors.any { hasDifferential(it.body) }
        is MathExpr.Fraction -> hasDifferential(expr.over)
        is MathExpr.Sum -> expr.terms.size == 1 && hasDifferential(expr.terms[0].body)
        else -> false
    }

    /** With the slope of t along x in the place of dt, and 1 in that of dx. */
    private fun withoutDifferential(written: MathExpr, along: String): MathExpr {
        val expr = drawnOut(written)
        fun slope(of: MathExpr): MathExpr = if (MathPrinter.latex(of) == along) MathExpr.Number("1") else MathExpr.Postfix(of, MathExpr.Postfix.Sign.PRIME)
        return when (expr) {
            is MathExpr.Differential -> slope(expr.of!!)
            is MathExpr.Fraction -> MathExpr.Fraction(withoutDifferential(expr.over, along), expr.under)
            is MathExpr.Sum -> MathExpr.Sum(expr.terms.map { MathExpr.Sum.Term(it.sign, withoutDifferential(it.body, along)) })
            is MathExpr.Product -> {
                val made = ArrayList<Factor>()
                var i = 0
                while (i < expr.factors.size) {
                    val factor = expr.factors[i]
                    if (isPair(expr.factors, i)) { made += Factor(if (made.isEmpty()) Times.NOTHING else Times.DOT, slope(expr.factors[i + 1].body)); i += 2; continue }
                    made += Factor(if (made.isEmpty()) Times.NOTHING else factor.times, withoutDifferential(factor.body, along))
                    i++
                }
                made.singleOrNull()?.body ?: MathExpr.Product(made)
            }
            else -> expr
        }
    }

    /** Two sides without anything to work out in them, under something that was. */
    private fun compared(at: Int, expr: MathExpr.Relation, says: Statement.Compare): Found? {
        val before = thread ?: return null
        thread = null
        val (first, second) = says.first!! to says.links[0].second
        if (before.open != null) return null
        if (attempt { Comparison.equality(before.now, first) } != Equality.ALWAYS || letters(before.now).isEmpty()) return null
        if (says.links.size == 1 && second.vars.isEmpty()) return Found.Equation(says, LineCheck(Verdict.RIGHT))
        return chain(at, expr.first!!, first, says, expr, before)
    }

    private fun goneOn(before: Thread?, at: Int, expr: MathExpr, now: Calc) = Thread(at, expr, now, before?.open ?: openLetter(now), before?.along ?: anyLetter(now), before?.name)

    /** Every link of a line in turn, beginning with [first]. */
    private fun chain(at: Int, firstExpr: MathExpr, first: Calc, says: Statement.Compare, expr: MathExpr.Relation, before: Thread?, from: Int = 0): Found.Check {
        var (now, nowExpr) = first to firstExpr
        val run = before ?: Thread(at, firstExpr, first, openLetter(first), anyLetter(first), null)
        var worst: LineCheck? = null
        thread = run
        for (i in from until says.links.size) {
            val (sign, side) = says.links[i]
            val next = resolved(side, run.open)
            if (sign !in EQUAL) throw Unclear()
            val check = compared(nowExpr, now, sign, expr.links[i].body, next, says.places[i + 1], run) ?: constant(now, next, before?.at)
            if (check.verdict != Verdict.RIGHT && (worst == null || check.verdict == Verdict.WRONG && worst.verdict != Verdict.WRONG)) worst = check
            if (sign != Sign.ABOUT || i == from) { now = next; nowExpr = expr.links[i].body }
        }
        thread = goneOn(run, at, nowExpr, now)
        return Found.Check(worst?.above(before?.at) ?: LineCheck(Verdict.RIGHT, above = before?.at))
    }

    private fun LineCheck.above(at: Int?) = LineCheck(verdict, slip, part, at, partAbove, solutions, instead)

    /** Whether the constant went the same way as the integral sign. */
    private fun constant(old: Calc, new: Calc, above: Int?): LineCheck =
        LineCheck(if (old.hasIndefinite && !new.hasIndefinite && new.vars.none { it !in old.vars }) Verdict.NO_CONSTANT else Verdict.RIGHT, above = above)

    // -------------------------------------------------------------------------- the same?

    private fun sameAs(open: String?): (Calc, Calc) -> Boolean = { a, b -> equality(a, b, open) == Equality.ALWAYS }

    private fun equality(a: Calc, b: Calc, open: String?): Equality =
        if (open == null) { if (a.hasIndefinite || b.hasIndefinite) throw Unclear(); Comparison.equality(a, b) } else Comparison.equality(slope(a, open), slope(b, open))

    private fun slope(of: Calc, along: String): Calc {
        fun look(part: Calc) { if (part is Calc.Indefinite && along !in part.by.vars) throw Unclear(); part.parts.forEach(::look) }
        look(of)
        return of.derivative(along)
    }

    private fun judged(a: Calc, b: Calc): Boolean? = when (attempt { Comparison.equality(a, b) }) { Equality.ALWAYS, Equality.WHERE_POSITIVE -> true; Equality.NOT -> false; else -> null }

    /** Null when both are the same. */
    private fun compared(left: MathExpr, a: Calc, sign: Sign, right: MathExpr, b: Calc, place: Double?, run: Thread): LineCheck? {
        // Letters from nowhere: something was put for a part of it, and nobody said what.
        val more = b.vars - a.vars - run.now.vars
        if (run.open != null) {
            if ((more.filter { it !in CONSTANTS }).isNotEmpty() || more.size > 2) throw Unclear()
        } else if (more.isNotEmpty()) throw Unclear()
        if (run.open == null && letters(a).isEmpty() && letters(b).isEmpty()) {
            val (x, y) = valueOf(a) to valueOf(b)
            if (x.value.isNaN() || y.value.isNaN()) throw Unclear()
            if (x.value.isInfinite() || y.value.isInfinite()) return if (x.value == y.value) null else LineCheck(Verdict.WRONG, part = right)
            if (x isAt y || Statement.isRounded(x, y, place) || sign == Sign.ABOUT && kotlin.math.abs(x.value - y.value) <= (place ?: (0.05 * kotlin.math.abs(x.value))) * 1.0001) return null
            return wrong(left, a, sign, right, b, run)
        }
        return when (equality(a, b, run.open)) {
            Equality.ALWAYS -> null
            Equality.WHERE_POSITIVE -> LineCheck(Verdict.WHERE_POSITIVE)
            Equality.UNKNOWN -> throw Unclear()
            // `sqrt(1 - sin^2 x) = cos x`, where it matters which x is meant.
            Equality.NOT -> if (isHalfRight(a, b, run.open)) throw Unclear() else wrong(left, a, sign, right, b, run)
        }
    }

    private fun isHalfRight(a: Calc, b: Calc, open: String?): Boolean {
        val (x, y) = if (open == null) a to b else slope(a, open) to slope(b, open)
        fun square(of: Calc) = Calc.Mul(of, of)
        return attempt { Comparison.equality(square(x), square(y)) } == Equality.ALWAYS && attempt { Comparison.equality(x, Calc.negative(y)) } == Equality.NOT
    }

    private fun valueOf(of: Calc): Measured = of.number()?.toDouble()?.let { Measured(it, kotlin.math.abs(it) * 1e-16) } ?: of.at(emptyMap())

    // ----------------------------------------------------------------------- what went wrong

    private fun wrong(left: MathExpr, a: Calc, sign: Sign, right: MathExpr, b: Calc, run: Thread): LineCheck {
        val found = forgotten(a, b) ?: integrated(a, b, run.open)
        if (found != null && found != Slip.DERIVED_INSTEAD) return LineCheck(Verdict.WRONG, found, right, partAbove = left)
        val other = slip(left, a, sign, right, sameAs(run.open)) { resolved(meaning.of(it), run.open) }
        // `x e^x + e^x` is the slope of `x e^x`, but one sign makes it its integral.
        if (found != null) return if (other.slip == Slip.SIGN) other else LineCheck(Verdict.WRONG, found, right, partAbove = left)
        return if (other.slip == null && attempt { equality(a, Calc.negative(b), run.open) } == Equality.ALWAYS) LineCheck(Verdict.WRONG, Slip.SIGN, right) else other
    }

    /** The rule without which [a] would come to [b]. */
    private fun forgotten(a: Calc, b: Calc): Slip? {
        if (!a.any { it is Calc.Derived } || a.hasIndefinite) return null
        fun without(rule: Forgotten, of: Calc): Calc = when (of) {
            is Calc.Derived -> of.of.derivative(of.by, rule)
            is Calc.Add -> Calc.Add(of.terms.map { without(rule, it) })
            is Calc.Mul -> Calc.Mul(without(rule, of.a), without(rule, of.b))
            is Calc.Div -> Calc.Div(without(rule, of.a), without(rule, of.b))
            else -> of
        }
        fun isRight(of: Calc) = attempt { Comparison.equality(a, of) } == Equality.ALWAYS
        for (rule in Forgotten.entries) if (attempt { Comparison.equality(without(rule, a), b) } == Equality.ALWAYS) return when (rule) {
            Forgotten.PRODUCT -> Slip.PRODUCT_RULE
            Forgotten.QUOTIENT, Forgotten.QUOTIENT_ORDER, Forgotten.QUOTIENT_PLUS, Forgotten.QUOTIENT_UNDER -> Slip.QUOTIENT_RULE
            Forgotten.CHAIN -> Slip.CHAIN_RULE
            Forgotten.EXPONENT, Forgotten.FACTOR, Forgotten.EXPONENTIAL -> Slip.POWER_RULE
        }
        // Where only the sign is wrong, that is said: the slope of cos is no integral of it.
        if (a is Calc.Derived && !isRight(Calc.negative(b)) && letters(b).isNotEmpty() && attempt { Comparison.equality(b.derivative(a.by), a.of) } == Equality.ALWAYS) return Slip.INTEGRATED_INSTEAD
        return null
    }

    private fun integrated(a: Calc, b: Calc, open: String?): Slip? {
        if (open != null) return attempt { ofSlopes(slope(a, open), slope(b, open)) } ?: if (a is Calc.Indefinite && !b.isTask && attempt { Comparison.equality(b.derivative(open), a.derivative(open).derivative(open).derivative(open)) } == Equality.ALWAYS) Slip.DERIVED_INSTEAD else null
        // The integral itself, before anything is put in.
        if (a is Calc.Definite && b is Calc.Between) return attempt { ofSlopes(a.body, b.of.derivative(b.by).replaced { if (it.name == b.by) Calc.Var(a.by) else null }) }
            ?: if (attempt { Comparison.equality(b.of, a.body.derivative(a.by)) } == Equality.ALWAYS) Slip.DERIVED_INSTEAD else null
        if (a !is Calc.Definite && a !is Calc.Between || b.isTask || letters(b).isNotEmpty() || letters(a).isNotEmpty()) return null
        val (right, written) = attempt { valueOf(a) to valueOf(b) } ?: return null
        if (written isAt Measured(-right.value, right.off)) return Slip.BOUNDS
        if (a is Calc.Between) {
            val high = attempt { a.of.at(mapOf(a.by to valueOf(a.to))) } ?: return null
            // Only the upper one, or both added.
            if (written isAt high || written isAt Measured(2 * high.value - right.value, 3 * high.off + right.off)) return Slip.BOUNDS
        }
        return null
    }

    /** What stands before it is wrong, and nothing else. */
    private fun ofSlopes(right: Calc, written: Calc): Slip? {
        if (Comparison.equality(right, Calc.negative(written)) == Equality.ALWAYS) return Slip.SIGN
        val name = (right.vars + written.vars).singleOrNull() ?: return null
        val ratio = Calc.Div(right, written)
        val points = listOf(0.7, 1.3, 2.1, 0.41, 0.93, 0.23).mapNotNull { x -> attempt { ratio.at(mapOf(name to Measured(x, 1e-16))) }?.takeIf { it.isThere } }
        return if (points.size >= 4 && points[0].value != 0.0 && points.all { it isAt points[0] }) Slip.CONSTANT_FACTOR else null
    }

    private inline fun <T> attempt(what: () -> T): T? = try { what() } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    private companion object {
        val TURNED = mapOf("sin" to "arcsin", "cos" to "arccos", "tan" to "arctan", "tg" to "arctan", "sinh" to "argsinh", "cosh" to "argcosh")
        val EQUAL = setOf(Sign.EQUAL, Sign.IDENTICAL, Sign.ABOUT)
        val CONSTANTS = setOf("C", "c", "K", "k", "C_{1}", "C_{2}", "c_{1}", "c_{2}", "D")
    }
}
