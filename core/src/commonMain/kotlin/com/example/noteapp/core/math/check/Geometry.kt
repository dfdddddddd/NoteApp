package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.sqrt

/** A point, a line or a plane: all that is reached [from] a point going [along] none, one or two vectors. */
internal class Flat(val from: List<Rational>, val along: List<List<Rational>>, /** The t of `x = 1 + 2t`, where it was written so. */ val letter: String? = null) {
    val size get() = from.size
    val isPoint get() = along.isEmpty()
    val isLine get() = along.size == 1
    /** One equation says it all: a plane, or a line in the plane. */
    val hasNormal get() = along.size == size - 1
    /** Each as the numbers before x, y and z, and what is behind the sign. */
    val equations: List<List<Rational>> by lazy {
        Elimination.solutions(along.map { it + Rational.ZERO }.ifEmpty { listOf(List(size + 1) { Rational.ZERO }) })!!.along.map { Elimination.tidied(it + Geometry.dot(it, from)) }
    }
    val normal get() = equations.single().dropLast(1)
    fun isSame(other: Flat) = size == other.size && along.size == other.along.size && (if (isPoint) from == other.from else Elimination.isSame(equations, other.equations))
    fun holds(other: Flat) = meet(listOf(this, other))?.along?.size == other.along.size
    fun isParallel(other: Flat) = Elimination.rank(along + other.along) == maxOf(along.size, other.along.size)

    companion object {
        /** What all of them have, or null for nothing. */
        fun meet(all: List<Flat>): Elimination.Solutions? = Elimination.solutions(all.flatMap { it.equations })
    }
}

/** The points, lines and planes that lines of working give a name to: `A = [1, 2, 3]`, `p: x = 1 + t, y = 2`, `rho: 2x - y + z = 5`. */
internal class Scene(private val meaning: Meaning) {
    val points = LinkedHashMap<String, Flat>()
    val flats = LinkedHashMap<String, Flat>()
    val tables = MatrixMeaning(meaning)
    private var isInSpace = false

    fun named(of: MathExpr): Flat? = MatrixMeaning.key(of)?.let { points[it] ?: flats[it] }

    /** What is named in [line], and what it is. Null when nothing is. */
    fun read(line: MathExpr): Pair<MathExpr, Flat>? {
        point(line)?.let { return it }
        val (name, what) = labelled(line) ?: (line as? MathExpr.Relation)?.takeIf { it.links.size == 1 && it.links[0].sign == Sign.EQUAL && it.first is MathExpr.Symbol && through(it.links[0].body) != null }?.let { it.first!! to it.links[0].body } ?: return null
        return (flat(what) ?: return null).let { name to it }
    }

    fun add(name: MathExpr, what: Flat) {
        val key = MatrixMeaning.key(name)!!
        if (what.isPoint) { points[key] = what; tables.known[key] = grid(what.from) } else flats[key] = what
    }

    private fun point(line: MathExpr): Pair<MathExpr, Flat>? {
        val (name, list) = when {
            line is MathExpr.Relation && line.links.size == 1 && line.links[0].sign == Sign.EQUAL -> line.first to line.links[0].body
            line is MathExpr.Product && line.factors.size == 2 && line.factors[1].times == Times.NOTHING -> line.factors[0].body to line.factors[1].body
            else -> return null
        }
        if (!isPointName(name)) return null
        return name!! to Flat(coordinates(list) ?: return null, emptyList())
    }

    /** `[1; 2; 3]`, or in round brackets. */
    fun coordinates(of: MathExpr): List<Rational>? = ((of as? MathExpr.Group)?.takeIf { it.open == it.close && (it.open == Bracket.SQUARE || it.open == Bracket.ROUND) }?.body as? MathExpr.Listing)?.items?.takeIf { it.size in 2..3 }?.map { number(it) ?: return null }
    private fun number(of: MathExpr) = try { meaning.of(of).number() } catch (_: Unclear) { null }

    /** [names] are x, y and z when it is in space, for a plane needs no z in its equation. */
    fun dimension(lines: List<MathExpr>) {
        isInSpace = lines.any { line -> line.has { it == MathExpr.Symbol("z") || (it as? MathExpr.Group)?.let { group -> group.open == group.close && (group.body as? MathExpr.Listing)?.items?.size == 3 } == true } }
    }

    private fun through(of: MathExpr): List<Flat>? = (of as? MathExpr.Product)?.factors?.takeIf { it.size in 2..3 && it.all { factor -> factor.times == Times.NOTHING } }?.map { points[MatrixMeaning.key(it.body)] ?: return null }

