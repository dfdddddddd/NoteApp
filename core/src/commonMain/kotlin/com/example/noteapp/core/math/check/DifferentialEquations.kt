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
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

/** Reads `y'`, `dy/dx` and `dy` of a [function] that is looked for, along [along], as letters of their own. [also] is another one that may stand beside it. */
internal class Slopes(val function: MathExpr.Symbol, val along: MathExpr.Symbol, private val also: Slopes? = null) {
    val y = MathPrinter.latex(function)
    val x = MathPrinter.latex(along)
    /** `(y e^x)'`, by what stands for it. */
    private val slopesOf = HashMap<String, MathExpr>()

    fun name(order: Int) = MathPrinter.latex(slope(order))
    private fun slope(order: Int) = MathExpr.Subscript(function, MathExpr.Number("90$order"))
    val dy = MathPrinter.latex(DY)
    val dx = MathPrinter.latex(DX)

    fun of(expr: MathExpr): Calc = MEANING.of(rewritten(expr)).replaced { letter ->
        slopesOf[letter.name]?.let { inside -> of(inside).let { Calc.sum(listOf(it.derivative(x), Calc.times(it.derivative(y), Calc.Var(name(1))))) } }
    }

    private fun rewritten(expr: MathExpr): MathExpr {
        order(expr)?.let { return if (it == 0) function else slope(it) }
        also?.order(expr)?.let { return if (it == 0) also.function else also.slope(it) }
        return when (expr) {
            is MathExpr.Differential -> differential(expr.of)?.takeIf { expr.order == null } ?: throw Unclear()
            is MathExpr.Integral -> {
                if (expr.lower != null || expr.upper != null || expr.sign != MathExpr.Integral.Sign.ONE) throw Unclear()
                val by = expr.variable
                val body = expr.body?.let(::rewritten)
                if (by == null) body!! else if (body == null) differential(by.of)!! else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Group(Bracket.ROUND, body, Bracket.ROUND)), Factor(Times.NOTHING, differential(by.of) ?: throw Unclear())))
            }
            is Postfix -> if (expr.sign == Postfix.Sign.PRIME && expr.body is MathExpr.Group && mentions(expr.body, function)) MathExpr.Subscript(function, MathExpr.Number("95${slopesOf.size}")).also { slopesOf[MathPrinter.latex(it)] = expr.body } else expr.rebuilt(::rewritten)
            is MathExpr.Product -> {
                val out = ArrayList<Factor>()
                var i = 0
                while (i < expr.factors.size) {
                    val (times, body) = expr.factors[i]
                    val next = expr.factors.getOrNull(i + 1)?.takeIf { it.times == Times.NOTHING }?.body
                    val isCalled = order(body) != null && (next as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND }?.body == along
                    val made = if (body == D && next != null) differential(next) else null
                    out += Factor(times, made ?: rewritten(body))
                    i += if (isCalled || made != null) 2 else 1
                }
                out.singleOrNull()?.body ?: MathExpr.Product(out)
            }
            else -> expr.rebuilt(::rewritten)
        }
    }

    private fun differential(of: MathExpr?): MathExpr? = when (of) { function -> DY; along -> DX; else -> null }
    fun mentions(expr: MathExpr, letter: MathExpr.Symbol) = expr.has { it == letter }

    /** 1 for `y'`, 2 for `d^2 y / dx^2`, 0 for y itself. */
    fun order(expr: MathExpr): Int? = if (expr == function) 0 else orderOf(expr)?.takeIf { it.first == function }?.second

    /** `y'(0)`: which slope, and where. */
    fun called(expr: MathExpr?): Pair<Int, MathExpr>? = (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING }?.let { (a, b) ->
        val where = (b.body as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND }?.body
        order(a.body)?.let { if (where == null || where == along) null else it to where }
    }

    /** `y` of `y(x)`. */
    fun bare(of: MathExpr?): MathExpr? = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[0].body == function && (it[1].body as? MathExpr.Group)?.body == along }?.get(0)?.body ?: of

    companion object {
        private val MEANING = Meaning.reading(isRadian = true)
        private val D = MathExpr.Symbol("d")
        private val DY = MathExpr.Subscript(MathExpr.Symbol("d"), MathExpr.Number("911"))
        private val DX = MathExpr.Subscript(MathExpr.Symbol("d"), MathExpr.Number("912"))

        /** Beyond this nobody solves them by hand. */
        const val HIGHEST = 5

        /** Of which letter it is a slope, and how often. */
        fun orderOf(expr: MathExpr): Pair<MathExpr.Symbol, Int>? = when {
            expr is Postfix && expr.sign == Postfix.Sign.PRIME -> orderOf(expr.body)?.let { it.first to it.second + 1 } ?: (expr.body as? MathExpr.Symbol)?.let { it to 1 }
            // `y^{(4)}`
            expr is MathExpr.Power && expr.base is MathExpr.Symbol && (expr.exponent as? MathExpr.Group)?.open == Bracket.ROUND -> ((expr.exponent as MathExpr.Group).body as? MathExpr.Number)?.digits?.toIntOrNull()?.takeIf { it in 3..HIGHEST }?.let { expr.base to it }
            expr is MathExpr.Accent && expr.body is MathExpr.Symbol -> when (expr.kind) { MathExpr.Accent.Kind.DOT -> expr.body to 1; MathExpr.Accent.Kind.TWO_DOTS -> expr.body to 2; else -> null }
            expr is MathExpr.Fraction && expr.over is MathExpr.Differential && expr.over.of is MathExpr.Symbol -> {
                val order = expr.over.order?.let { (it as? MathExpr.Number)?.digits?.toIntOrNull() } ?: 1
                val under = (expr.under as? MathExpr.Power)?.takeIf { it.exponent == MathExpr.Number("$order") }?.base ?: expr.under.takeIf { order == 1 }
                if (under is MathExpr.Differential && under.of is MathExpr.Symbol) expr.over.of to order else null
            }
            else -> null
        }
        fun alongOf(expr: MathExpr): MathExpr.Symbol? = (expr as? MathExpr.Fraction)?.let { if (it.under is MathExpr.Power) it.under.base else it.under }?.let { (it as? MathExpr.Differential)?.of as? MathExpr.Symbol }

        /**
         * What is looked for in [lines], when they begin with an equation for a function: one in which both it and its slope are, or
         * its second slope. Where y was written before, the slope is only worked out. `y' = 2x` is one when y is found below it, or
         * with [isAlone].
         */
        fun find(lines: List<MathExpr>, isAlone: Boolean = false): Slopes? {
            // The A' of a likelihood is no slope.
            if (lines.any { line -> line.has { StatisticsMeaning.chance(it) != null } }) return null
            for ((at, line) in lines.withIndex()) {
                val slopes = ArrayList<MathExpr>()
                fun look(expr: MathExpr) { if (orderOf(expr) != null) slopes += expr else expr.parts.forEach(::look) }
                look(line)
                if (slopes.isEmpty()) {
                    if (line is MathExpr.Relation && (line.first as? MathExpr.Product)?.factors?.let { it.size == 2 && it[0].body is MathExpr.Symbol && (it[1].body as? MathExpr.Group)?.body.let { at -> at is MathExpr.Number } } == true) continue
                    return null
                }
                // `int f'(x) dx = f(x) + C` is a rule, and nothing to be solved.
                if (line.has { it is MathExpr.Integral }) return null
                val (function, _) = orderOf(slopes[0])!!
                val order = slopes.maxOf { orderOf(it)!!.second }
                if (order > HIGHEST || slopes.any { orderOf(it)!!.first != function } || (line as? MathExpr.Relation)?.takeIf { it.first != null && it.links.size == 1 && it.links[0].sign == Sign.EQUAL } == null) return null
                var isPlain = false
                fun plain(expr: MathExpr) { if (expr == function) isPlain = true; if (orderOf(expr) == null) expr.parts.forEach(::plain) }
                plain(line)
                val (x, t) = MathExpr.Symbol("x") to MathExpr.Symbol("t")
                val along = slopes.firstNotNullOfOrNull(::alongOf) ?: if (slopes.any { it is MathExpr.Accent } || function == x) t else (listOf(line) + lines).firstNotNullOfOrNull { one -> listOf(x, t).firstOrNull { letter -> one.has { it == letter } } } ?: x
                val found = Slopes(function, along)
                if (found.called(line.first) != null) continue
                val isFoundBelow = orderOf(line.first!!) != null && lines.drop(at + 1).any { found.bare((it as? MathExpr.Relation)?.first) == function }
                return if ((isPlain || order >= 2 || isAlone || isFoundBelow) && along != function) found else null
            }
            return null
        }
    }
}

