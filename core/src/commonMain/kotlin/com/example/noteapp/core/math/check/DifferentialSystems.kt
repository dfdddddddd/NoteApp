package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.math.max

/** `x' = x + 2y` and `y' = 3x + 2y`: two functions that decide each other. */
internal class Flow private constructor(val sides: List<Side>, private val lines: List<MathExpr.Relation>) {
    /** `x' = own x + across y + rest`, in which [rest] may go along with t. */
    class Side(val slopes: Slopes, val own: Form, val across: Form, val rest: Form)

    fun other(than: Side) = sides.first { it !== than }

    /** The one equation that is left for the function of [one]. */
    fun eliminated(one: Side, two: Side): MathExpr.Relation {
        val t = one.slopes.x
        val by = (one.own * two.own - one.across * two.across).expanded()
        val rest = (one.rest.slope(t) - two.own * one.rest + one.across * two.rest).expanded()
        val terms = listOf(Form.ONE to written(one, 2), -(one.own + two.own).expanded() to written(one, 1), by to one.slopes.function).filter { !it.first.isZero }
        return MathExpr.Relation(sum(terms), listOf(Link(Sign.EQUAL, rest.written())))
    }

    /** The second function, by way of the first and its slope. */
    fun expressed(one: Side): MathExpr {
        val terms = listOf(Form.ONE to written(one, 1), -one.own to (one.slopes.function as MathExpr)).filter { !it.first.isZero }
        val over = (-one.rest).expanded()
        val all = if (over.isZero) sum(terms) else Sum(((sum(terms) as? Sum)?.terms ?: listOf(Sum.Term(null, sum(terms)))) + ((over.written() as? Sum)?.terms ?: listOf(Sum.Term(null, over.written()))).mapIndexed { i, it -> if (i == 0) Sum.Term(it.sign ?: Sum.Sign.PLUS, it.body) else it })
        return when (one.across) {
            Form.ONE -> all
            -Form.ONE -> Sum(((all as? Sum)?.terms ?: listOf(Sum.Term(null, all))).map { Sum.Term(if (it.sign == Sum.Sign.MINUS) Sum.Sign.PLUS else Sum.Sign.MINUS, it.body) }.let { terms -> terms.sortedBy { it.sign == Sum.Sign.MINUS } }.mapIndexed { i, it -> if (i == 0 && it.sign == Sum.Sign.PLUS) Sum.Term(null, it.body) else it })
            else -> MathExpr.Fraction(all, one.across.written())
        }
    }

    private fun sum(terms: List<Pair<Form, MathExpr>>): MathExpr = Polynomial.sum(terms.map { (by, of) -> (by.number ?: throw Unclear()).let { it.sign to Polynomial.times(it, of) } })

    /** A slope of the function, written as it is in the equations. */
    fun written(one: Side, order: Int): MathExpr {
        val how = lines.firstNotNullOf { line -> var found: MathExpr? = null; line.has { if (found == null && Slopes.orderOf(it) != null) found = it; false }; found }
        val f = one.slopes.function
        return when (how) {
            is MathExpr.Accent -> MathExpr.Accent(if (order == 1) MathExpr.Accent.Kind.DOT else MathExpr.Accent.Kind.TWO_DOTS, f)
            else -> (1..order).fold(f as MathExpr) { all, _ -> Postfix(all, Postfix.Sign.PRIME) }
        }
    }

    /** `x(0) = 1`: of which function, and where. */
    fun called(line: MathExpr): Pair<MathExpr.Symbol, MathExpr>? = (line as? MathExpr.Relation)?.takeIf { it.links.size == 1 }?.let { sides.firstNotNullOfOrNull { side -> side.slopes.called(it.first)?.takeIf { (order, _) -> order == 0 }?.let { (_, at) -> side.slopes.function to at } } }

    fun problem(all: List<MathExpr>): List<MathExpr> = lines + all.flatMap(::items).filter { called(it) != null }

