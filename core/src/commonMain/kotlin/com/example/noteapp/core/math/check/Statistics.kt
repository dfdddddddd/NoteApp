package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Accent
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What may happen: `A`, not `A`, `A` and `B`, `X >= 2`. */
internal sealed class Event {
    data class Letter(val name: String) : Event()
    data class Not(val of: Event) : Event()
    data class Both(val a: Event, val b: Event) : Event()
    data class Either(val a: Event, val b: Event) : Event()
    /** What is counted, against a whole number. */
    data class Compared(val name: String, val sign: Sign, val number: Int) : Event()
    data class Fixed(val always: Boolean) : Event()

    val letters: Set<String> get() = when (this) { is Letter -> setOf(name); is Not -> of.letters; is Both -> a.letters + b.letters; is Either -> a.letters + b.letters; else -> emptySet() }
    val counted: Set<String> get() = when (this) { is Compared -> setOf(name); is Not -> of.counted; is Both -> a.counted + b.counted; is Either -> a.counted + b.counted; else -> emptySet() }
    val highest: Int get() = when (this) { is Compared -> number; is Not -> of.highest; is Both -> max(a.highest, b.highest); is Either -> max(a.highest, b.highest); else -> 0 }

    companion object {
        /** Null for what is no event. */
        fun of(expr: MathExpr): Event? = when (expr) {
            is MathExpr.Symbol -> if (expr.name == "emptyset") Fixed(false) else if (expr.name == "Omega") Fixed(true) else if (expr.name.length == 1 && expr.name[0] in 'A'..'Z') Letter(expr.name) else null
            is MathExpr.Subscript -> (expr.base as? MathExpr.Symbol)?.takeIf { it.name.length == 1 && it.name[0] in 'A'..'Z' }?.let { Letter(MathPrinter.latex(expr)) }
            is Postfix -> if (expr.sign == Postfix.Sign.PRIME) of(expr.body)?.let(::Not) else null
            is Accent -> if (expr.kind == Accent.Kind.BAR || expr.kind == Accent.Kind.OVERLINE) of(expr.body)?.let(::Not) else null
            is MathExpr.Power -> if ((expr.exponent as? MathExpr.Symbol)?.name.let { it == "c" || it == "C" }) of(expr.base)?.let(::Not) else null
            is MathExpr.Group -> of(expr.body)
            is MathExpr.Product -> if (expr.factors.all { it.times == Times.NOTHING }) all(expr.factors.map { of(it.body) }) { a, b -> Both(a, b) } else null
            is Sum -> expr.terms.drop(1).fold(if (expr.terms[0].sign == null) of(expr.terms[0].body) else null) { left, term ->
                val right = of(term.body)
                if (left == null || right == null) null else when (term.sign) {
                    Sum.Sign.UNION, Sum.Sign.OR -> Either(left, right)
                    Sum.Sign.INTERSECTION, Sum.Sign.AND -> Both(left, right)
                    Sum.Sign.WITHOUT -> Both(left, Not(right))
                    else -> null
                }
            }
            is MathExpr.Relation -> {
                val sides = listOfNotNull(expr.first) + expr.links.map { it.body }
                if (sides.size != expr.links.size + 1) null else all(expr.links.mapIndexed { i, link -> compared(sides[i], link.sign, sides[i + 1]) }) { a, b -> Both(a, b) }
            }
            else -> null
        }

        private fun all(of: List<Event?>, how: (Event, Event) -> Event): Event? = if (of.isEmpty() || of.any { it == null }) null else of.map { it!! }.reduce(how)
        private fun compared(a: MathExpr, sign: Sign, b: MathExpr): Event? {
            fun number(of: MathExpr) = (of as? MathExpr.Number)?.digits?.toIntOrNull()?.takeIf { it <= MOST }
            // A large X and a small one are written alike.
            fun name(of: MathExpr) = (of as? MathExpr.Symbol)?.name?.uppercase()?.takeIf { it.length == 1 && it[0] in 'A'..'Z' }
            if (sign !in setOf(Sign.EQUAL, Sign.NOT_EQUAL, Sign.LESS, Sign.GREATER, Sign.AT_MOST, Sign.AT_LEAST)) return null
            name(a)?.let { counted -> return number(b)?.let { Compared(counted, sign, it) } }
            val turned = when (sign) { Sign.LESS -> Sign.GREATER; Sign.GREATER -> Sign.LESS; Sign.AT_MOST -> Sign.AT_LEAST; Sign.AT_LEAST -> Sign.AT_MOST; else -> sign }
            return name(b)?.let { counted -> number(a)?.let { Compared(counted, turned, it) } }
        }
        const val MOST = 150
    }
}

