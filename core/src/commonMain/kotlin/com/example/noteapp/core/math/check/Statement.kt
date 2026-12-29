package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.math.pow

/** What a line of working says. */
internal sealed class Statement {
    /** Something to be worked out, with nothing said of it yet. */
    class Value(val of: Calc) : Statement()

    /** `a = b`, `a < b <= c`. [first] is null in a line that goes on from the one above. */
    class Compare(val first: Calc?, val links: List<Pair<Sign, Calc>>, /** One in the last place that is written, for each side with the first; null for what is no plain number. */ val places: List<Double?>) : Statement() {
        /** The same with [sides] put after it: a line that begins with a sign goes on from the one above. */
        fun followedBy(more: Compare) = Compare(first, links + more.links, places + more.places.drop(1))
        val sides: List<Calc> get() = listOfNotNull(first) + links.map { it.second }
        val isEquation: Boolean get() = links.size == 1 && links[0].first == Sign.EQUAL && first != null
        val difference: Calc get() = Calc.difference(first!!, links[0].second)
        fun pairs(): List<Triple<Calc, Sign, Calc>> = sides.zipWithNext().zip(links.drop(if (first == null) 1 else 0)) { (a, b), (sign, _) -> Triple(a, sign, b) }
    }

    class AnyOf(val of: List<Statement>) : Statement()
    class AllOf(val of: List<Statement>) : Statement()

    /** The unknown is one of these numbers or in one of these intervals. [unknown] is null for "the solutions are". */
    class Among(val unknown: Calc.Var?, val ranges: List<Range>) : Statement()
    class Range(val from: Calc?, val to: Calc?, val withFrom: Boolean, val withTo: Boolean) { val calcs get() = listOfNotNull(from, to) }

    val vars: Set<String> by lazy {
        when (this) {
            is Value -> of.vars
            is Compare -> sides.flatMapTo(LinkedHashSet()) { it.vars }
            is AnyOf -> of.flatMapTo(LinkedHashSet()) { it.vars }
            is AllOf -> of.flatMapTo(LinkedHashSet()) { it.vars }
            is Among -> setOfNotNull(unknown?.name) + ranges.flatMap { range -> range.calcs.flatMap { it.vars } }
        }
    }

    /** With other things in the place of some letters. */
    fun replaced(change: (Calc.Var) -> Calc?): Statement = when (this) {
        is Value -> Value(of.replaced(change))
        is Compare -> Compare(first?.replaced(change), links.map { it.first to it.second.replaced(change) }, places)
        is AnyOf -> AnyOf(of.map { it.replaced(change) })
        is AllOf -> AllOf(of.map { it.replaced(change) })
        is Among -> this
    }

    fun renamed(names: (Calc.Var) -> String): Statement = when (this) {
        is Value -> Value(of.renamed(names))
        is Compare -> Compare(first?.renamed(names), links.map { it.first to it.second.renamed(names) }, places)
        is AnyOf -> AnyOf(of.map { it.renamed(names) })
        is AllOf -> AllOf(of.map { it.renamed(names) })
        is Among -> Among(unknown?.let { it.renamed(names) as Calc.Var }, ranges)
    }

    /** Whether it is so. What is not defined is not so. */
    fun holds(known: Map<String, Measured>, unknown: String? = null): Boolean = when (this) {
        is Value -> false
        is Compare -> {
            val values = sides.map { it.at(known) }
            val from = if (first == null) 1 else 0
            values.indices.drop(1).all { i ->
                val sign = links[i - 1 + from].first
                compare(values[i - 1], sign, values[i], places[i - 1 + from], places[i + from]) ||
                    sign == Sign.EQUAL && sides[i - 1].vars.isEmpty() && sides[i].vars.isEmpty() && isRounded(values[i - 1], values[i], places[i + from])
            }
        }
        is AnyOf -> of.any { it.holds(known, unknown) }
        is AllOf -> of.all { it.holds(known, unknown) }
        is Among -> known[this.unknown?.name ?: unknown]?.let { x -> ranges.any { it.holds(x, known) } } == true
    }

    private fun Range.holds(x: Measured, known: Map<String, Measured>): Boolean {
        fun beyond(edge: Calc?, with: Boolean, sign: Int): Boolean = edge == null || edge.at(known).let { if (it isAt x) with else (x.value - it.value) * sign > 0 }
        return beyond(from, withFrom, 1) && beyond(to, withTo, -1)
    }