    fun isWorkedOut(all: List<MathExpr>, solution: List<SolvedStep>?): Boolean {
        val found = all.flatMap(::items).filterIsInstance<MathExpr.Relation>()
        return sides.all { side ->
            val last = found.lastOrNull { side.slopes.bare(it.first) == side.slopes.function } ?: return false
            val by = solution?.lastOrNull { (it.line as? MathExpr.Relation)?.first == side.slopes.function }?.line
            !last.has { one -> sides.any { (it.slopes.order(one) ?: 0) > 0 } } && (by == null || constants(by) == constants(last))
        }
    }
    private fun constants(line: MathExpr) = sides[0].slopes.let { slopes -> (line as MathExpr.Relation).links.last().body.let { try { slopes.of(it).vars.size > 1 } catch (_: Unclear) { true } } }

    companion object {
        /** The lines of a brace, or those written beside each other. */
        fun items(line: MathExpr): List<MathExpr> = when {
            line is MathExpr.Listing -> line.items.flatMap(::items)
            line is MathExpr.Matrix && line.kind == MathExpr.Matrix.Kind.CASES && line.rows[0].size == 1 -> line.rows.flatMap { items(it[0]) }
            else -> listOf(line)
        }

        fun find(lines: List<MathExpr>): Flow? {
            val all = lines.flatMap(::items)
            fun slopeOf(line: MathExpr): MathExpr? { var found: MathExpr? = null; line.has { if (found == null && Slopes.orderOf(it) != null) found = it; found != null }; return found }
            val equations = all.filterIsInstance<MathExpr.Relation>().filter { slopeOf(it) != null }.take(2)
            if (equations.size < 2 || equations.any { it.first == null || it.links.size != 1 || it.links[0].sign != Sign.EQUAL }) return null
            // Only values may stand before them.
            if (all.takeWhile { it != equations[1] }.any { it != equations[0] && (it as? MathExpr.Relation)?.first !is MathExpr.Product }) return null
            val functions = equations.map { Slopes.orderOf(slopeOf(it)!!)!!.takeIf { (_, order) -> order == 1 }?.first ?: return null }
            if (functions[0] == functions[1]) return null
            val (x, t) = MathExpr.Symbol("x") to MathExpr.Symbol("t")
            val along = equations.firstNotNullOfOrNull { Slopes.alongOf(slopeOf(it)!!) } ?: if (x in functions || equations.any { slopeOf(it) is MathExpr.Accent } || all.any { line -> line.has { it == t } }) t else x
            if (along in functions) return null
            return try {
                val sides = equations.indices.map { i ->
                    val slopes = Slopes(functions[i], along)
                    val equation = SlopeEquation(slopes, i, equations[i])
                    val other = MathPrinter.latex(functions[1 - i])
                    val difference = Form.of(equation.difference).expanded()
                    val names = listOf(slopes.name(1), slopes.y, other)
                    val rest = names.fold(difference) { now, name -> now.with(name, Form.ZERO) }.expanded()
                    val by = names.map { one -> (names.fold(difference) { now, name -> now.with(name, if (name == one) Form.ONE else Form.ZERO) } - rest).expanded() }
                    if (by.any { it.number == null && !it.isZero } || by[0].isZero || !(difference - rest - Form.sum(by.zip(names) { a, name -> a * Form.letter(name) })).expanded().isZero) return null
                    fun over(of: Form) = (-of / by[0]).expanded()
                    Side(slopes, over(by[1]), over(by[2]), over(rest))
                }
                if (sides.all { it.across.isZero } || sides.any { side -> !side.rest.isZero && side.rest.terms.any { term -> term.of.keys.any { it is Atom.Letter && it.name != MathPrinter.latex(along) } } }) null else Flow(sides, equations)
            } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }
        }
    }
}

/** Goes through the working of two differential equations that hold together. */
internal class FlowWorking(private val flow: Flow, private val isUnitKnown: Boolean) {
    private class Function(val side: Flow.Side) {
        var working: DifferentialEquations? = null
        var solution: Calc? = null
        /** Where it is what: `x(0) = 1`. */
        var start: Triple<Int, Double, Double>? = null
    }