/** `P(A)`, or with a [given] `P(A | B)`. */
internal data class Chance(val of: Event, val given: Event? = null) {
    companion object {
        /** What stands in the brackets of a P. */
        fun of(inside: MathExpr): Chance? {
            if (inside is MathExpr.Relation && inside.links.size == 1 && inside.links[0].sign == Sign.DIVIDES) return Chance(Event.of(inside.first ?: return null) ?: return null, Event.of(inside.links[0].body) ?: return null)
            return Event.of(inside)?.let { Chance(it) }
        }
    }
}

/** What comes in whole numbers: `X ~ Bi(n, p)`, `Po(3)`, or `Hg(N, K, n)` where n are drawn from N of which K are meant. [most] is null where there is no end to it. */
internal class Repeated(val counted: String, val kind: Kind, val most: Int?, val written: List<MathExpr>, val numbers: List<Double>) {
    enum class Kind { TRIES, POISSON, DRAWN }

    val mean = when (kind) { Kind.TRIES -> numbers[0] * numbers[1]; Kind.POISSON -> numbers[0]; Kind.DRAWN -> numbers[2] * numbers[1] / numbers[0] }
    val variance = when (kind) { Kind.TRIES -> mean * (1 - numbers[1]); Kind.POISSON -> mean; Kind.DRAWN -> mean * (1 - numbers[1] / numbers[0]) * (numbers[0] - numbers[2]) / (numbers[0] - 1) }

    fun chance(k: Int): Double = if (most != null && k > most) 0.0 else when (kind) {
        Kind.TRIES -> ways(numbers[0].toInt(), k) * numbers[1].pow(k) * (1 - numbers[1]).pow(numbers[0].toInt() - k)
        Kind.POISSON -> (1..k).fold(exp(-numbers[0])) { all, i -> all * numbers[0] / i }
        Kind.DRAWN -> ways(numbers[1].toInt(), k) * ways((numbers[0] - numbers[1]).toInt(), numbers[2].toInt() - k) / ways(numbers[0].toInt(), numbers[2].toInt())
    }
    private fun ways(n: Int, k: Int) = if (k !in 0..n) 0.0 else (0 until k).fold(1.0) { all, i -> all * (n - i) / (i + 1) }
}

/**
 * All that can be the case, and what is known of how likely it is. Each `P(...) = ...` says something about the sum of some cases, and
 * so all the rules - of what does not happen, of one or the other, of what depends on something - are only sums that come out or do not.
 */
internal class Cases(events: Collection<Event>) {
    private val letters = events.flatMapTo(LinkedHashSet()) { it.letters }.toList()
    private val counted = events.flatMapTo(LinkedHashSet()) { it.counted }
    private val highest = events.maxOfOrNull { it.highest } ?: 0
    val isPossible = letters.size <= 5 && (counted.isEmpty() || letters.isEmpty() && counted.size == 1)
    /** For what is counted 0, 1, 2 ... and all that is more. */
    val size = if (counted.isEmpty()) 1 shl letters.size else highest + 2
    private val rows = arrayListOf(DoubleArray(size + 1) { 1.0 })

    private fun holds(event: Event, at: Int): Boolean = when (event) {
        is Event.Letter -> at shr letters.indexOf(event.name) and 1 == 1
        is Event.Not -> !holds(event.of, at)
        is Event.Both -> holds(event.a, at) && holds(event.b, at)
        is Event.Either -> holds(event.a, at) || holds(event.b, at)
        is Event.Fixed -> event.always
        is Event.Compared -> compares(event, at)
    }
    private fun row(event: Event) = DoubleArray(size + 1) { if (it < size && holds(event, it)) 1.0 else 0.0 }

    fun isSame(a: Chance, b: Chance): Boolean {
        fun isSame(one: Event, other: Event) = (0 until size).all { holds(one, it) == holds(other, it) }
        return if (a.given == null || b.given == null) a.given == b.given && isSame(a.of, b.of) else isSame(a.given, b.given) && isSame(Event.Both(a.of, a.given), Event.Both(b.of, b.given))
    }

    fun know(chance: Chance, value: Double) {
        val row = if (chance.given == null) row(chance.of).also { it[size] = value } else {
            val (both, under) = row(Event.Both(chance.of, chance.given)) to row(chance.given)
            DoubleArray(size + 1) { both[it] - value * under[it] }
        }
        rows += row
    }
    fun know(of: Repeated) {
        for (k in 0 until size - 1) rows += DoubleArray(size + 1) { if (it == k) 1.0 else if (it == size) of.chance(k) else 0.0 }
    }

    /** Null when what is known does not decide it. */
    fun value(chance: Chance): Double? {
        val under = chance.given?.let { sum(row(it)) ?: return null }
        val over = sum(row(if (chance.given == null) chance.of else Event.Both(chance.of, chance.given))) ?: return null
        return if (under == null) over else if (abs(under) < 1e-12) null else over / under
    }

