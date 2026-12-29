package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter

/** Tables that cannot be added, multiplied or compared, for their sizes do not fit. [part] is what was to be done to them. */
internal class SizesDoNotFit(val part: MathExpr?) : Exception()

/** What a part of a line is worth: one number, or a table of them. */
internal sealed class Worth {
    /** [ofDot] for `a · b`, which is no vector to go on with `× c`. */
    class One(val calc: Calc, val ofDot: Boolean = false) : Worth()

    /** A matrix, or a vector as one of a single column. [isLoose] for `(1, 2, 3)`, which may as well be a row. */
    class Grid(val rows: List<List<Calc>>, val isLoose: Boolean = false) : Worth() {
        val height get() = rows.size
        val width get() = rows[0].size
        val isVector get() = height == 1 || width == 1
        val isSquare get() = height == width
        val all get() = rows.flatten()
        fun turned() = Grid(List(width) { x -> List(height) { y -> rows[y][x] } })
        fun mapped(change: (Calc) -> Calc) = Grid(rows.map { row -> row.map { tidy(change(it)) } }, isLoose)
        /** The same lying the way [other] does, or null when they are of different sizes. */
        fun like(other: Grid): Grid? = if (height == other.height && width == other.width) this else if ((isLoose || other.isLoose) && isVector && height == other.width && width == other.height) turned() else null
    }

    /** So many times the matrix that changes nothing, of whatever size is needed: `λE`. */
    class Unit(val times: Calc, val name: String) : Worth()

    companion object {
        fun tidy(of: Calc): Calc = if (of is Calc.Num) of else of.number()?.let { Calc.Num(it) } ?: of
        private fun sum(of: List<Calc>) = tidy(Calc.sum(of))

        fun dot(a: Grid, b: Grid): Calc = sum(a.all.zip(b.all) { x, y -> Calc.times(x, y) })
        fun cross(a: Grid, b: Grid): Grid {
            val (u, v) = a.all to b.all
            return Grid(List(3) { i -> ((i + 1) % 3 to (i + 2) % 3).let { (j, k) -> listOf(tidy(Calc.difference(Calc.times(u[j], v[k]), Calc.times(u[k], v[j])))) } }, a.isLoose || b.isLoose)
        }
        fun product(a: Grid, b: Grid): Grid? = if (a.width != b.height) null else Grid(a.rows.map { row -> List(b.width) { x -> sum(row.mapIndexed { i, it -> Calc.times(it, b.rows[i][x]) }) } }, b.isLoose && b.width == 1)

        /** Without row [y] and column [x]. */
        fun <T> without(rows: List<List<T>>, y: Int, x: Int) = rows.filterIndexed { i, _ -> i != y }.map { row -> row.filterIndexed { i, _ -> i != x } }
        fun determinant(rows: List<List<Calc>>): Calc = if (rows.size == 1) rows[0][0] else
            sum(rows[0].mapIndexed { x, it -> if (it is Calc.Num && it.value.isZero) it else Calc.times(it, determinant(without(rows, 0, x))).let { part -> if (x % 2 == 0) part else Calc.negative(part) } })
        /** The inverse, but for the determinant everything is to be divided by. */
        fun adjugate(of: Grid): Grid = if (of.height == 1) Grid(listOf(listOf(Calc.ONE))) else
            Grid(List(of.height) { y -> List(of.width) { x -> determinant(without(of.rows, x, y)).let { if ((x + y) % 2 == 0) it else tidy(Calc.negative(it)) } } })
    }
}

/** From what is written to what it is worth, where there are matrices and vectors in it. */
internal class MatrixMeaning(private val by: Meaning) {
    /** What letters stand for, by how they are written. */
    val known = HashMap<String, Worth.Grid>()

    /** Whether there is something in it that is no single number. */
    fun mentions(expr: MathExpr): Boolean = expr is MathExpr.Matrix && expr.kind != MathExpr.Matrix.Kind.CASES || isArrow(expr) || areVectors(expr) || expr is MathExpr.Binomial || key(expr) in known ||
        expr is MathExpr.FunctionCall && expr.name in OF_TABLES || expr !is MathExpr.Subscript && expr.parts.any(::mentions)

    /** `h(A)` in Czech books and `rank A` elsewhere. An h that was given a meaning is something else. */
    fun rankOf(expr: MathExpr): MathExpr? = when {
        expr is MathExpr.FunctionCall && expr.name == "rank" && expr.power == null -> expr.argument
        expr is MathExpr.Product && expr.factors.size == 2 && expr.factors[0].body == MathExpr.Symbol("h") && expr.factors[1].times == Times.NOTHING && "h" !in known ->
            (expr.factors[1].body as? MathExpr.Group)?.takeIf { it.open == Bracket.ROUND && (key(it.body) in known || it.body is MathExpr.Matrix) }?.body
        else -> null
    }

