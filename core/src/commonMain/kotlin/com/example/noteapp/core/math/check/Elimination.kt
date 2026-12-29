package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter

/** Rows of numbers, and what can be made of them by adding one to another. */
internal object Elimination {
    /** The rows as they are after [step]. */
    class Turn(val step: Step, val rows: List<List<Rational>>)

    /** `x = from + t · along[0] + ...` */
    class Solutions(val from: List<Rational>, val along: List<List<Rational>>)

    /** Zeros below the first number of each row, one column after the other. No fractions come in where there were none. */
    fun turns(rows: List<List<Rational>>, columns: Int): List<Turn> {
        val turns = ArrayList<Turn>()
        var now = rows
        var top = 0
        for (x in 0 until columns) {
            val at = (top until now.size).firstOrNull { !now[it][x].isZero } ?: continue
            if (at != top) { now = now.toMutableList().also { it[top] = now[at]; it[at] = now[top] }; turns += Turn(Step.SWAP_ROWS, now) }
            val pivot = now[top]
            if ((top + 1 until now.size).any { !now[it][x].isZero }) {
                now = now.mapIndexed { y, row -> if (y <= top || row[x].isZero) row else less(row, pivot, x) }
                turns += Turn(Step.SUBTRACT_ROWS, now)
            }
            top++
        }
        return turns
    }

    /** So much of [row] less so much of [pivot] that nothing is left at [x]. */
    private fun less(row: List<Rational>, pivot: List<Rational>, x: Int): List<Rational> {
        val by = row[x] / pivot[x]
        val times = Rational.of(by.under)
        val made = row.zip(pivot) { a, b -> (a - by * b) * times }
        val shared = if (made.any { !it.isWhole }) 1L else made.fold(0L) { all, it -> Rational.common(all, it.over) }
        return if (by.isWhole || shared < 2) made else made.map { it / Rational.of(shared) }
    }

    /** With a 1 at the head of each row and zeros above it as well, and in which columns those are. */
    fun reduced(rows: List<List<Rational>>): Pair<List<List<Rational>>, List<Int>> {
        var now = rows
        val heads = ArrayList<Int>()
        for (x in rows.firstOrNull()?.indices ?: IntRange.EMPTY) {
            val top = heads.size
            val pivot = now.drop(top).firstOrNull { !it[x].isZero } ?: continue
            val head = pivot.map { it / pivot[x] }
            now = now.filter { it !== pivot }.toMutableList().also { it.add(top, head) }.map { row -> if (row === head || row[x].isZero) row else row.zip(head) { a, b -> a - row[x] * b } }
            heads += x
        }
        return now.take(heads.size) to heads
    }

    fun rank(rows: List<List<Rational>>): Int = reduced(rows).second.size

    /** Whether each can be made of the other. */
    fun isSame(a: List<List<Rational>>, b: List<List<Rational>>) = a[0].size == b[0].size && reduced(a).first == reduced(b).first

    /** Whether [row] is made of [rows]. */
    fun follows(row: List<Rational>, rows: List<List<Rational>>) = rank(rows + listOf(row)) == rank(rows)

    /** Of equations whose last column is what stands behind the sign. Null where there are none. */
    fun solutions(rows: List<List<Rational>>): Solutions? {
        val (made, heads) = reduced(rows)
        val size = rows[0].size - 1
        if (size in heads) return null
        val free = (0 until size) - heads.toSet()
        fun point(value: (List<Rational>) -> Rational, own: Int?) = List(size) { x -> heads.indexOf(x).let { if (it >= 0) value(made[it]) else if (x == own) Rational.ONE else Rational.ZERO } }
        return Solutions(point({ it[size] }, null), free.map { x -> point({ -it[x] }, x) })
    }