    private fun compare(a: Measured, sign: Sign, b: Measured, placeA: Double?, placeB: Double?): Boolean {
        // At the edge of where it is defined, a logarithm may be anything.
        if (!a.isThere || !b.isThere || a.off > 1e-4 * (1 + abs(a.value)) || b.off > 1e-4 * (1 + abs(b.value))) return false
        return when (sign) {
            Sign.EQUAL, Sign.IDENTICAL -> a isAt b
            Sign.NOT_EQUAL -> !(a isAt b)
            Sign.LESS -> a.value < b.value && !(a isAt b)
            Sign.GREATER -> a.value > b.value && !(a isAt b)
            Sign.AT_MOST -> a.value < b.value || a isAt b
            Sign.AT_LEAST -> a.value > b.value || a isAt b
            // As good as it is written, whichever way it was rounded.
            Sign.ABOUT -> abs(a.value - b.value) <= maxOf(placeA ?: 0.0, placeB ?: 0.0, if (placeA == null && placeB == null) abs(a.value) * 0.05 else 0.0) * 1.0001
            else -> throw Unclear()
        }
    }

    /** Where it may begin or cease to be so as [unknown] grows. */
    fun turns(unknown: String, known: Map<String, Rational> = emptyMap()): Turns = when (this) {
        is Value -> RootFinder.turns(of, unknown, known)
        is Compare -> pairs().map { (a, _, b) -> edge(a, b, unknown) ?: edge(b, a, unknown) ?: RootFinder.turns(Calc.difference(a, b), unknown, known) }.together()
        is AnyOf -> of.map { it.turns(unknown, known) }.together()
        is AllOf -> of.map { it.turns(unknown, known) }.together()
        is Among -> Turns(ranges.flatMap { it.calcs }.map { it.at(known.mapValues { (_, value) -> Measured(value.toDouble(), 0.0) }) }.filter { it.isThere }, true)
    }

    /** `x < ln 8 - 2`: there and nowhere else, which needs no trying. */
    private fun edge(letter: Calc, number: Calc, unknown: String): Turns? =
        if (letter is Calc.Var && letter.name == unknown && letter.call == null && number.vars.isEmpty() && number.number() == null) number.at(emptyMap()).takeIf { it.isThere }?.let { Turns(listOf(it), true) } else null

    private fun List<Turns>.together() = Turns(flatMap { it.points }, all { it.isAll })

    /** For "x is 2" and "x is 2 or 3": the numbers, each with one in the last place it was written to. Null for anything else. */
    fun values(): List<Pair<Calc.Var, Pair<Measured, Double?>>>? = when (this) {
        is Compare -> (first as? Calc.Var)?.takeIf { links.all { (sign, side) -> (sign == Sign.EQUAL || sign == Sign.ABOUT) && side.vars.isEmpty() } }
            ?.let { listOf(it to (links.last().second.at(emptyMap()) to places.last().takeIf { place -> links.last().first == Sign.ABOUT || place != null && place < 1 })) }
        is AnyOf -> of.map { it.values() ?: return null }.flatten()
        is Among -> if (unknown == null || ranges.any { it.from == null || it.from !== it.to || it.calcs.any { edge -> edge.vars.isNotEmpty() } }) null else ranges.map { unknown to (it.from!!.at(emptyMap()) to null) }
        else -> null
    }