    private val functions = flow.sides.map(::Function)
    private val t = flow.sides[0].slopes.x
    private var seen = 0
    private var began = 0

    fun next(at: Int, line: MathExpr): LineCheck {
        val all = Flow.items(line).map { one(at, it) }
        return all.firstOrNull { it.verdict == Verdict.WRONG } ?: all.firstOrNull { it.verdict != Verdict.RIGHT && it.verdict != Verdict.START } ?: all.last()
    }

    private fun value(of: Calc, at: Map<String, Double>): Double? = try { with(SlopeEquation) { of.at(at.measured()) }.value.takeIf { it.isFinite() } } catch (_: OutOfReach) { null }
    private fun value(of: Form, slopes: Slopes, at: Map<String, Double>) = value(slopes.of(of.written()), at)
    private fun isNear(a: Double, b: Double) = abs(a - b) <= 1e-6 * max(1.0, max(abs(a), abs(b)))
    private fun mentions(line: MathExpr, one: Function) = line.has { it == one.side.slopes.function }

    /** The slope of [one] where both functions are known. */
    private fun slope(one: Function, at: Map<String, Double>): Double? {
        val (x, y) = one.side.slopes.y to functions.first { it !== one }.side.slopes.y
        fun number(of: Form) = of.number?.toDouble() ?: 0.0
        return value(one.side.rest, one.side.slopes, at)?.let { number(one.side.own) * at.getValue(x) + number(one.side.across) * at.getValue(y) + it }
    }

    /** The one equation that decides [of] alone. */
    private fun working(of: Function): DifferentialEquations = of.working ?: DifferentialEquations(of.side.slopes, isUnitKnown).also {
        val f = of.side
        it.begin(began, if (f.across.isZero) MathExpr.Relation(flow.written(f, 1), listOf(Link(Sign.EQUAL, (f.own * Form.letter(f.slopes.y) + f.rest).written()))) else flow.eliminated(f, flow.other(f)))
        of.working = it
        give(of)
    }

    /** What is given at the start says how both begin to change as well. */
    private fun give(of: Function) {
        val (one, two) = (of.start ?: return) to functions.first { it !== of }.start
        val working = of.working ?: return
        working.given(one.first, 0, one.second, one.third)
        if (two != null && two.second == one.second && !of.side.across.isZero) working.given(max(one.first, two.first), 1, one.second, slope(of, mapOf(t to one.second, of.side.slopes.y to one.third, functions.first { it !== of }.side.slopes.y to two.third)) ?: return)
    }

