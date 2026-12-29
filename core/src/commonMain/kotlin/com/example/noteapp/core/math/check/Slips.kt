package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter

/** What went wrong, where it can be told. */
enum class Slip {
    /** A plus that should be a minus, or the other way round. */
    SIGN,
    /** Multiplied or divided by a negative number, and < is still <. */
    DIRECTION,
    /** `2(x + 3) = 2x + 3` */
    BRACKET,
    /** `5 - (x + 3) = 5 - x + 3` */
    MINUS_BEFORE_BRACKET,
    /** `(a + b)^2 = a^2 + b^2` */
    SQUARE_OF_SUM,
    /** `sqrt(a + b) = sqrt(a) + sqrt(b)` */
    ROOT_OF_SUM,
    /** `(x + 3) / x = 3` */
    CANCELLED_IN_SUM,
    /** `1/2 + 1/3 = 2/5` */
    ADDED_FRACTIONS,
    /** 2/3 where 3/2 should be. */
    UPSIDE_DOWN,
    /** `x/2 + 1 = 3` times 2, and the 1 is still 1. */
    NOT_EVERY_TERM,
    /** Something was done to one side of the equation and not to the other. */
    ONE_SIDE,
    /** One number is not what it should be. */
    NUMBER,
    /** Not the discriminant of the equation above. */
    DISCRIMINANT,
    /** `(uv)' = u'v'` */
    PRODUCT_RULE,
    /** `(u/v)'` with something in the wrong place, or without the square under it. */
    QUOTIENT_RULE,
    /** `(sin 2x)' = cos 2x` */
    CHAIN_RULE,
    /** `(x^3)' = 3x^3`, `(x^3)' = x^2`, `(2^x)' = x 2^(x-1)` */
    POWER_RULE,
    /** The slope where the integral was asked for. */
    DERIVED_INSTEAD,
    /** The integral where the slope was asked for. */
    INTEGRATED_INSTEAD,
    /** The integral, but for a number it has to be multiplied by: `int cos 2x = sin 2x`. */
    CONSTANT_FACTOR,
    /** The upper bound put in and the lower one not taken away, or the other way round. */
    BOUNDS,
    /** Matrices or vectors that cannot be added, multiplied or equal, for their sizes do not fit. */
    SIZES,
    /** Two matrices multiplied number by number, not rows by columns. */
    ENTRY_BY_ENTRY,
    /** `B A` for `A B`, or `b x a` for `a x b`. */
    ORDER,
    /** `ad + bc` for the determinant. */
    DETERMINANT,
    /** An inverse that was not divided by the determinant. */
    NO_DETERMINANT,
    /** The middle number of a cross product with the wrong sign. */
    MIDDLE_SIGN,
    /** The length of a vector without the root. */
    NO_ROOT,
    /** Metres where seconds should be, or added to them. */
    KINDS,
    /** `v = 10.2` where the numbers above had units. */
    NO_UNIT,
    /** Right but for a thousand, or the 3.6 between km/h and m/s. */
    CONVERSION,
    /** Degrees Celsius put in where kelvins belong. */
    CELSIUS,
    /** `E_k = m v^2`: a formula everybody knows, and it goes otherwise. */
    FORMULA,
    /** `i^2` taken for 1. */
    I_SQUARED,
    /** A likelihood below 0 or above 1. */
    NO_CHANCE,
}

/** What went wrong, and where: [part] of the line itself or [source] in the one above. [instead] is what should stand there. */
internal class FoundSlip(val slip: Slip, val part: MathExpr? = null, val source: MathExpr? = null, val instead: MathExpr? = null)