    companion object {
        /** Whether [b], written to [place], is [a] rounded. */
        fun isRounded(a: Measured, b: Measured, place: Double?) = place != null && place < 1 && a.isThere && b.isThere && abs(a.value - b.value) <= place * 0.500001

        fun of(expr: MathExpr, by: Meaning = Meaning.fit(expr)): Statement {
            fun of(part: MathExpr) = of(part, by)
            if (expr is MathExpr.Relation) {
                worded(expr)?.let { (isOr, parts) -> return parts.map { of(it) }.let { if (isOr) AnyOf(it) else AllOf(it) } }
                sets(expr, by)?.let { return it }
            }
            val branches = branches(expr)
            if (branches.size > 1) return AnyOf(branches.map { of(it) })
            return when (expr) {
                is MathExpr.Relation -> {
                    if (expr.joinsStatements || expr.links.any { it.sign !in COMPARED }) throw Unclear()
                    Compare(expr.first?.let(by::of), expr.links.map { it.sign to by.of(it.body) }, listOf(expr.first?.let(::place)) + expr.links.map { place(it.body) })
                }
                is MathExpr.Listing -> {
                    val all = expr.items.map { of(it) }
                    if (all.any { it is Value }) throw Unclear()
                    if (all.flatMap { it.vars }.distinct().size == 1) return together(all)
                    val names = all.map { statement -> (statement as? Compare)?.first?.let { (it as? Calc.Var)?.let { name -> name.base ?: name.name } } ?: throw Unclear() }
                    // x = 1, y = 2 is one point, and x = 1, x = 2 are two.
                    if (names.distinct().size == 1) AnyOf(all) else if (names.distinct().size == names.size) AllOf(all) else throw Unclear()
                }
                is MathExpr.Matrix -> if (expr.kind != MathExpr.Matrix.Kind.CASES || expr.rows[0].size != 1) throw Unclear() else AllOf(expr.rows.map { of(it[0]) })
                else -> Value(by.of(expr))
            }
        }

        /** Things said of one unknown: `x > 1, x < 5` hold both, `x < 1, x > 5` cannot, and of `x = 1, x = 2` one does. */
        private fun together(all: List<Statement>): Statement {
            val (any, both) = AnyOf(all) to AllOf(all)
            if (all.none { it is Compare && it.links.any { (sign, _) -> sign != Sign.EQUAL && sign != Sign.ABOUT } }) return any
            val never = Compare(Calc.Num(Rational.ZERO), listOf(Sign.EQUAL to Calc.Num(Rational.ONE)), listOf(null, null))
            return if (Comparison.of(both, never) == Outcome.Same) any else both
        }

        /** `x = 3 or x = -3`, which reads as x = (3 or x) = -3. */
        private fun worded(expr: MathExpr.Relation): Pair<Boolean, List<MathExpr>>? {
            val signs = expr.links.flatMap { link -> (link.body as? Sum)?.terms.orEmpty().mapNotNull { it.sign } }.filter { it == Sum.Sign.OR || it == Sum.Sign.AND }
            if (signs.isEmpty() || expr.joinsStatements) return null
            if (signs.distinct().size > 1) throw Unclear()
            fun sum(terms: List<Sum.Term>) = terms.singleOrNull()?.takeIf { it.sign == null }?.body ?: Sum(terms)
            val parts = ArrayList<MathExpr>()
            var first = expr.first ?: throw Unclear()
            var links = ArrayList<MathExpr.Relation.Link>()
            for (link in expr.links) {
                val terms = (link.body as? Sum)?.terms.orEmpty()
                val at = terms.indexOfFirst { it.sign == signs[0] }
                if (at < 0) { links += link; continue }
                if (terms.count { it.sign == signs[0] } > 1) throw Unclear()
                parts += MathExpr.Relation(first, links + MathExpr.Relation.Link(link.sign, sum(terms.take(at))))
                first = sum(listOf(Sum.Term(null, terms[at].body)) + terms.drop(at + 1))
                links = ArrayList()
            }
            if (links.isEmpty()) throw Unclear()
            return (signs[0] == Sum.Sign.OR) to parts + MathExpr.Relation(first, links)
        }

        private val COMPARED = setOf(Sign.EQUAL, Sign.IDENTICAL, Sign.NOT_EQUAL, Sign.LESS, Sign.GREATER, Sign.AT_MOST, Sign.AT_LEAST, Sign.ABOUT)

        /** One in the last place of a number as it is written: 0.01 for 1.25. */
        internal fun place(side: MathExpr): Double? = when {
            side is MathExpr.Number -> 10.0.pow(-side.digits.substringAfter('.', "").length)
            side is Sum && side.terms.size == 1 -> place(side.terms[0].body)
            else -> null
        }

        /** Once with the upper of ± and ∓, and once with the lower. */
        private fun branches(expr: MathExpr): List<MathExpr> {
            var isThere = false
            fun branch(upper: Boolean, part: MathExpr): MathExpr = part.rebuilt { branch(upper, it) }.let { made ->
                if (made !is Sum) made else Sum(made.terms.map { term ->
                    val plus = when (term.sign) { Sum.Sign.PLUS_MINUS -> upper; Sum.Sign.MINUS_PLUS -> !upper; else -> return@map term }
                    isThere = true
                    Sum.Term(if (plus) Sum.Sign.PLUS else Sum.Sign.MINUS, term.body)
                })
            }
            val upper = branch(true, expr)
            return if (isThere) listOf(upper, branch(false, expr)) else listOf(expr)
        }

        /** `x in (1; 5>`, `K = {2; 3}`, `x in R`. */
        private fun sets(expr: MathExpr.Relation, by: Meaning): Statement? {
            val link = expr.links.singleOrNull() ?: return null
            val name = (expr.first as? MathExpr.Symbol)?.name
            val isSolutions = link.sign == Sign.EQUAL && name in setOf("K", "P", "S", "L")
            if (link.sign != Sign.IN && !isSolutions) return null
            val unknown = if (link.sign == Sign.IN) (expr.first?.let(by::of) as? Calc.Var ?: throw Unclear()) else null
            val parts = (link.body as? Sum)?.takeIf { sum -> sum.terms.drop(1).all { it.sign == Sum.Sign.UNION } }?.terms?.map { it.body } ?: listOf(link.body)
            val ranges = parts.map { part ->
                when {
                    part == MathExpr.Symbol("emptyset") -> emptyList()
                    part == MathExpr.Symbol("R", MathExpr.Symbol.Style.BLACKBOARD) -> listOf(Range(null, null, false, false))
                    part is MathExpr.Group -> range(part, by) ?: if (isSolutions) return null else throw Unclear()
                    else -> if (isSolutions) return null else throw Unclear()
                }
            }
            return Among(unknown, ranges.flatten())
        }

        private fun range(group: MathExpr.Group, by: Meaning): List<Range>? {
            val items = (group.body as? MathExpr.Listing)?.items ?: listOf(group.body)
            if (group.open == Bracket.CURLY && group.close == Bracket.CURLY) return if (items == listOf(MathExpr.Missing())) emptyList() else items.map { item -> by.of(item).let { Range(it, it, true, true) } }
            if (items.size != 2 || group.open !in EDGES || group.close !in EDGES) return null
            fun edge(item: MathExpr): Calc? {
                val plain = (item as? Sum)?.terms?.singleOrNull()?.body ?: item
                return if (plain == MathExpr.Symbol("infty")) null else by.of(item)
            }
            // ]1; 2[ is read with the same signs as [1; 2]; nobody writes that where <1; 2> is written.
            return listOf(Range(edge(items[0]), edge(items[1]), group.open != Bracket.ROUND, group.close != Bracket.ROUND))
        }

        private val EDGES = setOf(Bracket.ROUND, Bracket.SQUARE, Bracket.ANGLE)
    }
}