    private fun one(at: Int, line: MathExpr): LineCheck {
        if (line !is MathExpr.Relation || line.first == null || line.links.any { it.sign != Sign.EQUAL }) throw Unclear()
        for (one in functions) one.side.slopes.called(line.first)?.let { (order, where) -> return start(at, one, order, where, line) }
        if (seen < 2) { seen++; if (seen == 2) began = at; return LineCheck(Verdict.START) }
        val about = functions.filter { mentions(line, it) }
        val sides = (listOf(line.first) + line.links.map { it.body })
        val slopes = functions[0].side.slopes.let { Slopes(it.function, it.along, functions[1].side.slopes) }
        if (about.isEmpty()) {
            val by = (functions.firstOrNull { it.solution != null } ?: functions.firstOrNull { it.working != null && !it.side.across.isZero } ?: functions.first { !it.side.across.isZero })
            return working(by).next(at, line)
        }
        val calcs = sides.map { side -> if (side.has { it is MathExpr.Integral || it is MathExpr.Differential && slopes.order(it) == null } && Slopes.orderOf(side) == null) null else try { slopes.of(side) } catch (_: Unclear) { null } }
        // At points of the plane, with the slopes that both equations give there.
        val names = setOf(t) + functions.flatMap { one -> (0..2).map { if (it == 0) one.side.slopes.y else one.side.slopes.name(it) } }
        val isSolution = about.size == 1 && about[0].side.slopes.let { it.bare(line.first) == it.function } && calcs.last()?.vars?.contains(about[0].side.slopes.y) != true && functions.none { one -> line.links.last().body.has { (one.side.slopes.order(it) ?: 0) > 0 } }
        if (!isSolution && calcs.all { it != null && names.containsAll(it.vars) }) {
            val points = SlopeEquation.SAMPLES.indices.mapNotNull { i ->
                val here = mapOf(t to SlopeEquation.SAMPLES[i], functions[0].side.slopes.y to SlopeEquation.SAMPLES[(i + 2) % 7] - 1, functions[1].side.slopes.y to SlopeEquation.SAMPLES[(i + 4) % 7])
                val first = functions.map { slope(it, here) ?: return@mapNotNull null }
                val second = functions.mapIndexed { k, one -> (one.side.own.number?.toDouble() ?: 0.0) * first[k] + (one.side.across.number?.toDouble() ?: 0.0) * first[1 - k] + (value(one.side.rest.slope(t), one.side.slopes, here) ?: return@mapNotNull null) }
                here + functions.flatMapIndexed { k, one -> listOf(one.side.slopes.name(1) to first[k], one.side.slopes.name(2) to second[k]) }
            }
            val said = points.mapNotNull { here -> calcs.map { value(it!!, here) ?: return@mapNotNull null }.zipWithNext().all { (a, b) -> isNear(a, b) } }
            if (said.size < 2) throw Unclear()
            return LineCheck(if (said.all { it }) Verdict.RIGHT else Verdict.WRONG, above = began)
        }
        val one = about.singleOrNull() ?: throw Unclear()
        val other = functions.first { it !== one }
        if (isSolution) {
            val f = calcs.last() ?: throw Unclear()
            val known = other.solution
            // Once the one is there, both equations decide the other.
            if (known != null && f.vars - t == known.vars - t) {
                val said = SlopeEquation.SAMPLES.mapNotNull { place ->
                    val here = (f.vars - t).withIndex().associate { (i, name) -> name to SlopeEquation.SAMPLES[(i + 1) % 7] + i } + (t to place)
                    val both = here + (one.side.slopes.y to (value(f, here) ?: return@mapNotNull null)) + (other.side.slopes.y to (value(known, here) ?: return@mapNotNull null))
                    listOf(one to f, other to known).all { (of, solution) -> isNear(value(solution.derivative(t), here) ?: return@mapNotNull null, slope(of, both) ?: return@mapNotNull null) }
                }
                if (said.size < 2) throw Unclear()
                if (said.any { !it }) return LineCheck(Verdict.WRONG, part = line.links.last().body, above = began)
                one.solution = f
                return LineCheck(Verdict.RIGHT, above = began)
            }
        }
        return working(one).next(at, line).also { one.solution = working(one).solution ?: one.solution }
    }

    private fun start(at: Int, one: Function, order: Int, where: MathExpr, line: MathExpr.Relation): LineCheck {
        val slopes = one.side.slopes
        val place = value(slopes.of(where), emptyMap()) ?: throw Unclear()
        val worth = slopes.of(line.links.singleOrNull()?.body ?: return working(one).next(at, line))
        if (worth.vars.isNotEmpty()) return working(one).next(at, line)
        val value = value(worth, emptyMap()) ?: throw Unclear()
        if (order == 0) {
            one.start?.takeIf { it.second == place }?.let { return LineCheck(if (isNear(it.third, value)) Verdict.RIGHT else Verdict.WRONG, above = it.first) }
            one.start = Triple(at, place, value)
            functions.forEach(::give)
            return LineCheck(Verdict.START)
        }
        val other = functions.first { it !== one }
        val (a, b) = (one.start ?: throw Unclear()) to (other.start ?: throw Unclear())
        if (order != 1 || a.second != place || b.second != place) throw Unclear()
        val right = slope(one, mapOf(t to place, slopes.y to a.third, other.side.slopes.y to b.third)) ?: throw Unclear()
        return LineCheck(if (isNear(right, value)) Verdict.RIGHT else Verdict.WRONG, above = began)
    }
}