    private fun sum(of: DoubleArray): Double? {
        val left = of.copyOf()
        val rest = rows.mapTo(ArrayList()) { it.copyOf() }
        for (column in 0 until size) {
            val lead = rest.maxByOrNull { abs(it[column]) }?.takeIf { abs(it[column]) > 1e-9 } ?: continue
            rest.remove(lead)
            for (row in rest + listOf(left)) (row[column] / lead[column]).let { by -> if (by != 0.0) for (i in column..size) row[i] -= by * lead[i] }
        }
        return if ((0 until size).all { abs(left[it]) < 1e-9 }) -left[size] else null
    }

    /** With some likelihoods for all cases, to try a rule by. [how] 0: any; 1: none depends on another; 2: no two of the letters at once. */
    fun tried(round: Int, how: Int): (Chance) -> Double? {
        val each = when (how) {
            0 -> DoubleArray(size) { 1.0 + (it * 7 + round * 5 + it * it * round) % 11 }
            1 -> DoubleArray(size) { at -> letters.indices.fold(1.0) { all, i -> all * (0.2 + 0.13 * ((i * 2 + round) % 5)).let { p -> if (at shr i and 1 == 1) p else 1 - p } } }
            else -> DoubleArray(size) { if (it.countOneBits() <= 1) 1.0 + (it * 3 + round) % 7 else 0.0 }
        }
        val whole = each.sum()
        fun sum(event: Event) = (0 until size).sumOf { if (holds(event, it)) each[it] else 0.0 }
        return { chance -> if (chance.given == null) sum(chance.of) / whole else sum(chance.given).let { under -> if (under == 0.0) null else sum(Event.Both(chance.of, chance.given)) / under } }
    }

    companion object {
        fun compares(event: Event.Compared, at: Int) = when (event.sign) { Sign.EQUAL -> at == event.number; Sign.NOT_EQUAL -> at != event.number; Sign.LESS -> at < event.number; Sign.GREATER -> at > event.number; Sign.AT_MOST -> at <= event.number; else -> at >= event.number }
    }
}

/** What numbers have in common. */
internal class Data(val numbers: List<MathExpr>, val values: List<Double>, /** How often each is there, or how likely it is. */ val often: List<Double>? = null, val written: List<MathExpr>? = null) {
    private val weights = often ?: values.map { 1.0 }
    private val whole = weights.sum()
    val mean = values.zip(weights) { x, n -> x * n }.sum() / whole
    val squares = values.zip(weights) { x, n -> (x - mean).pow(2) * n }.sum()
    val variance = squares / whole
    val size = whole.roundToInt()
    val median: Double = values.zip(weights).sortedBy { it.first }.let { all ->
        fun at(place: Double): Double { var sum = 0.0; for ((x, n) in all) { sum += n; if (sum > place - 1e-9) return x }; return all.last().first }
        if (often == null || size > 1) (at(((size + 1) / 2).toDouble()) + at((size / 2 + 1).toDouble())) / 2 else at(0.5)
    }
    val mode: Double? = values.zip(weights).groupBy { it.first }.mapValues { (_, all) -> all.sumOf { it.second } }.let { all -> all.values.max().let { most -> all.filter { it.value == most }.keys.singleOrNull() } }

    companion object {
        fun of(line: MathExpr): Data? {
            val items = (line as? MathExpr.Listing)?.items?.takeIf { it.size >= 3 } ?: return null
            // `x = 2, 4, 7`
            val numbers = listOf((items[0] as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.links[0].sign == Sign.EQUAL && (it.first is MathExpr.Symbol || it.first is MathExpr.Subscript) }?.links?.get(0)?.body ?: items[0]) + items.drop(1)
            return Data(numbers, numbers.map { number(it) ?: return null })
        }
        fun number(of: MathExpr): Double? = when (of) {
            is MathExpr.Number -> of.digits.toDoubleOrNull()
            is Sum -> of.terms.singleOrNull()?.takeIf { it.sign == Sum.Sign.MINUS }?.let { number(it.body) }?.let { -it }
            is Postfix -> if (of.sign == Postfix.Sign.PERCENT) number(of.body)?.let { it / 100 } else null
            is MathExpr.Fraction -> number(of.over)?.let { a -> number(of.under)?.takeIf { it != 0.0 }?.let { a / it } }
            else -> null
        }
    }
}

/** Reads what has a name of its own in statistics as a letter. */
internal class StatisticsMeaning(private val facts: (MathExpr) -> List<Double>? = { null }) {
    /** What [facts] had an answer for, by the letter that stands for it. */
    val found = HashMap<String, List<Double>>()
    private val names = LinkedHashMap<String, MathExpr>()
    /** What the letters stand for. */
    val chances = LinkedHashMap<String, Chance>()
    /** `E(X)` and `D(X)` */
    val means = HashMap<String, String>()
    private val meaning = Meaning.reading(isRadian = true)