/** `F(x, y, y', y'') = 0` */
internal class SlopeEquation(val slopes: Slopes, val at: Int, val line: MathExpr.Relation) {
    val difference: Calc = Calc.difference(slopes.of(line.first!!), slopes.of(line.links.single().body))
    val order: Int = (Slopes.HIGHEST downTo 1).firstOrNull { slopes.name(it) in difference.vars } ?: 0
    /** Letters for numbers in it. */
    val given: Set<String> = difference.vars - slopes.x - slopes.y - (1..Slopes.HIGHEST).map(slopes::name).toSet()

    /** What the highest slope is where all the rest is [at]. Null where it is not to be had by dividing. */
    fun highest(at: Map<String, Double>): Double? {
        fun off(p: Double) = difference.at((at + (slopes.name(order) to p)).measured()).value
        val (a, b) = off(0.0) to off(1.0)
        val by = b - a
        if (!a.isFinite() || !by.isFinite() || abs(by) < 1e-9 || abs(off(2.5) - a - 2.5 * by) > 1e-7 * max(1.0, abs(a) + abs(by))) return null
        return -a / by
    }

    /** How far [f] is from solving it, as a part of what is in it. */
    fun off(values: List<Double>, at: Map<String, Double>): Double {
        val all = at + (slopes.y to values[0]) + (1..order).associate { slopes.name(it) to values[it] }
        return abs(difference.at(all.measured()).value) / (1 + values.sumOf { abs(it) })
    }

    /** `a y'' + b y' + c y`, when those are numbers: c, b, a. */
    val constants: List<Rational>? by lazy {
        fun one(at: Map<String, Double>) = (0..order).map { k -> val name = if (k == 0) slopes.y else slopes.name(k); difference.at((at + (name to at.getValue(name) + 1)).measured()).value - difference.at(at.measured()).value }
        val zero = (listOf(slopes.y) + (1..order).map(slopes::name)).associateWith { 0.0 }
        val (first, second) = one(zero + (slopes.x to 0.7)) to one(zero.mapValues { 1.3 } + (slopes.x to 1.9))
        if (given.isNotEmpty() || first.zip(second).any { (a, b) -> !(abs(a - b) < 1e-9) }) null else first.map { value -> (1L..60L).firstNotNullOfOrNull { under -> (value * under).roundToLong().takeIf { abs(value * under - it) < 1e-9 }?.let { Rational.of(it, under) } } ?: return@lazy null }
    }

    /** The numbers before y and its slopes, y first, and what is left without any of them. Letters may be in all of them. Null when they are not to the first power. */
    val parts: Pair<List<Form>, Form>? by lazy {
        val names = listOf(slopes.y) + (1..order).map(slopes::name)
        try {
            val all = Form.of(difference).expanded()
            val rest = names.fold(all) { now, name -> now.with(name, Form.ZERO) }.expanded()
            val by = names.map { one -> (names.fold(all) { now, name -> now.with(name, if (name == one) Form.ONE else Form.ZERO) } - rest).expanded() }
            (by to rest).takeIf { names.none { name -> by.any { it.has(name) } } && (all - rest - Form.sum(by.zip(names) { a, name -> a * Form.letter(name) })).expanded().isZero }
        } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null } catch (_: Unclear) { null }
    }

    /** With 0 for y everywhere it is true. */
    val isHomogeneous: Boolean by lazy { SAMPLES.take(3).all { off(List(order + 1) { 0.0 }, given.associateWith { 1.3 } + (slopes.x to it)) < 1e-9 } }

    companion object {
        val SAMPLES = listOf(0.41, 1.13, 0.77, 1.69, 0.23, 1.37, 0.95)
        fun Map<String, Double>.measured() = mapValues { Measured(it.value, abs(it.value) * 1e-16) }
    }
}

