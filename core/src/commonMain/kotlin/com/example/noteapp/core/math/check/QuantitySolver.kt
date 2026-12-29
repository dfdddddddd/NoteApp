package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter

/** Puts the numbers into a law of physics: everything in metres, kilograms and seconds, the law turned round, the numbers put in, the result. */
internal object QuantitySolver {
    /** Null when nothing is asked, or something is missing. */
    fun solve(lines: List<MathExpr>, isUnitKnown: Boolean = false): List<SolvedStep>? = try {
        Run(Meaning.fit(lines, isUnitKnown), lines).solve()
    } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: KindsDoNotFit) { null } catch (_: ArithmeticException) { null }

    /** What was given and which laws, without what has been worked out from it already. */
    fun problem(lines: List<MathExpr?>, checks: List<LineCheck>): List<MathExpr> = lines.zip(checks).mapNotNull { (line, check) ->
        when {
            line == null || check.verdict == Verdict.WRONG || check.verdict == Verdict.UNREAD -> null
            line !is MathExpr.Relation || check.verdict != Verdict.RIGHT -> line
            line.first == null -> null
            // `v = s/t = 100 m / 9.8 s = 10.2 m/s`: the law of it.
            QuantityMeaning.base(line.first) == null -> if (line.links.size > 1) null else line.first
            else -> MathExpr.Relation(line.first, line.links.take(1)).takeIf { line.links[0].body.has { it is MathExpr.Symbol } && !QuantityMeaning.isAbout(listOf(it)) }
        }
    }

    /** Ends with one number and its unit. */
    fun isWorkedOut(line: MathExpr?, lines: List<MathExpr>): Boolean = try {
        (line as? MathExpr.Relation)?.links?.last()?.body?.let { QuantityMeaning(Meaning.fit(lines), lines).side(it).single } != null
    } catch (_: Unclear) { false }

    private class Run(by: Meaning, private val lines: List<MathExpr>) {
        private val all = Quantities(by, lines)
        private val meaning = all.meaning
        private val steps = ArrayList<SolvedStep>()

        fun solve(): List<SolvedStep>? {
            for ((i, line) in lines.withIndex()) try { all.next(i, line) } catch (_: Unclear) { }
            all.known.entries.removeAll { it.value.expr == null }
            val asked = all.asked.filter { it !in all.known }
            if (asked.isNotEmpty()) return asked.mapNotNull(::answer).lastOrNull()
            val last = lines.last()
            if (last !is MathExpr.Relation && last !is MathExpr.Listing) return value(last)
            val law = all.laws.lastOrNull() ?: return null
            fun unknown(law: Quantities.Law) = law.says.vars.filter { it !in all.known }
            // `m` in `m g h = 1/2 m v^2` need not be known.
            unknown(law).filter { it != "g" }.let { open -> if (open.size == 2) open.singleOrNull { all.solvedBy(law, it) != null }?.let { return result(law, it) } }
            // What the law needs may come of another one first.
            repeat(MOST_LAWS) {
                val open = unknown(law).filter { it !in law.constants }
                if (open.size == 1 && open[0] != "g" || open.size == 2 && "g" in open) return result(law, open.first { it != "g" })
                val (first, name) = all.laws.dropLast(1).firstNotNullOfOrNull { other -> (unknown(other) - "g" - other.constants.keys).singleOrNull()?.takeIf { it in open }?.let { other to it } } ?: return null
                result(first, name) ?: return null
            }
            return null
        }

        /** `v = ?`: by the laws that are written, and where they do not lead there by a formula that everybody knows. */
        private fun answer(name: String): List<SolvedStep>? {
            all.laws.lastOrNull { all.solvedBy(it, name) != null }?.let { return result(it, name) }
            val open = all.laws.flatMap { law -> law.says.vars.filter { it !in all.known && it != "g" && it !in law.constants }.map { law to it } }
            for ((law, other) in open) {
                val worth = all.solvedBy(law, other) ?: continue
                val next = all.laws.lastOrNull { it !== law && name in it.says.vars && other in it.says.vars } ?: continue
                all.known[other] = Quantities.Known(worth, false, null)
                val leads = all.solvedBy(next, name) != null
                all.known.remove(other)
                if (leads) { result(law, other) ?: return null; return result(next, name) }
            }
            // `R = R_1 + R_2` is written, and `I = U/R` is not.
            if (all.chosen(name) == null) for ((law, other) in open) {
                all.known[other] = Quantities.Known(all.solvedBy(law, other) ?: continue, false, null)
                val leads = all.chosen(name) != null
                all.known.remove(other)
                if (leads) { result(law, other) ?: return null; break }
            }
            for (law in all.chosen(name) ?: return null) {
                val open = law.says.vars.filter { it !in all.known && it != "g" && it !in law.constants }
                result(law, open.singleOrNull() ?: name, Step.KNOWN_FORMULA) ?: return null
            }
            return steps
        }

        private fun equal(of: MathExpr, isExact: Boolean = true) = Link(if (isExact) Sign.EQUAL else Sign.ABOUT, of)

        /** `72 km/h` */
        private fun value(of: MathExpr): List<SolvedStep>? {
            val side = meaning.side(of)
            val worth = all.value(side.calc) ?: return null
            steps += SolvedStep(Step.GIVEN, of)
            val plain = inBase(of)
            if (side.single == null && MathPrinter.latex(plain) != MathPrinter.latex(of)) steps += SolvedStep(Step.IN_BASE_UNITS, MathExpr.Relation(null, listOf(equal(plain))))
            val result = Quantities.written(worth)
            if (MathPrinter.latex(result) == MathPrinter.latex(of)) return null
            return steps + SolvedStep(if (side.single != null) Step.IN_BASE_UNITS else Step.RESULT, MathExpr.Relation(null, listOf(equal(result, isExact(worth)))))
        }

        private fun isExact(of: Quantity) = if (of.kind == Units.HEAT && of.value.value >= 100 && of.value.value < 10_000) kotlin.math.abs(of.value.value * 100 - kotlin.math.round(of.value.value * 100)) < 1e-6 else Quantities.number(of.value.value / (Units.shown(of.kind)?.size ?: 1.0)).second

        /** Each number with its unit in metres, kilograms and seconds. */
        private fun inBase(of: MathExpr): MathExpr {
            val side = try { meaning.side(of) } catch (_: Unclear) { null }
            if (side?.single != null) return Quantities.written(all.value(side.calc)!!)
            return of.rebuilt(::inBase).let { made -> if (made !is MathExpr.Product) made else MathExpr.Product(made.factors.map { if (it.body is MathExpr.Product) Factor(it.times, MathExpr.Group(MathExpr.Bracket.ROUND, it.body, MathExpr.Bracket.ROUND)) else it }) }
        }

        private fun result(law: Quantities.Law, name: String, said: Step? = null): List<SolvedStep>? {
            if ("g" in law.says.vars && "g" !in all.known) all.known["g"] = Quantities.Known(Quantity(Measured(9.81, 0.0), Dimension.of(1, 0, -2)), true, null)
            for ((letter, worth) in law.constants) if (letter !in all.known && letter != name) all.known[letter] = Quantities.Known(worth, true, null)
            val worth = all.solvedBy(law, name) ?: return null
            steps += SolvedStep(said ?: if (steps.isEmpty()) Step.GIVEN else Step.LAW, law.expr)
            // What is not known cancels, or there would be no result.
            var expr = law.expr
            for (open in law.says.vars) if (open != name && open !in all.known) {
                val (a, b) = (without(expr.first!!, open) ?: return null) to (without(expr.links[0].body, open) ?: return null)
                expr = MathExpr.Relation(a, listOf(equal(b)))
                steps += SolvedStep(Step.CANCEL_LETTER, expr)
            }
            fun isIn(of: MathExpr, name: String) = count(of, name) > 0
            val letter = MathSolverNames.of(name)
            val changed = (law.says.vars - name).filter { isIn(expr.first!!, it) || isIn(expr.links[0].body, it) }.mapNotNull { other ->
                val known = all.known.getValue(other)
                val written = known.expr ?: return@mapNotNull null
                val base = Quantities.written(known.quantity)
                if (meaning.side(written).single?.let { if (it.isCelsius && !Warmth.isChange(other)) false else it.unit.size == Units.shown(known.quantity.kind)?.size } != false) null else MathExpr.Relation(MathSolverNames.of(other), listOf(equal(written), equal(base, isExact(known.quantity))))
            }
            if (changed.isNotEmpty()) steps += SolvedStep(Step.IN_BASE_UNITS, changed.singleOrNull() ?: MathExpr.Listing(changed))
            val found = alone(expr, name)
            if (found != null) {
                // For an angle it is `cos alpha` that stands alone.
                val (left, alone) = found
                val line = MathExpr.Relation(left, listOf(equal(alone)))
                if (MathPrinter.latex(line) != MathPrinter.latex(expr)) steps += SolvedStep(Step.REARRANGE, line)
                val number = if (left is MathExpr.FunctionCall) all.value(meaning.side(alone).calc)?.let { Quantities.number(it.value.value) } else null
                steps += SolvedStep(Step.PUT_IN_NUMBERS, MathExpr.Relation(left, listOfNotNull(equal(put(alone)), number?.let { (it, isExact) -> equal(it, isExact) })))
            } else steps += SolvedStep(Step.PUT_IN_NUMBERS, MathExpr.Relation(put(expr.first!!), listOf(equal(put(expr.links[0].body)))))
            val inKelvin = equal(Quantities.written(worth), isExact(worth))
            steps += SolvedStep(Step.RESULT, MathExpr.Relation(letter, if (worth.kind.isNone && found?.first is MathExpr.FunctionCall) listOf(equal(Quantities.angle(worth.value.value), Quantities.isWhole(worth.value.value)))
                // Asked in degrees Celsius, answered in them.
                else if (Warmth.isLetter(letter) && worth.kind == Units.HEAT && all.known.values.any { it.expr?.let(Warmth::celsius) != null }) listOf(inKelvin, equal(Warmth.written(worth.value.value - Warmth.ZERO), inKelvin.sign == Sign.EQUAL)) else listOf(inKelvin)))
            all.known[name] = Quantities.Known(worth, false, null)
            return steps
        }

        private fun put(of: MathExpr): MathExpr {
            val known = meaning.key(of)?.let { all.known[it] } ?: return if (of is MathExpr.Product) product(of) else of.rebuilt { part -> put(part).let { made -> if (of is MathExpr.Power && part === of.base && made is MathExpr.Product) grouped(made) else made } }
            // An angle stays in degrees.
            return known.expr?.takeIf { known.quantity.kind.isNone } ?: Quantities.written(known.quantity)
        }

        private fun grouped(of: MathExpr) = if (of is MathExpr.Product || of is Sum) MathExpr.Group(MathExpr.Bracket.ROUND, of, MathExpr.Bracket.ROUND) else of

        /** With a point between two numbers, and `Delta t` in one piece. */
        private fun product(of: MathExpr.Product): MathExpr {
            val out = ArrayList<Factor>()
            var i = 0
            while (i < of.factors.size) {
                val factor = of.factors[i]
                val two = of.factors.getOrNull(i + 1)?.let { MathExpr.Product(listOf(Factor(Times.NOTHING, factor.body), Factor(Times.NOTHING, it.body))) }?.takeIf { QuantityMeaning.base(it) != null }
                val made = if (two != null && meaning.key(two).let { it == null || it !in all.known }) two else put(two ?: factor.body)
                val times = if (i > 0 && factor.times == Times.NOTHING) Times.DOT else factor.times
                // `100 m / 9.8 s` is read with the unit, but not by everyone.
                out += Factor(times, if (made is Sum || factor.times != Times.NOTHING && factor.times != Times.DOT && made is MathExpr.Product) grouped(made) else made)
                i += if (two != null) 2 else 1
            }
            // A product in a product is one.
            return MathExpr.Product(out.flatMap { (times, body) -> if (body is MathExpr.Product) body.factors.mapIndexed { i, it -> if (i == 0) Factor(times, it.body) else it } else listOf(Factor(times, body)) })
        }

        /** [of] divided by [name]. Null when that is not simply left out of it. */
        private fun without(of: MathExpr, name: String): MathExpr? {
            if (of is MathExpr.Group) return without(of.body, name)?.let(::grouped)
            if (of is Sum) return Sum(of.terms.map { Sum.Term(it.sign, without(it.body, name) ?: return null) })
            val (over, under) = parts(of)
            val at = over.indexOfFirst { count(it, name) > 0 }
            if (at < 0) return null
            val its = over[at]
            val rest = if (meaning.key(its) == name) emptyList() else if (its is MathExpr.Power && meaning.key(its.base) == name && its.exponent == MathExpr.Number("2")) listOf(its.base) else if (its is MathExpr.Group) listOf(without(its, name) ?: return null) else return null
            return fraction(over.take(at) + rest + over.drop(at + 1), under)
        }

        /** What stands alone in front of the `=`, [name] or `cos` of it, and what behind, when the law can be turned round one step after the other. */
        private fun alone(of: MathExpr.Relation, name: String): Pair<MathExpr, MathExpr>? {
            fun has(of: MathExpr): Boolean = count(of, name) > 0
            val (a, b) = of.first!! to of.links[0].body
            if (count(a, name) + count(b, name) != 1) return null
            var (side, other) = if (has(a)) a to b else b to a
            while (meaning.key(side) != name && !(side is MathExpr.FunctionCall && (side as MathExpr.FunctionCall).power == null)) {
                val now = side
                when {
                    now is MathExpr.Group && (now.open == MathExpr.Bracket.ROUND || now.open == MathExpr.Bracket.SQUARE) -> side = now.body
                    now is Sum -> {
                        val at = now.terms.indexOfFirst { has(it.body) }
                        val isMinus = now.terms[at].sign == Sum.Sign.MINUS
                        val rest = now.terms.filterIndexed { i, _ -> i != at }
                        fun turned(of: Sum.Term, isFirst: Boolean, isPlus: Boolean) = Sum.Term(if (!isPlus) Sum.Sign.MINUS else if (isFirst) null else Sum.Sign.PLUS, of.body)
                        val first = (other as? Sum)?.terms ?: listOf(Sum.Term(null, other))
                        other = if (isMinus) Sum(rest.mapIndexed { i, it -> turned(it, i == 0, it.sign != Sum.Sign.MINUS) } + first.map { turned(it, false, it.sign == Sum.Sign.MINUS) })
                            else if (rest.isEmpty()) other else Sum(first + rest.map { turned(it, false, it.sign == Sum.Sign.MINUS) })
                        side = now.terms[at].body
                    }
                    now is MathExpr.Product -> {
                        val (over, under) = parts(now)
                        val isUnder = under.any(::has)
                        val rest = (if (isUnder) under else over).toMutableList().also { list -> list.removeAt(list.indexOfFirst(::has)) }
                        other = if (isUnder) fraction(over, rest + other) else fraction(listOf(other) + under, rest)
                        side = (if (isUnder) under else over).first(::has)
                    }
                    now is MathExpr.Fraction -> {
                        val (over, under) = parts(now)
                        val isUnder = under.any(::has)
                        val rest = (if (isUnder) under else over).toMutableList().also { list -> list.removeAt(list.indexOfFirst(::has)) }
                        other = if (isUnder) fraction(over, rest + other) else fraction(listOf(other) + under, rest)
                        side = (if (isUnder) under else over).first(::has)
                    }
                    now is MathExpr.Power && (now.exponent as? MathExpr.Number)?.digits == "2" -> { other = MathExpr.Root(other); side = now.base }
                    now is MathExpr.Root && now.degree == null -> { other = MathExpr.Power(grouped(other).let { if (it is MathExpr.Fraction) MathExpr.Group(MathExpr.Bracket.ROUND, it, MathExpr.Bracket.ROUND) else it }, MathExpr.Number("2")); side = now.body }
                    else -> return null
                }
            }
            return side to other
        }

        private fun count(of: MathExpr, name: String): Int = if (meaning.key(of) == name) 1 else if (of is MathExpr.Product) {
            var found = 0
            var i = 0
            while (i < of.factors.size) {
                val two = of.factors.getOrNull(i + 1)?.let { MathExpr.Product(listOf(Factor(Times.NOTHING, of.factors[i].body), Factor(Times.NOTHING, it.body))) }?.takeIf { QuantityMeaning.base(it) != null }
                found += if (two != null) (if (meaning.key(two) == name) 1 else 0) else count(of.factors[i].body, name)
                i += if (two != null) 2 else 1
            }
            found
        } else of.parts.sumOf { count(it, name) }

        /** What is multiplied, and by what it is divided. */
        private fun parts(of: MathExpr): Pair<List<MathExpr>, List<MathExpr>> = when (of) {
            is MathExpr.Fraction -> { val (a, b) = parts(of.over) to parts(of.under); (a.first + b.second) to (a.second + b.first) }
            is MathExpr.Product -> {
                val (over, under) = ArrayList<MathExpr>() to ArrayList<MathExpr>()
                var i = 0
                while (i < of.factors.size) {
                    val factor = of.factors[i]
                    val two = of.factors.getOrNull(i + 1)?.let { MathExpr.Product(listOf(Factor(Times.NOTHING, factor.body), Factor(Times.NOTHING, it.body))) }?.takeIf { QuantityMeaning.base(it) != null }
                    val (a, b) = if (two != null) listOf<MathExpr>(two) to emptyList() else parts(factor.body)
                    val isUnder = factor.times == Times.SLASH || factor.times == Times.COLON || factor.times == Times.DIVIDED
                    if (isUnder) { over += b; under += a } else { over += a; under += b }
                    i += if (two != null) 2 else 1
                }
                over to under
            }
            is MathExpr.Number -> (if (of.digits == "1") emptyList() else listOf<MathExpr>(of)) to emptyList()
            else -> listOf(of) to emptyList()
        }

        private fun fraction(over: List<MathExpr>, under: List<MathExpr>): MathExpr {
            // What stands over and under again is put together first.
            val (a, b) = over.map(::parts) to under.map(::parts)
            val (top, bottom) = (a.flatMap { it.first } + b.flatMap { it.second }) to (a.flatMap { it.second } + b.flatMap { it.first })
            fun product(of: List<MathExpr>): MathExpr = when (of.size) {
                0 -> MathExpr.Number("1")
                1 -> of[0]
                else -> MathExpr.Product(of.sortedBy { it !is MathExpr.Number }.flatMapIndexed { i, it ->
                    val times = if (i > 0 && it is MathExpr.Number) Times.DOT else Times.NOTHING
                    if (it is MathExpr.Product) it.factors.mapIndexed { k, part -> if (k == 0) Factor(times, part.body) else part } else listOf(Factor(times, if (it is Sum) grouped(it) else it))
                })
            }
            return if (bottom.isEmpty()) product(top) else MathExpr.Fraction(product(top), product(bottom))
        }
    }

    private const val MOST_LAWS = 5
}

/** Letters as they were written before they were names. */
internal object MathSolverNames {
    fun of(name: String): MathExpr {
        val expr = MathSolver.name(name)
        // `t_Delta` is how a difference is kept.
        val index = (expr as? MathExpr.Subscript)?.index
        val delta = MathExpr.Symbol("Delta")
        fun changed(of: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, delta), Factor(Times.NOTHING, of)))
        return when {
            index == delta -> changed((expr as MathExpr.Subscript).base)
            index is MathExpr.Product && index.factors[0].body == delta -> changed(MathExpr.Subscript((expr as MathExpr.Subscript).base, index.factors.drop(1).let { it.singleOrNull()?.body ?: MathExpr.Product(it) }))
            else -> expr
        }
    }
}