    fun of(expr: MathExpr): Calc = meaning.of(rewritten(expr))
    fun key(expr: MathExpr): String? = rewritten(expr).let { if (it is MathExpr.Symbol || it is MathExpr.Subscript) (try { meaning.of(it) } catch (_: Unclear) { null } as? Calc.Var)?.name else null }

    private fun rewritten(expr: MathExpr): MathExpr {
        fact(expr)?.let { return it }
        chance(expr)?.let { return named(it) }
        statistic(expr)?.let { return it }
        if (expr !is MathExpr.Product) return expr.rebuilt(::rewritten)
        val out = ArrayList<Factor>()
        var i = 0
        while (i < expr.factors.size) {
            val (times, body) = expr.factors[i]
            val pair = expr.factors.getOrNull(i + 1)?.let { MathExpr.Product(listOf(Factor(Times.NOTHING, body), it)) }
            val made = pair?.takeIf { (it.factors[1].body as? MathExpr.Group)?.open == Bracket.ROUND && it.factors[1].times == Times.NOTHING }?.let { fact(it) ?: chance(it)?.let(::named) ?: expected(it) }
            out += Factor(times, made ?: rewritten(body))
            i += if (made != null) 2 else 1
        }
        return out.singleOrNull()?.body ?: MathExpr.Product(out)
    }

    private fun fact(expr: MathExpr): MathExpr? {
        val values = facts(expr)?.takeIf { it.isNotEmpty() } ?: return null
        return names.getOrPut(Table.plain(expr)) { MathExpr.Subscript(MathExpr.Symbol("q"), MathExpr.Number("${800 + names.size}")) }.also { found[MathPrinter.latex(it)] = values }
    }

    private fun named(chance: Chance): MathExpr {
        val i = chances.values.indexOf(chance).let { if (it >= 0) it else chances.size }
        return MathExpr.Subscript(MathExpr.Symbol("P"), MathExpr.Number("70$i")).also { chances[MathPrinter.latex(it)] = chance }
    }
    private fun expected(pair: MathExpr.Product): MathExpr? {
        val (name, inside) = (pair.factors[0].body as? MathExpr.Symbol)?.name to (pair.factors[1].body as? MathExpr.Group)?.body
        if (name !in setOf("E", "D", "V") || (inside as? MathExpr.Symbol)?.name?.singleOrNull()?.let { it in 'A'..'Z' || it == 'x' } != true || pair.factors[1].times != Times.NOTHING) return null
        return MathExpr.Subscript(MathExpr.Symbol(if (name == "E") "E" else "D"), MathExpr.Number("700")).also { means[MathPrinter.latex(it)] = inside.name.uppercase() }
    }