/** Finds the one small change that would put a line right. */
internal object Slips {
    /** [follows] says whether a line would be right after the one above, [comesOf] whether [line] would be right after another one. */
    fun find(above: MathExpr?, line: MathExpr, follows: (MathExpr) -> Boolean, comesOf: (MathExpr) -> Boolean, isUnchanged: () -> Boolean): FoundSlip? {
        if (line is MathExpr.Relation) {
            val turned = turned(line)
            if (turned != null && follows(turned)) return FoundSlip(Slip.DIRECTION, instead = turned)
        }
        if (above != null) misconception(above, comesOf)?.let { return it }
        // `x + 2` for `x - 2` may as well be `-x + 2`, but nobody forgets a sign where there is none.
        if (above is MathExpr.Relation) notEveryTerm(above, comesOf)?.let { return it }
        for (isWritten in listOf(true, false)) {
            val signs = turnedSigns(line, isWritten).filter { (whole, _) -> follows(whole) }.toList()
            if (signs.isNotEmpty()) return signs.singleOrNull().let { FoundSlip(Slip.SIGN, it?.second, instead = it?.first) }
        }
        variants(line) { if (it is MathExpr.Fraction) listOf(MathExpr.Fraction(it.under, it.over)) else emptyList() }.firstOrNull { (whole, _) -> follows(whole) }
            ?.let { (whole, part) -> return FoundSlip(Slip.UPSIDE_DOWN, part, instead = whole) }
        if (isUnchanged()) return FoundSlip(Slip.ONE_SIDE)
        return null
    }

    fun misconception(above: MathExpr, comesOf: (MathExpr) -> Boolean): FoundSlip? {
        for ((slip, change) in MISCONCEPTIONS) variants(above, change).firstOrNull { (whole, _) -> comesOf(whole) }?.let { (_, part) -> return FoundSlip(slip, source = part) }
        return null
    }

    /** Every [expr] with one place in it changed, and that place. */
    fun variants(expr: MathExpr, change: (MathExpr) -> List<MathExpr>): Sequence<Pair<MathExpr, MathExpr>> = sequence {
        for (other in change(expr)) yield(other to expr)
        val children = ArrayList<MathExpr>()
        expr.rebuilt { children += it; it }
        for (child in children) for ((other, part) in variants(child, change)) yield(expr.rebuilt { if (it === child) other else it } to part)
    }

    /** Both sides times a number that is rid of a fraction, and one term forgotten. */
    private fun notEveryTerm(above: MathExpr.Relation, comesOf: (MathExpr) -> Boolean): FoundSlip? {
        val unders = ArrayList<Long>()
        fun look(expr: MathExpr) { ((expr as? MathExpr.Fraction)?.under as? MathExpr.Number)?.digits?.toLongOrNull()?.takeIf { it in 2..1000 }?.let { unders += it }; expr.parts.forEach(::look) }
        look(above)
        if (unders.isEmpty()) return null
        val by = (unders + unders.fold(1L) { all, it -> all / Rational.common(all, it) * it }).distinct().filter { it < 100_000 }.map { MathExpr.Number("$it") }
        val sides = listOfNotNull(above.first) + above.links.map { it.body }
        for (times in by) for ((i, side) in sides.withIndex()) {
            val terms = (side as? Sum)?.terms ?: listOf(Sum.Term(null, side))
            for (left in terms.indices) {
                fun times(expr: MathExpr) = product(listOf(Factor(Times.NOTHING, times)), expr)
                val made = sides.mapIndexed { j, other -> if (i != j) times(other) else sumOf(terms.mapIndexed { k, term -> if (k == left) term else Sum.Term(term.sign, times(term.body)) }) }
                val whole = MathExpr.Relation(made[0], above.links.mapIndexed { j, link -> MathExpr.Relation.Link(link.sign, made[j + 1]) })
                if (comesOf(whole)) return FoundSlip(Slip.NOT_EVERY_TERM, source = terms[left].body)
            }
        }
        return null
    }

    private fun turned(line: MathExpr.Relation): MathExpr? {
        val links = line.links.map { MathExpr.Relation.Link(TURNED[it.sign] ?: it.sign, it.body) }
        return if (links == line.links) null else MathExpr.Relation(line.first, links)
    }
    private val TURNED = mapOf(Sign.LESS to Sign.GREATER, Sign.GREATER to Sign.LESS, Sign.AT_MOST to Sign.AT_LEAST, Sign.AT_LEAST to Sign.AT_MOST)

    private fun negative(expr: MathExpr): MathExpr = Sum(listOf(Sum.Term(Sum.Sign.MINUS, if (expr is Sum) grouped(expr) else expr)))
    private fun grouped(expr: MathExpr) = if (expr is Sum) MathExpr.Group(MathExpr.Bracket.ROUND, expr, MathExpr.Bracket.ROUND) else expr

    /** A single term without a sign is no sum. */
    private fun sumOf(terms: List<Sum.Term>) = terms.singleOrNull()?.takeIf { it.sign == null || it.sign == Sum.Sign.PLUS }?.body ?: Sum(terms)

