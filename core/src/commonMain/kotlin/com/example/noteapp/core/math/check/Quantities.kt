package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** Metres put together with seconds, or a time where a length should be. */
internal class KindsDoNotFit : Exception()

/** What a side of a line comes to, and in what it was written when it is one number with its unit. */
internal class Side(val expr: MathExpr, val calc: Calc, val hasUnits: Boolean, val single: Single?) {
    val isBare: Boolean get() = !hasUnits && calc.vars.isEmpty()
}

/** `10.2 m/s` */
internal class Single(val number: MathExpr, val unit: PhysicalUnit, val rest: List<Factor>)

/** Reads numbers with units. Only used once it is clear that there are some: see [isAbout]. */
internal class QuantityMeaning(private val by: Meaning, lines: List<MathExpr>) {
    /** What stands for each number with its unit. */
    val held = HashMap<String, Quantity>()
    /** Letters that are something else than a unit here. */
    private val letters: Set<String> = relations(lines).mapNotNull { it.first?.let(::base) }.toSet()

    fun side(expr: MathExpr): Side {
        val before = held.size
        isDoubtful = false
        val calc = by.of(rewritten(expr))
        // `sqrt(2 s / a)`: with other letters beside it, that is no second.
        if (isDoubtful && calc.vars.any { it !in held }) try { areLetters = true; return Side(expr, by.of(rewritten(expr)), false, null) } finally { areLetters = false }
        return Side(expr, calc, held.size > before, single(expr))
    }

    /** A unit with one letter was read that is also the name of something here. */
    private var isDoubtful = false
    private var areLetters = false

    fun key(expr: MathExpr): String? = rewritten(expr).let { if (it is MathExpr.Symbol || it is MathExpr.Subscript) (attempt { by.of(it) } as? Calc.Var)?.name?.takeIf { name -> name !in held } else null }

    private fun attempt(what: () -> Calc): Calc? = try { what() } catch (_: Unclear) { null }

    private fun rewritten(expr: MathExpr): MathExpr {
        if (expr !is MathExpr.Product) return expr.rebuilt(::rewritten)
        val factors = expr.factors
        val out = ArrayList<Factor>()
        var i = 0
        while (i < factors.size) {
            val factor = factors[i]
            val next = factors.getOrNull(i + 1)
            if (Units.isCelsius(factors, i)) {
                out += Factor(factor.times, hold(value((factor.body as Postfix).body), Units.KELVIN))
                i += 2
                continue
            }
            val found = if (isNumber(factor.body)) unit(factors, i) else null
            if (found != null) {
                out += Factor(factor.times, hold(value(factor.body), found.unit))
                i += 1 + found.length
            } else if (factor.body == DELTA && next?.times == Times.NOTHING && (next.body is MathExpr.Symbol || next.body is MathExpr.Subscript)) {
                // A difference is one thing, and no product.
                out += Factor(factor.times, changed(next.body))
                i += 2
            } else {
                out += Factor(factor.times, rewritten(factor.body))
                i++
            }
        }
        return out.singleOrNull()?.takeIf { it.times == Times.NOTHING }?.body ?: MathExpr.Product(out)
    }

    private fun changed(of: MathExpr): MathExpr = if (of is MathExpr.Subscript) MathExpr.Subscript(of.base, MathExpr.Product(listOf(Factor(Times.NOTHING, DELTA), Factor(Times.NOTHING, of.index)))) else MathExpr.Subscript(of, DELTA)

    /** The unit behind the number at [at], unless what stands there are letters: `E = 2 m v`. */
    private fun unit(factors: List<Factor>, at: Int): Units.Found? {
        val found = Units.read(factors, at + 1) ?: return null
        if (found.names.singleOrNull()?.takeIf { it in letters } == null) return found
        isDoubtful = true
        return if (areLetters) null else found
    }

    private fun hold(value: Measured, unit: PhysicalUnit): MathExpr = MathExpr.Subscript(MathExpr.Symbol("W"), MathExpr.Number("80${held.size}")).also {
        held[MathPrinter.latex(it)] = Quantity(Measured(value.value * unit.size, value.off * unit.size), unit.kind)
    }