    companion object {
        val MEAN = MathExpr.Subscript(MathExpr.Symbol("m"), MathExpr.Number("701"))
        val MEDIAN = MathExpr.Subscript(MathExpr.Symbol("m"), MathExpr.Number("702"))
        val MODE = MathExpr.Subscript(MathExpr.Symbol("m"), MathExpr.Number("703"))
        val DEVIATIONS = listOf("s", "sigma").map { MathExpr.Subscript(MathExpr.Symbol(it), MathExpr.Number("704")) }

        /** `P(A)` */
        fun chance(expr: MathExpr): Chance? = (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING && (it[0].body as? MathExpr.Symbol)?.name.let { name -> name == "P" || name == "p" } }
            ?.let { (it[1].body as? MathExpr.Group)?.takeIf { group -> group.open == Bracket.ROUND } }?.let { Chance.of(it.body) }
            // `p(V)` is a pressure.
            ?.takeIf { chance -> (expr as MathExpr.Product).factors[0].body == MathExpr.Symbol("P") || (chance.of as? Event.Letter)?.let { it.name[0] in 'A'..'D' } != false }

        fun statistic(expr: MathExpr): MathExpr? = when {
            expr is Accent && expr.body is MathExpr.Symbol -> when (expr.kind) { Accent.Kind.BAR, Accent.Kind.OVERLINE -> MEAN; Accent.Kind.TILDE -> MEDIAN; Accent.Kind.HAT -> MODE; else -> null }
            expr is MathExpr.Subscript && expr.base == MathExpr.Symbol("x") && MathPrinter.latex(expr.index).replace(" ", "") == "med" -> MEDIAN
            expr is MathExpr.Subscript && expr.base is MathExpr.Symbol && expr.base.name in setOf("s", "sigma") && expr.index.let { it is MathExpr.Symbol || it is Sum } -> DEVIATIONS.first { it.base == expr.base }
            expr is MathExpr.Symbol && expr.name in setOf("s", "sigma") -> DEVIATIONS.first { it.base == expr }
            else -> null
        }

        /** `X ~ Bi(5, 0.3)` */
        fun repeated(line: MathExpr): Repeated? {
            val (counted, name, written) = Spread.named(line) ?: return null
            val numbers = written.map { Spread.worth(it) ?: return null }
            fun isWhole(of: Double, atMost: Double) = of % 1 == 0.0 && of in 0.0..atMost
            return when {
                name in setOf("B", "Bi", "Bin") && numbers.size == 2 && isWhole(numbers[0], 1000.0) && numbers[0] >= 1 && numbers[1] in 0.0..1.0 -> Repeated(counted, Repeated.Kind.TRIES, numbers[0].toInt(), written, numbers)
                name in setOf("Po", "Pois", "P") && numbers.size == 1 && numbers[0] > 0 && numbers[0] < 500 -> Repeated(counted, Repeated.Kind.POISSON, null, written, numbers)
                name in setOf("Hg", "H", "Hyp") && numbers.size == 3 && isWhole(numbers[0], 1000.0) && numbers[0] >= 2 && isWhole(numbers[1], numbers[0]) && isWhole(numbers[2], numbers[0]) -> Repeated(counted, Repeated.Kind.DRAWN, minOf(numbers[1], numbers[2]).toInt(), written, numbers)
                else -> null
            }
        }

        /** Whether [lines] are about how likely something is, or about a row of numbers. */
        fun isAbout(lines: List<MathExpr>): Boolean = Facts.isAbout(lines) || lines.any { line -> repeated(line) != null || line.has { chance(it) != null } } ||
            lines.firstOrNull()?.let(Data::of) != null && lines.drop(1).let { rest -> rest.isEmpty() || rest.any { line -> line.has { statistic(it) != null || it == MathExpr.Symbol("alpha") || it == MathExpr.Subscript(MathExpr.Symbol("mu"), MathExpr.Number("0")) || it == MathExpr.Subscript(MathExpr.Symbol("H"), MathExpr.Number("0")) } } } ||
            lines.flatMap(Flow::items).any { line -> (if (line is MathExpr.Relation) line.first else line).let { it is Accent && it.body == MathExpr.Symbol("x") && statistic(it) == MEAN } }
    }
}

/** Goes through working about likelihoods and rows of numbers. */
internal class Statistics(lines: List<MathExpr>) {
    private val facts = Facts(lines, { values(it).firstOrNull()?.first }, ::given)
    private val by = StatisticsMeaning(facts::of)
    private val table = facts.table
    private val data: Data? = (if (table?.kind == Table.Kind.EXPECTED) null else table?.weighted) ?: if (table != null) null else lines.firstOrNull()?.let(Data::of)
    /** Then sigma is that of all there are, and not of the numbers that were drawn. */
    private val isTested = lines.any { line -> line.has { it == MathExpr.Symbol("alpha") || it is MathExpr.Subscript && it.index == MathExpr.Number("0") && (it.base == MathExpr.Symbol("mu") || it.base == MathExpr.Symbol("H")) } }
    /** Which of several customs the working follows. */
    private val chosen = HashMap<String, Double>()
    private val repeated: Repeated? = lines.firstNotNullOfOrNull { StatisticsMeaning.repeated(it) }
    val cases: Cases
    private val known = HashMap<String, Pair<Double, Int>>()
    private fun given(name: String): Double? = known[name]?.first ?: if (name == Facts.S && data != null && data.size > 1) sqrt(data.squares / (data.size - 1)) else if (name == Facts.SIGMA) null else value(name)
    /** Divided by how many there are, or by one less: whoever writes it decides. */
    private val deviations = StatisticsMeaning.DEVIATIONS.associate { MathPrinter.latex(it) to (if (data == null || isTested && it.base == MathExpr.Symbol("sigma")) emptyList() else listOfNotNull(sqrt(data.squares / data.size), if (data.size > 1) sqrt(data.squares / (data.size - 1)) else null)).toMutableList() }
    private var end: Pair<MathExpr, Double>? = null
    private val told = ArrayList<Pair<Chance, Int>>()

    init {
        val events = ArrayList<Event>()
        for (line in lines) line.has { part -> StatisticsMeaning.chance(part)?.takeIf { facts.spread == null || Spread.between(part) == null }?.let { events += it.of; if (it.given != null) events += it.given }; false }
        cases = Cases(events)
        if (!cases.isPossible) throw Unclear()
        repeated?.let { of -> if (events.any { it.counted.isNotEmpty() }) cases.know(of) }
    }

    fun number(name: String): Double? = given(name)
    fun halves() = facts.halves()
    /** What an expression comes to, with all that was said so far. */
    fun worth(of: MathExpr): Double? = values(of).firstOrNull()?.first