    fun flat(of: MathExpr): Flat? {
        through(of)?.let { all -> return Flat(all[0].from, all.drop(1).map { Geometry.minus(it.from, all[0].from) }).takeIf { Elimination.rank(it.along) == it.along.size } }
        if (of is MathExpr.Relation && of.first == MathExpr.Symbol("X") && of.links.size == 1 && of.links[0].sign == Sign.EQUAL) return try { (tables.of(of.links[0].body) as? Worth.Grid)?.all?.let(::byLetter) } catch (_: Unclear) { null } catch (_: SizesDoNotFit) { null }
        val lines = when { of is MathExpr.Listing -> of.items; of is MathExpr.Matrix && of.kind == MathExpr.Matrix.Kind.CASES -> of.rows.map { it.singleOrNull() ?: return null }; else -> null }
        if (lines != null) {
            val sides = lines.map { (it as? MathExpr.Relation)?.takeIf { one -> one.links.size == 1 && one.links[0].sign == Sign.EQUAL } ?: return null }
            if (sides.map { it.first } != LETTERS.take(sides.size)) return null
            return byLetter(sides.map { side -> try { meaning.of(side.links[0].body) } catch (_: Unclear) { return null } })
        }
        val says = try { Statement.of(of, meaning) as? Statement.Compare } catch (_: Unclear) { null } ?: return null
        val names = listOf("x", "y", "z").take(if (isInSpace) 3 else 2)
        if (says.vars.isEmpty() || says.vars.any { it !in names }) return null
        val row = LinearSystem.row(says) ?: return null
        if (row.by.isEmpty()) return null
        return Elimination.solutions(listOf(names.map { row.by[it] ?: Rational.ZERO } + row.value))!!.let { Flat(it.from, it.along) }
    }

    private fun byLetter(of: List<Calc>): Flat? {
        val letter = of.flatMap { it.vars }.distinct().singleOrNull()?.takeIf { it !in listOf("x", "y", "z") } ?: return null
        if (of.size !in 2..3) return null
        val parts = of.map { LinearSystem.parts(it) ?: return null }
        return Flat(parts.map { it.second }, listOf(parts.map { it.first[letter] ?: Rational.ZERO }), letter).takeIf { !it.along[0].all { one -> one.isZero } }
    }

    companion object {
        val LETTERS = listOf("x", "y", "z").map { MathExpr.Symbol(it) }
        fun grid(of: List<Rational>) = Worth.Grid(of.map { listOf(Calc.Num(it)) }, isLoose = true)
        private fun isPointName(of: MathExpr?): Boolean = if (of is MathExpr.Subscript) isPointName(of.base) else of is MathExpr.Symbol && of.name.singleOrNull()?.isUpperCase() == true

        /** `p: 2x - y = 3` as p and the rest. */
        fun labelled(line: MathExpr): Pair<MathExpr, MathExpr>? = when (line) {
            is MathExpr.Product -> if (line.factors[1].times != Times.COLON || !isName(line.factors[0].body)) null else
                line.factors[0].body to line.factors.drop(1).let { rest -> if (rest.size == 1) rest[0].body else MathExpr.Product(listOf(Factor(Times.NOTHING, rest[0].body)) + rest.drop(1)) }
            is Sum -> if (line.terms[0].sign != null) null else labelled(line.terms[0].body)?.let { (name, rest) -> name to Sum((if (rest is Sum) rest.terms else listOf(Sum.Term(null, rest))) + line.terms.drop(1)) }
            is MathExpr.Relation -> line.first?.let(::labelled)?.let { (name, rest) -> name to MathExpr.Relation(rest, line.links) }
            is MathExpr.Listing -> labelled(line.items[0])?.let { (name, rest) -> name to MathExpr.Listing(listOf(rest) + line.items.drop(1), line.semicolons) }
            else -> null
        }
        private fun isName(of: MathExpr): Boolean = if (of is MathExpr.Subscript) isName(of.base) else of is MathExpr.Symbol && of !in LETTERS && (of.name.singleOrNull()?.isLetter() == true || of.name in com.example.noteapp.core.math.MathSigns.GREEK)

        fun isPoint(line: MathExpr) = Scene(Meaning.fit(line)).point(line) != null && line.has { it is MathExpr.Group && it.open == Bracket.SQUARE }

        /** Null for lines that are about nothing of the kind. */
        fun of(lines: List<MathExpr>): Scene? {
            if (lines.none { labelled(it) != null || isPoint(it) }) return null
            val scene = try { Scene(Meaning.fit(lines)) } catch (_: Unclear) { return null }
            scene.dimension(lines)
            return try { for (line in lines) scene.read(line)?.let { (name, what) -> if (scene.named(name) == null) scene.add(name, what) } ; scene } catch (_: ArithmeticException) { null }
                ?.takeIf { it.flats.isNotEmpty() || it.points.size > 1 && lines.any { line -> line.has { part -> Geometry.distance(part, it) != null } } }
        }
    }
}

