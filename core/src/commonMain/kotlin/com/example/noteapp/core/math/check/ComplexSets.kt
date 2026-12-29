package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.random.Random

/** Where z may be in the plane: `|z - 1 - i| = 2` is a circle, `Re z > 1` one side of a line. */
internal object ComplexSets {
    private val Z = MathExpr.Symbol("z")
    private val X = MathExpr.Symbol("x")
    private val Y = MathExpr.Symbol("y")
    private val ORDERED = setOf(Sign.LESS, Sign.GREATER, Sign.AT_MOST, Sign.AT_LEAST)

    private fun isBar(of: MathExpr) = of is MathExpr.Accent && (of.kind == MathExpr.Accent.Kind.BAR || of.kind == MathExpr.Accent.Kind.OVERLINE)
    private fun isPart(of: MathExpr) = of == MathExpr.Symbol("Re") || of == MathExpr.Symbol("Im")
    /** Something in it makes a real number of z, or could. */
    private fun isOfPoints(line: MathExpr) = line is MathExpr.Relation && line.first != null && line.has { it == Z } && !line.has { it is MathExpr.Symbol && it != Z && it != ComplexMeaning.I && !isPart(it) && it.name != "pi" || it is MathExpr.Subscript } &&
        line.links.all { it.sign == Sign.EQUAL || it.sign in ORDERED } && line.has { it is MathExpr.Group && it.open == Bracket.BAR || isBar(it) || isPart(it) }

    fun isAbout(lines: List<MathExpr>): Boolean = lines.any { line -> isOfPoints(line) && (line.has { isBar(it) || isPart(it) } || lines.any { other -> other !== line && other.has { it == Y || it == X } }) }

    /** [holds] at a point. For an equation it is the sign of the one side less the other. */
    class Points(val at: Int, private val side: (Double, Double) -> Int) {
        /** Whether a line in x and y, or one more in z, says the same. Null when it is about something else. */
        fun checked(line: MathExpr, meaning: ComplexMeaning): Boolean? {
            // A centre and a radius do not say which side is meant.
            circle(line)?.let { (x, y, r) -> return isSame(isEitherSide = true) { a, b -> sign((a - x) * (a - x) + (b - y) * (b - y) - r * r) } }
            if (line !is MathExpr.Relation || line.first == null || line.has { it is MathExpr.Subscript }) return null
            val isOfZ = line.has { it == Z }
            if (!isOfZ && !line.has { it == X || it == Y }) return null
            // `z = x + iy`
            if (line.first == Z && line.links[0].body.has { it == ComplexMeaning.I }) return null
            return isSame(other = side(line, meaning) ?: return null)
        }

        /** Where the one begins or ends the other has to as well. */
        private fun isSame(isEitherSide: Boolean = isEquation, other: (Double, Double) -> Int): Boolean {
            val random = Random(5)
            var edges = 0
            var flips = 0
            fun point() = random.nextDouble(-9.0, 9.0) to random.nextDouble(-9.0, 9.0)
            for (round in 0 until 1500) {
                val (a, b) = point() to point()
                fun along(t: Double) = a.first + t * (b.first - a.first) to a.second + t * (b.second - a.second)
                for ((one, two) in listOf(side to other, other to side)) {
                    fun at(of: (Double, Double) -> Int, t: Double) = along(t).let { (x, y) -> of(x, y) }
                    val from = at(one, 0.0)
                    if (from == at(one, 1.0)) continue
                    var (low, high) = 0.0 to 1.0
                    repeat(40) { val middle = (low + high) / 2; if (at(one, middle) == from) low = middle else high = middle }
                    val (before, after) = at(two, low - 1e-7) to at(two, high + 1e-7)
                    if (before == after) return false
                    edges++
                    if (before != from) flips++
                }
                if (edges > 160) break
            }
            if (edges == 0) throw Unclear()
            return flips == 0 || flips == edges && isEitherSide
        }
        var isEquation = false
    }

    private fun sign(of: Double) = if (of > 0) 1 else 0

