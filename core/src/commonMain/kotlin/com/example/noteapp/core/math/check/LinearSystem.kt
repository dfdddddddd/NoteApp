package com.example.noteapp.core.math.check

/** Equations in which every unknown stands by itself, as often as there are unknowns. */
internal object LinearSystem {
    /** `a x + b y = c`. */
    class Row(val by: Map<String, Rational>, val value: Rational)

    fun row(equation: Statement.Compare): Row? = if (!equation.isEquation) null else try { equation.difference.linear()?.let { (by, rest) -> Row(by.filterValues { !it.isZero }, -rest) } } catch (_: ArithmeticException) { null }

    /** How much there is of each letter, and what is left. */
    fun parts(of: Calc): Pair<Map<String, Rational>, Rational>? = of.linear()

    private fun Calc.linear(): Pair<Map<String, Rational>, Rational>? = when (this) {
        is Calc.Num -> emptyMap<String, Rational>() to value
        is Calc.Var -> mapOf(name to Rational.ONE) to Rational.ZERO
        is Calc.Add -> terms.fold(emptyMap<String, Rational>() to Rational.ZERO as Rational) { (by, rest), term ->
            val (more, other) = term.linear() ?: return null
            (by.keys + more.keys).associateWith { (by[it] ?: Rational.ZERO) + (more[it] ?: Rational.ZERO) } to rest + other
        }
        is Calc.Mul -> (a.number()?.let { it to b } ?: b.number()?.let { it to a })?.let { (times, what) -> what.linear()?.times(times) }
        is Calc.Div -> b.number()?.takeIf { !it.isZero }?.let { a.linear()?.times(it.inverse()) }
        else -> number()?.let { emptyMap<String, Rational>() to it }
    }
    private fun Pair<Map<String, Rational>, Rational>.times(by: Rational) = first.mapValues { it.value * by } to second * by

    /** The one solution, or null when there is none, more than one, or it cannot be told. */
    fun solution(of: List<Statement.Compare>): Map<String, Rational>? {
        if (of.size < 2) return null
        val rows = of.map { row(it) ?: return null }.toMutableList()
        val names = rows.flatMap { it.by.keys }.distinct()
        if (rows.size < names.size) return null
        return try { solved(rows, names) } catch (_: ArithmeticException) { null }
    }

    private fun solved(all: List<Row>, names: List<String>): Map<String, Rational>? {
        var rows = all
        val done = ArrayList<Pair<String, Row>>()
        for (name in names) {
            val pivot = rows.firstOrNull { name in it.by } ?: return null
            rows = rows.filter { it !== pivot }.map { without(name, it, pivot) }
            done += name to pivot
        }
        if (rows.any { !it.value.isZero }) return null
        val known = HashMap<String, Rational>()
        for ((name, row) in done.reversed()) known[name] = (row.by - name).entries.fold(row.value) { sum, (other, by) -> sum - by * known.getValue(other) } / row.by.getValue(name)
        return names.associateWith { known.getValue(it) }
    }

    /** [row] less as much of [pivot] as rids it of [name]. */
    fun without(name: String, row: Row, pivot: Row): Row {
        val times = (row.by[name] ?: return row) / pivot.by.getValue(name)
        return Row((row.by.keys + pivot.by.keys - name).associateWith { (row.by[it] ?: Rational.ZERO) - times * (pivot.by[it] ?: Rational.ZERO) }.filterValues { !it.isZero }, row.value - times * pivot.value)
    }
}