    fun one(expr: MathExpr): Calc = calc(of(expr)) ?: throw SizesDoNotFit(expr)

    private fun calc(of: Worth): Calc? = when (of) {
        is Worth.One -> of.calc
        // Then it was a letter like any other.
        is Worth.Unit -> Calc.times(of.times, Calc.Var(of.name))
        is Worth.Grid -> if (of.height == 1 && of.width == 1) of.rows[0][0] else null
    }

    fun of(expr: MathExpr): Worth {
        key(expr)?.let { key -> known[key]?.let { return it } }
        rankOf(expr)?.let { table -> return Worth.One(Calc.Num(Rational.of(Elimination.rank(Elimination.numbers(of(table) as? Worth.Grid ?: throw Unclear()) ?: throw Unclear()).toLong()))) }
        return when (expr) {
            is MathExpr.Matrix -> when (expr.kind) {
                MathExpr.Matrix.Kind.CASES, MathExpr.Matrix.Kind.DOUBLE_BAR -> throw Unclear()
                else -> Worth.Grid(expr.rows.map { row -> row.map { Worth.tidy(one(it)) } }).let { if (expr.kind == MathExpr.Matrix.Kind.BAR) determinant(it, expr) else it }
            }
            // Nothing in the writing tells "4 over 2" from a vector, but beside vectors it is one.
            is MathExpr.Binomial -> Worth.Grid(listOf(listOf(one(expr.over)), listOf(one(expr.under))))
            is MathExpr.Accent -> throw Unclear()
            is MathExpr.Symbol -> if (expr.name in UNITS && expr.style == MathExpr.Symbol.Style.PLAIN) Worth.Unit(Calc.ONE, expr.name) else plain(expr)
            is MathExpr.Group -> group(expr)
            is Sum -> sum(expr)
            is MathExpr.Product -> product(expr)
            is MathExpr.Fraction -> when (val over = of(expr.over)) {
                is Worth.Grid -> one(expr.under).let { under -> over.mapped { Calc.Div(it, under) } }
                else -> plain(expr)
            }
            is MathExpr.Power -> power(expr)
            is MathExpr.FunctionCall -> if (expr.name != "det") plain(expr) else (of(expr.argument ?: throw Unclear()) as? Worth.Grid ?: throw Unclear()).let { determinant(it, expr) }.let { value ->
                if (expr.power == null) value else Worth.One(Calc.Pow((value as Worth.One).calc, one(expr.power)))
            }
            else -> plain(expr)
        }
    }

    /** One number, with vectors at most in parts of it that are numbers themselves: `sqrt(a · a)`. */
    private fun plain(expr: MathExpr): Worth {
        val held = HashMap<String, Calc>()
        val written = expr.rebuilt { part ->
            if (!mentions(part)) part else MathExpr.Subscript(MathExpr.Symbol("W"), MathExpr.Number("90${held.size}")).also { held[MathPrinter.latex(it)] = one(part) }
        }
        val calc = by.of(written)
        return Worth.One(if (held.isEmpty()) calc else calc.replaced { held[it.name] })
    }

    private fun determinant(of: Worth.Grid, expr: MathExpr): Worth {
        if (!of.isSquare) throw SizesDoNotFit(expr)
        if (of.height > MOST) throw Unclear()
        return Worth.One(Worth.determinant(of.rows))
    }

    private fun length(of: Worth.Grid): Worth = Worth.One(Calc.Root(Worth.dot(of, of), 2))

    private fun group(expr: MathExpr.Group): Worth {
        val list = expr.body as? MathExpr.Listing
        if (list != null) {
            if (expr.open != expr.close || expr.open != Bracket.ROUND && expr.open != Bracket.SQUARE && expr.open != Bracket.ANGLE) throw Unclear()
            return Worth.Grid(list.items.map { listOf(Worth.tidy(one(it))) }, isLoose = true)
        }
        if (!mentions(expr.body) && !hasUnit(expr.body) && !(expr.open == Bracket.BAR && isList(expr.body))) return plain(expr)
        val body = of(expr.body)
        return when {
            expr.open != expr.close -> throw Unclear()
            expr.open == Bracket.ROUND || expr.open == Bracket.SQUARE || expr.open == Bracket.CURLY -> if (body is Worth.One) Worth.One(body.calc) else body
            expr.open == Bracket.BAR || expr.open == Bracket.DOUBLE_BAR -> when {
                body !is Worth.Grid -> plain(expr)
                body.isVector && body.height != body.width -> length(body)
                expr.open == Bracket.BAR -> determinant(body, expr)
                else -> throw Unclear()
            }
            else -> throw Unclear()
        }
    }