    /** [expr] with one sign turned, and the term it belongs to. */
    private fun turnedSigns(expr: MathExpr, isWritten: Boolean): Sequence<Pair<MathExpr, MathExpr>> = sequence {
        if (expr is Sum) for ((i, term) in expr.terms.withIndex()) {
            if (if (isWritten) term.sign != Sum.Sign.PLUS && term.sign != Sum.Sign.MINUS else term.sign != null) continue
            val turned = Sum.Term(if (term.sign == Sum.Sign.MINUS) (if (i == 0) null else Sum.Sign.PLUS) else Sum.Sign.MINUS, term.body)
            yield(sumOf(expr.terms.mapIndexed { j, other -> if (i == j) turned else other }) to term.asWritten())
        }
        // A side that is a single thing. Those that are sums are turned term by term.
        if (expr is MathExpr.Relation && !isWritten) {
            expr.first?.takeIf { it !is Sum }?.let { yield(MathExpr.Relation(negative(it), expr.links) to it) }
            for ((i, link) in expr.links.withIndex()) if (link.body !is Sum && link.body != MathExpr.Number("0"))
                yield(MathExpr.Relation(expr.first, expr.links.mapIndexed { j, other -> if (i == j) MathExpr.Relation.Link(link.sign, negative(link.body)) else other }) to link.body)
        }
        val children = ArrayList<MathExpr>()
        expr.rebuilt { children += it; it }
        for (child in children) for ((other, part) in turnedSigns(child, isWritten)) yield(expr.rebuilt { if (it === child) other else it } to part)
    }

    /** A term with the sign before it. */
    private fun Sum.Term.asWritten(): MathExpr = if (sign == null) body else Sum(listOf(if (sign.canLead) this else Sum.Term(null, body))).also { it.tokens = body.tokens?.let { range -> range.first - 1..range.last } }

    /**
     * The numbers in [line] that may be wrong by themselves: a side that is a number, a term, or what a term begins
     * with. Each with the line as it is with [instead] there, and whether it stands [above] just as it does here.
     */
    fun numbers(line: MathExpr, above: MathExpr?, instead: MathExpr): List<Triple<MathExpr, MathExpr.Number, Boolean>> {
        fun sides(of: MathExpr?): List<MathExpr> = if (of is MathExpr.Relation) listOfNotNull(of.first) + of.links.map { it.body } else listOfNotNull(of)
        fun terms(of: MathExpr): List<Sum.Term> = (of as? Sum)?.terms ?: listOf(Sum.Term(null, of))
        fun Sum.Term.text() = (if (sign == Sum.Sign.MINUS) "-" else "") + MathPrinter.latex(body)
        val (before, now) = sides(above) to sides(line)
        return now.flatMapIndexed { i, side ->
            // Something to work out is right or wrong as a whole.
            val same = before.getOrNull(if (before.size == now.size) i else 0)?.let(::terms).orEmpty().map { it.text() }
            val isKept = side !is MathExpr.Number && above != null && MathPrinter.latex(side) in MathPrinter.latex(above)
            terms(side).mapNotNull { term ->
                val number = term.body as? MathExpr.Number ?: (term.body as? MathExpr.Product)?.takeIf { it.factors.drop(1).all { factor -> factor.times == Times.NOTHING } }?.factors?.first()?.body as? MathExpr.Number
                number?.takeIf { '.' !in it.digits }?.let { variants(line) { part -> if (part === it) listOf(instead) else emptyList() }.first().first.let { whole -> Triple(whole, it, isKept || term.text() in same) } }
            }
        }
    }

    private fun MathExpr.sumInside(): Sum? = ((this as? MathExpr.Group)?.body ?: this) as? Sum
    private fun product(factors: List<Factor>, more: MathExpr) = MathExpr.Product(factors.mapIndexed { i, it -> Factor(if (i == 0) Times.NOTHING else it.times, grouped(it.body)) } + Factor(Times.DOT, grouped(more)))
    private fun Sum.Sign?.turned() = if (this == Sum.Sign.MINUS) Sum.Sign.PLUS else Sum.Sign.MINUS