/** The same with each of its parts as [change] makes it; itself when nothing changes. */
internal fun MathExpr.rebuilt(change: (MathExpr) -> MathExpr): MathExpr {
    var isSame = true
    fun of(part: MathExpr) = change(part).also { if (it !== part) isSame = false }
    val made = when (this) {
        is MathExpr.Number, is MathExpr.Symbol, is MathExpr.Word, is MathExpr.Missing -> return this
        is MathExpr.Fraction -> MathExpr.Fraction(of(over), of(under))
        is MathExpr.Root -> MathExpr.Root(of(body), degree?.let(::of))
        is MathExpr.Power -> MathExpr.Power(of(base), of(exponent))
        // `x_1` is one name, `[F]_0^1` is something put into F.
        is MathExpr.Subscript -> if (base is MathExpr.Group) MathExpr.Subscript(of(base), index) else return this
        is MathExpr.Postfix -> MathExpr.Postfix(of(body), sign)
        is MathExpr.Accent -> MathExpr.Accent(kind, of(body))
        is MathExpr.Group -> MathExpr.Group(open, of(body), close)
        is Sum -> Sum(terms.map { Sum.Term(it.sign, of(it.body)) })
        is MathExpr.Product -> MathExpr.Product(factors.map { MathExpr.Product.Factor(it.times, of(it.body)) })
        is MathExpr.FunctionCall -> MathExpr.FunctionCall(name, argument?.let(::of), lower?.let(::of), power?.let(::of))
        is MathExpr.Large, is MathExpr.Integral, is MathExpr.Differential -> return this
        is MathExpr.Binomial -> MathExpr.Binomial(of(over), of(under))
        is MathExpr.Matrix -> MathExpr.Matrix(rows.map { row -> row.map(::of) }, kind, bar)
        is MathExpr.Relation -> MathExpr.Relation(first?.let(::of), links.map { MathExpr.Relation.Link(it.sign, of(it.body)) })
        is MathExpr.Listing -> MathExpr.Listing(items.map(::of), semicolons)
    }
    return if (isSame) this else made.also { it.tokens = tokens }
}