internal object Geometry {
    fun dot(a: List<Rational>, b: List<Rational>) = a.zip(b) { x, y -> x * y }.fold(Rational.ZERO as Rational) { all, it -> all + it }
    fun minus(a: List<Rational>, b: List<Rational>) = a.zip(b) { x, y -> x - y }
    private fun cross(a: List<Rational>, b: List<Rational>) = List(3) { i -> a[(i + 1) % 3] * b[(i + 2) % 3] - a[(i + 2) % 3] * b[(i + 1) % 3] }

    /** `p \cap q` */
    fun intersection(of: MathExpr, scene: Scene): List<Flat>? = (of as? Sum)?.takeIf { sum -> sum.terms.drop(1).all { it.sign == Sum.Sign.INTERSECTION } && sum.terms.size > 1 }?.terms?.map { scene.named(it.body) ?: return null }

    /** `|A p|`, `d(A, p)` and `v(A, p)` as it is written in Czech. */
    fun distance(of: MathExpr, scene: Scene): Pair<Flat, Flat>? = when {
        of is MathExpr.Group && of.open == Bracket.BAR && of.close == Bracket.BAR -> (of.body as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING }?.map { it.body } ?: (of.body as? MathExpr.Listing)?.items?.takeIf { it.size == 2 }
        else -> pair(of, "d", "v")
    }?.map { scene.named(it) ?: return null }?.let { (a, b) -> a to b }

    /** `\angle(p, q)` */
    fun angle(of: MathExpr, scene: Scene): Pair<Flat, Flat>? = pair(of, "angle")?.map { scene.named(it) ?: return null }?.let { (a, b) -> a to b }

    private fun pair(of: MathExpr, vararg names: String): List<MathExpr>? {
        val factors = (of as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == Times.NOTHING } ?: return null
        val name = factors[0].body.let { (it as? MathExpr.Symbol)?.name ?: (it as? MathExpr.Differential)?.takeIf { d -> d.of == null && d.order == null }?.let { "d" } }
        if (name !in names) return null
        val list = factors[1].body.let { if (it is MathExpr.Group) it.body else it }
        // `\angle p q`
        return (list as? MathExpr.Listing)?.items?.takeIf { it.size == 2 }
    }

    /** Squared, and so exact. */
    fun apart(a: Flat, b: Flat): Rational {
        val w = minus(b.from, a.from)
        // What is left of w when all that lies along either is taken away.
        val along = Elimination.reduced(a.along + b.along).first
        val straight = ArrayList<List<Rational>>()
        var left = w
        for (one in along) {
            val u = straight.fold(one) { all, it -> minus(all, times(it, dot(one, it) / dot(it, it))) }
            straight += u
            left = minus(left, times(u, dot(left, u) / dot(u, u)))
        }
        return dot(left, left)
    }
    private fun times(a: List<Rational>, by: Rational) = a.map { it * by }

    /** The cosine of the angle between two lines or two planes, or the sine of that between a line and a plane. */
    fun turn(a: Flat, b: Flat): Pair<Boolean, Double>? {
        if (a.isPoint || b.isPoint || a.size != b.size) return null
        val isSine = a.along.size != b.along.size
        fun of(flat: Flat) = if (flat.isLine) flat.along[0] else flat.normal
        val (u, v) = of(a) to of(b)
        return isSine to abs(dot(u, v).toDouble()) / sqrt(dot(u, u).toDouble() * dot(v, v).toDouble())
    }

    fun angle(a: Flat, b: Flat): Double? = turn(a, b)?.let { (isSine, value) -> value.coerceAtMost(1.0).let { if (isSine) asin(it) else acos(it) } }

    // ---------------------------------------------------------------------- solving