    private fun side(line: MathExpr.Relation, meaning: ComplexMeaning): ((Double, Double) -> Int)? {
        val sides = listOf(line.first!!) + line.links.map { it.body }
        fun values(x: Double, y: Double) = mapOf("z" to Complex(x, y), "x" to Complex(x, 0.0), "y" to Complex(y, 0.0)).let { at -> sides.map { meaning.of(it, at) } }
        val tried = listOf(values(0.7, -1.3), values(2.1, 0.9))
        // An equation for z itself, `z^2 = |z|`, is of another kind.
        if (tried.any { all -> all.any { !it.isReal } }) return null
        val signs = line.links.map { it.sign }
        if (signs.singleOrNull() == Sign.EQUAL) return { x, y -> values(x, y).let { (a, b) -> sign(a.re - b.re) } }
        if (signs.any { it !in ORDERED }) return null
        return { x, y -> values(x, y).let { all -> if (signs.indices.all { i -> if (signs[i] == Sign.LESS || signs[i] == Sign.AT_MOST) all[i].re < all[i + 1].re else all[i].re > all[i + 1].re }) 1 else 0 } }
    }

    fun of(line: MathExpr, at: Int, meaning: ComplexMeaning): Points? {
        if (!isOfPoints(line)) return null
        return Points(at, try { side(line as MathExpr.Relation, meaning) } catch (_: Unclear) { null } ?: return null).also { it.isEquation = (line as MathExpr.Relation).links[0].sign == Sign.EQUAL }
    }

    /** `S = [1; 1], r = 2` */
    private fun circle(line: MathExpr): Triple<Double, Double, Double>? {
        val items = (line as? MathExpr.Listing)?.items?.takeIf { it.size == 2 }?.map { (it as? MathExpr.Relation)?.takeIf { one -> one.links.size == 1 } ?: return null } ?: return null
        val centre = ((items[0].links[0].body as? MathExpr.Group)?.body as? MathExpr.Listing)?.items?.takeIf { it.size == 2 } ?: return null
        if (items[1].first != MathExpr.Symbol("r")) return null
        val meaning = ComplexMeaning(false)
        val (x, y, r) = (centre + items[1].links[0].body).map { meaning.of(it, emptyMap()).re }
        return Triple(x, y, r)
    }

    // ---------------------------------------------------------------------- solving

    private class Part(val a: Gauss, val b: Gauss, val times: Rational)
    private val ONE = MathExpr.Number("1")
    private val NONE = Gauss(Rational.ZERO)

    /** `a z + b`, exactly. */
    private fun linear(of: MathExpr): Pair<Gauss, Gauss>? = when {
        of == Z -> Gauss(Rational.ONE) to NONE
        ComplexSolver.literal(of) != null -> NONE to ComplexSolver.literal(of)!!
        of is MathExpr.Group && of.open == Bracket.ROUND -> linear(of.body)
        of is Sum -> of.terms.fold((NONE to NONE) as Pair<Gauss, Gauss>?) { all, term -> linear(term.body)?.let { (a, b) -> all?.let { if (term.sign == Sum.Sign.MINUS) it.first - a to it.second - b else if (term.sign == null || term.sign == Sum.Sign.PLUS) it.first + a to it.second + b else null } } }
        of is MathExpr.Product && of.factors.all { it.times == Times.NOTHING || it.times == Times.DOT } -> of.factors.map { linear(it.body) ?: return null }.reduce { p, q -> if (!p.first.isZero && !q.first.isZero) return null else (p.first * q.second + p.second * q.first) to p.second * q.second }
        of is MathExpr.Fraction -> linear(of.under)?.takeIf { it.first.isZero && !it.second.isZero }?.let { under -> linear(of.over)?.let { it.first / under.second to it.second / under.second } }
        else -> null
    }

    /** `k |a z + b|`, or a number that is not negative. */
    private fun length(of: MathExpr): Part? {
        if (of is MathExpr.Group && of.open == Bracket.BAR) return linear(of.body)?.let { Part(it.first, it.second, Rational.ONE) }
        if (of is MathExpr.Product && of.factors.size == 2) return ComplexSolver.literal(of.factors[0].body)?.takeIf { it.isReal && it.re.sign > 0 }?.let { by -> length(of.factors[1].body)?.let { Part(it.a, it.b, it.times * by.re) } }
        return ComplexSolver.literal(of)?.takeIf { it.isReal && it.re.sign >= 0 }?.let { Part(NONE, it, Rational.ONE) }
    }

    /** `p x + q y + c` */
    private fun real(of: MathExpr): List<Rational>? = when {
        of is MathExpr.Product && isPart(of.factors[0].body) && of.factors.size == 2 -> linear(of.factors[1].body)?.let { (a, b) -> if (of.factors[0].body == MathExpr.Symbol("Re")) listOf(a.re, -a.im, b.re) else listOf(a.im, a.re, b.im) }
        of is Sum || isBar(of) || of == Z || ComplexSolver.literal(of) != null -> both(of)?.takeIf { (_, im) -> im.all { it.isZero } }?.first
        else -> null
    }