    private fun hasUnit(expr: MathExpr): Boolean = expr is MathExpr.Symbol && expr.name in UNITS || expr.parts.any(::hasUnit)

    private fun sum(expr: Sum): Worth {
        val all = expr.terms.map { it.sign to of(it.body) }
        val grids = all.mapNotNull { it.second as? Worth.Grid }
        if (grids.isEmpty()) return if (expr.terms.size == 1 && all[0].second is Worth.Unit) (all[0].second as Worth.Unit).let { Worth.Unit(if (all[0].first == Sum.Sign.MINUS) Calc.negative(it.times) else it.times, it.name) } else plain(expr)
        val first = grids.firstOrNull { !it.isLoose } ?: grids[0]
        val signed = all.map { (sign, value) ->
            val grid = when (value) {
                is Worth.Grid -> value.like(first)
                is Worth.Unit -> if (first.isSquare) Worth.Grid(List(first.height) { y -> List(first.width) { x -> if (x == y) value.times else Calc.NOTHING } }) else null
                is Worth.One -> null
            } ?: throw SizesDoNotFit(expr)
            when (sign) { null, Sum.Sign.PLUS -> grid; Sum.Sign.MINUS -> grid.mapped(Calc::negative); else -> throw Unclear() }
        }
        return Worth.Grid(first.rows.indices.map { y -> first.rows[0].indices.map { x -> Worth.tidy(Calc.sum(signed.map { it.rows[y][x] })) } }, signed.all { it.isLoose })
    }

    private fun product(expr: MathExpr.Product): Worth {
        val all = expr.factors.map { it.times to of(it.body) }
        if (all.all { it.second is Worth.One }) return plain(expr)
        return all.drop(1).fold(all[0].second) { before, (times, next) -> times(before, times, next, expr) }
    }

    fun times(a: Worth, times: Times, b: Worth, expr: MathExpr?): Worth {
        if (times != Times.NOTHING && times != Times.DOT && times != Times.CROSS && times != Times.STAR) {
            val by = calc(b) ?: throw Unclear()
            return when (a) { is Worth.Grid -> a.mapped { Calc.Div(it, by) }; is Worth.Unit -> Worth.Unit(Calc.Div(a.times, by), a.name); is Worth.One -> Worth.One(Calc.Div(a.calc, by)) }
        }
        if (times == Times.CROSS && a is Worth.One && a.ofDot) throw Unclear()
        if (a is Worth.Grid && b is Worth.Grid) return grids(a, times, b, expr)
        return when {
            a is Worth.Unit && b is Worth.Unit -> Worth.Unit(Calc.times(a.times, b.times), a.name)
            a is Worth.Unit -> if (b is Worth.Grid) b.mapped { Calc.times(a.times, it) } else Worth.Unit(Calc.times(a.times, calc(b)!!), a.name)
            b is Worth.Unit -> times(b, Times.NOTHING, a, expr)
            a is Worth.Grid -> calc(b)!!.let { by -> a.mapped { Calc.times(by, it) } }
            b is Worth.Grid -> calc(a)!!.let { by -> b.mapped { Calc.times(by, it) } }
            else -> Worth.One(Calc.times(calc(a)!!, calc(b)!!))
        }
    }

    private fun grids(a: Worth.Grid, times: Times, b: Worth.Grid, expr: MathExpr?): Worth {
        val areAlike = a.isVector && b.isVector && b.like(a) != null
        if (times == Times.CROSS && a.isVector && b.isVector && a.width != b.height) return if (areAlike && a.all.size == 3) Worth.cross(a, b) else throw SizesDoNotFit(expr)
        if (times == Times.DOT && areAlike && a.all.size > 1) return Worth.One(Worth.dot(a, b), ofDot = true)
        // A row by a column is a number, whether a point stands between them or not.
        val left = if (a.isLoose && a.width != b.height) a.turned() else a
        val right = if (b.isLoose && left.width != b.height) b.turned() else b
        val made = Worth.product(left, right) ?: throw SizesDoNotFit(expr)
        return if (made.height == 1 && made.width == 1) Worth.One(made.rows[0][0], ofDot = true) else made
    }

    private fun power(expr: MathExpr.Power): Worth {
        val base = of(expr.base) as? Worth.Grid ?: return plain(expr)
        if ((expr.exponent as? MathExpr.Symbol)?.name == "T") return base.turned()
        val times = by.of(expr.exponent).number()?.takeIf { it.isWhole }?.over ?: throw Unclear()
        if (base.isVector && !base.isSquare) return if (times == 2L) Worth.One(Worth.dot(base, base)) else throw SizesDoNotFit(expr)
        if (!base.isSquare) throw SizesDoNotFit(expr)
        if (times == -1L) {
            val by = (determinant(base, expr) as Worth.One).calc
            // There is none.
            if (by.number()?.isZero == true) throw Unclear()
            return Worth.adjugate(base).mapped { Calc.Div(it, by) }
        }
        if (times !in 1..MOST_TIMES) throw Unclear()
        return (1 until times).fold(base) { all, _ -> Worth.product(all, base)!! }
    }