    private fun value(of: MathExpr): Measured = by.of(of).at(emptyMap())
    private fun isNumber(of: MathExpr): Boolean = of is MathExpr.Number || of is MathExpr.Power && isNumber(of.base) && (isNumber(of.exponent) || (of.exponent as? Sum)?.terms?.singleOrNull()?.let { isNumber(it.body) } == true) ||
        of is MathExpr.Group && of.open == MathExpr.Bracket.ROUND && ((of.body as? Sum)?.terms?.singleOrNull()?.let { isNumber(it.body) } == true)

    private fun single(expr: MathExpr): Single? {
        val factors = (expr as? MathExpr.Product)?.factors ?: return null
        if (factors[0].body !is MathExpr.Number) return null
        val found = unit(factors, 0) ?: return null
        return if (found.length + 1 == factors.size) Single(factors[0].body, found.unit, factors.drop(1)) else null
    }

    companion object {
        private val DELTA = MathExpr.Symbol("Delta")
        /** `y = 2 m` is as likely a line. */
        private val UNKNOWNS = setOf("x", "y")

        private fun relations(lines: List<MathExpr>): List<MathExpr.Relation> = lines.flatMap { if (it is MathExpr.Listing) it.items else listOf(it) }.filterIsInstance<MathExpr.Relation>()
        /** The letter of `v_1` and of `Delta v`. */
        fun base(expr: MathExpr): String? = when (expr) {
            is MathExpr.Symbol -> expr.name
            is MathExpr.Subscript -> base(expr.base)
            is MathExpr.Product -> if (expr.factors.size == 2 && expr.factors[0].body == DELTA) base(expr.factors[1].body) else null
            else -> null
        }

        /**
         * Whether there is something measured in [lines]. `m = 5 kg` and `v = 72 km/h` are, and `y = 2m` is not: a letter has to be one
         * that people use for what has such a unit, or the unit one that nobody takes for letters.
         */
        fun isAbout(lines: List<MathExpr>): Boolean {
            val firsts = relations(lines).mapNotNull { it.first?.let(::base) }
            return relations(lines).any { line ->
                val letter = line.first?.let(::base)
                val sides = listOfNotNull(line.first) + line.links.map { it.body }
                // `2 k g = 6`
                if (letter == null && sides.any { it is MathExpr.Number }) false else sides.any { side -> isMeasured(side, letter, firsts) }
            } || lines.any { it !is MathExpr.Relation && it !is MathExpr.Listing && isMeasured(it, null, firsts) }
        }

        private fun isMeasured(side: MathExpr, letter: String?, firsts: List<String>): Boolean {
            val factors = (side as? MathExpr.Product)?.factors ?: return if (side is MathExpr.Fraction || side is Sum || side is MathExpr.Group) side.parts.any { isMeasured(it, null, firsts) } else false
            for (i in factors.indices) {
                if (Units.isCelsius(factors, i)) return true
                val isNumber = factors[i].body.let { it is MathExpr.Number || it is MathExpr.Power && it.base is MathExpr.Number && it.exponent is MathExpr.Number }
                val found = if (isNumber) Units.read(factors, i + 1) else null
                if (found == null) continue
                val isWhole = i + found.length + 1 == factors.size
                if (letter != null && isWhole && !(letter in UNKNOWNS && found.names.singleOrNull()?.length == 1) && Units.isCustom(letter, found.unit.kind)) return true
                if (factors.subList(i + 1, i + 1 + found.length).any { it.body is MathExpr.Word || it.body is MathExpr.Fraction && it.body.parts.any { part -> part is MathExpr.Word } }) return true
                if (isWhole && found.names.any { name -> Units.isPlain(name) && name.none { it.toString() in firsts } }) return true
            }
            return false
        }

        /** The kind of what [of] comes to, or null where a letter in it is not known. */
        fun kind(of: Calc, known: (String) -> Dimension?): Dimension? = when (of) {
            is Calc.Num, is Calc.Fixed -> Dimension.NONE
            is Calc.Var -> known(of.name)
            is Calc.Add -> of.terms.filter { !(it is Calc.Num && it.value.isZero) }.map { kind(it, known) }.let { all ->
                val some = all.filterNotNull().distinct()
                if (some.size > 1) throw KindsDoNotFit()
                some.firstOrNull()
            }
            is Calc.Mul -> { val (a, b) = kind(of.a, known) to kind(of.b, known); if (a == null || b == null) null else a * b }
            is Calc.Div -> { val (a, b) = kind(of.a, known) to kind(of.b, known); if (a == null || b == null) null else a / b }
            is Calc.Pow -> {
                val up = of.b.number()
                if (kind(of.b, known)?.isNone == false) throw KindsDoNotFit()
                val base = kind(of.a, known)
                if (base == null || base.isNone) base else up?.let(base::power)
            }
            is Calc.Root -> kind(of.a, known)?.power(Rational.of(1, of.degree.toLong()))
            is Calc.Fn -> if (of.name == "abs") kind(of.a, known) else { if (kind(of.a, known)?.isNone == false) throw KindsDoNotFit(); Dimension.NONE }
            else -> throw Unclear()
        }
    }
}