    /** What was said of how likely something is. */
    fun known(): List<Pair<Chance, Double>> = told.map { (chance, _) -> chance to cases.value(chance)!! }

    fun value(name: String): Double? = by.chances[name]?.let(cases::value) ?: known[name]?.first ?: by.means[name]?.let { counted -> repeated?.takeIf { it.counted == counted }?.let { if (name.startsWith("E")) it.mean else it.variance } } ?: when (name) {
        MathPrinter.latex(StatisticsMeaning.MEAN) -> data?.mean
        MathPrinter.latex(StatisticsMeaning.MEDIAN) -> data?.median
        MathPrinter.latex(StatisticsMeaning.MODE) -> data?.mode
        "n" -> data?.size?.toDouble() ?: repeated?.takeIf { it.kind != Repeated.Kind.POISSON }?.let { if (it.kind == Repeated.Kind.TRIES) it.numbers[0] else it.numbers[2] }
        "p" -> repeated?.takeIf { it.kind == Repeated.Kind.TRIES }?.numbers?.get(1)
        "\\lambda" -> repeated?.takeIf { it.kind == Repeated.Kind.POISSON }?.mean
        else -> null
    }

    /** What [expr] comes to, once for each way to read an `s`. Empty when something in it is not known. */
    private fun values(expr: MathExpr): List<Pair<Double, Map<String, Double>>> {
        val calc = try { by.of(expr) } catch (_: Unclear) { return emptyList() }
        val ways = calc.vars.fold(listOf(emptyMap<String, Double>())) { all, name ->
            val some = by.found[name]?.let { all -> chosen[name]?.let(::listOf) ?: all } ?: deviations[name]?.takeIf { it.isNotEmpty() && name !in known } ?: listOf(value(name) ?: return emptyList())
            all.flatMap { way -> some.map { way + (name to it) } }
        }
        return ways.mapNotNull { way -> try { calc.at(way.mapValues { Measured(it.value, abs(it.value) * 1e-16) }).value.takeIf { it.isFinite() }?.let { it to way.filterKeys { name -> name in deviations || (by.found[name]?.size ?: 0) > 1 } } } catch (_: OutOfReach) { null } }
    }

    fun next(at: Int, line: MathExpr): LineCheck {
        if (at == 0 && data != null || at < 2 && table != null) return LineCheck(if (at == 1 && table?.kind == Table.Kind.LIKELY && abs(table.y.values.sum() - 1) > 0.011) Verdict.WRONG else Verdict.START)
        if (line is MathExpr.Listing) return line.items.map { next(at, it) }.let { all -> all.firstOrNull { it.verdict == Verdict.WRONG } ?: all.firstOrNull { it.verdict != Verdict.START } ?: all.last() }
        if (StatisticsMeaning.repeated(line) != null || Spread.of(line) != null) return LineCheck(Verdict.START)
        if (line !is MathExpr.Relation) { end = values(line).firstOrNull()?.let { line to it.first }; return LineCheck(Verdict.START) }
        if (facts.seek(line)) return LineCheck(Verdict.START)
        // `H_0: mu = 50`
        (line.first as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.COLON && (it[0].body as? MathExpr.Subscript)?.base == MathExpr.Symbol("H") }?.let { (name, of) ->
            val value = line.links.singleOrNull()?.takeIf { it.sign == Sign.EQUAL }?.body?.let { values(it).firstOrNull()?.first } ?: throw Unclear()
            if ((name.body as MathExpr.Subscript).index != MathExpr.Number("0") || of.body != MathExpr.Symbol("mu")) throw Unclear()
            known["\\mu_{0}"] = value to at
            return LineCheck(Verdict.START)
        }
        if (facts.spread == null) interval(line)?.let { return it }
        if (line.first != null && line.links.all { it.sign in ORDERED }) return compared(line)
        if (table?.kind == Table.Kind.PAIRS && line.first == MathExpr.Symbol("y")) return fitted(line)
        if (line.links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) throw Unclear()
        val sides = listOfNotNull(line.first) + line.links.map { it.body }
        val worth = sides.map(::values)
        val before = end?.takeIf { line.first == null }
        val key = line.first?.let(by::key)
        val isNamed = key != null && worth[0].isEmpty()

        // From one that can be worked out to the next.
        val all = listOfNotNull(before?.let { it.first to listOf(it.second to emptyMap<String, Double>()) }) + sides.zip(worth).filter { it.second.isNotEmpty() }
        for ((a, b) in all.zipWithNext()) {
            val fit = b.second.filter { (value, way) -> a.second.any { (other, with) -> with.all { (name, it) -> way[name] == null || way[name] == it } && isNear(other, a.first, value, b.first) } }
            if (fit.isEmpty()) return wrong(a.first, a.second[0].first, b.first)
            a.second.filter { (other, _) -> b.second.any { isNear(other, a.first, it.first, b.first) } }.singleOrNull()?.second?.forEach { (name, it) -> if (name in by.found) chosen[name] = it else deviations.getValue(name).retainAll(listOf(it)) }
        }
        all.lastOrNull()?.let { end = it.first to it.second[0].first }
        if (all.isEmpty()) return rule(line, sides)

        if (isNamed) {
            val value = all.first().second[0].first
            val chance = by.chances[key]
            if (chance != null) {
                if (value < -1e-9 || value > 1 + 1e-9) return LineCheck(Verdict.WRONG, Slip.NO_CHANCE, all.last().first)
                cases.know(chance, value)
                told += chance to at
            } else known[key] = value to at
            // `P(A and B) = P(A) P(B)` is so only when neither depends on the other, which nobody but the writer knows.
            val isTaken = sides.drop(1).any { side -> try { by.of(side).vars.any { it in by.chances } } catch (_: Unclear) { true } }
            return LineCheck(if (all.size > 1 && !isTaken) Verdict.RIGHT else Verdict.START)
        }
        if (all.size < 2) throw Unclear()
        return LineCheck(Verdict.RIGHT, above = above(line, at))
    }