    companion object {
        private const val MOST = 5
        private const val MOST_TIMES = 12L
        /** What stands for the matrix that changes nothing, in Czech and German books and in English ones. */
        private val UNITS = setOf("E", "I")
        private val OF_TABLES = setOf("det", "rank")

        fun isArrow(expr: MathExpr) = expr is MathExpr.Accent && (expr.kind == MathExpr.Accent.Kind.VECTOR || expr.kind == MathExpr.Accent.Kind.LONG_ARROW)

        /** How a name is written, or null for what is none. */
        fun key(expr: MathExpr): String? = if (expr is MathExpr.Symbol || expr is MathExpr.Subscript && (expr.base is MathExpr.Symbol || isArrow(expr.base)) || isArrow(expr)) MathPrinter.latex(expr) else null

        private fun isList(it: MathExpr) = it is MathExpr.Group && it.open == Bracket.ROUND && it.close == Bracket.ROUND && it.body is MathExpr.Listing

        /** `(1, 2, 3) · (4, 5, 6)`: a list in brackets is no number to be multiplied, and hardly a pair of intervals. */
        private fun areVectors(expr: MathExpr): Boolean {
            fun isVector(it: MathExpr) = isList(it) || it is MathExpr.Product && it.factors.any { factor -> isList(factor.body) }
            if (expr is MathExpr.Group && expr.open == Bracket.BAR && isList(expr.body)) return true
            return expr is MathExpr.Product && expr.factors.count { isList(it.body) } > 1 || expr is Sum && expr.terms.count { isVector(it.body) } > 1 && expr.terms.all { it.sign == null || it.sign == Sum.Sign.PLUS || it.sign == Sum.Sign.MINUS }
        }

        /** Something in it can only be of matrices or vectors. */
        fun isAbout(expr: MathExpr): Boolean = expr is MathExpr.Matrix && expr.kind != MathExpr.Matrix.Kind.CASES || isArrow(expr) || areVectors(expr) || expr is MathExpr.FunctionCall && expr.name in OF_TABLES || expr.parts.any(::isAbout)
    }
}

/**
 * The lines of a working that are about matrices and vectors. A line gives a letter its meaning, `A = (...)`, works something out,
 * `A B = (...)`, or is an equation for what stands in the table.
 */