/**
 * The lines of a working in physics. `s = 100 m` gives a letter its value, `v = s/t` is a law that is taken as it stands, and
 * everything that then has a number is worked out and compared, its unit with it.
 */
internal class Quantities(private val by: Meaning, lines: List<MathExpr>) {
    val meaning = QuantityMeaning(by, lines)

    /** @param isGiven it was written down, and did not come of anything above. */
    class Known(val quantity: Quantity, val isGiven: Boolean, /** Null when it only follows from a law, and nobody has written it. */ val expr: MathExpr?)
    class Law(val at: Int, val expr: MathExpr.Relation, val says: Statement.Compare, val left: Calc, val right: Calc)
    /** @param slack how far off it may be, as a part of it: nobody says which `g` is meant. */
    private class Expected(val quantity: Quantity, val slack: Double, val at: Int?)

    val known = HashMap<String, Known>()
    val laws = ArrayList<Law>()
    private var thread: Pair<Quantity, Int>? = null

    /** Null for a line that is not about anything measured. */
    fun next(at: Int, expr: MathExpr): LineCheck? = when {
        expr is MathExpr.Relation -> relation(at, expr)
        expr is MathExpr.Listing && expr.items.all { it is MathExpr.Relation && it.first != null } -> {
            val checks = expr.items.map { relation(at, it as MathExpr.Relation) }
            if (checks.all { it == null }) null else checks.firstOrNull { it != null && it.verdict != Verdict.START && it.verdict != Verdict.RIGHT } ?: checks.last { it != null }
        }
        else -> meaning.side(expr).let { side ->
            thread = null
            if (!side.hasUnits) null else { thread = value(side.calc)?.let { it to at }; LineCheck(Verdict.START) }
        }
    }

    private fun kindOf(name: String): Dimension? = meaning.held[name]?.kind ?: known[name]?.quantity?.kind ?: if (name == "g") GRAVITY.kind else null

    /** Null where a letter in it is not known. */
    fun value(of: Calc): Quantity? {
        val names = of.vars.associateWith { meaning.held[it] ?: known[it]?.quantity ?: return null }
        val kind = try { QuantityMeaning.kind(of) { names.getValue(it).kind } } catch (_: KindsDoNotFit) { null } ?: return null
        return of.at(names.mapValues { it.value.value }).takeIf { it.isThere }?.let { Quantity(it, kind) }
    }