    /** What is real of it and what goes with i, each as `p x + q y + c`: for `z + \bar z`. */
    private fun both(of: MathExpr): Pair<List<Rational>, List<Rational>>? = when {
        isBar(of) -> both((of as MathExpr.Accent).body)?.let { (re, im) -> re to im.map { -it } }
        of is Sum -> of.terms.map { term -> (both(term.body) ?: real(term.body)?.let { it to List(3) { Rational.ZERO } } ?: return null).let { (re, im) -> if (term.sign == Sum.Sign.MINUS) re.map { -it } to im.map { -it } else re to im } }.reduce { p, q -> p.first.zip(q.first) { a, b -> a + b } to p.second.zip(q.second) { a, b -> a + b } }
        else -> linear(of)?.let { (a, b) -> listOf(a.re, -a.im, b.re) to listOf(a.im, a.re, b.im) }
    }

    private fun relation(a: MathExpr, sign: Sign, b: MathExpr) = MathExpr.Relation(a, listOf(Link(sign, b)))
    private fun squared(of: MathExpr) = MathExpr.Power(MathSolver.grouped(of).let { if (it is MathExpr.Fraction) MathExpr.Group(Bracket.ROUND, it, Bracket.ROUND) else it }, MathExpr.Number("2"))
    private fun inXY(p: Rational, q: Rational, c: Rational) = Elimination.sum(listOf(p, q), listOf("x", "y")).let { left -> if (p.isZero && q.isZero) MathSolver.number(c) else if (c.isZero) left else Sum((if (left is Sum) left.terms else listOf(Sum.Term(null, left))) + Sum.Term(if (c.sign < 0) Sum.Sign.MINUS else Sum.Sign.PLUS, c.written())) }

    /** Null for what is no circle and no line. */
    fun solve(line: MathExpr): List<SolvedStep>? {
        if (!isOfPoints(line)) return null
        val relation = line as MathExpr.Relation
        val steps = ArrayList<SolvedStep>()
        val sides = listOf(relation.first!!) + relation.links.map { it.body }
        val signs = relation.links.map { it.sign }
        if (sides.size == 3) {
            // `1 < |z - i| < 3`
            val (low, middle, high) = sides.map { length(it) ?: return null }
            if (signs.any { it !in ORDERED } || !low.a.isZero || !high.a.isZero || middle.a.isZero || (signs[0] in listOf(Sign.LESS, Sign.AT_MOST)) != (signs[1] in listOf(Sign.LESS, Sign.AT_MOST))) return null
            val square = squares(middle)
            steps += SolvedStep(Step.X_AND_Y, MathExpr.Relation(sides[0], listOf(Link(signs[0], split(middle)), relation.links[1])))
            steps += SolvedStep(Step.SQUARED_LENGTHS, MathExpr.Relation(squared(sides[0]), listOf(Link(signs[0], square), Link(signs[1], squared(sides[2])))))
            steps += SolvedStep(Step.RING, MathExpr.Relation(squared(sides[0]), steps.last().line.let { (it as MathExpr.Relation).links }))
            return steps.dropLast(1) + SolvedStep(Step.RING, centred(middle, sides[0], signs[0], sides[2], signs[1]) ?: return null)
        }
        val sign = signs.singleOrNull() ?: return null
        val (left, right) = length(sides[0]) to length(sides[1])
        if (left != null && right != null) {
            steps += SolvedStep(Step.X_AND_Y, relation(split(left), sign, split(right)))
            steps += SolvedStep(Step.SQUARED_LENGTHS, relation(squares(left), sign, squares(right)))
            // `q (x^2 + y^2) + a x + b y + c`, the one side less the other.
            fun all(of: Part) = (of.times * of.times).let { by -> listOf(of.a.square, (of.a.re * of.b.re + of.a.im * of.b.im) * TWO, (of.a.re * of.b.im - of.a.im * of.b.re) * TWO, of.b.square).map { it * by } }
            val (q, a, b, c) = all(left).zip(all(right)) { p, r -> p - r }
            if (q.isZero) return line(steps, a, b, c, sign)
            val (x, y) = -(a / (q * TWO)) to -(b / (q * TWO))
            val square = x * x + y * y - c / q
            if (square.sign <= 0) return null
            val turned = if (q.sign < 0) MathSolver.TURNED[sign] ?: sign else sign
            val whole = relation(centredSquares(x, y), turned, square.written())
            if (MathPrinter.latex(whole) != MathPrinter.latex(steps.last().line)) steps += SolvedStep(Step.SIMPLIFY, whole)
            val step = if (turned == Sign.EQUAL) Step.CIRCLE else if (turned == Sign.LESS || turned == Sign.AT_MOST) Step.DISC else Step.OUTSIDE_CIRCLE
            val size = ComplexFunctions.surd(kotlin.math.sqrt(square.toDouble())) ?: MathExpr.Root(square.written())
            steps += SolvedStep(step, MathExpr.Listing(listOf(relation(MathExpr.Symbol("S"), Sign.EQUAL, MathExpr.Group(Bracket.SQUARE, MathExpr.Listing(listOf(x, y).map(MathSolver::number), semicolons = true), Bracket.SQUARE)), relation(MathExpr.Symbol("r"), Sign.EQUAL, size))))
            return steps
        }
        val (p, r) = (real(sides[0]) ?: return null) to (real(sides[1]) ?: return null)
        steps += SolvedStep(Step.X_AND_Y, relation(inXY(p[0], p[1], p[2]), sign, inXY(r[0], r[1], r[2])))
        val less = p.zip(r) { one, two -> one - two }
        return line(steps, less[0], less[1], less[2], sign)
    }