internal class Matrices(
    private val by: Meaning,
    /** Finds what went wrong between two numbers. */
    private val slip: (left: MathExpr?, a: Calc, sign: Sign, right: MathExpr) -> LineCheck,
) {
    sealed class Found {
        class Check(val check: LineCheck) : Found()
        /** Equations for numbers, to be gone on with like any other. [check] is set where there is something to be said of the line already. */
        class Says(val says: Statement, val check: LineCheck?) : Found()
    }

    private class Thread(val at: Int, val expr: MathExpr, val worth: Worth)

    private val meaning = MatrixMeaning(by)
    private var thread: Thread? = null

    fun know(points: Map<String, Worth.Grid>) { meaning.known += points }

    /** Null for a line that has nothing to do with matrices. */
    fun next(at: Int, expr: MathExpr): Found? = try { found(at, expr) } catch (wrong: SizesDoNotFit) {
        thread = null
        Found.Check(LineCheck(Verdict.WRONG, Slip.SIZES, wrong.part))
    }

    /** A matrix whose vectors are looked for that it only makes longer or shorter, and what they are called. */
    private var own: OwnVectors? = null

    private fun found(at: Int, expr: MathExpr): Found? {
        OwnVectors.of(expr, meaning)?.let { own = it; thread = null; return Found.Check(LineCheck(Verdict.START)) }
        if (own == null) OwnVectors.ofDeterminant(expr, meaning)?.let { own = it }
        own?.checked(expr, meaning)?.let { thread = null; return Found.Check(LineCheck(it, part = expr.takeIf { _ -> it == Verdict.WRONG })) }
        if (expr is MathExpr.Relation && expr.links.all { it.sign == Sign.SIMILAR }) return Found.Check(similar(at, expr))
        if (expr is MathExpr.Listing && expr.items.all { it is MathExpr.Relation && it.first != null } && expr.items.any { isAbout(it as MathExpr.Relation) }) {
            // `A = (...), B = (...)`
            val checks = expr.items.map { (relation(at, it as MathExpr.Relation) as? Found.Check ?: throw Unclear()).check }
            return Found.Check(checks.firstOrNull { it.verdict != Verdict.START && it.verdict != Verdict.RIGHT } ?: checks.last())
        }
        if (expr is MathExpr.Relation) return relation(at, expr)
        if (!meaning.mentions(expr)) { thread = null; return null }
        val before = thread
        val worth = meaning.of(expr)
        thread = Thread(at, expr, worth)
        return Found.Check(if (before != null && isSame(before.worth, worth)) LineCheck(Verdict.RIGHT, above = before.at) else LineCheck(Verdict.START))
    }

    /** `A ~ (...)`: one row added to another. */
    private fun similar(at: Int, line: MathExpr.Relation): LineCheck {
        val before = if (line.first == null) thread ?: throw Unclear() else null
        val parts = listOfNotNull(line.first) + line.links.map { it.body }
        val worths = listOfNotNull(before?.worth) + parts.map(meaning::of)
        val tables = worths.map { Elimination.numbers(it as? Worth.Grid ?: throw Unclear()) ?: throw Unclear() }
        thread = Thread(at, parts.last(), worths.last())
        for (i in 1 until tables.size) {
            if (tables[i][0].size != tables[i - 1][0].size) throw SizesDoNotFit(line)
            if (Elimination.isSame(tables[i - 1], tables[i])) continue
            // Columns may be added as well where only the rank is asked for.
            if (Elimination.rank(tables[i - 1]) == Elimination.rank(tables[i])) throw Unclear()
            return LineCheck(Verdict.WRONG, part = parts[i - if (before != null) 1 else 0], above = before?.at)
        }
        return LineCheck(Verdict.RIGHT, above = before?.at)
    }

    private fun isAbout(line: MathExpr.Relation) = meaning.mentions(line) || line.first?.let { name -> MatrixMeaning.key(name) != null && line.links[0].body.let(::isTable) } == true
    /** `(1, 2, 3)` is a vector once a name was given to it. */
    private fun isTable(expr: MathExpr) = expr is MathExpr.Group && expr.body is MathExpr.Listing && expr.open == Bracket.ROUND

    private fun relation(at: Int, line: MathExpr.Relation): Found? {
        val before = thread
        if (line.first == null) {
            if (before == null) return null
            val check = chain(before.expr, before.worth, line.links)
            thread = Thread(at, line.links.last().body, end(line.links.last().body))
            return Found.Check(check?.let { LineCheck(it.verdict, it.slip, it.part, before.at, it.partAbove, instead = it.instead) } ?: LineCheck(Verdict.RIGHT, above = before.at))
        }
        thread = null
        if (!isAbout(line)) return null
        val links = line.links
        if (links.any { it.sign != Sign.EQUAL && it.sign != Sign.ABOUT }) throw Unclear()
        val key = MatrixMeaning.key(line.first)
        val first = meaning.of(links[0].body)
        val old = key?.let { meaning.known[it] }
        if (key != null && links[0].sign == Sign.EQUAL && (first is Worth.Grid || old == null)) {
            // An arrow over a letter and a number behind the equals sign.
            if (first !is Worth.Grid && MatrixMeaning.isArrow(line.first)) throw SizesDoNotFit(links[0].body)
            if (first is Worth.Grid) meaning.known[key] = first
            val check = chain(links[0].body, first, links.drop(1))
            thread = Thread(at, links.last().body, end(links.last().body))
            return Found.Check(check ?: LineCheck(if (links.size > 1 || old != null && isSame(old, first)) Verdict.RIGHT else Verdict.START))
        }
        val left = meaning.of(line.first)
        val sides = listOf(left) + links.map { meaning.of(it.body) }
        // Up to where it is no longer the same whatever the letters are, it is claimed; from there on it is to be solved.
        val turn = sides.zipWithNext().indexOfFirst { (a, b) -> letters(a) != letters(b) }
        if (turn >= 0 && turn == sides.size - 2 && links.last().sign == Sign.EQUAL) {
            val check = if (turn > 0) chain(line.first, left, links.dropLast(1)) ?: LineCheck(Verdict.START) else null
            return Found.Says(equations(sides[turn], sides[turn + 1], line), check)
        }
        if (turn == 0 && sides.drop(1).zipWithNext().all { (a, b) -> letters(a) == letters(b) }) {
            // `cos φ = a · b / (|a| |b|) = 11/15`
            val check = chain(links[0].body, sides[1], links.drop(1)) ?: LineCheck(Verdict.RIGHT)
            return Found.Says(equations(sides[0], sides.last(), line), check)
        }
        if (turn >= 0) throw Unclear()
        val check = chain(line.first, left, links)
        thread = Thread(at, links.last().body, sides.last())
        return Found.Check(check ?: LineCheck(Verdict.RIGHT))
    }

    private fun end(of: MathExpr): Worth = meaning.of(of)
    private fun letters(of: Worth): Set<String> = when (of) { is Worth.One -> of.calc.vars; is Worth.Grid -> of.all.flatMapTo(LinkedHashSet()) { it.vars }; is Worth.Unit -> throw Unclear() }

    /** Each number in the one is the one in the same place of the other. */
    private fun equations(a: Worth, b: Worth, line: MathExpr): Statement {
        fun equation(a: Calc, b: Calc) = Statement.Compare(a, listOf(Sign.EQUAL to b), listOf(null, null))
        if (a is Worth.One && b is Worth.One) return equation(a.calc, b.calc)
        if (a !is Worth.Grid || b !is Worth.Grid) throw SizesDoNotFit(line)
        val other = b.like(a) ?: throw SizesDoNotFit(line)
        val all = a.all.zip(other.all).filter { (x, y) -> x.vars.isNotEmpty() || y.vars.isNotEmpty() || !isEqual(x, y) }.map { (x, y) -> equation(x, y) }
        return all.singleOrNull() ?: Statement.AllOf(all)
    }

    private fun isEqual(a: Calc, b: Calc) = if (a.vars != b.vars) false else Comparison.equality(a, b) == Equality.ALWAYS
    private fun isSame(a: Worth, b: Worth): Boolean = when {
        a is Worth.One && b is Worth.One -> isEqual(a.calc, b.calc)
        a is Worth.Grid && b is Worth.Grid -> b.like(a)?.let { other -> a.all.zip(other.all).all { (x, y) -> isEqual(x, y) } } == true
        else -> false
    }

    /** The first of [links] that is not so, or null. */
    private fun chain(from: MathExpr, worth: Worth, links: List<MathExpr.Relation.Link>): LineCheck? {
        var (left, a) = from to worth
        for (link in links) {
            if (link.sign != Sign.EQUAL && link.sign != Sign.ABOUT) throw Unclear()
            val b = meaning.of(link.body)
            compare(left, a, link.sign, link.body, b)?.let { return it }
            left = link.body; a = b
        }
        return null
    }

    private fun holds(a: Calc, sign: Sign, b: Calc, written: MathExpr?): Boolean = if (a.vars.isEmpty() && b.vars.isEmpty()) {
        if (!a.at(emptyMap()).isThere || !b.at(emptyMap()).isThere) throw Unclear()
        Statement.Compare(a, listOf(sign to b), listOf(null, written?.let(Statement::place))).holds(emptyMap())
    } else when (if (a.vars == b.vars) Comparison.equality(a, b) else Equality.UNKNOWN) { Equality.ALWAYS -> true; Equality.NOT -> false; else -> throw Unclear() }

    private fun compare(left: MathExpr, a: Worth, sign: Sign, right: MathExpr, b: Worth): LineCheck? {
        if (a is Worth.One && b is Worth.One) {
            if (holds(a.calc, sign, b.calc, right)) return null
            val known = ofNumbers(left, b.calc)
            if (known != null) return LineCheck(Verdict.WRONG, known, right, partAbove = left)
            return if (meaning.mentions(left) || meaning.mentions(right)) LineCheck(Verdict.WRONG, null, right) else slip(left, a.calc, sign, right)
        }
        if (a !is Worth.Grid || b !is Worth.Grid) throw SizesDoNotFit(right)
        val other = b.like(a) ?: throw SizesDoNotFit(right)
        val table = entries(right)?.takeIf { it.size == a.all.size }
        val wrong = a.all.indices.filter { !holds(a.all[it], sign, other.all[it], table?.get(it)) }
        if (wrong.isEmpty()) return null
        ofTables(left, other)?.let { return LineCheck(Verdict.WRONG, it, right, partAbove = left) }
        val one = wrong.singleOrNull() ?: return LineCheck(Verdict.WRONG, null, right)
        val part = table?.get(one) ?: return LineCheck(Verdict.WRONG, null, right)
        val isSign = a.all[one].number()?.let { it == other.all[one].number()?.unaryMinus() } == true
        val better = a.all[one].number()?.let { MathSolver.number(it) }?.let { good -> right.rebuiltAt(part, good) }
        return LineCheck(Verdict.WRONG, if (isSign) Slip.SIGN else Slip.NUMBER, part, instead = better)
    }

    /** What stands in the table, one row after the other. */
    private fun entries(expr: MathExpr): List<MathExpr>? = when {
        expr is MathExpr.Matrix -> expr.rows.flatten()
        expr is MathExpr.Binomial -> listOf(expr.over, expr.under)
        expr is MathExpr.Group && expr.body is MathExpr.Listing -> expr.body.items
        else -> null
    }

    private fun MathExpr.rebuiltAt(part: MathExpr, by: MathExpr): MathExpr = if (this === part) by else rebuilt { it.rebuiltAt(part, by) }

    private fun bare(expr: MathExpr): MathExpr = if (expr is MathExpr.Group && expr.open == Bracket.ROUND && expr.body !is MathExpr.Listing) bare(expr.body) else expr

    /** The slip that makes [wrong] of the number [left]. */
    private fun ofNumbers(left: MathExpr, wrong: Calc): Slip? {
        val of = bare(left)
        val inside = when {
            of is MathExpr.FunctionCall && of.name == "det" && of.power == null -> of.argument
            of is MathExpr.Group && (of.open == Bracket.BAR || of.open == Bracket.DOUBLE_BAR) -> of.body
            of is MathExpr.Matrix && of.kind == MathExpr.Matrix.Kind.BAR -> MathExpr.Matrix(of.rows)
            else -> null
        }?.takeIf(meaning::mentions)?.let(meaning::of) as? Worth.Grid ?: return null
        if (inside.isVector) return Slip.NO_ROOT.takeIf { isEqual(Worth.dot(inside, inside), wrong) }
        if (inside.height != 2) return null
        val (a, b) = inside.rows[0]
        val (c, d) = inside.rows[1]
        return Slip.DETERMINANT.takeIf { isEqual(Calc.sum(listOf(Calc.times(a, d), Calc.times(b, c))), wrong) || isEqual(Calc.difference(Calc.times(b, c), Calc.times(a, d)), wrong) }
    }

    /** The slip that makes [wrong] of the table [left]. */
    private fun ofTables(left: MathExpr, wrong: Worth.Grid): Slip? {
        val of = bare(left)
        if (of is MathExpr.Power) {
            val base = meaning.of(of.base) as? Worth.Grid ?: return null
            val times = attempted { by.of(of.exponent).number() }
            return when {
                times == -Rational.ONE && base.isSquare && isSame(Worth.adjugate(base), wrong) -> Slip.NO_DETERMINANT
                times == Rational.of(2) && isSame(base.mapped { Calc.times(it, it) }, wrong) -> Slip.ENTRY_BY_ENTRY
                else -> null
            }
        }
        val factors = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 } ?: return null
        val (a, b) = factors.map { meaning.of(it.body) as? Worth.Grid ?: return null }
        if (factors[1].times == Times.CROSS && a.isVector && b.isVector) {
            val right = Worth.cross(a, b)
            return when {
                isSame(right.mapped(Calc::negative), wrong) -> Slip.ORDER
                isSame(Worth.Grid(right.rows.mapIndexed { i, row -> if (i == 1) listOf(Worth.tidy(Calc.negative(row[0]))) else row }, right.isLoose), wrong) -> Slip.MIDDLE_SIGN
                else -> null
            }
        }
        if (a.height == b.height && a.width == b.width && isSame(Worth.Grid(a.rows.zip(b.rows) { x, y -> x.zip(y) { p, q -> Worth.tidy(Calc.times(p, q)) } }), wrong)) return Slip.ENTRY_BY_ENTRY
        return Slip.ORDER.takeIf { Worth.product(b, a)?.let { isSame(it, wrong) } == true }
    }

    private fun <T> attempted(what: () -> T?): T? = try { what() } catch (_: Unclear) { null } catch (_: ArithmeticException) { null }
}