    private fun relation(at: Int, line: MathExpr.Relation): LineCheck? {
        val before = thread
        val sides = (listOfNotNull(line.first) + line.links.map { it.body }).map(meaning::side)
        val vars = sides.flatMap { it.calc.vars }.filter { it !in meaning.held }.toSet()
        val hasUnits = sides.any { it.hasUnits }
        if (line.first == null && before == null) return if (hasUnits) throw Unclear() else null
        // An equation for one unknown has nothing to do with it.
        if (!hasUnits && line.first != null && vars.size < 2 && vars.none { it in known } && sides.all { it.calc !is Calc.Var || it.calc.name !in known }) return bare(line)
        if (line.links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) throw Unclear()
        thread = null
        val key = line.first?.let(meaning::key)
        val old = key?.let { known[it] }
        val isLaw = !hasUnits && vars.size > 1
        // `s = 20 m` once more is the next exercise, and what came of the first is no longer so.
        val isGivenAgain = old != null && old.isGiven && sides.size == 2 && sides[1].single != null && !isConverted(old.quantity, sides[1])
        if (isGivenAgain) { known.entries.filter { !it.value.isGiven }.map { it.key }.forEach(known::remove); known.remove(key) }
        val expected = if (isGivenAgain || isLaw && sides.size == 2) null else if (line.first == null) Expected(before!!.first, 0.0, before.second) else key?.let { name -> expected(name, sides) }
        var end: Quantity? = expected?.quantity
        var kind: Dimension? = end?.kind ?: key?.let(::kindOf)
        var isCompared = false
        var bad: LineCheck? = null
        val start = expected?.quantity
        for ((i, side) in sides.withIndex()) {
            if (i == 0 && key != null) continue
            val its = try { QuantityMeaning.kind(side.calc, ::kindOf) } catch (_: KindsDoNotFit) { bad = LineCheck(Verdict.WRONG, Slip.KINDS, side.expr); break }
            if (side.isBare && kind?.isNone == false) {
                // `v = 100/9.8 = 10.2 m/s` is how most people write, and only the end has to have its unit.
                if (i == sides.lastIndex && (hasUnits || sides.size > 2 || expected != null)) { bad = LineCheck(Verdict.WRONG, Slip.NO_UNIT, side.expr, expected?.at, instead = end?.let { good -> shown(line, i, written(good)) }); break }
                continue
            }
            if (kind != null && its != null && kind != its) { bad = LineCheck(Verdict.WRONG, Slip.KINDS, side.expr, expected?.at); break }
            kind = kind ?: its
            val worth = value(side.calc) ?: continue
            val last = end
            if (last != null) {
                val slack = if (last === start) expected!!.slack else 0.0
                if (!isNear(last.value.value, worth.value.value, side, slack) && !(start != null && isNear(start.value.value, worth.value.value, side, expected!!.slack))) {
                    bad = LineCheck(Verdict.WRONG, slip(last.value.value, worth.value.value), side.expr, expected?.at, instead = right(line, i, side, last))
                    break
                }
                isCompared = true
            }
            end = worth
        }
        // Whatever comes next follows from what was written, right or wrong.
        val written = sides.last().let { side -> value(side.calc)?.takeIf { !side.isBare || it.kind.isNone && kind?.isNone != false } } ?: end
        if (key != null && written != null && !(isLaw && old != null)) known[key] = Known(written, !isLaw && expected == null && sides.size <= 3 && sides.drop(1).all { it.single != null }, if (isLaw) null else sides.last().expr)
        if (written != null) thread = written to at
        if (isLaw || !hasUnits && sides.size > 2) return bad ?: law(at, line, sides) ?: LineCheck(if (isCompared) Verdict.RIGHT else Verdict.START)
        sides.zipWithNext().firstOrNull { (a, b) -> !a.hasUnits && !b.hasUnits && (a.calc.vars + b.calc.vars).size > 1 }?.let { (a, b) -> law(at, MathExpr.Relation(a.expr, listOf(MathExpr.Relation.Link(Sign.EQUAL, b.expr))), listOf(a, b)) }?.let { if (it.verdict == Verdict.WRONG && bad == null) bad = it }
        return bad ?: if (isCompared) LineCheck(Verdict.RIGHT, above = expected?.at) else LineCheck(Verdict.START)
    }

    /** `n = 3` is a number of something, and `m = 5` somebody forgot what of. */
    private fun bare(line: MathExpr.Relation): LineCheck? {
        note(line)
        return null
    }

    private fun note(line: MathExpr.Relation) {
        val key = line.first?.let(meaning::key) ?: return
        val side = line.links.singleOrNull()?.let { meaning.side(it.body) } ?: return
        if (side.calc.vars.isNotEmpty()) return
        val letter = QuantityMeaning.base(line.first)!!
        if (!Units.isKnownLetter(letter) || Units.isCustom(letter, Dimension.NONE)) known[key] = Known(value(side.calc) ?: return, true, side.expr)
    }

    private fun isConverted(old: Quantity, side: Side): Boolean {
        val now = value(side.calc) ?: return false
        return now.kind == old.kind && (isNear(old.value.value, now.value.value, side, 0.0) || slip(old.value.value, now.value.value) == Slip.CONVERSION)
    }

    /** What [name] has to be by what stands above. Of several laws the one that agrees with [sides], if there is one. */
    private fun expected(name: String, sides: List<Side>): Expected? {
        known[name]?.let { old -> return Expected(old.quantity, 0.0, null) }
        val all = laws.asReversed().mapNotNull { law -> solved(law, name) }
        return all.firstOrNull { one -> value(sides.last().calc)?.let { it.kind == one.quantity.kind && isNear(one.quantity.value.value, it.value.value, sides.last(), one.slack) } == true } ?: all.firstOrNull()
    }