    private fun equal(a: MathExpr, vararg b: MathExpr) = MathExpr.Relation(a, b.map { Link(Sign.EQUAL, it) })
    private fun relation(a: MathExpr, sign: Sign, b: MathExpr) = MathExpr.Relation(a, listOf(Link(sign, b)))
    private fun listed(of: List<Rational>, bracket: Bracket) = MathExpr.Group(bracket, MathExpr.Listing(of.map(MathSolver::number), semicolons = true), bracket)
    private fun vector(of: List<Rational>) = listed(of, Bracket.ROUND)
    private fun set(point: List<Rational>) = MathExpr.Group(Bracket.CURLY, listed(point, Bracket.SQUARE), Bracket.CURLY)
    private fun side(from: Rational, along: Rational, letter: String) = if (along.isZero) MathSolver.number(from) else Elimination.sum(listOf(along), listOf(letter), from)
    private fun byLetter(of: Flat, letter: String) = MathExpr.Listing(of.from.indices.map { equal(Scene.LETTERS[it], side(of.from[it], of.along[0][it], letter)) })
    /** `2x - y + z - 5 = 0` */
    private fun byNormal(of: List<Rational>): MathExpr {
        val left = Elimination.sum(of.dropLast(1), listOf("x", "y", "z").take(of.size - 1))
        val rest = -of.last()
        return equal(if (rest.isZero) left else Sum((if (left is Sum) left.terms else listOf(Sum.Term(null, left))) + Sum.Term(if (rest.sign < 0) Sum.Sign.MINUS else Sum.Sign.PLUS, rest.written())), MathExpr.Number("0"))
    }
    private fun labelled(name: MathExpr, line: MathExpr): MathExpr = when (line) {
        is MathExpr.Relation -> MathExpr.Relation(labelled(name, line.first!!), line.links)
        is MathExpr.Listing -> MathExpr.Listing(listOf(labelled(name, line.items[0])) + line.items.drop(1), line.semicolons)
        is Sum -> if (line.terms[0].sign == null) Sum(listOf(Sum.Term(null, labelled(name, line.terms[0].body))) + line.terms.drop(1)) else MathExpr.Product(listOf(Factor(Times.NOTHING, name), Factor(Times.COLON, line)))
        is MathExpr.Product -> MathExpr.Product(listOf(Factor(Times.NOTHING, name), Factor(Times.COLON, line.factors[0].body)) + line.factors.drop(1))
        else -> MathExpr.Product(listOf(Factor(Times.NOTHING, name), Factor(Times.COLON, line)))
    }