/** `A v = lambda v`: which vectors keep their direction. [table] is of numbers, [vector] the letter for them. */
internal class OwnVectors(val table: MathExpr, val rows: List<List<Rational>>, val vector: MathExpr, val value: MathExpr) {
    private val name = bare(vector)

    /** `v_1 = t (1; 1)`: whether it is one of them. Null for a line about something else. */
    fun checked(line: MathExpr, meaning: MatrixMeaning): Verdict? {
        if (line is MathExpr.Listing) return line.items.map { checked(it, meaning) ?: return null }.let { all -> if (Verdict.WRONG in all) Verdict.WRONG else Verdict.RIGHT }
        val relation = (line as? MathExpr.Relation)?.takeIf { it.links.all { link -> link.sign == Sign.EQUAL } } ?: return null
        val first = relation.first as? MathExpr.Subscript ?: relation.first?.takeIf { it == vector } ?: return null
        if (bare(first) != name) return null
        val sides = relation.links.map { it.body }.filter { !(it is MathExpr.Symbol || it is MathExpr.Subscript || it is MathExpr.Accent) }
        if (sides.isEmpty()) return null
        return if (sides.all { isOne(meaning.of(it) as? Worth.Grid ?: return null) }) { MatrixMeaning.key(first)?.let { meaning.known[it] = meaning.of(sides.last()) as Worth.Grid }; Verdict.RIGHT } else Verdict.WRONG
    }