    /** The one positive number that [name] can be by [law], once all else in it is known. */
    private fun solved(law: Law, name: String): Expected? {
        val others = law.says.vars - name
        if (name !in law.says.vars) return null
        val isAnyG = "g" in others && "g" !in known
        val values = others.associateWith { known[it]?.quantity ?: if (it == "g") GRAVITY else return null }
        val kind = kindIn(law, name) { values[it]?.kind } ?: return null
        val plain = values.mapValues { it.value.value }
        fun off(x: Double): Double = try { Measured(x, abs(x) * 1e-15).let { at -> law.left.at(plain + (name to at)).value - law.right.at(plain + (name to at)).value } } catch (_: OutOfReach) { Double.NaN }
        val found = ArrayList<Double>()
        var from = 1e-20
        var last = off(from)
        while (from < 1e20) {
            val to = from * 1.5
            val now = off(to)
            if (last.isFinite() && now.isFinite() && (last < 0) != (now < 0)) {
                var (low, high) = from to to
                repeat(80) { val middle = sqrt(low * high); if ((off(middle) < 0) == (last < 0)) low = middle else high = middle }
                found += sqrt(low * high)
            }
            from = to
            last = now
        }
        return found.singleOrNull()?.let { Expected(Quantity(Measured(it, abs(it) * 1e-12), kind), if (isAnyG) 0.021 else 0.0, law.at) }
    }

    /** The kind that [name] must be of for both sides of [law] to be of the same. */
    private fun kindIn(law: Law, name: String, known: (String) -> Dimension?): Dimension? {
        val isAlone = law.left is Calc.Var && law.left.name == name && name !in law.right.vars
        if (isAlone) return try { QuantityMeaning.kind(law.right, known) } catch (_: KindsDoNotFit) { null }
        // Everything it could be, tried: a kind has to make both sides fit, and the usual ones are few.
        return Units.usual.filter { kind -> try { QuantityMeaning.kind(law.left) { if (it == name) kind else known(it) }.let { a -> a != null && a == QuantityMeaning.kind(law.right) { if (it == name) kind else known(it) } } } catch (_: KindsDoNotFit) { false } }.singleOrNull()
    }

    fun solved(name: String): Quantity? = known[name]?.quantity ?: laws.asReversed().firstNotNullOfOrNull { solved(it, name)?.quantity }
    fun solvedBy(law: Law, name: String): Quantity? = solved(law, name)?.quantity

    /** A line of letters: another way to write one from above, or a new one. */
    private fun law(at: Int, line: MathExpr.Relation, sides: List<Side>): LineCheck? {
        if (line.first == null || sides.size < 2 || sides[0].hasUnits || sides[1].hasUnits) return null
        val says = Statement.Compare(sides[0].calc, listOf(Sign.EQUAL to sides[1].calc), listOf(null, null))
        val law = Law(at, line, says, sides[0].calc, sides[1].calc)
        if (says.vars.size < 2) return null
        val found = laws.asReversed().map { it to outcome(it, law) }
        laws += law
        found.firstOrNull { it.second == true }?.let { return LineCheck(Verdict.RIGHT, above = it.first.at) }
        val wrong = found.firstOrNull { it.second == false }?.first ?: return null
        val (name, body) = law.left to law.right
        val isTurned = name is Calc.Var && outcome(wrong, Law(at, line, Statement.Compare(name, listOf(Sign.EQUAL to Calc.Div(Calc.ONE, body)), listOf(null, null)), name, Calc.Div(Calc.ONE, body))) == true
        return LineCheck(Verdict.WRONG, if (isTurned) Slip.UPSIDE_DOWN else null, line.links[0].body, wrong.at)
    }

    /** True when [new] says what [old] does, false when it says something else of the same letters, null when they have little to do with each other. */
    private fun outcome(old: Law, new: Law): Boolean? {
        if ((old.says.vars intersect new.says.vars).size < 2) return null
        when (Comparison.of(old.says, new.says)) {
            Outcome.Same, Outcome.WherePositive -> return true
            else -> Unit
        }
        val name = (new.left as? Calc.Var)?.name?.takeIf { it !in new.right.vars && it in old.says.vars } ?: return if (old.says.vars == new.says.vars && Comparison.of(old.says, new.says) == Outcome.Different) false else null
        // Everything measured is positive here, so a root has no second sign.
        var tried = 0
        for (round in 0 until 6) {
            val at = (old.says.vars + new.says.vars - name).withIndex().associate { (i, it) -> it to TRIED[(round * 3 + i) % TRIED.size].let { x -> Measured(x, 1e-15) } }
            val x = new.right.at(at).takeIf { it.isThere } ?: continue
            val (a, b) = old.left.at(at + (name to x)) to old.right.at(at + (name to x))
            if (!a.isThere || !b.isThere) continue
            if (abs(a.value - b.value) > 1e-9 * max(abs(a.value), abs(b.value))) return if (old.says.vars == new.says.vars) false else null
            tried++
        }
        return if (tried > 2) true else null
    }