    fun solve(lines: List<MathExpr>): List<SolvedStep>? = try { solved(lines) } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: SizesDoNotFit) { null } catch (_: ArithmeticException) { null }

    private fun solved(lines: List<MathExpr>): List<SolvedStep>? {
        val scene = Scene.of(lines) ?: return null
        for (line in lines.asReversed()) {
            val asked = (line as? MathExpr.Relation)?.first ?: line
            intersection(asked, scene)?.let { all -> return meeting(asked, (asked as Sum).terms.map { it.body }, all) }
            distance(asked, scene)?.let { (a, b) -> return distance(asked, a, b, scene) }
            angle(asked, scene)?.let { (a, b) -> return angle(asked, a, b) }
        }
        lines.last().let { line ->
            val (name, what) = scene.read(line) ?: return@let
            val points = (Scene.labelled(line)?.second ?: (line as? MathExpr.Relation)?.links?.get(0)?.body as? MathExpr.Product)?.let { it as? MathExpr.Product }?.factors?.map { it.body }?.takeIf { all -> all.all { MatrixMeaning.key(it) in scene.points } } ?: return@let
            return through(line, name, what, points)
        }
        val all = scene.flats.entries.toList()
        if (all.size !in 2..3) return null
        val names = all.map { MathSolver.name(it.key) }
        return meeting(Sum(names.mapIndexed { i, it -> Sum.Term(if (i == 0) null else Sum.Sign.INTERSECTION, it) }), names, all.map { it.value })
    }

    /** Through two or three points. */
    private fun through(given: MathExpr, name: MathExpr, what: Flat, points: List<MathExpr>): List<SolvedStep> {
        val steps = arrayListOf(SolvedStep(Step.GIVEN, given))
        val vectors = listOf("u", "v").take(what.along.size).map { MathExpr.Accent(MathExpr.Accent.Kind.VECTOR, MathExpr.Symbol(it)) }
        vectors.forEachIndexed { i, it -> steps += SolvedStep(Step.BETWEEN_POINTS, equal(it, vector(what.along[i])), MathExpr.Product(listOf(points[0], points[i + 1]).map { point -> Factor(Times.NOTHING, point) })) }
        if (what.isLine) steps += SolvedStep(Step.RESULT, labelled(name, byLetter(what, "t"))) else {
            val normal = cross(what.along[0], what.along[1])
            steps += SolvedStep(Step.NORMAL, equal(MathExpr.Accent(MathExpr.Accent.Kind.VECTOR, MathExpr.Symbol("n")), MathExpr.Product(listOf(Factor(Times.NOTHING, vectors[0]), Factor(Times.CROSS, vectors[1]))), vector(normal)))
            steps += SolvedStep(Step.RESULT, labelled(name, byNormal(what.equations.single())))
        }
        return steps
    }

    private fun meeting(asked: MathExpr, names: List<MathExpr>, all: List<Flat>): List<SolvedStep>? {
        if (all.any { it.isPoint } || all.map { it.size }.distinct().size > 1) return null
        val steps = arrayListOf(SolvedStep(Step.GIVEN, asked))
        val found = Flat.meet(all)
        if (all.size == 2) {
            val (a, b) = all
            if (a.isSame(b)) return steps + SolvedStep(Step.LIES_IN, equal(names[0], names[1]))
            if (a.isLine && b.isLine && a.isParallel(b)) return steps + SolvedStep(Step.PARALLEL, relation(names[0], Sign.PARALLEL, names[1]))
        }
        val lines = all.filter { it.letter != null }
        when {
            // The letter's equation, in the one that is known by its own.
            all.size == 2 && lines.size == 1 && all.single { it.letter == null }.hasNormal -> {
                val (line, other) = lines[0] to all.single { it.letter == null }
                val equation = put(other.equations.single(), line, line.letter!!)
                steps += SolvedStep(Step.PUT_IN, equation)
                steps += MathSolver.solve(equation).orEmpty().drop(1)
            }
            all.size == 2 && lines.size == 2 -> {
                val (a, b) = lines
                val letter = if (a.letter != b.letter) b.letter!! else if (a.letter == "s") "t" else "s"
                val equations = a.from.indices.map { equal(side(a.from[it], a.along[0][it], a.letter!!), side(b.from[it], b.along[0][it], letter)) }
                val system = MathExpr.Matrix(equations.map { listOf(it) }, MathExpr.Matrix.Kind.CASES)
                steps += SolvedStep(Step.AS_EQUATIONS, system)
                steps += (MathSolver.solve(system) ?: return null).drop(1)
            }
            all.all { it.hasNormal } -> {
                val system = MathExpr.Matrix(all.map { listOf(byNormal(it.equations.single())) }, MathExpr.Matrix.Kind.CASES)
                steps += SolvedStep(Step.AS_EQUATIONS, system)
                steps += (MathSolver.solve(system) ?: return null).drop(1)
            }
            else -> return null
        }
        steps += when {
            found == null -> if (all.size > 2) SolvedStep(Step.NO_SOLUTION, equal(asked, MathExpr.Symbol("emptyset"))) else if (all[0].isLine && all[1].isLine && all[0].size == 3) SolvedStep(Step.SKEW, equal(asked, MathExpr.Symbol("emptyset"))) else SolvedStep(Step.PARALLEL, relation(names[0], Sign.PARALLEL, names[1]))
            found.along.isEmpty() -> SolvedStep(Step.INTERSECTION, equal(asked, set(found.from)))
            all.size == 2 && all[0].along.size != all[1].along.size && found.along.size == 1 -> names.let { if (all[0].isLine) it else it.reversed() }.let { (line, plane) -> SolvedStep(Step.LIES_IN, relation(line, Sign.SUBSET, plane)) }
            else -> return steps
        }
        return steps
    }

    /** x, y and z of [line] in the equation of a plane, with nothing worked out yet. */
    private fun put(equation: List<Rational>, line: Flat, letter: String): MathExpr {
        val terms = line.from.indices.filter { !equation[it].isZero }.mapIndexed { i, x ->
            val size = equation[x].let { if (it.sign < 0) -it else it }
            val sign = if (equation[x].sign < 0) Sum.Sign.MINUS else if (i == 0) null else Sum.Sign.PLUS
            val side = MathSolver.grouped(side(line.from[x], line.along[0][x], letter))
            Sum.Term(sign, if (size == Rational.ONE) side else if (side is MathExpr.Product) MathExpr.Product(listOf(Factor(Times.NOTHING, size.written()), Factor(Times.DOT, side.factors[0].body)) + side.factors.drop(1)) else MathExpr.Product(listOf(Factor(Times.NOTHING, size.written()), Factor(if (side is MathExpr.Group) Times.NOTHING else Times.DOT, side))))
        }
        val rest = -equation.last()
        val all = terms + listOfNotNull(if (rest.isZero) null else Sum.Term(if (rest.sign < 0) Sum.Sign.MINUS else Sum.Sign.PLUS, rest.written()))
        return equal(if (all.size == 1 && all[0].sign == null) all[0].body else Sum(all), MathExpr.Number("0"))
    }

    private fun bars(of: MathExpr) = MathExpr.Group(Bracket.BAR, of, Bracket.BAR)
    private fun product(a: MathExpr, times: Times, b: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, a), Factor(times, b)))

    private fun distance(asked: MathExpr, a: Flat, b: Flat, scene: Scene): List<SolvedStep>? {
        if (a.size != b.size) return null
        val steps = arrayListOf(SolvedStep(Step.GIVEN, asked))
        val w = minus(b.from, a.from)
        val (small, large) = if (a.along.size <= b.along.size) a to b else b to a
        val formula = when {
            a.isPoint && b.isPoint -> bars(vector(w))
            // They meet somewhere.
            Flat.meet(listOf(a, b)) != null -> return steps + SolvedStep(Step.INTERSECTION, equal(asked, MathExpr.Number("0")))
            large.hasNormal -> {
                val row = large.equations.single()
                val terms = small.from.indices.filter { !row[it].isZero }.mapIndexed { i, x -> Sum.Term(if (row[x].sign < 0) Sum.Sign.MINUS else if (i == 0) null else Sum.Sign.PLUS, product((if (row[x].sign < 0) -row[x] else row[x]).written(), Times.DOT, MathSolver.grouped(MathSolver.number(small.from[x])))) }
                val rest = -row.last()
                val over = terms + listOfNotNull(if (rest.isZero) null else Sum.Term(if (rest.sign < 0) Sum.Sign.MINUS else Sum.Sign.PLUS, rest.written()))
                if (large.letter != null) steps += SolvedStep(Step.AS_EQUATION, labelled(MathSolver.name(scene.flats.entries.first { it.value === large }.key), byNormal(row)))
                MathExpr.Fraction(bars(if (over.size == 1 && over[0].sign == null) over[0].body else Sum(over)), bars(vector(large.normal)))
            }
            small.isPoint || a.isParallel(b) -> MathExpr.Fraction(bars(product(vector(w), Times.CROSS, vector(large.along[0]))), bars(vector(large.along[0])))
            else -> cross(a.along[0], b.along[0]).let { n ->
                steps += SolvedStep(Step.NORMAL, equal(MathExpr.Accent(MathExpr.Accent.Kind.VECTOR, MathExpr.Symbol("n")), product(vector(a.along[0]), Times.CROSS, vector(b.along[0])), vector(n)))
                MathExpr.Fraction(bars(product(vector(w), Times.DOT, vector(n))), bars(vector(n)))
            }
        }
        steps += SolvedStep(Step.DISTANCE, equal(asked, formula))
        return steps + worked(formula)
    }

    /** Each line begins with its sign. */
    private fun worked(formula: MathExpr): List<SolvedStep> = MatrixSolver.solve(listOf(formula))?.drop(1) ?: throw Unclear()

    private fun angle(asked: MathExpr, a: Flat, b: Flat): List<SolvedStep>? {
        val (isSine, _) = turn(a, b) ?: return null
        fun of(flat: Flat) = vector(if (flat.isLine) flat.along[0] else flat.normal)
        val formula = MathExpr.Fraction(bars(product(of(a), Times.DOT, of(b))), product(bars(of(a)), Times.DOT, bars(of(b))))
        val phi = MathExpr.Symbol("varphi")
        val degrees = angle(a, b)!! * 180 / PI
        val whole = kotlin.math.round(degrees)
        val isWhole = abs(degrees - whole) < 1e-7
        val written = Comparison.decimal(Measured(if (isWhole) whole else kotlin.math.round(degrees * 100) / 100, 1e-9))
        return listOf(SolvedStep(Step.GIVEN, asked), SolvedStep(Step.ANGLE, equal(MathExpr.FunctionCall(if (isSine) "sin" else "cos", phi), formula))) + worked(formula) +
            SolvedStep(Step.RESULT, relation(phi, if (isWhole) Sign.EQUAL else Sign.ABOUT, MathExpr.Postfix(written, MathExpr.Postfix.Sign.DEGREE)))
    }
}