    /** The one without fractions, and with the first number positive. */
    fun tidied(direction: List<Rational>): List<Rational> {
        val under = direction.fold(1L) { all, it -> Rational.product(all / Rational.common(all, it.under), it.under) }
        val shared = direction.fold(0L) { all, it -> Rational.common(all, (it * Rational.of(under)).over) }.coerceAtLeast(1)
        return direction.map { it * Rational.of(under, shared) }.let { all -> if ((all.firstOrNull { !it.isZero }?.sign ?: 1) < 0) all.map { -it } else all }
    }

    fun numbers(table: Worth.Grid): List<List<Rational>>? = table.rows.map { row -> row.map { it.number() ?: return null } }
    fun written(rows: List<List<Rational>>, like: MathExpr.Matrix): MathExpr.Matrix = MathExpr.Matrix(rows.map { row -> row.map(MathSolver::number) }, like.kind, like.bar)

    // ---------------------------------------------------------------------- solving

    /** What the columns stand for: the letters that are written near them, or else x, y and z. */
    fun names(columns: Int, letters: Collection<String>): List<String> {
        val all = letters.distinct().sorted()
        if (all.size == columns) return all
        val indexed = List(columns) { "x_{${it + 1}}" }
        return if (columns <= 3 && all.none { it in indexed }) listOf("x", "y", "z").take(columns) else indexed
    }

    /** Letters for what may be any number. */
    fun free(count: Int, taken: Collection<String>): List<String> = listOf("t", "s", "r", "u", "v", "w", "k", "m").filter { it !in taken }.take(count).also { if (it.size < count) throw Unclear() }

    private fun name(of: String) = MathSolver.name(of)
    private fun equal(a: MathExpr, b: MathExpr) = MathExpr.Relation(a, listOf(Link(Sign.EQUAL, b)))

    /** `2x - y`, or `3 + 2t` with a number before it. */
    fun sum(numbers: List<Rational>, names: List<String>, first: Rational = Rational.ZERO): MathExpr = Polynomial.sum(
        listOfNotNull(first.takeIf { !it.isZero }?.let { it.sign to it.written() }) + numbers.zip(names).filter { !it.first.isZero }.map { (by, name) -> by.sign to Polynomial.times(if (by.sign < 0) -by else by, name(name)) })

    fun equation(row: List<Rational>, names: List<String>): MathExpr = equal(sum(row.dropLast(1), names), MathSolver.number(row.last()))

    /** Equations as a table, solved row by row from the last one up. */
    fun solve(table: MathExpr.Matrix, rows: List<List<Rational>>, names: List<String>): List<SolvedStep> {
        val steps = ArrayList<SolvedStep>()
        val turns = turns(rows, names.size)
        for (turn in turns) steps += SolvedStep(turn.step, MathExpr.Relation(null, listOf(Link(Sign.SIMILAR, written(turn.rows, table)))))
        val left = (turns.lastOrNull()?.rows ?: rows).filter { row -> row.any { !it.isZero } }
        left.firstOrNull { row -> row.dropLast(1).all { it.isZero } }?.let { return steps + SolvedStep(Step.NO_SOLUTION, equal(MathExpr.Number("0"), MathSolver.number(it.last()))) }
        if (left.isEmpty()) return steps + SolvedStep(Step.ALWAYS, equal(MathExpr.Number("0"), MathExpr.Number("0")))
        steps += SolvedStep(Step.AS_EQUATIONS, left.map { equation(it, names) }.let { it.singleOrNull() ?: MathExpr.Matrix(it.map { one -> listOf(one) }, MathExpr.Matrix.Kind.CASES) })
        return steps + result(solutions(rows)!!, names)
    }

    /** `z = t`, and all letters by way of it. */
    fun result(found: Solutions, names: List<String>): List<SolvedStep> {
        val free = free(found.along.size, names)
        val steps = found.along.mapIndexedNotNull { i, along ->
            // The letter that is this one alone.
            names.indices.lastOrNull { x -> along[x] == Rational.ONE && found.from[x].isZero && found.along.withIndex().all { (j, it) -> j == i || it[x].isZero } }?.let { SolvedStep(Step.PARAMETER, equal(name(names[it]), name(free[i]))) }
        }
        val all = names.indices.map { x -> equal(name(names[x]), if (found.along.all { it[x].isZero }) MathSolver.number(found.from[x]) else sum(found.along.map { it[x] }, free, found.from[x])) }
        return steps + (if (found.along.isEmpty()) all.reversed().map { SolvedStep(Step.SUBSTITUTE_BACK_ROWS, it) } else emptyList()) + SolvedStep(Step.RESULT, MathSolver.list(all))
    }

