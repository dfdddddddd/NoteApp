package com.example.noteapp.core.math.graph

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathText
import com.example.noteapp.core.math.check.Calc
import com.example.noteapp.core.math.check.Measured
import com.example.noteapp.core.math.check.Meaning
import com.example.noteapp.core.math.check.OutOfReach
import com.example.noteapp.core.math.check.Unclear
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * An equation that can be drawn. Read once with [read] and then worked out at as many places as it
 * takes. Every letter but the two of the axes is a [Slider letter][letters].
 *
 * Angles are in radians, as on every graph with numbers on its axis.
 */
class GraphEquation private constructor(
    /** How the curve is found. */
    val kind: Kind,
    /** What the axes are called: `x` and `y`, or `t` and `s` for `s(t) = ...`. */
    val across: String,
    val up: String,
    /** What can be set, in the order it is written. */
    val letters: List<Letter>,
    private val value: (DoubleArray) -> Double,
) {
    enum class Kind { /** y = f(x) */ Y_OF_X, /** x = f(y) */ X_OF_Y, /** Where both sides are the same: a circle. */ BOTH }

    /** [key] is what it is stored under and never changes; [shown] is how it is written: `α`. */
    data class Letter(val key: String, val shown: String)

    sealed interface Reading {
        class Good(val equation: GraphEquation) : Reading
        data class Bad(val problem: Problem) : Reading
    }

    enum class Problem {
        /** Nothing was typed. */
        EMPTY,
        /** It cannot be read as maths, or could be read in two ways. */
        UNREADABLE,
        /** `<` or `>`, or more than one equation. */
        NOT_ONE_EQUATION,
        /** There is no x or y in it. */
        NO_AXIS,
        /** More letters than there is room for sliders. */
        TOO_MANY_LETTERS,
        /** Maths that is understood but not drawn: a slope of an unknown function, a matrix. */
        CANNOT_DRAW,
    }

    /**
     * With the letters fixed, a function of one or two numbers: of the other axis, or - for
     * [Kind.BOTH] - how far the sides are apart at a place. Not a number where it has no value.
     */
    internal fun with(values: Map<String, Double>): (Double, Double) -> Double {
        val known = DoubleArray(2 + letters.size) { if (it < 2) 0.0 else values[letters[it - 2].key] ?: 1.0 }
        return { x, y -> known[0] = x; known[1] = y; value(known) }
    }

    companion object {
        const val MOST_LETTERS = 6
        const val LONGEST = 300

        fun read(typed: String): Reading = try {
            when {
                typed.isBlank() -> Reading.Bad(Problem.EMPTY)
                typed.length > LONGEST -> Reading.Bad(Problem.UNREADABLE)
                else -> Reading.Good(readOrStop(typed))
            }
        } catch (stop: Stop) {
            Reading.Bad(stop.problem)
        } catch (_: Unclear) {
            Reading.Bad(Problem.UNREADABLE)
        } catch (_: OutOfReach) {
            Reading.Bad(Problem.CANNOT_DRAW)
        } catch (_: ArithmeticException) {
            Reading.Bad(Problem.CANNOT_DRAW)
        }

        private class Stop(val problem: Problem) : Exception()

        private fun readOrStop(typed: String): GraphEquation {
            val parsed = MathParser(decimalComma = true).parse(TypedMaths.latex(typed.trim()))
            val expr = (parsed as? MathParse.Good)?.expr ?: throw Stop(Problem.UNREADABLE)
            if (expr is MathExpr.Listing || expr.has { it is MathExpr.Missing }) throw Stop(Problem.NOT_ONE_EQUATION.takeIf { expr is MathExpr.Listing } ?: Problem.UNREADABLE)
            if (expr !is MathExpr.Relation) return of(Kind.Y_OF_X, null, expr)
            val link = expr.links.singleOrNull()?.takeIf { it.sign == MathExpr.Relation.Sign.EQUAL } ?: throw Stop(Problem.NOT_ONE_EQUATION)
            val left = expr.first ?: throw Stop(Problem.NOT_ONE_EQUATION)
            val right = link.body
            named(left)?.let { (up, across) -> return of(Kind.Y_OF_X, null, right, across, up) }
            for ((alone, other) in listOf(left to right, right to left)) {
                val letter = (alone as? MathExpr.Symbol)?.name ?: continue
                if (letter == "y" && !other.mentions("y")) return of(Kind.Y_OF_X, null, other)
                if (letter == "x" && !other.mentions("x")) return of(Kind.X_OF_Y, null, other)
            }
            if (!expr.mentions("x") && !expr.mentions("y")) throw Stop(Problem.NO_AXIS)
            return of(Kind.BOTH, left, right)
        }

        /** `f(x)` or `s(t)`: what it is called and what it goes by. */
        private fun named(expr: MathExpr): Pair<String, String>? {
            val factors = (expr as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[1].times == MathExpr.Product.Times.NOTHING } ?: return null
            val name = (factors[0].body as? MathExpr.Symbol)?.name ?: return null
            val group = (factors[1].body as? MathExpr.Group)?.takeIf { it.open == MathExpr.Bracket.ROUND && it.close == MathExpr.Bracket.ROUND } ?: return null
            val by = (group.body as? MathExpr.Symbol)?.name ?: return null
            // x(y + 1) = 2 is a product, and y(x) = is how some write a function.
            if (name == by || name == "x" || by == "e" || by == "pi" || by == "i" || by.length > 1) return null
            return MathText.of(factors[0].body) to by
        }

        /** The curve where [left] is [right], or, without a [left], the graph of [right]. */
        private fun of(kind: Kind, left: MathExpr?, right: MathExpr, across: String = "x", up: String = "y"): GraphEquation {
            val meaning = Meaning.reading(isRadian = true)
            val sides = listOfNotNull(left, right).map { meaning.of(it) }
            if (sides.any { side -> side.any { it is Calc.Indefinite || it is Calc.Infinite || it is Calc.Var && it.call != null } }) throw Stop(Problem.CANNOT_DRAW)
            val axes = when (kind) { Kind.Y_OF_X -> listOf(across); Kind.X_OF_Y -> listOf("y"); Kind.BOTH -> listOf("x", "y") }
            val keys = sides.flatMapTo(LinkedHashSet()) { it.vars } - axes.toSet()
            if (kind == Kind.Y_OF_X && across == "x" && "y" in keys) return of(Kind.BOTH, MathExpr.Symbol("y"), right)
            if (keys.size > MOST_LETTERS) throw Stop(Problem.TOO_MANY_LETTERS)
            val places = HashMap<String, Int>()
            when (kind) { Kind.Y_OF_X -> places[across] = 0; Kind.X_OF_Y -> places["y"] = 1; Kind.BOTH -> { places["x"] = 0; places["y"] = 1 } }
            keys.forEachIndexed { i, key -> places[key] = i + 2 }
            val worked = sides.map { compile(it, places) }
            val value: (DoubleArray) -> Double = if (worked.size == 1) worked[0] else { at -> worked[0](at) - worked[1](at) }
            return GraphEquation(kind, across, up, keys.map { Letter(it, shown(it)) }, value)
        }

        private fun shown(key: String): String = MathParser().parse(key).orNull()?.let(MathText::of) ?: key

        private fun MathExpr.has(what: (MathExpr) -> Boolean): Boolean = what(this) || parts.any { it.has(what) }
        private fun MathExpr.mentions(letter: String) = has { it is MathExpr.Symbol && it.name == letter }

        /**
         * [Calc] keeps account of how exact each number is, which a line two pixels wide has no use for
         * and which is too slow to do thousands of times while a finger is on a slider.
         */
        private fun compile(calc: Calc, places: Map<String, Int>): (DoubleArray) -> Double {
            fun of(part: Calc) = compile(part, places)
            return when (calc) {
                is Calc.Num -> calc.value.toDouble().let { value -> { value } }
                is Calc.Fixed -> calc.value.let { value -> { value } }
                is Calc.Var -> places.getValue(calc.name).let { place -> { it[place] } }
                is Calc.Add -> calc.terms.map(::of).toTypedArray().let { terms -> { at -> var sum = 0.0; for (term in terms) sum += term(at); sum } }
                is Calc.Mul -> { val a = of(calc.a); val b = of(calc.b); { at -> a(at) * b(at) } }
                is Calc.Div -> { val a = of(calc.a); val b = of(calc.b); { at -> b(at).let { if (it == 0.0) Double.NaN else a(at) / it } } }
                is Calc.Pow -> { val a = of(calc.a); val b = of(calc.b); { at -> a(at).pow(b(at)) } }
                is Calc.Root -> {
                    val a = of(calc.a)
                    val degree = calc.degree
                    if (degree == 2) { at -> sqrt(a(at)) }
                    else { at -> a(at).let { if (it < 0 && degree % 2 == 1) -(-it).pow(1.0 / degree) else it.pow(1.0 / degree) } }
                }
                is Calc.Fn -> {
                    val a = of(calc.a)
                    val f = calc.of
                    if (calc.name == "exp") { at -> exp(a(at)) }
                    // A factorial has a value at whole numbers only: there is no line to draw between them.
                    else if (calc.isWhole) { at -> a(at).let { x -> if (x.isFinite() && x == x.roundToLong().toDouble()) reached { f(x) } else Double.NaN } }
                    else { at -> reached { f(a(at)) } }
                }
                is Calc.Derived -> of(calc.worked)
                is Calc.Infinite, is Calc.Indefinite -> throw Stop(Problem.CANNOT_DRAW)
                // Areas, limits and sums are worked out as elsewhere in the app.
                is Calc.Definite, is Calc.Between, is Calc.Limit, is Calc.Series -> { at ->
                    reached { try { calc.at(places.mapValues { Measured(at[it.value], 0.0) }).value } catch (_: Unclear) { Double.NaN } }
                }
            }
        }

        private inline fun reached(work: () -> Double): Double = try { work() } catch (_: OutOfReach) { Double.NaN }
    }
}