/** Goes through lines about points, lines and planes. */
internal class GeometryWorking(lines: List<MathExpr>, private val meaning: Meaning, private val scene: Scene) {
    /** Those that were written down already. */
    private val seen = HashMap<String, Flat>()
    private val asked = lines.firstNotNullOfOrNull { line -> ((line as? MathExpr.Relation)?.first ?: line).let { it to (Geometry.intersection(it, scene) ?: Geometry.angle(it, scene)?.toList()) }.second }
        ?: scene.flats.values.toList().takeIf { it.size in 2..3 }
    private val meeting by lazy { asked?.takeIf { all -> all.none { it.isPoint } && all.map { it.size }.distinct().size == 1 }?.let { Flat.meet(it) } }
    /** What a line that begins with `=` is to be equal to. */
    private var value: Double? = null
    /** The P of `p \cap q = \{P\}`. */
    private var common: String? = null
    private var angle: MathExpr? = null

    val points: Map<String, Worth.Grid> get() = seen.filterValues { it.isPoint }.mapValues { Scene.grid(it.value.from) }

    /** Null for a line that says nothing of them. */
    fun next(line: MathExpr): LineCheck? {
        val before = value
        value = null
        fun told(isSo: Boolean, part: MathExpr? = null) = LineCheck(if (isSo) Verdict.RIGHT else Verdict.WRONG, part = part.takeIf { !isSo })
        scene.read(line)?.let { (name, what) ->
            val key = MatrixMeaning.key(name)!!
            seen[key]?.let { return told(it.isSame(what)) }
            if (scene.named(name) == null) scene.add(name, what)
            seen[key] = what
            if (what.isPoint) {
                // It is written down as what they have in common.
                val point = meeting?.takeIf { it.along.isEmpty() }?.from
                if (key == common) return told(point == what.from)
                if (point == what.from) return LineCheck(Verdict.RIGHT)
            }
            return LineCheck(Verdict.START)
        }
        if (line !is MathExpr.Relation) {
            Geometry.intersection(line, scene)?.let { return LineCheck(Verdict.START) }
            Geometry.angle(line, scene)?.let { (a, b) -> value = Geometry.angle(a, b); return LineCheck(Verdict.START) }
            Geometry.distance(line, scene)?.let { (a, b) -> if (a.size != b.size) throw Unclear(); value = sqrt(Geometry.apart(a, b).toDouble()); return LineCheck(Verdict.START) }
            return found(line)
        }
        val first = line.first ?: return before?.let { links(it, line.links).also { _ -> value = before } }
        Geometry.intersection(first, scene)?.let { all -> return intersection(all, line.links) }
        Geometry.distance(first, scene)?.let { (a, b) -> if (a.size != b.size) throw Unclear(); return sqrt(Geometry.apart(a, b).toDouble()).let { value = it; links(it, line.links) } }
        Geometry.angle(first, scene)?.let { (a, b) -> return angle(Geometry.angle(a, b) ?: throw Unclear(), line.links) }
        if (first == angle && line.links.size == 1) return angle(asked!!.let { (a, b) -> Geometry.angle(a, b)!! }, line.links)
        relation(line)?.let { return told(it) }
        (first as? MathExpr.FunctionCall)?.takeIf { (it.name == "cos" || it.name == "sin") && it.power == null && it.argument is MathExpr.Symbol && asked?.size == 2 }?.let { call ->
            val (isSine, turn) = Geometry.turn(asked!![0], asked[1]) ?: return@let
            if (isSine != (call.name == "sin")) throw Unclear()
            angle = call.argument
            value = turn
            // Without the bars it may be the angle beside it.
            return links(turn, line.links).let { if (it.verdict == Verdict.WRONG && links(-turn, line.links).verdict == Verdict.RIGHT) LineCheck(Verdict.UNCLEAR) else it }
        }
        return found(line)
    }

