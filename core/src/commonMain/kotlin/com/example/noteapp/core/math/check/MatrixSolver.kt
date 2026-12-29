package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter

/** Works out what is written of matrices and vectors, one operation after the other, each written out before it is added up. */
internal object MatrixSolver {
    /** [lines] give letters their meaning and ask for something; the last that asks is answered. Null when none does, or it cannot be done. */
    fun solve(lines: List<MathExpr>, isUnitKnown: Boolean = false): List<SolvedStep>? = try {
        Run(Meaning.fit(lines, isUnitKnown), isUnitKnown).solve(lines)
    } catch (_: Unclear) { null } catch (_: SizesDoNotFit) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** Whether the last line still speaks of tables, and is no plain equation that came of one. */
    fun isLastOfTables(lines: List<MathExpr?>): Boolean {
        val last = lines.lastOrNull() ?: return false
        val names = lines.flatMap { if (it is MathExpr.Listing) it.items else listOfNotNull(it) }.mapNotNullTo(HashSet()) { line ->
            (line as? MathExpr.Relation)?.takeIf { it.links.any { link -> table(link.body) != null } }?.first?.let(MatrixMeaning::key)
        }
        return last is MathExpr.Relation && last.first == null || last.has { MatrixMeaning.isAbout(it) || it is MathExpr.Binomial || MatrixMeaning.key(it) in names }
    }

    /** No operation is left in it. */
    fun isWorkedOut(expr: MathExpr): Boolean = when (expr) {
        is MathExpr.Number -> true
        is Sum -> expr.terms.size == 1 && isWorkedOut(expr.terms[0].body)
        is MathExpr.Fraction -> isWorkedOut(expr.over) && isWorkedOut(expr.under)
        else -> table(expr)?.rows?.all { row -> row.all(::isWorkedOut) } == true
    }

    /** A table as it is written, to be written the same way again. */
    private class Table(val rows: List<List<MathExpr>>, val like: MathExpr) {
        val height get() = rows.size
        val width get() = rows[0].size
        val all get() = rows.flatten()
        val isVector get() = (height == 1 || width == 1) && all.size > 1
        val isLoose get() = like is MathExpr.Group
        fun written(rows: List<List<MathExpr>>): MathExpr = if (like is MathExpr.Group && rows.all { it.size == 1 }) MathExpr.Group(like.open, MathExpr.Listing(rows.map { it[0] }, (like.body as MathExpr.Listing).semicolons), like.close)
            else MathExpr.Matrix(rows, (like as? MathExpr.Matrix)?.kind ?: MathExpr.Matrix.Kind.ROUND)
        fun turned() = Table(List(width) { x -> List(height) { y -> rows[y][x] } }, MathExpr.Matrix(listOf(listOf(ZERO))))
    }

    private fun table(expr: MathExpr): Table? = when {
        expr is MathExpr.Matrix && expr.kind in TABLES -> Table(expr.rows, expr)
        expr is MathExpr.Binomial -> Table(listOf(listOf(expr.over), listOf(expr.under)), MathExpr.Matrix(listOf(listOf(ZERO))))
        expr is MathExpr.Group && expr.body is MathExpr.Listing && expr.open == expr.close && expr.open in listOf(Bracket.ROUND, Bracket.SQUARE, Bracket.ANGLE) -> Table(expr.body.items.map { listOf(it) }, expr)
        else -> null
    }

    private val TABLES = setOf(MathExpr.Matrix.Kind.ROUND, MathExpr.Matrix.Kind.SQUARE, MathExpr.Matrix.Kind.CURLY, MathExpr.Matrix.Kind.PLAIN)
    private val ZERO = MathExpr.Number("0")
    private val ONE = MathExpr.Number("1")
    private const val LARGEST = 4
    private const val MOST_STEPS = 40