    private fun isOne(of: Worth.Grid): Boolean {
        if (!of.isVector || of.all.size != rows.size) throw SizesDoNotFit(null)
        val letters = of.all.flatMap { it.vars }.distinct()
        // Whatever stands for the t and s in it.
        for (seed in 1..2) {
            val known = letters.withIndex().associate { (i, it) -> it to Measured(1.0 + 0.37 * seed + i * 0.71, 1e-16) }
            val v = of.all.map { it.at(known) }
            if (v.any { !it.isThere }) throw Unclear()
            val largest = v.indices.maxBy { kotlin.math.abs(v[it].value) }
            if (v[largest].value == 0.0) return false
            val made = rows.map { row -> row.zip(v) { a, b -> a.toDouble() * b.value }.sum() }
            val times = made[largest] / v[largest].value
            // Rounded numbers are as good as they are written.
            if (made.indices.any { kotlin.math.abs(made[it] - times * v[it].value) > 1e-9 * kotlin.math.abs(v[largest].value) * (1 + rows.maxOf { row -> row.sumOf { a -> kotlin.math.abs(a.toDouble()) } }) }) return false
        }
        return true
    }

    companion object {
        private fun bare(of: MathExpr): MathExpr = if (of is MathExpr.Subscript) bare(of.base) else if (of is MathExpr.Accent) of.body else of
        private fun square(of: MathExpr, meaning: MatrixMeaning) = if (!meaning.mentions(of)) null else (meaning.of(of) as? Worth.Grid)?.takeIf { it.isSquare && it.height > 1 }?.let(Elimination::numbers)
        private fun two(of: MathExpr?) = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times in listOf(Times.NOTHING, Times.DOT) }?.map { it.body }