    /** Rounded as it is written, or by as little as comes of rounding before. */
    private fun isNear(good: Double, real: Double, side: Side, slack: Double): Boolean {
        val place = side.single?.let { (Statement.place(it.number) ?: 0.0) * it.unit.size } ?: 0.0
        return abs(good - real) <= max(place * 0.500001, abs(good) * (ROUNDED + slack))
    }

    private fun slip(good: Double, real: Double): Slip {
        if (good == 0.0 || real == 0.0) return Slip.NUMBER
        val ratio = real / good
        if (abs(ratio + 1) < ROUNDED) return Slip.SIGN
        return if (FACTORS.any { abs(ratio / it - 1) < ROUNDED || abs(ratio * it - 1) < ROUNDED }) Slip.CONVERSION else Slip.NUMBER
    }

    private fun right(line: MathExpr.Relation, at: Int, side: Side, good: Quantity): MathExpr? {
        val single = side.single ?: return null
        return shown(line, at, MathExpr.Product(listOf(Factor(Times.NOTHING, number(good.value.value / single.unit.size).first)) + single.rest))
    }

    private fun shown(line: MathExpr.Relation, at: Int, side: MathExpr): MathExpr {
        val link = if (line.first == null) at else at - 1
        return MathExpr.Relation(line.first, line.links.mapIndexed { i, it -> if (i == link) MathExpr.Relation.Link(it.sign, side) else it }.take(link + 1))
    }

    companion object {
        private const val ROUNDED = 0.006
        private val GRAVITY = Quantity(Measured(9.81, 0.0), Dimension.of(1, 0, -2))
        private val TRIED = listOf(0.37, 1.71, 2.93, 4.57, 0.83, 6.19, 1.13, 2.19)
        private val FACTORS = (1..9).map { 10.0.pow(it) } + listOf(3.6, /* the wrong way round */ 3.6 * 3.6, 60.0, 3600.0, 86400.0, 3.6e6)

        /** With its unit, in metres, kilograms and seconds. */
        fun written(of: Quantity): MathExpr {
            val unit = Units.shown(of.kind) ?: throw Unclear()
            val number = number(of.value.value / unit.size).first
            return if (unit.name.isEmpty()) number else MathExpr.Product(((number as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, number))) + Factor(Times.NOTHING, MathExpr.Word(unit.name)))
        }

        /** To four places that count, and whether that is all of it. */
        fun number(of: Double): Pair<MathExpr, Boolean> {
            if (of == 0.0) return MathExpr.Number("0") to true
            var up = kotlin.math.floor(kotlin.math.log10(abs(of))).toInt()
            var whole = kotlin.math.round(abs(of) * 10.0.pow(3 - up)).toLong()
            if (whole >= 10_000) { whole /= 10; up++ }
            val isExact = abs(whole / 10.0.pow(3 - up) - abs(of)) <= 1e-9 * abs(of)
            fun digits(whole: Long, places: Int): String = if (places <= 0) whole.toString() + "0".repeat(-places) else whole.toString().padStart(places + 1, '0').let { it.dropLast(places) + "." + it.takeLast(places) }.trimEnd('0').trimEnd('.')
            val number = if (up in -3..5) MathExpr.Number(digits(whole, 3 - up)) else MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number(digits(whole, 3))), Factor(Times.DOT, MathExpr.Power(MathExpr.Number("10"), if (up < 0) Sum(listOf(Sum.Term(Sum.Sign.MINUS, MathExpr.Number("${-up}")))) else MathExpr.Number("$up")))))
            return (if (of < 0) MathExpr.Group(MathExpr.Bracket.ROUND, Sum(listOf(Sum.Term(Sum.Sign.MINUS, number))), MathExpr.Bracket.ROUND) else number) to isExact
        }
    }
}