    private val MISCONCEPTIONS: List<Pair<Slip, (MathExpr) -> List<MathExpr>>> = listOf(
        Slip.BRACKET to { expr -> if (expr !is MathExpr.Product || expr.factors.any { it.times == Times.DIVIDED || it.times == Times.COLON || it.times == Times.SLASH }) emptyList() else expr.factors.indices.flatMap { i ->
            val sum = expr.factors[i].body.sumInside() ?: return@flatMap emptyList()
            val others = expr.factors.filterIndexed { j, _ -> j != i }
            if (sum.terms.size < 2 || others.isEmpty()) emptyList() else listOf(sum.terms.indices.first, sum.terms.lastIndex).map { only ->
                grouped(sumOf(sum.terms.mapIndexed { j, term -> if (j == only) Sum.Term(term.sign, product(others, term.body)) else term }))
            }
        } },
        Slip.MINUS_BEFORE_BRACKET to { expr -> if (expr !is Sum) emptyList() else expr.terms.indices.mapNotNull { i ->
            val term = expr.terms[i]
            if (term.sign != Sum.Sign.MINUS) return@mapNotNull null
            val factors = (term.body as? MathExpr.Product)?.factors ?: listOf(Factor(Times.NOTHING, term.body))
            val sum = factors.last().body.takeIf { it is MathExpr.Group }?.sumInside()?.takeIf { it.terms.size > 1 } ?: return@mapNotNull null
            val before = factors.dropLast(1)
            fun times(body: MathExpr) = if (before.isEmpty()) body else product(before, body)
            sumOf(expr.terms.take(i) + sum.terms.mapIndexed { j, inner -> if (j == 0) Sum.Term(inner.sign.turned(), times(inner.body)) else Sum.Term(inner.sign, times(inner.body)) } + expr.terms.drop(i + 1))
        } },
        Slip.SQUARE_OF_SUM to { expr ->
            val sum = (expr as? MathExpr.Power)?.takeIf { it.exponent is MathExpr.Number }?.base?.takeIf { it is MathExpr.Group }?.sumInside()
            if (sum == null || sum.terms.size < 2) emptyList() else {
                val power = (expr as MathExpr.Power).exponent
                fun raised(term: Sum.Term) = MathExpr.Power(MathExpr.Group(MathExpr.Bracket.ROUND, term.body, MathExpr.Bracket.ROUND), power)
                listOf(grouped(sumOf(sum.terms.map { Sum.Term(it.sign, raised(it)) })), grouped(sumOf(sum.terms.mapIndexed { i, it -> Sum.Term(if (i == 0) null else Sum.Sign.PLUS, raised(it)) })))
            }
        },
        Slip.ROOT_OF_SUM to { expr ->
            val sum = (expr as? MathExpr.Root)?.body?.sumInside()
            if (sum == null || sum.terms.size < 2) emptyList() else listOf(grouped(sumOf(sum.terms.map { Sum.Term(it.sign, MathExpr.Root(it.body, (expr as MathExpr.Root).degree)) })))
        },
        Slip.CANCELLED_IN_SUM to { expr ->
            val sum = (expr as? MathExpr.Fraction)?.over?.sumInside()
            val under = (expr as? MathExpr.Fraction)?.under?.let(MathPrinter::latex)
            sum?.takeIf { it.terms.size > 1 }?.terms.orEmpty().indices.filter { MathPrinter.latex(sum!!.terms[it].body) == under }.map { i -> grouped(sumOf(sum!!.terms.filterIndexed { j, _ -> j != i })) }
        },
        Slip.ADDED_FRACTIONS to { expr ->
            val fractions = (expr as? Sum)?.terms.orEmpty().withIndex().filter { it.value.body is MathExpr.Fraction }
            if (fractions.size < 2) emptyList() else {
                val (a, b) = fractions
                val (x, y) = a.value.body as MathExpr.Fraction to b.value.body as MathExpr.Fraction
                val sign = if (b.value.sign == a.value.sign || a.value.sign == null && b.value.sign == Sum.Sign.PLUS) Sum.Sign.PLUS else Sum.Sign.MINUS
                fun sum(p: MathExpr, q: MathExpr, with: Sum.Sign) = Sum(listOf(Sum.Term(null, grouped(p)), Sum.Term(with, grouped(q))))
                val one = MathExpr.Fraction(sum(x.over, y.over, sign), sum(x.under, y.under, Sum.Sign.PLUS))
                listOf(sumOf((expr as Sum).terms.mapIndexedNotNull { i, term -> if (i == a.index) Sum.Term(term.sign, one) else if (i == b.index) null else term }))
            }
        },
    )
}