    /** Several equations that have no solution, or more than one. Null for others. */
    fun system(given: MathExpr, equations: List<Statement.Compare>): List<SolvedStep>? {
        val rows = equations.map { LinearSystem.row(it) ?: return null }
        val names = equations.flatMap { it.vars }.distinct().sorted()
        if (names.size < 2 || rows.size < 2) return null
        val numbers = rows.map { row -> names.map { row.by[it] ?: Rational.ZERO } + row.value }
        val table = written(numbers, MathExpr.Matrix(listOf(listOf(MathExpr.Number("0"), MathExpr.Number("0"))), bar = names.size.coerceAtMost(1))).let { MathExpr.Matrix(it.rows, it.kind, names.size) }
        return listOf(SolvedStep(Step.GIVEN, given), SolvedStep(Step.AS_TABLE, table)) + solve(table, numbers, names)
    }
}

/**
 * Equations written as a table with a bar in it, `(1 2 | 3)`, and the lines that come of it: a table made by adding rows to one
 * another, an equation that one of them stands for, the solution, also with a letter that may be any number.
 */
internal class RowsWorking(private val lines: List<MathExpr?>, private val meaning: Meaning) {
    private val tables = MatrixMeaning(meaning)
    private var names = emptyList<String>()
    /** The first ones, all that was chosen since among them. Behind the letters come those that may be any number. */
    private var all: List<List<Rational>>? = null
    private var chosen = emptyList<String>()
    private var last: List<List<Rational>>? = null
    private var at = 0

    val hasBegun: Boolean get() = all != null
    fun forget() { all = null; last = null; chosen = emptyList() }

    /** Null for a line that has nothing to do with it. */
    fun next(at: Int, line: MathExpr, system: List<Statement.Compare>): LineCheck? {
        val relation = line as? MathExpr.Relation
        val parts = if (relation == null) listOf(line) else (listOfNotNull(relation.first) + relation.links.map { it.body })
        if (parts.all { it is MathExpr.Matrix && it.bar != null } && relation?.links.orEmpty().all { it.sign == Sign.SIMILAR }) return tables(at, parts.map { it as MathExpr.Matrix }, relation != null && relation.first == null, system)
        // Between the tables, the bar may be forgotten.
        if (all == null) return null
        // `x_1 = t, x_2 = 3` is one solution and not two of an x.
        val says = if (line is MathExpr.Listing) Statement.AllOf(line.items.map { Statement.of(it, meaning) }) else Statement.of(line, meaning)
        return equations(at, says)
    }