    private fun links(of: Double, links: List<Link>): LineCheck {
        val from = Calc.Fixed(of)
        for (link in links) {
            val side = scene.tables.one(link.body)
            if (side.vars.isNotEmpty()) throw Unclear()
            val at = side.at(emptyMap())
            if (!at.isThere) throw Unclear()
            if (abs(at.value - of) > 1e-9 * (1 + abs(of)) && !Statement.Compare(from, listOf(link.sign to side), listOf(null, Statement.place(link.body))).holds(emptyMap())) return LineCheck(Verdict.WRONG, part = link.body)
        }
        return LineCheck(Verdict.RIGHT)
    }

    private fun angle(of: Double, links: List<Link>): LineCheck {
        for (link in links) {
            val plain = (link.body as? MathExpr.Postfix)?.takeIf { it.sign == MathExpr.Postfix.Sign.DEGREE }?.body as? MathExpr.Number
            if (plain == null) { links(of, listOf(link)).let { if (it.verdict != Verdict.RIGHT) return it }; continue }
            var place = 1.0
            repeat(plain.digits.substringAfter('.', "").length) { place /= 10 }
            if (abs(plain.digits.toDouble() - of * 180 / PI) > if (link.sign == Sign.ABOUT || place < 1) place * 0.51 else 1e-7) return LineCheck(Verdict.WRONG, part = link.body)
        }
        return LineCheck(Verdict.RIGHT)
    }

    private fun intersection(all: List<Flat>, links: List<Link>): LineCheck {
        if (links.size != 1 || links[0].sign != Sign.EQUAL) throw Unclear()
        val body = links[0].body
        val found = Flat.meet(all)
        val inside = (body as? MathExpr.Group)?.takeIf { it.open == Bracket.CURLY }?.body ?: body
        if (body == MathExpr.Symbol("emptyset")) return LineCheck(if (found == null) Verdict.RIGHT else Verdict.WRONG)
        val what = scene.coordinates(inside)?.let { Flat(it, emptyList()) } ?: scene.named(inside)
        if (what == null) { common = MatrixMeaning.key(inside) ?: throw Unclear(); return LineCheck(Verdict.START) }
        return LineCheck(if (found != null && Flat(found.from, found.along).isSame(what)) Verdict.RIGHT else Verdict.WRONG, part = body)
    }

