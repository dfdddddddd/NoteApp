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

    fun isWorkedOut(line: MathExpr?): Boolean = line is MathExpr.Relation && line.links.last().body.let { end ->
        Data.number(end) != null || line.first == MathExpr.Symbol("y") && end.has { it == MathExpr.Symbol("x") } || line.first != null && line.links.all { it.sign == Sign.LESS || it.sign == Sign.GREATER } && end.let { it is MathExpr.Subscript || it is MathExpr.Power }
    }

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
            val facts = Statistics(lines)
            Table.of(lines)?.let { table ->
                lines.take(2).forEach { add(Step.GIVEN, it) }
                return when (table.kind) { Table.Kind.OFTEN -> common(table.weighted); Table.Kind.LIKELY -> likely(table.weighted); Table.Kind.PAIRS -> fitted(table); Table.Kind.EXPECTED -> expected(table, facts) }
            }
            val data = Data.of(lines[0])
            tested(data, facts)?.let { return it }
            for (line in lines.dropLast(1)) add(Step.GIVEN, line)
            if (data != null) return common(data)
            lines.firstNotNullOfOrNull(Spread::of)?.let { return anyNumber(it) }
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
            val rows = if (data.often == null) 1 else 2
            val name = if (lines.size > rows) StatisticsMeaning.statistic(if (asked is MathExpr.Power) asked.base else asked) ?: return null else null
            val n = number(data.size)
            fun value(of: Double) = written(of)
            val mean = value(data.mean)
            val bar = asked.takeIf { name == StatisticsMeaning.MEAN } ?: Accent(Accent.Kind.BAR, MathExpr.Symbol("x"))
            if (lines.size == 1) add(Step.GIVEN, lines[0])
            if (data.often != null) add(Step.COUNT_ALL, equation(MathExpr.Symbol("n"), Sign.EQUAL to sum(data.written!!), Sign.EQUAL to n))
            fun mean() = add(Step.MEAN, equation(bar, Sign.EQUAL to MathExpr.Fraction(sum(weighted(data, data.numbers.map { if (it is Sum) grouped(it) else it })), n), mean))
            if (name == null || name == StatisticsMeaning.MEAN) mean()
            if (name == null || name == StatisticsMeaning.MEDIAN) {
                val sorted = data.numbers.zip(data.values).sortedBy { it.second }.map { it.first }
                val sign = if (name != null) asked else Accent(Accent.Kind.TILDE, MathExpr.Symbol("x"))
                add(Step.MEDIAN, equation(sign, value(data.median)), MathExpr.Listing(sorted).takeIf { data.often == null })
            }
            if (name == StatisticsMeaning.MODE) add(Step.MODE, equation(asked, value(data.mode ?: return null)))
            if (name == null || name in StatisticsMeaning.DEVIATIONS) {
                if (name != null) mean()
                val sign = if (asked is MathExpr.Power) asked.base else if (name != null) asked else MathExpr.Symbol("sigma")
                val isOneLess = name == StatisticsMeaning.DEVIATIONS[0]
                val under = data.size - if (isOneLess) 1 else 0
                val squares = weighted(data, data.numbers.map { power(grouped(less(it, mean.second)), 2) })
                val variance = value(data.squares / under)
                add(Step.VARIANCE, equation(power(sign, 2), (if (mean.first == Sign.EQUAL) Sign.EQUAL else Sign.ABOUT) to MathExpr.Fraction(sum(squares), number(under)), variance))
                if (asked !is MathExpr.Power) add(Step.DEVIATION, equation(sign, variance.first to MathExpr.Root(variance.second), value(kotlin.math.sqrt(data.squares / under))))
            }
            return steps
        }

        /** Each as often as it is there: `4 \cdot 2`. */
        private fun weighted(data: Data, of: List<MathExpr>) = if (data.written == null) of else data.written.zip(of) { n, it -> product(listOf(n, it)) }

        /** Numbers with how likely each is. */
        private fun likely(data: Data): List<SolvedStep>? {
            val rest = lines.drop(2)
            val counted = (asked as? MathExpr.Product)?.takeIf { rest.isNotEmpty() }
            val name = (counted?.factors?.get(0)?.body as? MathExpr.Symbol)?.name ?: if (rest.isEmpty()) null else if (asked == MathExpr.Symbol("sigma")) "sigma" else return null
            fun of(what: String) = MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Symbol(what)), Factor(Times.NOTHING, counted?.factors?.get(1)?.body ?: grouped(MathExpr.Symbol("X")))))
            val numbers = data.numbers.map { if (it is Sum) grouped(it) else it }
            fun all(terms: List<MathExpr>) = sum(terms.zip(data.written!!) { x, p -> product(listOf(x, p)) })
            val mean = written(data.mean)
            add(Step.MEAN, equation(of("E"), Sign.EQUAL to all(numbers), mean))
            if (name == "E") return steps
            val variance = written(data.variance)
            add(Step.VARIANCE, equation(of(if (name == "V") "V" else "D"), (if (mean.first == Sign.EQUAL) Sign.EQUAL else Sign.ABOUT) to all(data.numbers.map { power(grouped(less(it, mean.second)), 2) }), variance))
            if (name == null || name == "sigma") add(Step.DEVIATION, equation(MathExpr.Symbol("sigma"), variance.first to MathExpr.Root(variance.second), written(kotlin.math.sqrt(data.variance))))
            return steps
        }

        // --------------------------------------------------------------------- pairs of x and y

        private fun fitted(of: Table): List<SolvedStep>? {
            val (x, y) = MathExpr.Symbol("x") to MathExpr.Symbol("y")
            val rest = lines.drop(2)
            val isOfBoth = rest.isNotEmpty() && Table.plain(asked) in setOf("r", "r_{xy}", "R", "\\rho")
            if (rest.isNotEmpty() && !isOfBoth && Table.plain(asked) !in setOf("y", "a", "b", "k", "q", "m")) return null
            fun bar(of: MathExpr) = Accent(Accent.Kind.BAR, of)
            fun index(of: String) = MathExpr.Subscript(MathExpr.Symbol("S"), MathExpr.Product(of.map { Factor(Times.NOTHING, MathExpr.Symbol("$it")) }))
            val means = listOf(x to of.x, y to of.y).map { (name, row) -> written(row.mean).also { add(Step.MEAN, equation(bar(name), Sign.EQUAL to MathExpr.Fraction(sum(row.numbers.map { one -> if (one is Sum) grouped(one) else one }), number(of.n)), it)) } }
            fun from(row: Data, i: Int) = row.numbers.map { grouped(less(it, means[i].second)) }
            val sign = if (means.all { it.first == Sign.EQUAL }) Sign.EQUAL else Sign.ABOUT
            val both = written(of.across)
            add(Step.SPREAD_TOGETHER, equation(index("xy"), sign to sum(from(of.x, 0).zip(from(of.y, 1)) { a, b -> MathExpr.Product(listOf(Factor(Times.NOTHING, a), Factor(Times.NOTHING, b))) }), both))
            val ofX = written(of.x.squares)
            add(Step.SPREAD_OF_ONE, equation(index("xx"), means[0].first to sum(from(of.x, 0).map { power(it, 2) }), ofX))
            fun joint(vararg of: Pair<Sign, MathExpr>) = if (of.all { it.first == Sign.EQUAL }) Sign.EQUAL else Sign.ABOUT
            if (isOfBoth) {
                val ofY = written(of.y.squares)
                add(Step.SPREAD_OF_ONE, equation(index("yy"), means[1].first to sum(from(of.y, 1).map { power(it, 2) }), ofY))
                add(Step.CORRELATION, equation(asked, Sign.EQUAL to MathExpr.Fraction(index("xy"), MathExpr.Root(MathExpr.Product(listOf(Factor(Times.NOTHING, index("xx")), Factor(Times.NOTHING, index("yy")))))), joint(both, ofX, ofY) to MathExpr.Fraction(both.second, MathExpr.Root(product(listOf(ofX.second, ofY.second)))), written(of.correlation)))
                return steps
            }
            // `y = a x + b`
            val (a, b) = MathExpr.Symbol("a") to MathExpr.Symbol("b")
            val (slope, start) = written(of.slope) to written(of.start)
            add(Step.SLOPE_OF_LINE, equation(a, Sign.EQUAL to MathExpr.Fraction(index("xy"), index("xx")), *listOf(joint(both, ofX) to MathExpr.Fraction(both.second, ofX.second), slope).distinctBy { MathPrinter.latex(it.second) }.toTypedArray()))
            fun times(size: MathExpr, what: MathExpr) = if (size is Sum) MathExpr.Product(listOf(Factor(Times.NOTHING, grouped(size)), Factor(Times.DOT, what))) else product(listOf(size, what))
            add(Step.START_OF_LINE, equation(b, Sign.EQUAL to Sum(listOf(Sum.Term(null, bar(y)), Sum.Term(Sum.Sign.MINUS, MathExpr.Product(listOf(Factor(Times.NOTHING, a), Factor(Times.NOTHING, bar(x))))))), joint(means[0], means[1], slope) to less(means[1].second, times(slope.second, means[0].second.let { if (it is Sum) grouped(it) else it })), start))
            fun size(value: Pair<Sign, MathExpr>) = (value.second as? Sum)?.terms?.singleOrNull()?.let { -1 to it.body } ?: (1 to value.second)
            val terms = listOfNotNull(size(slope).let { (sign, it) -> sign to if (it == number(1)) x else MathExpr.Product(listOf(Factor(Times.NOTHING, it), Factor(Times.NOTHING, x))) }.takeIf { of.slope != 0.0 }, size(start).takeIf { kotlin.math.abs(of.start) > 1e-12 })
            add(Step.LINE_OF_BEST_FIT, equation(y, joint(slope, start) to Polynomial.sum(terms)))
            return steps
        }

        // ----------------------------------------------------------------------------------- tests

        private fun symbol(name: String, index: MathExpr? = null) = MathExpr.Symbol(name).let { if (index == null) it else MathExpr.Subscript(it, index) }
        private fun table(value: Double) = decimal(value)

        /** What was seen against what was expected. */
        private fun expected(of: Table, facts: Statistics): List<SolvedStep>? {
            lines.drop(2).filter { it is MathExpr.Relation && it.first == MathExpr.Symbol("alpha") }.forEach { add(Step.GIVEN, it) }
            val chi = power(MathExpr.Symbol("chi"), 2)
            add(Step.TEST_VALUE, equation(chi, Sign.EQUAL to sum(of.x.numbers.zip(of.y.numbers) { seen, one -> MathExpr.Fraction(power(grouped(less(seen, one)), 2), one) }), written(of.chi)))
            val alpha = alpha() ?: return steps
            facts.let { for ((at, line) in lines.withIndex()) it.next(at, line) }
            val edge = MathExpr.Power(symbol("chi", decimal(1 - alpha).second), number(2))
            val value = Tables.chiAt(1 - alpha, of.n - 1.0)
            add(Step.CRITICAL_VALUE, equation(edge, table(value)))
            add(if (of.chi > value) Step.REJECTED else Step.NOT_REJECTED, equation(chi, (if (of.chi > value) Sign.GREATER else Sign.LESS) to edge))
            return steps
        }
        private fun alpha() = lines.flatMap(Flow::items).firstNotNullOfOrNull { line -> (line as? MathExpr.Relation)?.takeIf { it.first == MathExpr.Symbol("alpha") }?.links?.last()?.body?.let(Data::number) }?.takeIf { it > 0 && it < 1 }

        /** Whether the mean can be what is said, or where it lies. */
        private fun tested(data: Data?, facts: Statistics): List<SolvedStep>? {
            val given = lines.filter { line -> Data.of(line) != null || Flow.items(line).any { one -> one is MathExpr.Relation && one.links.size == 1 && one.links[0].sign == Sign.EQUAL && Data.number(one.links[0].body) != null } }
            for ((at, line) in lines.withIndex()) try { facts.next(at, line) } catch (_: Unclear) { continue }
            val zero = facts.number("\\mu_{0}")
            val alpha = alpha()
            if (zero == null && alpha == null) return null
            val isStudent = facts.number(Facts.SIGMA) == null
            val mean = facts.number(Facts.MEAN) ?: return null
            val n = facts.number("n") ?: return null
            val s = facts.number(if (isStudent) Facts.S else Facts.SIGMA) ?: return null
            if (n < 2 || s <= 0) return null
            for (line in given) add(Step.GIVEN, line)
            val bar = Accent(Accent.Kind.BAR, MathExpr.Symbol("x"))
            val deviation = MathExpr.Symbol(if (isStudent) "s" else "sigma")
            val (about, off) = written(mean) to written(s)
            if (data != null) {
                add(Step.MEAN, equation(bar, Sign.EQUAL to MathExpr.Fraction(sum(data.numbers.map { if (it is Sum) grouped(it) else it }), number(data.size)), about))
                if (isStudent) add(Step.DEVIATION, equation(deviation, (if (about.first == Sign.EQUAL) Sign.EQUAL else Sign.ABOUT) to MathExpr.Root(MathExpr.Fraction(sum(data.numbers.map { power(grouped(less(it, about.second)), 2) }), number(data.size - 1))), decimal(s)))
            }
            val size = if (data != null && isStudent) decimal(s) else off
            val name = if (isStudent) "t" else "z"
            val root = MathExpr.Root(MathExpr.Symbol("n")) to MathExpr.Root(number(n.toInt()))
            fun edge(alpha: Double) = symbol(name, decimal(1 - alpha / 2).second) to if (isStudent) Tables.studentAt(1 - alpha / 2, n - 1) else Tables.normalAt(1 - alpha / 2)
            if (zero != null) {
                val value = (mean - zero) / s * kotlin.math.sqrt(n)
                val letter = MathExpr.Symbol(name)
                add(Step.TEST_VALUE, equation(letter, Sign.EQUAL to MathExpr.Fraction(less(bar, symbol("mu", number(0))), MathExpr.Fraction(deviation, root.first)),
                    (if (about.first == Sign.EQUAL && size.first == Sign.EQUAL) Sign.EQUAL else Sign.ABOUT) to MathExpr.Fraction(less(about.second, written(zero).second), MathExpr.Fraction(size.second, root.second)), decimal(value)))
                if (alpha == null) return steps
                val (sign, high) = edge(alpha)
                add(Step.CRITICAL_VALUE, equation(sign, table(high)))
                val isOut = kotlin.math.abs(value) > high
                add(if (isOut) Step.REJECTED else Step.NOT_REJECTED, equation(MathExpr.Group(Bracket.BAR, letter, Bracket.BAR), (if (isOut) Sign.GREATER else Sign.LESS) to sign))
                return steps
            }
            val (sign, high) = edge(alpha!!)
            add(Step.CRITICAL_VALUE, equation(sign, table(high)))
            val half = high * s / kotlin.math.sqrt(n)
            fun sides(of: MathExpr, by: MathExpr) = Sum(listOf(Sum.Term(null, of), Sum.Term(Sum.Sign.PLUS_MINUS, by)))
            add(Step.INTERVAL, equation(MathExpr.Symbol("mu"), Sign.EQUAL to sides(bar, MathExpr.Product(listOf(Factor(Times.NOTHING, sign), Factor(Times.NOTHING, MathExpr.Fraction(deviation, root.first)))))))
            add(Step.PUT_IN_VALUES, equation(MathExpr.Symbol("mu"), Sign.ABOUT to sides(about.second, product(listOf(table(high).second, MathExpr.Fraction(size.second, root.second))))))
            add(Step.RESULT, MathExpr.Relation(decimal(mean - half).second, listOf(Link(Sign.LESS, MathExpr.Symbol("mu")), Link(Sign.LESS, decimal(mean + half).second))))
            return steps
        }

        // ------------------------------------------------------------------ what may be any number

        private fun anyNumber(of: Spread): List<SolvedStep>? {
            (asked as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[0].body in setOf(MathExpr.Symbol("E"), MathExpr.Symbol("D"), MathExpr.Symbol("V")) }?.let { (name, _) ->
                val isMean = name.body == MathExpr.Symbol("E")
                val (a, b) = of.written[0] to of.written.getOrNull(1)
                val by: MathExpr = when (of.kind) {
                    Spread.Kind.NORMAL -> if (isMean) a else b!!
                    Spread.Kind.UNIFORM -> if (isMean) MathExpr.Fraction(sum(listOf(a, b!!)), number(2)) else MathExpr.Fraction(power(grouped(less(b!!, a)), 2), number(12))
                    Spread.Kind.EXPONENTIAL -> MathExpr.Fraction(number(1), if (isMean) a else power(a, 2))
                }
                add(if (isMean) Step.MEAN else Step.VARIANCE, equation(asked, *listOf(Sign.EQUAL to by, written(if (isMean) of.mean else of.variance)).distinctBy { MathPrinter.latex(it.second) }.toTypedArray()))
                return steps
            }
            val between = Spread.between(asked)?.takeIf { it.name == of.counted } ?: return null
            val edge = (between.low ?: between.high)!!
            if (last is MathExpr.Relation && (between.low == null) != (between.high == null) && edge is MathExpr.Symbol) return turned(of, edge, isBelow = between.high != null, last.links.singleOrNull()?.body ?: return null)
            val (low, high) = between.low?.let { Spread.worth(it) ?: return null } to between.high?.let { Spread.worth(it) ?: return null }
            if (low != null && high != null && low >= high) return null
            val value = (high?.let(of::below) ?: 1.0) - (low?.let(of::below) ?: 0.0)
            /** What is below the one, less what is below the other. */
            fun whole(below: (MathExpr) -> MathExpr) = if (between.low == null) below(between.high!!) else less(between.high?.let(below) ?: number(1), below(between.low))
            when (of.kind) {
                Spread.Kind.NORMAL -> {
                    if (!of.isStandard) add(Step.STANDARDIZE, equation(asked, Sign.EQUAL to whole { phi(standard(of, it)) }))
                    add(Step.PUT_IN_VALUES, equation(asked, Sign.EQUAL to whole { phi(decimal((Spread.worth(it)!! - of.mean) / of.deviation).second) }))
                }
                Spread.Kind.UNIFORM -> {
                    val (a, b) = of.written.map { Spread.worth(it)!! }
                    if ((low ?: a) < a || (high ?: b) > b) return null
                    add(Step.DISTRIBUTION, equation(asked, Sign.EQUAL to MathExpr.Fraction(less(between.high ?: of.written[1], between.low ?: of.written[0]), less(of.written[1], of.written[0]))))
                }
                Spread.Kind.EXPONENTIAL -> {
                    if ((low ?: 0.0) < 0 || (high ?: 0.0) < 0) return null
                    fun left(x: MathExpr) = MathExpr.Power(MathExpr.Symbol("e"), Sum(listOf(Sum.Term(Sum.Sign.MINUS, product(listOf(of.written[0], x))))))
                    add(Step.DISTRIBUTION, equation(asked, Sign.EQUAL to if (between.low == null) less(number(1), left(between.high!!)) else if (between.high == null) left(between.low) else less(left(between.low), left(between.high))))
                }
            }
            add(Step.RESULT, equation(asked, if (of.kind == Spread.Kind.UNIFORM) written(value) else decimal(value)))
            return steps
        }
        private fun phi(of: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Symbol("Phi")), Factor(Times.NOTHING, grouped(of))))
        private fun standard(of: Spread, x: MathExpr): MathExpr {
            val (mean, variance) = of.written
            val deviation = (variance as? MathExpr.Power)?.takeIf { it.exponent == number(2) }?.base ?: decimal(of.deviation).let { (sign, it) -> if (sign == Sign.EQUAL) it else MathExpr.Root(variance) }
            return (if (of.mean == 0.0) x else less(x, mean)).let { if (of.variance == 1.0) it else MathExpr.Fraction(it, deviation) }
        }

        /** `P(X < k) = 0.9`: from how likely it is back to the edge. */
        private fun turned(of: Spread, edge: MathExpr, isBelow: Boolean, chance: MathExpr): List<SolvedStep>? {
            val p = Data.number(chance)?.takeIf { it > 0 && it < 1 } ?: return null
            if (of.kind != Spread.Kind.NORMAL) return null
            add(Step.GIVEN, last)
            val below = if (isBelow) p else 1 - p
            val z = Tables.normalAt(below)
            val by = standard(of, edge)
            add(Step.STANDARDIZE, equation(phi(by), decimal(below)))
            add(Step.CRITICAL_VALUE, equation(by, table(z)))
            if (!of.isStandard) add(Step.RESULT, equation(edge, decimal(of.at(below))))
            return steps
        }

        // --------------------------------------------------------------------- the same tried n times

        private fun about(of: Repeated): List<SolvedStep>? {
            val name = ((asked as? MathExpr.Product)?.factors?.takeIf { it.size == 2 } ?: return null)[0].body
            val isMean = name == MathExpr.Symbol("E")
            if (!isMean && name != MathExpr.Symbol("D") && name != MathExpr.Symbol("V")) return null
            val (a, b) = of.written[0] to of.written.getOrNull(1)
            val by = when (of.kind) {
                Repeated.Kind.TRIES -> product(listOfNotNull(a, b, if (isMean) null else rest(of)))
                Repeated.Kind.POISSON -> null
                // `n K / N`, and that times `(1 - K / N) (N - n) / (N - 1)`
                Repeated.Kind.DRAWN -> of.written[2].let { n ->
                    val mean = MathExpr.Fraction(product(listOf(n, b!!)), a)
                    if (isMean) mean else product(listOf(mean, grouped(less(number(1), MathExpr.Fraction(b, a))), MathExpr.Fraction(less(a, n), less(a, number(1)))))
                }
            }
            add(if (isMean) Step.MEAN else Step.VARIANCE, equation(asked, *listOfNotNull(by?.let { Sign.EQUAL to it }, written(if (isMean) of.mean else of.variance)).toTypedArray()))
            return steps
        }
        /** `1 - p` as a number. */
        private fun rest(of: Repeated) = written(1 - of.numbers[1]).let { (sign, it) -> if (sign == Sign.EQUAL) it else less(number(1), of.written[1]) }

        /** How likely it is that k of them are so, as it is written with numbers. */
        private fun one(of: Repeated, k: Int): MathExpr = when (of.kind) {
            Repeated.Kind.TRIES -> of.most!!.let { n -> product(listOfNotNull(MathExpr.Binomial(number(n), number(k)).takeIf { k in 1 until n }, power(of.written[1], k).takeIf { k > 0 }, power(rest(of), n - k).takeIf { k < n })) }
            Repeated.Kind.POISSON -> MathExpr.Power(MathExpr.Symbol("e"), Sum(listOf(Sum.Term(Sum.Sign.MINUS, of.written[0])))).let { e -> if (k == 0) e else product(listOf(if (k == 1) of.written[0] else MathExpr.Fraction(power(of.written[0], k), factorial(k)), e)) }
            Repeated.Kind.DRAWN -> of.numbers.map { it.toInt() }.let { (all, meant, drawn) -> MathExpr.Fraction(product(listOf(MathExpr.Binomial(number(meant), number(k)), MathExpr.Binomial(number(all - meant), number(drawn - k)))), MathExpr.Binomial(number(all), number(drawn))) }
        }

        private fun tries(of: Repeated, chance: Chance): List<SolvedStep>? {
            if (chance.given != null || chance.of.counted != setOf(of.counted)) return null
            // Of what has no end the last one stands for all that is more.
            val end = of.most ?: (chance.of.highest + 1)
            val all = (0..end).filter { of.chance(it) > 0 }
            val cases = all.filter { holds(chance.of, it) }
            val others = all - cases.toSet()
            fun chanceOf(k: Int) = p(equation(MathExpr.Symbol(of.counted), Sign.EQUAL to number(k)))
            val isOpposite = if (of.most == null) end in cases else cases.size > others.size && others.isNotEmpty()
            val some = if (isOpposite) others else cases
            if (some.isEmpty() || some.size > MOST) return null
            fun whole(terms: List<MathExpr>) = sum(terms).let { if (isOpposite) less(number(1), it) else it }
            if (isOpposite || some.size > 1) add(if (isOpposite) Step.OPPOSITE else Step.EACH_CASE, equation(asked, Sign.EQUAL to whole(some.map(::chanceOf))))
            add(if (of.kind == Repeated.Kind.TRIES) Step.BINOMIAL else Step.DISTRIBUTION, equation(asked, Sign.EQUAL to whole(some.map { one(of, it) })))
            add(Step.RESULT, equation(asked, (if (of.kind == Repeated.Kind.POISSON) decimal(some.sumOf(of::chance).let { if (isOpposite) 1 - it else it }) else written(cases.sumOf(of::chance)))))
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