        fun of(line: MathExpr, meaning: MatrixMeaning): OwnVectors? {
            if (line !is MathExpr.Relation || line.links.size != 1 || line.links[0].sign != Sign.EQUAL) return null
            val (table, vector) = two(line.first) ?: return null
            val (value, other) = two(line.links[0].body) ?: return null
            if (vector != other || MatrixMeaning.key(vector) == null || MatrixMeaning.key(value) == null || MatrixMeaning.key(vector) in meaning.known || MatrixMeaning.key(value) in meaning.known) return null
            return OwnVectors(table, square(table, meaning) ?: return null, vector, value)
        }

        /** With `det(A - lambda E) = 0` they are most often called v. */
        fun ofDeterminant(line: MathExpr, meaning: MatrixMeaning): OwnVectors? {
            val inside = (line as? MathExpr.Relation)?.first.let { first -> (first as? MathExpr.FunctionCall)?.takeIf { it.name == "det" }?.argument ?: (first as? MathExpr.Group)?.takeIf { it.open == Bracket.BAR } }.let { if (it is MathExpr.Group) it.body else it } as? Sum ?: return null
            if (inside.terms.size != 2 || inside.terms[1].sign != Sum.Sign.MINUS) return null
            val value = two(inside.terms[1].body)?.get(0) ?: return null
            return OwnVectors(inside.terms[0].body, square(inside.terms[0].body, meaning) ?: return null, MathExpr.Symbol("v"), value)
        }
    }
}

/** Two numbers in a bracket with nothing beside them that says which: as vectors they add up, as `n over k` they do not. */
internal fun areVectorsAfterAll(line: MathExpr): Boolean {
    fun places(of: MathExpr): Pair<Double, Double>? = when (of) {
        is MathExpr.Binomial -> Data.number(of.over)?.let { a -> Data.number(of.under)?.let { a to it } }
        is MathExpr.Group -> places(of.body)
        is Sum -> of.terms.map { term -> places(term.body)?.let { (a, b) -> when (term.sign) { null, Sum.Sign.PLUS -> a to b; Sum.Sign.MINUS -> -a to -b; else -> null } } ?: return null }.reduce { a, b -> a.first + b.first to a.second + b.second }
        is MathExpr.Product -> if (of.factors.size == 2) Data.number(of.factors[0].body)?.let { by -> places(of.factors[1].body)?.let { (a, b) -> by * a to by * b } } else null
        else -> null
    }
    if (line !is MathExpr.Relation || line.links.any { it.sign != MathExpr.Relation.Sign.EQUAL }) return false
    val sides = (listOf(line.first ?: return false) + line.links.map { it.body }).map { places(it) ?: return false }
    return sides.all { it == sides[0] } && !line.links.all { it.body is MathExpr.Binomial && it.body == line.first }
}