/**
 * Goes through the working of a differential equation. Every line is held against the equation itself: one with a slope has to give the
 * same slope, one with `dy` and `dx` as well, and a solution is put in.
 */
internal class DifferentialEquations(private val slopes: Slopes, private val isUnitKnown: Boolean) {
    private class Condition(val at: Int, val order: Int, val where: Double, val value: Double)
    /** @param left what is 0 for a solution, with y in it when it is not solved for y. */
    private class General(val at: Int, val left: Calc, val explicit: Calc?, val constants: List<String>)

    private var equation: SlopeEquation? = null
    private var general: General? = null
    private val conditions = ArrayList<Condition>()
    /** Something else put for a part of it. */
    private var other: Other? = null
    /** Numbers for the letters in what is given: `x(0) = A`. */
    private val fixed = LinkedHashMap<String, Double>()
    private fun fix(names: Collection<String>) { for (name in names) fixed.getOrPut(name) { SlopeEquation.SAMPLES[(3 * fixed.size + 1) % SlopeEquation.SAMPLES.size] * (1 + 0.13 * fixed.size) } }
    private var varied: Varied? = null
    private val aside = ArrayList<Pair<Int, MathExpr>>()
    private val x get() = slopes.x
    private val y get() = slopes.y

    /** Takes [line] for what is to be solved. */
    fun begin(at: Int, line: MathExpr.Relation) { equation = SlopeEquation(slopes, at, line) }
    fun given(at: Int, order: Int, where: Double, value: Double) { conditions.removeAll { it.order == order && it.where == where }; conditions += Condition(at, order, where, value) }
    /** The last solution that was right, with all its constants or with the values that are given. */
    var solution: Calc? = null
        private set

    fun next(at: Int, line: MathExpr): LineCheck {
        if (line is MathExpr.Listing) {
            if (line.items.all { item -> (item as? MathExpr.Relation)?.first.let { slopes.called(it) != null || it != null && general?.constants?.contains(MathPrinter.latex(it)) == true } }) return line.items.map { next(at, it) }.let { all -> all.firstOrNull { it.verdict != Verdict.START } ?: all.last() }
            if (varied != null && line.items.all { item -> item is MathExpr.Relation && (isOfVaried(item) || constantOf(item.first) != null) }) return line.items.map { next(at, it) }.let { all -> all.firstOrNull { it.verdict != Verdict.RIGHT } ?: all.last() }
            return besides(at, line)
        }
        if (line !is MathExpr.Relation || line.first == null || line.links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) throw Unclear()
        slopes.called(line.first)?.let { (order, where) -> return condition(at, line, order, where) }
        val now = equation ?: return SlopeEquation(slopes, at, line).let { if (it.order == 0) throw Unclear(); equation = it; LineCheck(Verdict.START) }
        other(now, at, line)?.let { return it }
        varied(now, at, line)?.let { return it }
        if (line.has { it is MathExpr.Differential && slopes.order(it) == null } && !line.has { slopes.order(it).let { order -> order != null && order > 0 } } || hasLoose(line)) return separated(now, at, line)
        val body = line.links.last().body
        if (base(line.first) != null && slopes.order(line.first) != 0) return part(now, at, line)
        if (slopes.bare(line.first) == slopes.function) return explicit(now, at, line, body)
        // `\lambda = \pm 2i`
        if ((aside.isNotEmpty() || now.constants == null || now.order > 2) && line.has { it == MathExpr.Symbol("i") || it is Sum && it.terms.any { term -> term.sign == Sum.Sign.PLUS_MINUS } }) return besides(at, line)
        val vars = (listOf(line.first) + line.links.map { it.body }).flatMapTo(LinkedHashSet()) { slopes.of(it).vars }
        if (hasSlope(vars)) return again(now, at, line)
        if (y in vars) return implicit(now, at, line)
        if (vars.isNotEmpty() && general?.constants?.let { all -> vars.any { it in all } && (all + fixed.keys + now.given).containsAll(vars) } == true) return constant(line)
        return besides(at, line)
    }

    private fun hasSlope(vars: Set<String>) = (1..Slopes.HIGHEST).any { slopes.name(it) in vars }
    /** `y_p`, `y_1` */
    private fun base(of: MathExpr): MathExpr? = (of as? MathExpr.Subscript)?.base?.takeIf { it == slopes.function }
    /** `dy` read as d times y. */
    private fun hasLoose(line: MathExpr): Boolean = line.has { of -> of is MathExpr.Product && of.factors.zipWithNext().any { (a, b) -> a.body == MathExpr.Symbol("d") && b.times == Times.NOTHING && (b.body == slopes.function || b.body == slopes.along) } }

    private fun slack(line: MathExpr): Double {
        var places = -1
        line.has { if (it is MathExpr.Number && '.' in it.digits) places = max(places, it.digits.substringAfter('.').length); false }
        return if (places > 0) 3 * 10.0.pow(-places) else 1e-6
    }

    private fun isNear(a: Double, b: Double, slack: Double) = abs(a - b) <= slack * max(1.0, max(abs(a), abs(b)))

    /** Numbers for [names] and the letters that are always there. */
    private fun samples(names: Collection<String>): List<Map<String, Double>> = SlopeEquation.SAMPLES.indices.map { round -> (listOf(x, y) + equation!!.given + names).distinct().withIndex().associate { (i, name) -> name to SlopeEquation.SAMPLES[(round + 2 * i) % SlopeEquation.SAMPLES.size] * (1 + 0.1 * i) } }

    /** All of [tries] that can be told say yes, or no. */
    private fun decided(tries: Sequence<Boolean?>): Boolean {
        val said = tries.filterNotNull().take(4).toList()
        if (said.size < 2) throw Unclear()
        return said.all { it }
    }