    private fun relation(line: MathExpr.Relation): Boolean? {
        val link = line.links.singleOrNull() ?: return null
        val (a, b) = (scene.named(line.first!!) ?: return null) to (scene.named(link.body) ?: return null)
        if (a.size != b.size) throw Unclear()
        fun direction(of: Flat) = if (of.isLine) of.along[0] else of.normal
        return when (link.sign) {
            Sign.EQUAL, Sign.IDENTICAL -> a.isSame(b)
            Sign.PARALLEL -> a.isParallel(b)
            Sign.PERPENDICULAR -> if (a.along.size == b.along.size) Geometry.dot(direction(a), direction(b)).isZero else Elimination.rank(listOf(direction(a), direction(b))) == 1
            Sign.IN, Sign.SUBSET, Sign.SUBSET_OR_EQUAL -> b.holds(a)
            Sign.NOT_IN -> !b.holds(a)
            else -> null
        }
    }

    /** `2(1 + t) - t = 5`, `t = 3`, or x, y and z of what they have in common. */
    private fun found(line: MathExpr): LineCheck? {
        val all = asked ?: return null
        if (all.any { it.isPoint } || all.map { it.size }.distinct().size > 1) return null
        val parts = if (line is MathExpr.Listing) line.items else if (line is MathExpr.Matrix && line.kind == MathExpr.Matrix.Kind.CASES) line.rows.map { it[0] } else listOf(line)
        val says = try { Statement.AllOf(parts.map { Statement.of(it, meaning) }) } catch (_: Unclear) { return null }
        if (says.of.any { it is Statement.Value }) return null
        val names = listOf("x", "y", "z").take(all[0].size)
        val lines = all.filter { it.letter != null }
        // Both may have been written with a t.
        val own = lines.mapNotNull { it.letter }
        val others = (says.vars - names.toSet() - own.toSet()).sorted()
        val meeting = meeting
        if (says.vars.any { it in names }) {
            if (meeting == null) return null
            if (others.isNotEmpty() || says.vars.any { it in own }) return byLetters(says, names, meeting)
            // It has to be so all along it.
            return LineCheck(if (listOf(0.0, 1.37, -2.11).all { at -> says.holds(names.withIndex().associate { (i, name) -> name to near(meeting.along.withIndex().fold(meeting.from[i].toDouble()) { sum, (k, it) -> sum + it[i].toDouble() * (at + k * at * at) }) }) }) Verdict.RIGHT else Verdict.WRONG)
        }
        if (lines.isEmpty() && says.vars.isNotEmpty()) return null
        val letters = if (own.distinct().size == own.size) own else listOf(own[0]) + (others.firstOrNull() ?: "s")
        if (says.vars.any { it !in letters }) return null
        fun at(numbers: List<Double>) = says.holds(letters.zip(numbers.map(::near)).toMap(), says.vars.singleOrNull())
        val samples = listOf(listOf(0.31, 1.77), listOf(2.43, -0.59), listOf(-3.17, 4.91))
        if (meeting == null) return LineCheck(if (samples.none(::at)) Verdict.RIGHT else if (says.vars.size > 0 && letters.size > 1) Verdict.UNCLEAR else Verdict.WRONG)
        if (meeting.along.isNotEmpty()) return LineCheck(if (samples.all(::at)) Verdict.RIGHT else Verdict.WRONG)
        val numbers = lines.map { one -> one.along[0].indices.first { !one.along[0][it].isZero }.let { i -> ((meeting.from[i] - one.from[i]) / one.along[0][i]).toDouble() } }
        return LineCheck(if (at(numbers)) Verdict.RIGHT else Verdict.WRONG)
    }

    private fun near(of: Double) = Measured(of, 1e-15 * (1 + abs(of)))

    /** `x = 1 + t, y = 2 - t, z = t` */
    private fun byLetters(says: Statement.AllOf, names: List<String>, meeting: Elimination.Solutions): LineCheck {
        val letters = (says.vars - names.toSet()).toList()
        val sides = says.of.map { it as? Statement.Compare ?: throw Unclear() }.associate { one -> ((one.takeIf { it.isEquation }?.first as? Calc.Var)?.name ?: throw Unclear()) to (LinearSystem.parts(one.links[0].second) ?: throw Unclear()) }
        // One of them by itself only chooses the letter.
        if (sides.keys != names.toSet()) return LineCheck(if (sides.size == 1) Verdict.START else Verdict.UNCLEAR)
        val flat = Flat(names.map { sides.getValue(it).second }, letters.map { letter -> names.map { sides.getValue(it).first[letter] ?: Rational.ZERO } }.filter { one -> one.any { !it.isZero } })
        return LineCheck(if (flat.along.isNotEmpty() && Elimination.rank(flat.along) == flat.along.size && Flat(meeting.from, meeting.along).let { it.along.size == flat.along.size && it.isSame(flat) }) Verdict.RIGHT else Verdict.WRONG)
    }
}