    private fun tables(at: Int, parts: List<MathExpr.Matrix>, goesOn: Boolean, system: List<Statement.Compare>): LineCheck {
        val numbers = parts.map { part -> Elimination.numbers(Worth.Grid(part.rows.map { row -> row.map { meaning.of(it) } })) ?: throw Unclear() }
        val above = last
        val from = this.at
        this.at = at
        last = numbers.last()
        fun wrong(i: Int, above: Int? = null) = LineCheck(Verdict.WRONG, part = parts[i], above = above)
        val inside = numbers.zipWithNext().indexOfFirst { (a, b) -> !Elimination.isSame(a, b) }
        // What follows from a wrong one is right.
        if (above != null && !Elimination.isSame(above, numbers.last())) { all = numbers.last(); chosen = emptyList() }
        if (above != null) return if (!Elimination.isSame(above, numbers[0])) wrong(0, from) else if (inside >= 0) wrong(inside + 1) else LineCheck(Verdict.RIGHT, above = from)
        val columns = numbers[0][0].size - 1
        if (parts[0].bar != columns) throw Unclear()
        val said = system.flatMap { it.vars }.distinct().sorted()
        val later = lines.drop(at + 1).filterNotNull().filter { it !is MathExpr.Matrix || it.kind == MathExpr.Matrix.Kind.CASES }.flatMap { try { Statement.of(it, meaning).vars } catch (_: Unclear) { emptySet() } catch (_: ArithmeticException) { emptySet() } }
        names = if (said.size == columns) said else Elimination.names(columns, later)
        all = numbers[0]
        chosen = emptyList()
        if (inside >= 0) return wrong(inside + 1)
        if (said.size != columns) return LineCheck(if (numbers.size > 1) Verdict.RIGHT else Verdict.START)
        val rows = system.map { LinearSystem.row(it) ?: throw Unclear() }.map { row -> names.map { row.by[it] ?: Rational.ZERO } + row.value }
        return if (Elimination.isSame(rows, numbers[0])) LineCheck(Verdict.RIGHT) else wrong(0)
    }

    private fun equations(at: Int, says: Statement): LineCheck? {
        val equations = (if (says is Statement.AllOf) says.of else listOf(says)).map { it as? Statement.Compare ?: throw Unclear() }
        if (equations.any { !it.isEquation && !(it.links.size == 1 && it.first != null && it.links[0].first == Sign.ABOUT) }) throw Unclear()
        val before = all!!
        val solutions = Elimination.solutions(before)
        val above = this.at
        fun told(verdict: Verdict) = LineCheck(verdict, above = above)
        if (says.vars.isEmpty()) return told(if (equations.all { it.holds(emptyMap()) } || solutions == null) Verdict.RIGHT else Verdict.WRONG)
        if (solutions == null) throw Unclear()
        if (names.none { it in says.vars }) return null
        val more = says.vars - names.toSet() - chosen.toSet()
        val letters = names + chosen + more
        val rows = equations.map { LinearSystem.row(it) }
        if (null in rows) {
            // `x = 0.33`
            if (solutions.along.isNotEmpty() || more.isNotEmpty()) throw Unclear()
            return told(if (says.holds(names.zip(solutions.from) { name, it -> name to Measured(it.toDouble(), 1e-15) }.toMap())) Verdict.RIGHT else Verdict.WRONG)
        }
        val numbers = rows.map { row -> letters.map { row!!.by[it] ?: Rational.ZERO } + row!!.value }
        fun wide(row: List<Rational>) = row.dropLast(1) + more.map { Rational.ZERO } + row.last()
        val known = before.map(::wide)
        if (more.isEmpty()) {
            if (numbers.all { Elimination.follows(it, known) }) return told(Verdict.RIGHT)
            if (chosen.isEmpty() && solutions.along.isEmpty()) {
                val point = names.zip(solutions.from) { name, it -> name to Measured(it.toDouble(), 1e-15) }.toMap()
                if (says.holds(point)) return told(Verdict.RIGHT)
            }
            // One of the many solutions.
            return told(if (Elimination.solutions(known + numbers) != null && equations.size == names.size) Verdict.LOST else Verdict.WRONG)
        }
        // New letters are chosen, and must leave everything open that was.
        val both = known + numbers
        val open = names.size - Elimination.rank(before.map { row -> row.take(names.size) })
        val isAll = equations.size == names.size
        val found = Elimination.solutions(both) ?: return told(Verdict.WRONG)
        // Any number for the letter has to do.
        val letter = letters.size - more.size
        if (Elimination.rank(found.along.map { it.drop(letter) }.ifEmpty { listOf(List(more.size) { Rational.ZERO }) }) < more.size) return told(Verdict.WRONG)
        if (isAll && chosen.isEmpty() && Elimination.rank(found.along.map { it.take(names.size) }) < open) return told(Verdict.LOST)
        all = both
        chosen = chosen + more
        return told(if (isAll) Verdict.RIGHT else Verdict.START)
    }
}