    /** `|t| < t_{0.975}` */
    private fun compared(line: MathExpr.Relation): LineCheck {
        val sides = (listOf(line.first!!) + line.links.map { it.body }).map { values(it).firstOrNull()?.first ?: throw Unclear() }
        for ((i, link) in line.links.withIndex()) if (when (link.sign) { Sign.LESS -> sides[i] >= sides[i + 1]; Sign.GREATER -> sides[i] <= sides[i + 1]; Sign.AT_MOST -> sides[i] > sides[i + 1]; else -> sides[i] < sides[i + 1] }) return LineCheck(Verdict.WRONG, Slip.DIRECTION)
        return LineCheck(Verdict.RIGHT)
    }

    /** `mu = 52 +- 2.1` and `49.9 < mu < 54.1`: where the mean lies, at the level that was given. */
    private fun interval(line: MathExpr.Relation): LineCheck? {
        val mu = MathExpr.Symbol("mu")
        val sides = listOf(line.first ?: return null) + line.links.map { it.body }
        val edges = if (sides.size == 3 && sides[1] == mu && line.links.all { it.sign == Sign.LESS || it.sign == Sign.AT_MOST }) listOf(sides[0], sides[2])
            else if (sides.size == 2 && sides[0] == mu && line.links[0].sign.let { it == Sign.EQUAL || it == Sign.ABOUT } && sides[1].has { it is Sum && it.terms.any { term -> term.sign == Sum.Sign.PLUS_MINUS } }) ComplexMeaning.choices(sides[1]) else return null
        val values = edges.map { values(it).firstOrNull()?.first ?: throw Unclear() }.sorted()
        val mean = given(Facts.MEAN) ?: throw Unclear()
        val halves = facts.halves().ifEmpty { throw Unclear() }
        return LineCheck(if (halves.any { half -> listOf(mean - half, mean + half).zip(values).all { (a, b) -> abs(a - b) <= half * 6e-3 + slack(edges) } }) Verdict.RIGHT else Verdict.WRONG)
    }
    private fun slack(of: List<MathExpr>): Double { var places = 9; of.forEach { one -> one.has { if (it is MathExpr.Number && '.' in it.digits) places = minOf(places, it.digits.substringAfter('.').length); false } }; return 0.5001 * 10.0.pow(-places) }

    /** `y = 1.2x + 0.4`: the line that goes best through the points. */
    private fun fitted(line: MathExpr.Relation): LineCheck {
        val body = line.links.singleOrNull()?.body ?: throw Unclear()
        fun numbers(of: MathExpr): Pair<Double, Double>? {
            val calc = by.of(of).takeIf { it.vars.all { name -> name == "x" || name in by.found } } ?: return null
            // Letters of the line stand for either; what matters is the line.
            val ways = (calc.vars - "x").fold(listOf(emptyMap<String, Double>())) { all, name -> all.flatMap { way -> (chosen[name]?.let(::listOf) ?: by.found.getValue(name)).map { way + (name to it) } } }
            fun at(way: Map<String, Double>, x: Double) = calc.at((way + ("x" to x)).mapValues { Measured(it.value, abs(it.value) * 1e-16) }).value
            return ways.map { way -> at(way, 0.0).let { it to at(way, 1.0) - it } }.minByOrNull { (start, slope) -> abs(start - table!!.start) + abs(slope - table.slope) }
        }
        fun isIt(of: MathExpr) = numbers(of)?.let { (start, slope) -> listOf(start to table!!.start, slope to table.slope).all { (a, b) -> abs(a - b) <= slack(listOf(of)) + 6e-3 * abs(b) + 1e-9 } }
        if (isIt(body) ?: throw Unclear()) return LineCheck(Verdict.RIGHT, above = 1)
        val slip = Slips.find(null, body, { try { isIt(it) == true } catch (_: Unclear) { false } catch (_: OutOfReach) { false } }, { false }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part ?: body, 1, instead = slip?.instead?.let { MathExpr.Relation(line.first, listOf(MathExpr.Relation.Link(line.links[0].sign, it))) })
    }