    private fun value(of: Calc, at: Map<String, Double>): Double? = try { with(SlopeEquation) { of.at(at.measured()) }.value.takeIf { it.isFinite() } } catch (_: OutOfReach) { null }

    /** Whether all of them are the same number there. Null where one of them is none. */
    private fun agree(sides: List<Calc>, at: Map<String, Double>, slack: Double): Boolean? {
        val values = sides.map { value(it, at) ?: return null }
        return values.zipWithNext().all { (a, b) -> isNear(a, b, slack) }
    }

    // ------------------------------------------------------------- the equation written in another way

    private fun again(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck {
        val next = SlopeEquation(slopes, at, line.links.singleOrNull()?.let { line } ?: throw Unclear())
        if (next.order != now.order) return lower(now, at, line, next)
        if ((next.given - now.given).isNotEmpty()) throw Unclear()
        fun isSame(other: SlopeEquation, than: SlopeEquation = now) = other.order == now.order && decided(samples((1 until now.order).map(slopes::name)).asSequence().map { all -> than.highest(all)?.let { a -> other.highest(all)?.let { b -> isNear(a, b, slack(line)) } } })
        if (isSame(next)) return LineCheck(Verdict.RIGHT, above = now.at)
        fun attempt(what: () -> Boolean) = try { what() } catch (_: Unclear) { false } catch (_: OutOfReach) { false }
        val slip = Slips.find(now.line, line, { attempt { isSame(SlopeEquation(slopes, at, it as MathExpr.Relation)) } }, { attempt { isSame(next, SlopeEquation(slopes, at, it as MathExpr.Relation)) } }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part, now.at, slip?.source, instead = slip?.instead)
    }

    /** `y' = 3x^2 + C` where `y'' = 6x`, or the slope of a solution for a condition. */
    private fun lower(now: SlopeEquation, at: Int, line: MathExpr.Relation, next: SlopeEquation): LineCheck {
        val g = slopes.of(line.links[0].body)
        if (slopes.order(line.first!!) != next.order || y in g.vars || hasSlope(g.vars)) throw Unclear()
        val known = general?.explicit
        if (known != null) {
            val slope = (1..next.order).fold(known) { last, _ -> last.derivative(x) }
            if (!g.vars.all { it in known.vars || it == x }) throw Unclear()
            fun isIt(other: Calc) = decided(samples(known.vars).asSequence().map { all -> value(slope, all)?.let { a -> value(other, all)?.let { isNear(a, it, slack(line)) } } })
            if (isIt(g)) return LineCheck(Verdict.RIGHT, above = general!!.at)
            return wrong(line, general!!.at) { isIt(slopes.of(it)) }
        }
        if (y in now.difference.vars || (1 until now.order).any { slopes.name(it) in now.difference.vars }) throw Unclear()
        val steps = now.order - next.order
        fun solves(other: Calc) = (1..steps).fold(other) { last, _ -> last.derivative(x) }.let { slope -> decided(samples(other.vars).asSequence().map { all -> value(slope, all)?.let { now.off(List(now.order) { 0.0 } + it, all) < slack(line) } }) }
        if (!solves(g)) return wrong(line, now.at) { solves(slopes.of(it)) }
        return LineCheck(if ((g.vars - now.given - x).size < steps) Verdict.NO_CONSTANT else Verdict.RIGHT, above = now.at)
    }

    /** What is wrong with the right side of [line], for which [isRight] would say if it were not. */
    private fun wrong(line: MathExpr.Relation, above: Int, isRight: (MathExpr) -> Boolean): LineCheck {
        val body = line.links.last().body
        val slip = Slips.find(null, body, { try { isRight(it) } catch (_: Unclear) { false } catch (_: OutOfReach) { false } }, { false }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part ?: body, above, instead = slip?.instead?.let { MathExpr.Relation(line.first, line.links.dropLast(1) + Link(line.links.last().sign, it)) })
    }

    /** `dy/y = 2x dx`, with or without the signs of an integral. */
    private fun separated(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck {
        if (now.order != 1) throw Unclear()
        /** How much a side changes when y changes, and when x does. */
        fun changes(side: MathExpr, all: Map<String, Double>): Pair<Double, Double>? {
            if (side is Sum) return side.terms.map { term -> changes(term.body, all)?.let { (a, b) -> when (term.sign) { null, Sum.Sign.PLUS -> a to b; Sum.Sign.MINUS -> -a to -b; else -> throw Unclear() } } ?: return null }.reduce { a, b -> a.first + b.first to a.second + b.second }
            val calc = slopes.of(side)
            if (slopes.dy !in calc.vars && slopes.dx !in calc.vars) return (value(calc.derivative(y), all) ?: return null) to (value(calc.derivative(x), all) ?: return null)
            fun with(dy: Double, dx: Double) = value(calc, all + (slopes.dy to dy) + (slopes.dx to dx))
            if (abs(with(0.0, 0.0) ?: return null) > 1e-9) throw Unclear()
            return (with(1.0, 0.0) ?: return null) to (with(0.0, 1.0) ?: return null)
        }
        fun isSame(other: MathExpr.Relation): Boolean {
            val names = (listOf(other.first!!) + other.links.map { it.body }).flatMap { slopes.of(it).vars } - slopes.dy - slopes.dx
            return decided(samples(names).asSequence().map { all ->
                val (a, b) = (changes(other.first, all) ?: return@map null) to (changes(other.links.single().body, all) ?: return@map null)
                val by = a.first - b.first
                if (abs(by) < 1e-9) return@map false
                now.highest(all)?.let { isNear(it, -(a.second - b.second) / by, slack(line)) }
            })
        }
        if (line.links.size != 1) throw Unclear()
        if (isSame(line)) return LineCheck(Verdict.RIGHT, above = now.at)
        val slip = Slips.find(null, line, { try { isSame(it as MathExpr.Relation) } catch (_: Unclear) { false } }, { false }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part, now.at, instead = slip?.instead)
    }

    // ------------------------------------------------------------------------------ solutions

    private fun solves(now: SlopeEquation, f: Calc, slack: Double, isWithout: Boolean = false): Boolean {
        val all = (1..now.order).runningFold(f) { last, _ -> last.derivative(x) }
        return decided(samples(f.vars).asSequence().map { at ->
            val values = all.mapNotNull { value(it, at) }
            if (values.size < all.size) return@map null
            // The equation without what stands there for itself.
            val rest = if (isWithout) with(SlopeEquation) { now.difference.at((at + (y to 0.0) + (1..now.order).associate { slopes.name(it) to 0.0 }).measured()) }.value else 0.0
            if (rest == 0.0) now.off(values, at) < slack else abs(with(SlopeEquation) { now.difference.at((at + (y to values[0]) + (1..now.order).associate { slopes.name(it) to values[it] }).measured()) }.value - rest) / (1 + values.sumOf { abs(it) }) < slack
        })
    }

    private fun explicit(now: SlopeEquation, at: Int, line: MathExpr.Relation, body: MathExpr): LineCheck {
        val sides = line.links.map { it.body }.filter { side -> !side.has { it is MathExpr.Integral } }
        if (sides.isEmpty() || sides.last() !== body) throw Unclear()
        val f = slopes.of(body)
        if (y in f.vars || hasSlope(f.vars)) return implicit(now, at, line)
        for ((a, b) in sides.zipWithNext()) {
            val (one, two) = slopes.of(a) to slopes.of(b)
            // `e^(x + C)` and `K e^x` are the same with another name for the number.
            if (one.vars == two.vars && !decided(samples(one.vars).asSequence().map { all -> value(one, all)?.let { p -> value(two, all)?.let { isNear(p, it, slack(line)) } } })) return LineCheck(Verdict.WRONG, part = b)
        }
        val all = (f.vars - x - now.given).toList()
        // The A of `x(0) = A` is no constant, unless it stands for one here as well.
        val constants = (all - fixed.keys).takeIf { it.isEmpty() || it.size >= now.order } ?: all
        if (!solves(now, f, slack(line))) {
            // `y = e^(lambda x)` and `y = u x` are tried, and not found.
            if (constants.any { it in TRIED }) return LineCheck(Verdict.START)
            if (!now.isHomogeneous && solves(now, f, slack(line), isWithout = true)) { vary(at, now, f); throw Unclear() }
            return wrong(line, now.at) { solves(now, slopes.of(it), slack(line)) }
        }
        val isWhole = isWhole(now, f, constants)
        if (constants.isNotEmpty() && isWhole) { solution = f; general = General(at, Calc.difference(Calc.Var(y), f), f, constants); return LineCheck(Verdict.RIGHT, above = now.at) }
        if (conditions.size < now.order) return LineCheck(Verdict.NO_CONSTANT, above = now.at)
        if (constants.isNotEmpty()) throw Unclear()
        val slopesOfIt = (1..now.order).runningFold(f) { last, _ -> last.derivative(x) }
        fix(now.given)
        for (one in conditions) if (!isNear(value(slopesOfIt[one.order], fixed + (x to one.where)) ?: throw Unclear(), one.value, slack(line))) return LineCheck(Verdict.WRONG, null, body, one.at)
        solution = f
        return LineCheck(Verdict.RIGHT, above = now.at)
    }

    /** As many numbers to choose as it has slopes, and none that another makes needless. */
    private fun isWhole(now: SlopeEquation, f: Calc, constants: List<String>): Boolean {
        if (constants.size < now.order) return false
        val all = samples(f.vars)
        val by = constants.map { f.derivative(it) }
        if (now.order == 1) return by.any { slope -> all.any { at -> value(slope, at)?.let { abs(it) > 1e-9 } == true } }
        // They are apart when no row of them, each at another place, is made of the ones before it.
        return all.any { at ->
            val rows = (0 until now.order + 2).map { k -> by.map { value(it, at + (x to at.getValue(x) * (0.6 + 0.35 * k))) ?: return@any false } }
            rank(rows) >= now.order
        }
    }

    private fun rank(of: List<List<Double>>): Int {
        val rows = of.map { row -> row.toDoubleArray().also { all -> val size = all.maxOf { abs(it) }; if (size > 0) for (i in all.indices) all[i] /= size } }.toMutableList()
        var rank = 0
        for (column in rows[0].indices) {
            val row = rows.maxByOrNull { abs(it[column]) }?.takeIf { abs(it[column]) > 1e-6 } ?: continue
            rows.remove(row); rank++
            for (other in rows) { val by = other[column] / row[column]; for (i in other.indices) other[i] -= by * row[i] }
            if (rows.isEmpty()) break
        }
        return rank
    }

    /** `y_p = 2x`: one of the solutions, or of those of the equation with 0 on its right. */
    private fun part(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck {
        val f = slopes.of(line.links.last().body)
        if (y in f.vars) throw Unclear()
        val isWithout = !solves(now, f, slack(line)) && solves(now, f, slack(line), isWithout = true)
        if (isWithout) vary(at, now, f)
        return if (isWithout || solves(now, f, slack(line))) LineCheck(Verdict.RIGHT, above = now.at) else throw Unclear()
    }

    /** `ln|y| = x^2 + C` */
    private fun implicit(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck {
        if (now.order != 1 || line.links.size != 1) throw Unclear()
        fun left(of: MathExpr) = (of as MathExpr.Relation).let { Calc.difference(slopes.of(it.first!!), slopes.of(it.links.single().body)) }
        val g = left(line)
        val constants = (g.vars - x - y - now.given).toList()
        if (constants.size > 1) throw Unclear()
        fun solves(g: Calc): Boolean {
            val (byX, byY) = g.derivative(x) to g.derivative(y)
            // One number is chosen so that it is true where it is looked at: the constant, or else y.
            val free = constants.singleOrNull() ?: y
            return decided(samples(constants).asSequence().map { all ->
                val at = all + (free to (root { value(g, all + (free to it)) } ?: return@map null))
                val under = value(byY, at)?.takeIf { abs(it) > 1e-9 } ?: return@map null
                value(byX, at)?.let { over -> now.highest(at)?.let { isNear(it, -over / under, slack(line)) } }
            })
        }
        if (!solves(g)) {
            val slip = Slips.find(null, line, { try { solves(left(it)) } catch (_: Unclear) { false } }, { false }) { false }
            return LineCheck(Verdict.WRONG, slip?.slip, slip?.part, now.at, instead = slip?.instead)
        }
        if (constants.isNotEmpty()) { general = General(at, g, null, constants); return LineCheck(Verdict.RIGHT, above = now.at) }
        val known = conditions.firstOrNull() ?: return LineCheck(Verdict.NO_CONSTANT, above = now.at)
        return if (abs(value(g, fixed + mapOf(x to known.where, y to known.value)) ?: throw Unclear()) < slack(line) * 10) LineCheck(Verdict.RIGHT, above = now.at) else LineCheck(Verdict.WRONG, above = known.at)
    }

    /** Where [of] is 0, looking outwards from there. */
    private fun root(of: (Double) -> Double?): Double? {
        for (sign in listOf(1.0, -1.0)) {
            var (last, before) = 0.013 * sign to of(0.013 * sign)
            for (i in 1..240) {
                val next = sign * (0.013 + i * 0.05 * (1 + i * 0.02))
                val now = of(next)
                if (before != null && now != null && (before < 0) != (now < 0)) return RootFinder.between(minOf(last, next), maxOf(last, next)) { of(it) ?: Double.NaN }.takeIf { abs(of(it) ?: 1.0) < 1e-6 }
                last = next; before = now
            }
        }
        return null
    }

    // ------------------------------------------------------------------- conditions and constants

    private fun condition(at: Int, line: MathExpr.Relation, order: Int, where: MathExpr): LineCheck {
        val place = value(slopes.of(where), emptyMap()) ?: throw Unclear()
        val old = conditions.firstOrNull { it.order == order && it.where == place }
        if (line.links.size > 1) {
            // `y(0) = C e^0 = 3`
            if (old == null) throw Unclear()
            val worth = MathExpr.Relation(line.links[0].body, line.links.drop(1))
            return constant(worth, old)
        }
        val worth = slopes.of(line.links[0].body)
        if (old != null && worth.vars.isNotEmpty()) return constant(line, old)
        if (x in worth.vars || y in worth.vars || general?.constants?.any { it in worth.vars } == true) throw Unclear()
        fix(equation?.given.orEmpty() + worth.vars)
        val value = value(worth, fixed) ?: throw Unclear()
        if (old != null && isNear(old.value, value, 1e-9)) return LineCheck(Verdict.RIGHT, above = old.at)
        if (old != null) conditions.remove(old)
        conditions += Condition(at, order, place, value)
        return LineCheck(Verdict.START)
    }

    /** `3 = C e^0` and `C = 3`, which the conditions decide. */
    private fun constant(line: MathExpr.Relation, by: Condition? = null): LineCheck {
        val from = general ?: throw Unclear()
        val now = equation!!
        if (conditions.size < now.order || from.constants.any { it in fixed }) throw Unclear()
        fix(now.given)
        val found = constants(from, now.order) ?: throw Unclear()
        val sides = (if (by == null) listOf(line.first!!) else emptyList()) + line.links.map { it.body }
        val values = listOfNotNull(by?.value) + sides.map { value(slopes.of(it), fixed + found) ?: throw Unclear() }
        val above = by?.at ?: conditions.last().at
        for ((i, pair) in values.zipWithNext().withIndex()) if (!isNear(pair.first, pair.second, slack(line))) return LineCheck(Verdict.WRONG, null, sides[if (by == null) i + 1 else i], above)
        return LineCheck(Verdict.RIGHT, above = above)
    }

    private fun constants(from: General, order: Int): Map<String, Double>? {
        val names = from.constants
        if (names.size == 1) {
            val one = conditions.firstOrNull { it.order == 0 } ?: return null
            val at = fixed + mapOf(x to one.where, y to one.value)
            fun off(c: Double) = value(from.left, at + (names[0] to c))
            val (a, b, c) = listOf(off(0.0), off(1.0), off(3.0))
            if (a != null && b != null && c != null && abs(a + 3 * (b - a) - c) < 1e-9 * (1 + abs(c)) && abs(b - a) > 1e-9) return mapOf(names[0] to -a / (b - a))
            return root(::off)?.let { mapOf(names[0] to it) }
        }
        if (names.size != order || from.explicit == null) return null
        val f = (1 until order).runningFold(from.explicit) { last, _ -> last.derivative(x) }
        // As many equations as numbers, each with them to the first power.
        val rows = conditions.takeLast(order).map { one ->
            fun at(which: String?) = value(f[one.order], fixed + names.associateWith { if (it == which) 1.0 else 0.0 } + (x to one.where))
            val rest = at(null) ?: return null
            names.map { (at(it) ?: return null) - rest } + (one.value - rest)
        }
        return solved(rows)?.let { names.zip(it).toMap() }
    }

    /** Null when there is not exactly one solution. */
    private fun solved(rows: List<List<Double>>): List<Double>? {
        val all = rows.map { it.toDoubleArray() }.toMutableList()
        for (i in all.indices) {
            val at = (i until all.size).maxBy { abs(all[it][i]) }.takeIf { abs(all[it][i]) > 1e-9 } ?: return null
            all[i] = all[at].also { all[at] = all[i] }
            for ((j, other) in all.withIndex()) if (j != i) { val by = other[i] / all[i][i]; for (k in other.indices) other[k] -= by * all[i][k] }
        }
        return all.mapIndexed { i, row -> row.last() / row[i] }
    }

    // --------------------------------------------------------------------- the equation for lambda

    /** Lines about one other letter: the characteristic equation, and how it is solved. */
    private fun besides(at: Int, line: MathExpr): LineCheck {
        val now = equation ?: throw Unclear()
        if (now.constants == null || now.order > 2) return ofLetters(now, line)
        val all = now.constants!!
        fun letters(of: MathExpr): Set<String> = when (of) { is MathExpr.Symbol -> if (of.name in setOf("i", "e", "pi")) emptySet() else setOf(MathPrinter.latex(of)); is MathExpr.Subscript -> letters(of.base); else -> of.parts.flatMapTo(HashSet(), ::letters) }
        val letter = letters(line).singleOrNull()?.takeIf { it != x && it != y } ?: throw Unclear()
        if (aside.isEmpty()) {
            if (line !is MathExpr.Relation || letter == "D") throw Unclear()
            aside += equation!!.at to MathExpr.Relation(Polynomial(all).written(MathSolver.name(letter)), listOf(Link(Sign.EQUAL, MathExpr.Number("0"))))
        }
        val lines = aside.map { it.second } + line
        val check = WorkingChecker(isUnitKnown).check(lines).last()
        if (check.verdict == Verdict.START && aside.size == 1) { aside.clear(); throw Unclear() }
        val above = check.above?.let { aside.getOrNull(it)?.first }
        aside += at to line
        return LineCheck(check.verdict, check.slip, check.part, above, check.partAbove?.takeIf { check.above != 0 }, check.solutions, check.instead)
    }

    /** The same where letters stand before y, or above the second order: every solution is held against the equation for lambda. */
    private fun ofLetters(now: SlopeEquation, line: MathExpr): LineCheck {
        val (by, _) = now.parts?.takeIf { (by, _) -> by.none { it.has(x) } } ?: throw Unclear()
        val given = now.given.withIndex().associate { (i, name) -> name to SlopeEquation.SAMPLES[(2 * i + 3) % SlopeEquation.SAMPLES.size] }
        val numbers = by.map { form -> value(slopes.of(form.written()), given) ?: throw Unclear() }
        val meaning = ComplexMeaning(true)
        val letters = given.mapValues { Complex(it.value, 0.0) }
        fun relation(one: MathExpr) = (one as? MathExpr.Relation)?.takeIf { it.first != null && it.links.size == 1 } ?: throw Unclear()
        val items = (if (line is MathExpr.Listing) line.items else listOf(line)).map(::relation)
        fun isRoot(of: Complex): Boolean {
            val terms = numbers.runningFold(Complex(1.0, 0.0)) { power, _ -> power.times(of) }.zip(numbers) { power, by -> power.times(Complex(by, 0.0)) }
            val size = terms.sumOf { it.size }
            return terms.reduce { a, b -> a + b }.let { it.size } <= slack(line) * 10 * max(1.0, size)
        }
        for (one in items) {
            val first = one.first!!
            val side = one.links[0].body
            if (first == MathExpr.Symbol("D")) { if (now.order != 2) throw Unclear(); if (!isNear(meaning.of(side, letters).re, numbers[1] * numbers[1] - 4 * numbers[2] * numbers[0], slack(line))) return LineCheck(Verdict.WRONG, part = side, above = now.at); continue }
            val name = if (first is MathExpr.Subscript) first.base else first
            val isFound = name is MathExpr.Symbol && MathPrinter.latex(name).let { it != y && it != x && it !in now.given && it !in general?.constants.orEmpty() } && !side.has { it == name }
            if (isFound) { if (!ComplexMeaning.choices(side).all { isRoot(meaning.of(it, letters)) }) return LineCheck(Verdict.WRONG, part = side, above = now.at); continue }
            // The roots of the one solve the other, and nothing else does.
            var letter: String? = null
            one.has { if (it is MathExpr.Symbol && MathPrinter.latex(it).let { at -> at !in now.given && at !in setOf("i", "e", "\\pi") }) letter = MathPrinter.latex(it); false }
            val unknown = letter?.takeIf { it != x && it != y } ?: throw Unclear()
            fun off(at: Complex) = (letters + (unknown to at)).let { meaning.of(first, it) - meaning.of(side, it) }
            val roots = ComplexWorking.rootsOf(numbers.map { Complex(it, 0.0) })
            val isRight = roots.all { root -> off(root).let { it.size } < 1e-5 * (1 + numbers.sumOf { abs(it) }) } &&
                SlopeEquation.SAMPLES.all { at -> Complex(at, 0.31).let { off(it).let { all -> all.size } > 1e-6 || isRoot(it) } }
            if (!isRight) return LineCheck(Verdict.WRONG, above = now.at)
        }
        return LineCheck(Verdict.RIGHT, above = now.at)
    }

    // ------------------------------------------------------------- something else put for a part of it

    /** @param by `y/x` for `u = y/x`, or `u x` when [isTurned] says that y was given by u. */
    private class Other(val at: Int, val slopes: Slopes, val both: Slopes, val by: Calc, val isTurned: Boolean) { var working: DifferentialEquations? = null; val conditions = ArrayList<Condition>() }

    private fun other(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck? {
        if (now.order != 1) return null
        val it = other
        if (it == null) {
            val body = line.links.singleOrNull()?.body ?: return null
            val first = line.first as? MathExpr.Symbol ?: return null
            if (line.has { one -> slopes.order(one).let { order -> order != null && order > 0 } || one is MathExpr.Differential || one is MathExpr.Integral }) return null
            val f = slopes.of(body)
            val isTurned = first == slopes.function
            val name = if (isTurned) (f.vars - x - now.given).singleOrNull()?.takeIf { it in PUT }?.let { MathExpr.Symbol(it) } ?: return null else first
            if (!isTurned && (first == slopes.along || y !in f.vars || MathPrinter.latex(first) in now.given || (f.vars - x - y - now.given).isNotEmpty())) return null
            val new = Slopes(name, slopes.along)
            other = Other(at, new, Slopes(slopes.function, slopes.along, new), f, isTurned)
            return LineCheck(Verdict.START)
        }
        // `C = 2` belongs to the solution that was found last.
        it.working?.takeIf { working -> general == null && !line.has { one -> one == it.slopes.function || one == slopes.function || one == slopes.along } && working.general != null }?.let { working -> return working.next(at, line) }
        if (!line.has { one -> one == it.slopes.function }) return null
        it.slopes.called(line.first)?.let { (order, where) ->
            if (order != 0 || it.isTurned || line.links.size != 1) throw Unclear()
            val place = value(slopes.of(where), emptyMap()) ?: throw Unclear()
            val from = conditions.firstOrNull { one -> one.order == 0 && one.where == place } ?: throw Unclear()
            val worth = value(it.by, mapOf(x to place, y to from.value)) ?: throw Unclear()
            if (!isNear(worth, value(slopes.of(line.links[0].body), emptyMap()) ?: throw Unclear(), slack(line))) return LineCheck(Verdict.WRONG, part = line.links[0].body, above = from.at)
            it.conditions += Condition(at, 0, place, worth)
            it.working?.given(at, 0, place, worth)
            return LineCheck(Verdict.RIGHT, above = from.at)
        }
        val isAboutBoth = line.has { one -> one == slopes.function }
        it.working?.takeIf { !isAboutBoth }?.let { working -> return working.next(at, line) }
        // At points of the plane, with the slope that the equation gives there.
        val u = it.slopes.y
        val points = samples(listOf(u)).mapNotNull { all ->
            val start = if (it.isTurned) all + (y to (value(it.by, all) ?: return@mapNotNull null)) else all + (u to (value(it.by, all) ?: return@mapNotNull null))
            val slope = now.highest(start) ?: return@mapNotNull null
            val along = value(it.by.derivative(x), start) ?: return@mapNotNull null
            val across = value(it.by.derivative(if (it.isTurned) u else y), start) ?: return@mapNotNull null
            if (it.isTurned && abs(across) < 1e-9) null else start + (slopes.name(1) to slope) + (it.slopes.name(1) to if (it.isTurned) (slope - along) / across else along + across * slope)
        }
        val sides = (listOf(line.first!!) + line.links.map { one -> one.body }).map(it.both::of)
        if (sides.any { side -> !points.first().keys.containsAll(side.vars) }) throw Unclear()
        fun isRight(sides: List<Calc>) = decided(points.asSequence().map { all -> agree(sides, all, slack(line)) })
        if (!isRight(sides)) return LineCheck(Verdict.WRONG, above = it.at)
        if (!isAboutBoth && line.links.size == 1 && sides.any { side -> it.slopes.name(1) in side.vars }) it.working = DifferentialEquations(it.slopes, isUnitKnown).also { working -> working.begin(at, line); it.conditions.forEach { one -> working.given(one.at, one.order, one.where, one.value) } }
        return LineCheck(Verdict.RIGHT, above = now.at)
    }

    // ------------------------------------------------------------------------ constants that change

    /** @param f the solution with 0 on the right, in which the [constants] now go along with x. */
    private class Varied(val at: Int, val constants: List<String>, val by: List<Calc>)

    private fun vary(at: Int, now: SlopeEquation, f: Calc) {
        val constants = (f.vars - x - now.given).toList()
        if (constants.size == now.order && isWhole(now, f, constants)) varied = Varied(at, constants, constants.map { f.derivative(it) })
    }
    private fun constantOf(of: MathExpr?): String? = varied?.constants?.firstOrNull { it == of?.let(MathPrinter::latex) }
    private fun changing(of: MathExpr): String? = (of as? Postfix)?.takeIf { it.sign == Postfix.Sign.PRIME }?.let { constantOf(it.body) }
    private fun isOfVaried(line: MathExpr) = line.has { changing(it) != null }

    /** What the slopes of the constants are at a place. */
    private fun changes(now: SlopeEquation, all: Map<String, Double>): List<Double>? {
        val by = varied!!.by
        val zero = all + (y to 0.0) + (1..now.order).associate { slopes.name(it) to 0.0 }
        val rest = value(now.difference, zero) ?: return null
        val lead = (value(now.difference, zero + (slopes.name(now.order) to 1.0)) ?: return null) - rest
        val rows = (0 until now.order).map { k -> by.map { one -> value((1..k).fold(one) { last, _ -> last.derivative(x) }, all) ?: return null } + if (k == now.order - 1) -rest / lead else 0.0 }
        return solved(rows)
    }

    /** `C_1' cos x + C_2' sin x = 0`, `C_1' = -tan x` and `C_1 = ln|cos x|` */
    private fun varied(now: SlopeEquation, at: Int, line: MathExpr.Relation): LineCheck? {
        val it = varied ?: return null
        if (isOfVaried(line)) {
            fun name(i: Int) = MathExpr.Subscript(MathExpr.Symbol("q"), MathExpr.Number("97$i"))
            fun put(of: MathExpr): MathExpr = changing(of)?.let { one -> name(it.constants.indexOf(one)) } ?: of.rebuilt(::put)
            val sides = (listOf(line.first!!) + line.links.map { one -> one.body }).filter { side -> !side.has { it is MathExpr.Integral } }.map { side -> slopes.of(put(side)) }
            val names = it.constants.indices.map { i -> MathPrinter.latex(name(i)) }
            if (sides.any { side -> (side.vars - x - now.given - names.toSet()).isNotEmpty() }) throw Unclear()
            val isRight = decided(samples(emptyList()).asSequence().map { all -> changes(now, all)?.let { found -> (all + names.zip(found)).let { here -> agree(sides, here, slack(line)) } } })
            return LineCheck(if (isRight) Verdict.RIGHT else Verdict.WRONG, above = it.at)
        }
        val i = it.constants.indexOf(constantOf(line.first) ?: return null)
        if (general != null) return null
        val f = slopes.of(line.links.last().body)
        if (x !in f.vars) return null
        if (line.links.last().body.has { one -> one is MathExpr.Integral }) throw Unclear()
        val slope = f.derivative(x)
        val isRight = decided(samples(f.vars).asSequence().map { all -> value(slope, all)?.let { a -> changes(now, all)?.let { found -> isNear(a, found[i], slack(line)) } } })
        return LineCheck(if (isRight) Verdict.RIGHT else Verdict.WRONG, above = it.at)
    }

    private companion object {
        /** Letters that are put for a part of an equation. */
        val PUT = setOf("u", "v", "w", "z")
        /** Letters for what is still to be found out. */
        val TRIED = setOf("\\lambda", "\\mu", "\\omega", "r", "k", "m", "n", "u", "v", "z", "A", "B", "a", "b", "p", "q")
    }
}