    private val TWO = Rational.of(2)

    /** `a x + b y + c` and nothing: solved for y, or for x where there is no y. */
    private fun line(steps: ArrayList<SolvedStep>, a: Rational, b: Rational, c: Rational, sign: Sign): List<SolvedStep>? {
        if (a.isZero && b.isZero) return null
        val by = if (b.isZero) a else b
        val turned = if (by.sign < 0) MathSolver.TURNED[sign] ?: sign else sign
        val right = if (b.isZero) MathSolver.number(-c / a) else inXY(-a / b, Rational.ZERO, -c / b)
        val whole = relation(if (b.isZero) X else Y, turned, right)
        steps += SolvedStep(if (sign == Sign.EQUAL) Step.STRAIGHT_LINE else Step.HALF_PLANE, whole)
        return steps
    }

    /** `|(x - 1) + i (y + 2)|` */
    private fun split(of: Part): MathExpr {
        if (of.a.isZero) return MathSolver.number(of.b.re)
        val (re, im) = parts(of)
        val turned = MathExpr.Product(listOf(Factor(Times.NOTHING, ComplexMeaning.I), Factor(Times.NOTHING, MathSolver.grouped(im))))
        val length = MathExpr.Group(Bracket.BAR, Sum(listOf(Sum.Term(null, MathSolver.grouped(re)), Sum.Term(Sum.Sign.PLUS, turned))), Bracket.BAR)
        return if (of.times == Rational.ONE) length else MathExpr.Product(listOf(Factor(Times.NOTHING, of.times.written()), Factor(Times.NOTHING, length)))
    }
    private fun parts(of: Part) = inXY(of.a.re, -of.a.im, of.b.re) to inXY(of.a.im, of.a.re, of.b.im)
    private fun squares(of: Part): MathExpr {
        if (of.a.isZero) return squared(MathSolver.number(of.b.re))
        val (re, im) = parts(of)
        val sum = Sum(listOf(Sum.Term(null, squared(re)), Sum.Term(Sum.Sign.PLUS, squared(im))))
        return if (of.times == Rational.ONE) sum else MathExpr.Product(listOf(Factor(Times.NOTHING, squared(of.times.written())), Factor(Times.NOTHING, MathSolver.grouped(sum))))
    }
    private fun centredSquares(x: Rational, y: Rational) = Sum(listOf(Sum.Term(null, squared(inXY(Rational.ONE, Rational.ZERO, -x))), Sum.Term(Sum.Sign.PLUS, squared(inXY(Rational.ZERO, Rational.ONE, -y)))))

    /** What lies between two circles, by the distance from their centre. */
    private fun centred(of: Part, low: MathExpr, first: Sign, high: MathExpr, second: Sign): MathExpr? {
        val centre = (NONE - of.b) / of.a
        if (of.a.square != Rational.ONE || of.times != Rational.ONE) return null
        return MathExpr.Relation(squared(low), listOf(Link(first, centredSquares(centre.re, centre.im)), Link(second, squared(high))))
    }
}
