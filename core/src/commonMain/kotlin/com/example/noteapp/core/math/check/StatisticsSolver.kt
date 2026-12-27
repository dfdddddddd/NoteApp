package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Accent
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter

/** Works out how likely something is, and what a row of numbers has in common, a line for each step. */
internal object StatisticsSolver {
    /** [lines] is what is given, and in the last one what is asked. Null when it does not know how. */
    fun solve(lines: List<MathExpr>): List<SolvedStep>? = try { Run(lines).solve() } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    fun isWorkedOut(line: MathExpr?): Boolean = line is MathExpr.Relation && line.links.last().body.let { Data.number(it) != null }

    /** `C(5, 2)` of whole numbers, which is not about anything else. */
    fun isWays(line: MathExpr): Boolean = whole(if (line is MathExpr.Relation) line.first else line) != null
    private fun whole(of: MathExpr?): Pair<Int, Int>? = (of as? MathExpr.Binomial)?.let { a -> (Data.number(a.over) ?: return null) to (Data.number(a.under) ?: return null) }?.takeIf { (n, k) -> n % 1 == 0.0 && k % 1 == 0.0 && k in 0.0..n && n <= 60 }?.let { it.first.toInt() to it.second.toInt() }

    private fun number(of: Int) = MathExpr.Number("$of")
    private fun equation(a: MathExpr, vararg of: Pair<Sign, MathExpr>) = MathExpr.Relation(a, of.map { Link(it.first, it.second) })
    private fun grouped(of: MathExpr) = MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND)
    /** With a dot between, since it is numbers that stand there. */
    private fun product(of: List<MathExpr>): MathExpr = of.singleOrNull() ?: MathExpr.Product(of.flatMapIndexed { i, it ->
        val times = if (i == 0) Times.NOTHING else Times.DOT
        if (it is MathExpr.Product) listOf(Factor(times, it.factors[0].body)) + it.factors.drop(1) else listOf(Factor(times, if (it is Sum) grouped(it) else it))
    })
    private fun sum(of: List<MathExpr>): MathExpr = of.singleOrNull() ?: Sum(of.mapIndexed { i, it -> Sum.Term(if (i == 0) null else Sum.Sign.PLUS, it) })
    private fun less(a: MathExpr, b: MathExpr): MathExpr = Sum(((a as? Sum)?.terms ?: listOf(Sum.Term(null, a))) + Sum.Term(Sum.Sign.MINUS, if (b is Sum) grouped(b) else b))
    private fun power(of: MathExpr, up: Int) = if (up == 1) of else MathExpr.Power(if (of is MathExpr.Number || of is MathExpr.Symbol || of is MathExpr.Group) of else grouped(of), number(up))
    private fun fraction(value: Double): Pair<Sign, MathExpr> = Comparison.written(Measured(value, 1e-15)).let { (it, isAll) -> (if (isAll) Sign.EQUAL else Sign.ABOUT) to it }
    private fun decimal(value: Double): Pair<Sign, MathExpr> = Comparison.decimal(Measured(value, 1e-15)).let { (if (kotlin.math.abs((Data.number(it) ?: 0.0) - value) < 1e-12) Sign.EQUAL else Sign.ABOUT) to it }
    private fun factorial(of: Int) = MathExpr.Postfix(number(of), MathExpr.Postfix.Sign.FACTORIAL)

    private class Run(val lines: List<MathExpr>) {
        private val steps = ArrayList<SolvedStep>()
        /** As the numbers are given. */
        private val isDecimal = lines.any { line -> line.has { it is MathExpr.Number && '.' in it.digits } }
        private fun written(value: Double) = if (isDecimal) decimal(value) else fraction(value)
        private fun add(step: Step, line: MathExpr, by: MathExpr? = null) { if (steps.lastOrNull()?.let { MathPrinter.latex(it.line) == MathPrinter.latex(line) } != true) steps += SolvedStep(step, line, by) }
        private val last = lines.last()
        private val asked = (if (last is MathExpr.Relation) last.first else last) ?: throw Unclear()

        fun solve(): List<SolvedStep>? {
            whole(asked)?.let { (n, k) -> ways(n, k); return steps }
            val data = Data.of(lines[0])
            for (line in lines.dropLast(1)) add(Step.GIVEN, line)
            if (data != null) return common(data)
            val chance = StatisticsMeaning.chance(asked)
            val repeated = lines.firstNotNullOfOrNull(StatisticsMeaning::repeated)
            if (repeated != null) return if (chance != null) tries(repeated, chance) else about(repeated)
            if (chance == null) return null
            val told = Statistics(lines)
            for ((at, line) in lines.dropLast(1).withIndex()) if (told.next(at, line).verdict == Verdict.WRONG) return null
            return Chances(told.known(), told.cases).solve(chance)
        }

        private fun ways(n: Int, k: Int) {
            add(Step.GIVEN, asked)
            add(Step.COUNT_WAYS, equation(asked, Sign.EQUAL to MathExpr.Fraction(factorial(n), product(listOf(factorial(k), factorial(n - k))))))
            // As many as need be written: 5 4 / (2 1)
            val few = minOf(k, n - k)
            if (few in 1..6) add(Step.CANCEL, equation(asked, Sign.EQUAL to (0 until few).map { number(n - it) }.let(::product).let { over -> if (few == 1) over else MathExpr.Fraction(over, product((few downTo 1).map(::number))) }))
            add(Step.RESULT, equation(asked, written((0 until few).fold(1.0) { all, i -> all * (n - i) / (i + 1) })))
        }

        // ------------------------------------------------------------------------- a row of numbers

        private fun common(data: Data): List<SolvedStep>? {
            val name = if (lines.size > 1) StatisticsMeaning.statistic(if (asked is MathExpr.Power) asked.base else asked) ?: return null else null
            val n = number(data.size)
            fun value(of: Double) = written(of)
            val mean = value(data.mean)
            val bar = asked.takeIf { name == StatisticsMeaning.MEAN } ?: Accent(Accent.Kind.BAR, MathExpr.Symbol("x"))
            if (lines.size == 1) add(Step.GIVEN, lines[0])
            fun mean() = add(Step.MEAN, equation(bar, Sign.EQUAL to MathExpr.Fraction(sum(data.numbers.map { if (it is Sum) grouped(it) else it }), n), mean))
            if (name == null || name == StatisticsMeaning.MEAN) mean()
            if (name == null || name == StatisticsMeaning.MEDIAN) {
                val sorted = data.numbers.zip(data.values).sortedBy { it.second }.map { it.first }
                val sign = if (name != null) asked else Accent(Accent.Kind.TILDE, MathExpr.Symbol("x"))
                add(Step.MEDIAN, equation(sign, value(data.median)), MathExpr.Listing(sorted))
            }
            if (name == StatisticsMeaning.MODE) add(Step.MODE, equation(asked, value(data.mode ?: return null)))
            if (name == null || name in StatisticsMeaning.DEVIATIONS) {
                if (name != null) mean()
                val sign = if (asked is MathExpr.Power) asked.base else if (name != null) asked else MathExpr.Symbol("sigma")
                val isOneLess = name == StatisticsMeaning.DEVIATIONS[0]
                val under = data.size - if (isOneLess) 1 else 0
                val squares = data.numbers.map { power(grouped(less(it, mean.second)), 2) }
                val variance = value(data.squares / under)
                add(Step.VARIANCE, equation(power(sign, 2), (if (mean.first == Sign.EQUAL) Sign.EQUAL else Sign.ABOUT) to MathExpr.Fraction(sum(squares), number(under)), variance))
                if (asked !is MathExpr.Power) add(Step.DEVIATION, equation(sign, variance.first to MathExpr.Root(variance.second), value(kotlin.math.sqrt(data.squares / under))))
            }
            return steps
        }

        // --------------------------------------------------------------------- the same tried n times

        private fun about(of: Repeated): List<SolvedStep>? {
            val name = ((asked as? MathExpr.Product)?.factors?.takeIf { it.size == 2 } ?: return null)[0].body
            val (n, p) = of.written
            val made = if (name == MathExpr.Symbol("E")) product(listOf(n, p)) to of.n * of.p else if (name == MathExpr.Symbol("D") || name == MathExpr.Symbol("V")) product(listOf(n, p, rest(of))) to of.n * of.p * (1 - of.p) else return null
            add(if (name == MathExpr.Symbol("E")) Step.MEAN else Step.VARIANCE, equation(asked, Sign.EQUAL to made.first, written(made.second)))
            return steps
        }
        /** `1 - p` as a number. */
        private fun rest(of: Repeated) = written(1 - of.p).let { (sign, it) -> if (sign == Sign.EQUAL) it else less(number(1), of.written.second) }

        private fun tries(of: Repeated, chance: Chance): List<SolvedStep>? {
            if (chance.given != null || chance.of.counted != setOf(of.counted)) return null
            val cases = (0..of.n).filter { holds(chance.of, it) }
            val others = (0..of.n) - cases.toSet()
            fun one(k: Int) = product(listOfNotNull(MathExpr.Binomial(number(of.n), number(k)).takeIf { k in 1 until of.n }, power(of.written.second, k).takeIf { k > 0 }, power(rest(of), of.n - k).takeIf { k < of.n }))
            fun chanceOf(k: Int) = p(equation(MathExpr.Symbol(of.counted), Sign.EQUAL to number(k)))
            val isOpposite = cases.size > others.size && others.isNotEmpty()
            val some = if (isOpposite) others else cases
            if (some.isEmpty() || some.size > MOST) return null
            fun whole(terms: List<MathExpr>) = sum(terms).let { if (isOpposite) less(number(1), it) else it }
            if (isOpposite || some.size > 1) add(if (isOpposite) Step.OPPOSITE else Step.EACH_CASE, equation(asked, Sign.EQUAL to whole(some.map(::chanceOf))))
            add(Step.BINOMIAL, equation(asked, Sign.EQUAL to whole(some.map(::one))))
            add(Step.RESULT, equation(asked, written(cases.sumOf(of::chance))))
            return steps
        }
        private fun holds(event: Event, at: Int): Boolean = when (event) {
            is Event.Compared -> Cases.compares(event, at)
            is Event.Not -> !holds(event.of, at)
            is Event.Both -> holds(event.a, at) && holds(event.b, at)
            is Event.Either -> holds(event.a, at) || holds(event.b, at)
            is Event.Fixed -> event.always
            is Event.Letter -> throw Unclear()
        }

        // ------------------------------------------------------------------ one thing from the others

        private inner class Chances(told: List<Pair<Chance, Double>>, val cases: Cases) {
            private inner class Known(val chance: Chance, val value: Double)
            /** The way from [parts] to what is looked for. */
            private inner class Way(val step: Step, val parts: List<Chance>, val line: (List<MathExpr>) -> MathExpr, val value: (List<Double>) -> Double)
            private val known = told.mapTo(ArrayList()) { Known(it.first, it.second) }
            private val letters = (told.map { it.first } + StatisticsMeaning.chance(asked)!!).flatMapTo(LinkedHashSet()) { it.of.letters + it.given?.letters.orEmpty() }

            private fun known(of: Chance) = known.firstOrNull { cases.isSame(it.chance, of) }

            private fun ways(of: Chance): List<Way> {
                val a = of.of
                if (of.given != null) return listOf(
                    Way(Step.GIVEN_THAT, listOf(Chance(Event.Both(a, of.given)), Chance(of.given)), { MathExpr.Fraction(it[0], it[1]) }, { it[0] / it[1] }),
                    Way(Step.OPPOSITE, listOf(Chance(opposite(a), of.given)), { less(number(1), it[0]) }, { 1 - it[0] }),
                )
                val all = arrayListOf(Way(Step.OPPOSITE, listOf(Chance(opposite(a))), { less(number(1), it[0]) }, { 1 - it[0] }))
                fun three(step: Step, x: Event, y: Event, z: Event) = Way(step, listOf(Chance(x), Chance(y), Chance(z)), { less(sum(it.take(2)), it[2]) }, { it[0] + it[1] - it[2] })
                when (a) {
                    is Event.Either -> all += three(Step.EITHER, a.a, a.b, Event.Both(a.a, a.b))
                    is Event.Both -> {
                        all += three(Step.EITHER, a.a, a.b, Event.Either(a.a, a.b))
                        for ((x, y) in listOf(a.a to a.b, a.b to a.a)) all += Way(Step.BOTH, listOf(Chance(x, y), Chance(y)), { product(it) }, { it[0] * it[1] })
                    }
                    else -> for (name in letters) if (Event.Letter(name) != a && Event.Not(Event.Letter(name)) != a) {
                        val b = Event.Letter(name)
                        val not = Event.Not(b)
                        all += three(Step.EITHER, Event.Either(a, b), Event.Both(a, b), b)
                        all += Way(Step.EACH_CASE, listOf(Chance(Event.Both(a, b)), Chance(Event.Both(a, not))), { sum(it) }, { it[0] + it[1] })
                        all += Way(Step.EACH_CASE, listOf(Chance(a, b), Chance(b), Chance(a, not), Chance(not)), { sum(listOf(product(it.take(2)), product(it.drop(2)))) }, { it[0] * it[1] + it[2] * it[3] })
                        // `P(B) = P(A and B) / P(A | B)`
                        all += Way(Step.GIVEN_THAT, listOf(Chance(Event.Both(a, b)), Chance(b, a)), { MathExpr.Fraction(it[0], it[1]) }, { it[0] / it[1] })
                    }
                }
                return all
            }
            private fun opposite(of: Event): Event = when (of) { is Event.Not -> of.of; is Event.Compared -> throw Unclear(); else -> Event.Not(of) }

            fun solve(of: Chance): List<SolvedStep>? {
                if (cases.value(of) == null) return null
                for (deep in 0..DEEPEST) if (go(of, deep, emptyList())) return steps
                return null
            }

            /** Writes down how to come to [of], if it takes no more than [deep] others that have to be worked out before. */
            private fun go(of: Chance, deep: Int, before: List<Chance>): Boolean {
                if (known(of) != null) return true
                val (all, had) = steps.toList() to known.toList()
                for (way in ways(of)) {
                    if (way.parts.any { part -> (before + of).any { cases.isSame(it, part) } }) continue
                    if (deep == 0 && way.parts.any { known(it) == null }) continue
                    if (way.parts.all { go(it, deep - 1, before + of) }) {
                        val values = way.parts.map { known(it)!!.value }
                        val value = way.value(values)
                        if (value.isFinite()) {
                            add(way.step, equation(written(of), Sign.EQUAL to way.line(way.parts.map { written(known(it)!!.chance) })))
                            add(Step.PUT_IN_VALUES, equation(written(of), values.map { written(it) }.let { all -> (if (all.all { it.first == Sign.EQUAL }) Sign.EQUAL else Sign.ABOUT) to way.line(all.map { it.second }) }, written(value)))
                            known += Known(of, value)
                            return true
                        }
                    }
                    steps.clear(); steps += all
                    known.clear(); known += had
                }
                return false
            }

            private fun written(of: Chance): MathExpr = if (of == StatisticsMeaning.chance(asked)) asked else p(if (of.given == null) event(of.of) else equation(event(of.of), Sign.DIVIDES to event(of.given)))
            private fun event(of: Event): MathExpr = when (of) {
                is Event.Letter -> MathSolver.name(of.name)
                is Event.Not -> Accent(Accent.Kind.OVERLINE, event(of.of))
                is Event.Both -> Sum(listOf(Sum.Term(null, inside(of.a)), Sum.Term(Sum.Sign.INTERSECTION, inside(of.b))))
                is Event.Either -> Sum(listOf(Sum.Term(null, inside(of.a)), Sum.Term(Sum.Sign.UNION, inside(of.b))))
                else -> throw Unclear()
            }
            private fun inside(of: Event) = event(of).let { if (it is Sum) grouped(it) else it }
        }
    }

    private fun p(of: MathExpr): MathExpr = MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Symbol("P")), Factor(Times.NOTHING, grouped(of))))
    private const val MOST = 6
    private const val DEEPEST = 3
}