    private fun bracketed(of: MathExpr) = if (of is Sum) MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND) else of
    private fun times(a: MathExpr, b: MathExpr): MathExpr = MathExpr.Product(listOf(Factor(Times.NOTHING, bracketed(a)), Factor(if (b is MathExpr.Number || b is Sum && a !is MathExpr.Symbol) Times.DOT else Times.NOTHING, bracketed(b))))
    private fun sum(terms: List<Pair<Boolean, MathExpr>>): MathExpr = terms.singleOrNull()?.takeIf { it.first }?.second ?: Sum(terms.mapIndexed { i, (isPlus, it) -> Sum.Term(if (!isPlus) Sum.Sign.MINUS else if (i == 0) null else Sum.Sign.PLUS, if (it is Sum) bracketed(it) else it) })
    private fun <T> without(rows: List<List<T>>, x: Int, y: Int = 0) = Worth.without(rows, y, x)
    private fun isZero(of: MathExpr) = of is MathExpr.Number && of.digits.all { it == '0' || it == '.' }
    private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)

    /** One operation: what was [done], how it is [written] out, and what comes of it. [beside] is worked out for it first. */
    private class Done(val step: Step, val written: MathExpr?, val result: MathExpr, val beside: List<SolvedStep> = emptyList())

    /** A matrix that cannot be turned round. */
    private class NoInverse(val steps: List<SolvedStep>) : Exception()

    private class Run(val by: Meaning, val isUnitKnown: Boolean) {
        val meaning = MatrixMeaning(by)
        val tables = HashMap<String, MathExpr>()
        val steps = ArrayList<SolvedStep>()

        fun solve(lines: List<MathExpr>): List<SolvedStep>? {
            var task: MathExpr? = null
            for (line in lines.flatMap { if (it is MathExpr.Listing && it.items.all { item -> item is MathExpr.Relation }) it.items else listOf(it) }) {
                val relation = line as? MathExpr.Relation
                if (relation == null) { if (meaning.mentions(line) && table(line) == null && MatrixMeaning.key(line) == null) task = line; continue }
                val first = relation.first ?: continue
                val key = MatrixMeaning.key(first)
                val table = key?.let { relation.links.map { it.body }.firstOrNull { table(it) != null } }
                if (key != null && table != null) { meaning.known[key] = meaning.of(table) as Worth.Grid; tables[key] = table }
                if (OwnVectors.of(relation, meaning) != null) { task = relation; continue }
                if (!meaning.mentions(relation)) continue
                if (key != null) { if (table(relation.links[0].body) == null) task = relation.links[0].body; continue }
                task = if (relation.links.size == 1 && isEquation(relation)) relation else first.takeIf(meaning::mentions) ?: relation.links[0].body
            }
            barred(lines)?.let { return it }
            val asked = task ?: return null
            steps += SolvedStep(Step.GIVEN, asked)
            OwnVectors.of(asked, meaning)?.let { return own(it) }
            meaning.rankOf(asked)?.let { return rank(asked, it) }
            return try { if (asked is MathExpr.Relation) equation(asked) else value(asked); steps.takeIf { it.size > 1 } } catch (none: NoInverse) { steps + none.steps }
        }

        /** The last table with a bar in it, as the equations it stands for. */
        private fun barred(lines: List<MathExpr>): List<SolvedStep>? {
            val table = lines.firstNotNullOfOrNull { line -> (if (line is MathExpr.Relation) line.first ?: line.links[0].body else line).let { it as? MathExpr.Matrix }?.takeIf { it.bar != null } } ?: return null
            val columns = table.rows[0].size - 1
            if (table.bar != columns) return null
            val rows = table.rows.map { row -> row.map { by.of(it).number() ?: return null } }
            val letters = lines.filter { it !is MathExpr.Matrix || it.kind == MathExpr.Matrix.Kind.CASES }.flatMap { try { Statement.of(it, by).vars } catch (_: Unclear) { emptySet() } }
            return listOf(SolvedStep(Step.GIVEN, table)) + Elimination.solve(table, rows, Elimination.names(columns, letters))
        }

        private fun table(rows: List<List<Rational>>) = Elimination.written(rows, MathExpr.Matrix(listOf(listOf(ZERO))))
        private fun similar(tables: List<MathExpr>) = MathExpr.Relation(tables[0], tables.drop(1).map { Link(Sign.SIMILAR, it) })

        private fun rank(asked: MathExpr, of: MathExpr): List<SolvedStep>? {
            val rows = Elimination.numbers(meaning.of(of) as? Worth.Grid ?: return null) ?: return null
            val turns = Elimination.turns(rows, rows[0].size)
            for (turn in turns) add(turn.step, similar(listOf(if (turn === turns[0]) of else table(turns[turns.indexOf(turn) - 1].rows), table(turn.rows))))
            add(Step.RANK, MathExpr.Relation(asked, listOf(Link(Sign.EQUAL, MathExpr.Number("${Elimination.rank(rows)}")))))
            return steps
        }

        /** First the lambdas, then for each of them the vectors that come to nothing in `A - lambda E`. */
        private fun own(of: OwnVectors): List<SolvedStep>? {
            val less = Sum(listOf(Sum.Term(null, of.table), Sum.Term(Sum.Sign.MINUS, MathExpr.Product(listOf(Factor(Times.NOTHING, of.value), Factor(Times.NOTHING, MathExpr.Symbol("E")))))))
            val condition = MathExpr.Relation(MathExpr.FunctionCall("det", MathExpr.Group(Bracket.ROUND, less, Bracket.ROUND)), listOf(Link(Sign.EQUAL, ZERO)))
            add(Step.EIGENVALUES, condition)
            equation(condition)
            val found = (steps.lastOrNull { it.step == Step.RESULT } ?: steps.last()).line.let { if (it is MathExpr.Listing) it.items else listOf(it) }.map { line -> (line as? MathExpr.Relation)?.takeIf { it.first == of.value && it.links.size == 1 && it.links[0].sign == Sign.EQUAL }?.links?.get(0)?.body ?: return if (steps.last().step == Step.NO_SOLUTION) steps else null }
            val name = of.vector
            var index = 0
            for (value in found) {
                val exact = by.of(value).number()
                val vectors = if (exact == null) irrational(of, value) else {
                    val rows = of.rows.mapIndexed { y, row -> row.mapIndexed { x, it -> if (x == y) it - exact else it } }
                    val turns = Elimination.turns(rows, rows.size)
                    steps += SolvedStep(Step.FOR_EIGENVALUE, if (turns.isEmpty()) table(rows) else similar(listOf(table(rows)) + turns.map { table(it.rows) }), MathExpr.Relation(of.value, listOf(Link(Sign.EQUAL, value))))
                    Elimination.solutions(rows.map { it + Rational.ZERO })!!.along.map { along -> column(Elimination.tidied(along).map(MathSolver::number)) }
                } ?: return null
                val letters = Elimination.free(vectors.size, emptyList())
                val all = sum(vectors.mapIndexed { i, it -> true to MathExpr.Product(listOf(Factor(Times.NOTHING, MathSolver.name(letters[i])), Factor(Times.NOTHING, it))) })
                val called = if (found.size == 1) name else MathExpr.Subscript(name, MathExpr.Number("${++index}"))
                steps += SolvedStep(Step.EIGENVECTOR, MathExpr.Relation(called, listOf(Link(Sign.EQUAL, all))), MathExpr.Relation(of.value, listOf(Link(Sign.EQUAL, value))))
            }
            return steps
        }

        private fun column(of: List<MathExpr>) = MathExpr.Matrix(of.map { listOf(it) })

        /** With two rows it can be read off the first: `(b; lambda - a)`. */
        private fun irrational(of: OwnVectors, value: MathExpr): List<MathExpr>? {
            if (of.rows.size != 2 || of.rows[0][1].isZero) return null
            return listOf(column(listOf(MathSolver.number(of.rows[0][1]), if (of.rows[0][0].isZero) value else simple(sum(listOf(true to value, false to MathSolver.number(of.rows[0][0])))))))
        }

        private fun letters(of: MathExpr) = when (val worth = meaning.of(of)) { is Worth.Grid -> worth.all.flatMap { it.vars }.toSet(); is Worth.One -> worth.calc.vars; is Worth.Unit -> throw Unclear() }
        private fun isEquation(of: MathExpr.Relation) = of.links[0].sign == Sign.EQUAL && letters(of.first!!) != letters(of.links[0].body)

        private fun add(step: Step, line: MathExpr) { if (!same(steps.last().line, line)) steps += SolvedStep(step, line); if (steps.size > MOST_STEPS) throw Unclear() }

        /** Goes on until nothing is left to be done, [show]ing each line. */
        private fun reduced(of: MathExpr, show: (MathExpr) -> MathExpr): MathExpr {
            var now = cleaned(put(of))
            if (!same(now, of)) add(Step.SUBSTITUTE_KNOWN, show(now))
            while (true) {
                val done = step(now) ?: return now
                steps += done.beside
                done.written?.takeIf { !same(it, done.result) }?.let { add(done.step, show(cleaned(it))) }
                now = cleaned(done.result)
                add(if (done.written == null || same(done.written, done.result)) done.step else Step.ADDED_UP, show(now))
            }
        }

        private fun value(of: MathExpr) {
            fun line(it: MathExpr) = MathExpr.Relation(null, listOf(Link(Sign.EQUAL, it)))
            val last = reduced(of, ::line)
            if (table(last) == null) MathSolver.solve(last, isUnitKnown)?.drop(1)?.forEach { add(it.step, it.line) }
        }

        private fun equation(of: MathExpr.Relation) {
            val left = reduced(of.first!!) { MathExpr.Relation(it, of.links) }
            val right = reduced(of.links[0].body) { MathExpr.Relation(left, listOf(Link(Sign.EQUAL, it))) }
            val (a, b) = table(left) to table(right)
            val equations = if (a == null && b == null) listOf(MathExpr.Relation(left, listOf(Link(Sign.EQUAL, right)))) else {
                if (a == null || b == null || a.all.size != b.all.size) throw Unclear()
                a.all.zip(b.all) { x, y -> MathExpr.Relation(x, listOf(Link(Sign.EQUAL, y))) }.filter { letters(it.first!!).isNotEmpty() || letters(it.links[0].body).isNotEmpty() }
            }
            if (equations.size > 1) add(Step.AS_EQUATIONS, MathExpr.Matrix(equations.map { listOf(it) }, MathExpr.Matrix.Kind.CASES)) else if (a != null) add(Step.AS_EQUATIONS, equations.single())
            (MathSolver.solve(equations, isUnitKnown) ?: return).drop(1).forEach { steps += it }
        }

        private fun put(of: MathExpr): MathExpr = MatrixMeaning.key(of)?.let { tables[it] } ?: of.rebuilt(::put)

        /** Brackets round what needs none, and `|A|` as one thing. */
        private fun cleaned(of: MathExpr): MathExpr {
            val expr = of.rebuilt(::cleaned)
            if (expr !is MathExpr.Group || expr.body is MathExpr.Listing) return expr
            val inside = table(expr.body) ?: return expr
            if (expr.open == Bracket.ROUND || expr.open == Bracket.SQUARE) return expr.body
            return if (expr.open == Bracket.BAR && !inside.isVector && !inside.isLoose) MathExpr.Matrix(inside.rows, MathExpr.Matrix.Kind.BAR) else expr
        }

        /** The first operation that can be done, inside before outside and left before right. */
        private fun step(of: MathExpr): Done? {
            if (table(of) != null || !of.has { meaning.mentions(it) || table(it) != null }) return null
            var found: Done? = null
            var place: MathExpr? = null
            for (part in of.parts) { found = step(part); if (found != null) { place = part; break } }
            if (found == null) return own(of)
            fun put(by: MathExpr): MathExpr {
                val part = if (of is MathExpr.Product || of is Sum || of is MathExpr.Power) bracketed(by) else by
                var isDone = false
                return of.rebuilt { if (it === place && !isDone) { isDone = true; part } else it }
            }
            return Done(found.step, found.written?.let(::put), put(found.result), found.beside)
        }

        private fun own(of: MathExpr): Done? = when (of) {
            is MathExpr.Power -> table(of.base)?.let { power(of, it) }
            is Sum -> added(of)
            is MathExpr.Product -> product(of)
            is MathExpr.Fraction -> table(of.over)?.let { it.written(it.rows.map { row -> row.map { entry -> simple(MathExpr.Fraction(entry, of.under)) } }) }?.let { Done(Step.EACH_TIMES, null, it) }
            is MathExpr.Group -> table(of.body)?.takeIf { it.isVector }?.let { vector ->
                val written = MathExpr.Root(sum(vector.all.map { true to MathExpr.Power(bracketed(it), MathExpr.Number("2")) }))
                Done(Step.LENGTH, null, written)
            }
            is MathExpr.Matrix -> if (of.kind == MathExpr.Matrix.Kind.BAR) determinant(of.rows)?.let { Done(if (of.rows.size > 2) Step.EXPAND else Step.DETERMINANT, null, it) } else null
            is MathExpr.FunctionCall -> if (of.name != "det" || of.power != null) null else of.argument?.let(::table)?.let { determinant(it.rows)?.let { value -> Done(if (it.height > 2) Step.EXPAND else Step.DETERMINANT, null, value) } }
            else -> null
        }

        private fun determinant(rows: List<List<MathExpr>>): MathExpr? = when {
            rows.size != rows[0].size -> throw SizesDoNotFit(null)
            rows.size == 1 -> rows[0][0]
            rows.size == 2 -> sum(listOf(true to times(rows[0][0], rows[1][1]), false to times(rows[0][1], rows[1][0])))
            rows.size > LARGEST -> null
            else -> rows[0].mapIndexedNotNull { x, it ->
                if (isZero(it)) null else (x % 2 == 0) to MathExpr.Product(listOf(Factor(Times.NOTHING, bracketed(it)), Factor(Times.DOT, MathExpr.Matrix(without(rows, x), MathExpr.Matrix.Kind.BAR))))
            }.let { if (it.isEmpty()) ZERO else sum(it) }
        }

        private fun power(of: MathExpr.Power, base: Table): Done? {
            if ((of.exponent as? MathExpr.Symbol)?.name == "T") return Done(Step.TRANSPOSE, null, base.written(base.turned().rows))
            val times = by.of(of.exponent).number()?.takeIf { it.isWhole }?.over?.toInt() ?: return null
            if (base.isVector) return if (times == 2) dot(base, base) else null
            if (times == -1) return inverse(of.base, base)
            if (times !in 2..LARGEST) return null
            return if (times == 2) rowsByColumns(base, base) else Done(Step.AS_PRODUCT, null, MathExpr.Product(List(times) { Factor(if (it == 0) Times.NOTHING else Times.DOT, of.base) }))
        }

        private fun inverse(written: MathExpr, of: Table): Done? {
            if (of.height != of.width || of.height > LARGEST) return null
            val worth = meaning.of(written) as Worth.Grid
            val by = Worth.determinant(worth.rows)
            val value = MathSolver.number(by.number() ?: return null)
            val bars = MathExpr.Matrix(of.rows, MathExpr.Matrix.Kind.BAR)
            val beside = SolvedStep(if (of.height > 2) Step.EXPAND else Step.DETERMINANT, MathExpr.Relation(bars, listOfNotNull(determinant(of.rows)?.let { Link(Sign.EQUAL, it) }, Link(Sign.EQUAL, value))))
            if (isZero(value)) throw NoInverse(listOf(beside, SolvedStep(Step.NO_INVERSE, MathExpr.Relation(bars, listOf(Link(Sign.EQUAL, ZERO))))))
            val turned = Table(Worth.adjugate(worth).rows.map { row -> row.map { MathSolver.number(it.number() ?: return null) } }, of.like)
            val scaled = MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Fraction(ONE, value)), Factor(Times.DOT, turned.written(turned.rows))))
            return Done(Step.INVERSE, null, scaled, listOf(beside))
        }

        /** The matrix that changes nothing, where something so many times it is meant: `λE`. */
        private fun unit(of: MathExpr, size: Int): Table? {
            val worth = meaning.of(of) as? Worth.Unit ?: return null
            val times = if (of is MathExpr.Product) MathExpr.Product(of.factors).factors.filter { !(it.body is MathExpr.Symbol && it.body.name == worth.name) }.map { it.body }.singleOrNull() ?: return null else ONE
            return Table(List(size) { y -> List(size) { x -> if (x == y) times else ZERO } }, MathExpr.Matrix(listOf(listOf(ZERO))))
        }

        private fun added(of: Sum): Done? {
            val given = of.terms.map { it.sign to table(it.body) }
            val first = given.mapNotNull { it.second }.let { all -> all.firstOrNull { !it.isLoose } ?: all.firstOrNull() } ?: return null
            val all = given.mapIndexed { i, (sign, it) -> (sign != Sum.Sign.MINUS) to (it ?: unit(of.terms[i].body, first.height) ?: return null) }
            if (all.size == 1) return if (all[0].first) null else Done(Step.EACH_TIMES, null, first.written(first.rows.map { row -> row.map { simple(sum(listOf(false to it))) } }))
            if (all.any { (_, it) -> it.height != first.height || it.width != first.width }) throw SizesDoNotFit(of)
            val rows = List(first.height) { y -> List(first.width) { x -> sum(all.filterIndexed { i, (_, it) -> given[i].second != null || !isZero(it.rows[y][x]) }.map { (isPlus, it) -> isPlus to it.rows[y][x] }) } }
            return Done(Step.EACH_ADDED, first.written(rows), first.written(rows.map { row -> row.map(::simple) }))
        }

        private fun product(of: MathExpr.Product): Done? {
            val factors = of.factors
            // `a · b × c`: which comes first is not for this app to say.
            for (i in 0 until factors.size - 1) {
                val (a, b) = table(factors[i].body) to table(factors[i + 1].body)
                val how = factors[i + 1].times
                val done = when {
                    a == null && b == null -> continue
                    a != null && b != null -> tables(a, how, b)
                    how == Times.DIVIDED || how == Times.COLON || how == Times.SLASH -> if (a == null) null else each(a) { simple(MathExpr.Fraction(it, factors[i + 1].body)) }
                    // The numbers before it first go together.
                    a == null -> { val (number, table) = factors[i].body to b!!; if (meaning.mentions(number)) null else each(table) { simple(times(number, it)) } }
                    else -> { val number = factors[i + 1].body; if (meaning.mentions(number)) null else each(a) { simple(times(number, it)) } }
                } ?: return null
                fun put(by: MathExpr): MathExpr = (factors.take(i) + Factor(factors[i].times, if (factors.size > 2) bracketed(by) else by) + factors.drop(i + 2)).let { it.singleOrNull()?.body ?: MathExpr.Product(it) }
                return Done(done.step, done.written?.let(::put), put(done.result))
            }
            return null
        }

        private fun each(of: Table, change: (MathExpr) -> MathExpr) = Done(Step.EACH_TIMES, null, of.written(of.rows.map { it.map(change) }))

        private fun tables(a: Table, how: Times, b: Table): Done? {
            val areAlike = a.isVector && b.isVector && a.all.size == b.all.size
            if (how == Times.CROSS && areAlike) {
                if (a.all.size != 3) throw SizesDoNotFit(null)
                val (u, v) = a.all to b.all
                val rows = List(3) { i -> ((i + 1) % 3 to (i + 2) % 3).let { (j, k) -> listOf(sum(listOf(true to times(u[j], v[k]), false to times(u[k], v[j])))) } }
                return Done(Step.CROSS, a.written(rows), a.written(rows.map { it.map(::simple) }))
            }
            if (how == Times.DOT && areAlike) return dot(a, b)
            return rowsByColumns(if (a.isLoose && a.width != b.height) a.turned() else a, b)
        }

        private fun dot(a: Table, b: Table) = Done(Step.DOT, null, sum(a.all.zip(b.all) { x, y -> true to times(x, y) }))

        private fun rowsByColumns(a: Table, b: Table): Done? {
            if (a.width != b.height) throw SizesDoNotFit(null)
            if (a.width > LARGEST + 1) return null
            val rows = a.rows.map { row -> List(b.width) { x -> sum(row.mapIndexed { i, it -> true to times(it, b.rows[i][x]) }) } }
            if (rows.size == 1 && rows[0].size == 1) return Done(Step.ROWS_BY_COLUMNS, null, rows[0][0])
            val like = if (b.width == 1) b else a
            return Done(Step.ROWS_BY_COLUMNS, like.written(rows), like.written(rows.map { row -> row.map(::simple) }))
        }

        /** As short as it goes. `2 - λ` is as good as `-λ + 2`. */
        private fun simple(of: MathExpr): MathExpr = shorter(of).let { if (by.of(of).vars.isNotEmpty() && MathPrinter.latex(it).length >= MathPrinter.latex(of).length) of else it }
        private fun shorter(of: MathExpr): MathExpr {
            val calc = by.of(of)
            calc.number()?.let { return MathSolver.number(it) }
            LinearSystem.parts(calc)?.let { (each, rest) -> if (each.size > 1) return Polynomial.sum(each.filterValues { !it.isZero }.map { (name, times) -> times.sign to Polynomial.times(if (times.sign < 0) -times else times, MathSolver.name(name)) } + (if (rest.isZero) emptyList() else listOf(rest.sign to MathSolver.number(if (rest.sign < 0) -rest else rest)))) }
            return (MathSolver.solve(of, isUnitKnown)?.lastOrNull { it.step == Step.SIMPLIFY || it.step == Step.RESULT }?.line as? MathExpr.Relation)?.links?.get(0)?.body ?: of
        }
    }
}