    /** The last line above that says something of what is in [line]. */
    private fun above(line: MathExpr.Relation, at: Int): Int? {
        val names = listOfNotNull(line.first).plus(line.links.map { it.body }).flatMapTo(HashSet()) { try { by.of(it).vars } catch (_: Unclear) { emptySet() } }
        val chances = names.mapNotNull { by.chances[it] }
        fun letters(of: Chance) = of.of.letters + of.given?.letters.orEmpty()
        val near = told.filter { (it, _) -> it in chances }.ifEmpty { told.filter { (it, _) -> letters(it).let { some -> some.isNotEmpty() && chances.any { letters(it).containsAll(some) } } } }
        return (near.map { it.second } + names.mapNotNull { known[it]?.second }).filter { it < at }.maxOrNull() ?: if (data != null) 0 else null
    }

    private fun wrong(left: MathExpr, value: Double, right: MathExpr): LineCheck {
        val slip = Slips.find(left, right, { other -> values(other).any { isNear(value, left, it.first, other) } }, { false }) { false }
        return LineCheck(Verdict.WRONG, slip?.slip, slip?.part ?: right, instead = slip?.instead)
    }

    /** `P(A or B) = P(A) + P(B) - P(A and B)`, with nothing known yet. */
    private fun rule(line: MathExpr.Relation, sides: List<MathExpr>): LineCheck {
        val calcs = sides.map { by.of(it) }
        if (line.first == null || calcs.any { calc -> calc.vars.isEmpty() || calc.vars.any { it !in by.chances } } || by.chances.values.any { it.of.counted.isNotEmpty() }) throw Unclear()
        fun isSo(how: Int) = (0 until 6).all { round ->
            val chance = cases.tried(round, how)
            val values = calcs.map { calc -> try { calc.at(calc.vars.associateWith { Measured(chance(by.chances.getValue(it)) ?: return@all true, 1e-16) }).value } catch (_: OutOfReach) { return@all true } }
            values.zipWithNext().all { (a, b) -> abs(a - b) < 1e-9 }
        }
        return LineCheck(if (isSo(0)) Verdict.RIGHT else if (isSo(1) || by.chances.values.none { it.given != null } && isSo(2)) Verdict.START else Verdict.WRONG)
    }

    companion object {
        private val ORDERED = setOf(Sign.LESS, Sign.GREATER, Sign.AT_MOST, Sign.AT_LEAST)
        private fun places(of: MathExpr): Int? = when (of) { is MathExpr.Number -> of.digits.substringAfter('.', "").length; is Postfix -> if (of.sign == Postfix.Sign.PERCENT) places(of.body)?.plus(2) else null; is Sum -> of.terms.singleOrNull()?.let { places(it.body) }; else -> null }
        private fun hasPlaces(of: MathExpr) = of.has { it is MathExpr.Number && '.' in it.digits }

        /** A number is taken as rounded to the places it has, and what was worked out with rounded numbers may be off a little. */
        fun isNear(a: Double, from: MathExpr, b: Double, to: MathExpr): Boolean {
            fun slack(of: MathExpr): Double = places(of).let { if (it == null || it == 0) 0.0 else 0.5001 * 10.0.pow(-it) }
            val isWorked = places(from) == null && places(to) == null && (hasPlaces(from) || hasPlaces(to))
            // Four places that are multiplied by twenty are no longer four.
            fun carried(of: MathExpr): Double {
                if (places(of) != null) return 0.0
                var fewest = 99
                var largest = 1.0
                of.has { if (it is MathExpr.Number) { it.digits.toDoubleOrNull()?.let { size -> largest = max(largest, size) }; it.digits.substringAfter('.', "").length.let { places -> if (places >= 3) fewest = minOf(fewest, places) } }; false }
                return if (fewest < 99) 0.5 * 10.0.pow(-fewest) * largest else 0.0
            }
            return abs(a - b) <= slack(from) + slack(to) + carried(from) + carried(to) + max(abs(a), abs(b)) * (if (isWorked) 2e-3 else 1e-9) + 1e-12 + if (Facts.isLookedUp(from) || Facts.isLookedUp(to)) 2.1e-3 else 0.0
        }
    }
}
