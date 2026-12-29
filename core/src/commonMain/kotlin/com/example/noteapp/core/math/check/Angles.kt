package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Bracket
import com.example.noteapp.core.math.MathExpr.Postfix
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathPrinter
import kotlinx.serialization.Serializable

/** What the 30 in `sin 30` is. */
@Serializable
enum class AngleUnit {
    /** Radians where there is a letter, and no guess at a plain number without a degree sign. */
    AUTOMATIC,
    DEGREES,
    RADIANS,
}

/** The units somebody wants their angles read in. Calculus has its own, as whoever has triangles in degrees has slopes in radians. */
@Serializable
data class Angles(val elsewhere: AngleUnit = AngleUnit.AUTOMATIC, val inCalculus: AngleUnit = AngleUnit.RADIANS) {
    fun of(use: AngleUse): AngleUnit = when (use) { AngleUse.CALCULUS -> inCalculus; AngleUse.ELSEWHERE -> elsewhere; AngleUse.NONE -> AngleUnit.AUTOMATIC }
    fun with(use: AngleUse, unit: AngleUnit): Angles = when (use) { AngleUse.CALCULUS -> copy(inCalculus = unit); AngleUse.ELSEWHERE -> copy(elsewhere = unit); AngleUse.NONE -> this }
}

/** Whether a working has anything to do with angles, and which choice is for it. */
enum class AngleUse {
    NONE, CALCULUS, ELSEWHERE;

    companion object {
        internal fun of(lines: List<MathExpr?>): AngleUse = when {
            lines.none { it != null && it.has { part -> part is MathExpr.FunctionCall && (part.name in Degrees.WAVES || part.name in Degrees.ARCS) } } -> NONE
            lines.any { it != null && Meaning.isCalculus(it) } -> CALCULUS
            else -> ELSEWHERE
        }
    }
}

internal fun MathExpr.has(what: (MathExpr) -> Boolean): Boolean = what(this) || parts.any { it.has(what) }

/**
 * A working in which angles are in degrees, written so that it can be read in radians: `sin x` becomes the sine of
 * `x°`. With x a number of degrees, `x = 30°` and `x = pi/6` both say that it is 30.
 *
 * In calculus the arc functions are left as they are: `arctan x + C` is what everybody's table has for an integral.
 */
internal class Degrees(private val lines: List<MathExpr?>) {
    private val isCalculus = lines.any { it != null && Meaning.isCalculus(it) }
    private val hadDegrees = lines.any { it != null && it.has(::isDegree) }

    /** Letters that something has the sine of, and those that belong with them: `beta = 90° - alpha`, `alpha + beta + gamma = 180`. */
    private val angles = HashSet<String>().also { all ->
        lines.forEach { line -> line?.has { if (it is MathExpr.FunctionCall && it.isWave) it.argument?.takeUnless(::isInRadians)?.let { of -> all += letters(of) }; false } }
        val sums = lines.filterNotNull().flatMap { if (it is MathExpr.Listing) it.items else listOf(it) }.filter { it is MathExpr.Relation && !it.joinsStatements && isSumOfAngles(it) }
        do {
            val before = all.size
            for (sum in sums) if (sum.has(::isDegree) || letters(sum).any { it in all } && !sum.has { it == PI }) all += letters(sum) - COUNTED
        } while (all.size > before)
    }

    /** Nothing in it is multiplied with or divided by another letter, so all of it may be angles. */
    private fun isSumOfAngles(expr: MathExpr): Boolean = when (expr) {
        is MathExpr.Number, is MathExpr.Symbol, is MathExpr.Subscript -> true
        is MathExpr.Group, is MathExpr.Sum, is MathExpr.Relation -> expr.parts.all(::isSumOfAngles)
        is Postfix -> isDegree(expr) && isSumOfAngles(expr.body)
        is MathExpr.Product -> expr.parts.all(::isSumOfAngles) && expr.parts.count { letters(it).any { name -> name !in COUNTED } } <= 1
        is MathExpr.Fraction -> isSumOfAngles(expr.over) && letters(expr.under).isEmpty()
        else -> false
    }

    /** With pi in it all of it is in radians, whatever was chosen: `sin 2 pi f t`, `omega = 2 pi f`, an integral from 0 to pi. */
    private val isAllInRadians = lines.any { line -> line != null && line.has(::saysRadians) }

    private fun saysRadians(part: MathExpr): Boolean {
        fun hasPi(of: MathExpr?) = of != null && of.has { it == PI } && !of.has(::isDegree)
        return when {
            part is MathExpr.Integral -> hasPi(part.lower) || hasPi(part.upper)
            part is MathExpr.Large && part.sign == MathExpr.Large.Sign.LIMIT -> hasPi(part.lower)
            isCalculus -> false
            part is MathExpr.FunctionCall -> part.isWave && part.argument?.let { isInRadians(it) && letters(it).isNotEmpty() } == true
            part is MathExpr.Relation -> !part.joinsStatements && hasPi(part) && !part.has { it is MathExpr.FunctionCall } && letters(part).let { all -> all.any { it in angles } && all.any { it !in angles && it !in COUNTED && it !in SOLUTIONS } }
            else -> false
        }
    }

    fun read(): List<MathExpr?> = if (isAllInRadians) lines else lines.map { it?.let(::read) }

    private fun read(expr: MathExpr): MathExpr = when {
        expr is MathExpr.FunctionCall && expr.isWave && expr.argument != null -> MathExpr.FunctionCall(expr.name, inDegrees(expr.argument), expr.lower, expr.power).also { it.tokens = expr.tokens }
        expr is MathExpr.FunctionCall && expr.isArc && !isCalculus ->
            MathExpr.Fraction(product(MathExpr.Number("180"), expr.rebuilt(::read)), PI).also { it.tokens = expr.tokens }
        expr is MathExpr.Relation && isOfAngles(expr) -> expr.rebuilt(::plain).rebuilt(::read)
        expr is MathExpr.Integral -> {
            val isAngle = expr.variable?.of?.let(::letters).orEmpty().any { it in angles }
            fun bound(of: MathExpr?) = of?.let { read(if (isAngle) plain(it) else it) }
            MathExpr.Integral(expr.sign, bound(expr.lower), bound(expr.upper), expr.body?.let(::read), expr.variable, expr.more).also { it.tokens = expr.tokens }
        }
        expr is MathExpr.Large -> MathExpr.Large(expr.sign, expr.lower?.let(::read), expr.upper?.let(::read), expr.body?.let(::read)).also { it.tokens = expr.tokens }
        // `[-cos x]_0^pi`
        expr is MathExpr.Power && expr.base is MathExpr.Subscript && expr.base.base is MathExpr.Group && letters(expr.base.base).any { it in angles } -> {
            val low = MathExpr.Subscript(read(expr.base.base), read(plain(expr.base.index))).also { it.tokens = expr.base.tokens }
            MathExpr.Power(low, read(plain(expr.exponent))).also { it.tokens = expr.tokens }
        }
        else -> expr.rebuilt(::read)
    }

    private fun inDegrees(argument: MathExpr): MathExpr {
        if (isInRadians(argument)) return argument
        val number = plain(argument).rebuilt(::read)
        return Postfix(if (number is MathExpr.Product) MathExpr.Group(Bracket.ROUND, number, Bracket.ROUND) else number, Postfix.Sign.DEGREE).also { it.tokens = argument.tokens }
    }

    /** `sin pi/2` and `sin 2 pi t`: nobody means that many degrees. */
    private fun isInRadians(argument: MathExpr): Boolean = argument.has { it == PI } && !argument.has(::isDegree) &&
        (letters(argument).isEmpty() || argument.has { it is MathExpr.Product && it.has { part -> part == PI } && letters(it).isNotEmpty() })

    /** As a number of degrees: half a turn is 180, whichever way it is written. */
    private fun plain(expr: MathExpr): MathExpr = when {
        isDegree(expr) -> plain((expr as Postfix).body)
        expr == PI -> MathExpr.Number("180").also { it.tokens = expr.tokens }
        expr is MathExpr.FunctionCall -> expr
        else -> expr.rebuilt(::plain)
    }

    /** It says which angle something is: `x = 30°`, `0 < x < 2 pi`, `K = {30°; 150°}`. */
    private fun isOfAngles(expr: MathExpr.Relation): Boolean {
        if (expr.joinsStatements || expr.has { it is MathExpr.FunctionCall && it.isWave }) return false
        if (!isCalculus && expr.has { it is MathExpr.FunctionCall && it.isArc }) return true
        if (angles.isEmpty()) return false
        val isSolutions = (expr.first as? MathExpr.Symbol)?.name in SOLUTIONS && expr.links.singleOrNull()?.let { it.sign == Sign.EQUAL && it.body is MathExpr.Group } == true
        val all = if (isSolutions) letters(expr.links[0].body) else letters(expr)
        return if (isSolutions) all.all { it in angles } else all.any { it in angles } && all.all { it in angles || it in COUNTED }
    }

    // ------------------------------------------------------------------- and back again

    /** As it was written, without the degree signs that were put in. */
    fun written(expr: MathExpr): MathExpr {
        if (isAllInRadians) return expr
        arc(expr)?.let { return it.rebuilt(::written) }
        val made = expr.rebuilt(::written)
        val of = (made as? MathExpr.FunctionCall)?.takeIf { it.isWave }?.argument
        if (of == null || !isDegree(of) || hadDegrees && letters(of).isEmpty()) return large(made)
        val number = (of as Postfix).body
        val body = if (number is MathExpr.Sum) MathExpr.Group(Bracket.ROUND, number, Bracket.ROUND) else (number as? MathExpr.Group)?.takeIf { it.body is MathExpr.Product && it.tokens == null }?.body ?: number
        return MathExpr.FunctionCall(made.name, body, made.lower, made.power).also { it.tokens = made.tokens }
    }
    private fun arc(expr: MathExpr): MathExpr? = ((expr as? MathExpr.Fraction)?.takeIf { it.under == PI }?.over as? MathExpr.Product)?.factors?.takeIf { it.size == 2 && it[0].body == MathExpr.Number("180") }?.get(1)?.body?.takeIf { it is MathExpr.FunctionCall && it.isArc }

    /** Something found out: `x = 30` is `x = 30°`. */
    fun found(expr: MathExpr, ofAngle: Boolean = false): MathExpr {
        val line = written(expr)
        if (isCalculus || isAllInRadians) return line
        fun signed(of: MathExpr): MathExpr = when {
            of is MathExpr.Number -> Postfix(of, Postfix.Sign.DEGREE)
            of is MathExpr.Fraction && of.over is MathExpr.Number && of.under is MathExpr.Number -> Postfix(MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND), Postfix.Sign.DEGREE)
            of is MathExpr.Sum && of.terms.size == 1 -> MathExpr.Sum(listOf(MathExpr.Sum.Term(of.terms[0].sign, signed(of.terms[0].body))))
            // `30 + 360k`
            of is MathExpr.Sum -> MathExpr.Sum(of.terms.map { MathExpr.Sum.Term(it.sign, signed(it.body)) })
            of is MathExpr.Product && of.factors.size == 2 && of.factors[0].body is MathExpr.Number && (of.factors[1].body as? MathExpr.Symbol)?.name in COUNTED -> MathExpr.Product(listOf(Factor(Times.NOTHING, signed(of.factors[0].body)), of.factors[1]))
            of is MathExpr.Fraction && of.under is MathExpr.Number && letters(of).let { it.size == 1 && it.single() in COUNTED } -> Postfix(MathExpr.Group(Bracket.ROUND, of, Bracket.ROUND), Postfix.Sign.DEGREE)
            else -> of
        }
        return when {
            line is MathExpr.Listing -> MathExpr.Listing(line.items.map { found(it, ofAngle) }, line.semicolons)
            line is MathExpr.Relation && (if (line.first == null) ofAngle else line.first is MathExpr.Symbol && letters(line.first).any { it in angles }) -> MathExpr.Relation(line.first, line.links.map { MathExpr.Relation.Link(it.sign, signed(it.body)) })
            // `30 < x < 150`
            line is MathExpr.Relation && line.links.size == 2 && line.first != null && line.links[0].body.let { it is MathExpr.Symbol && letters(it).any { name -> name in angles } } ->
                MathExpr.Relation(signed(line.first), line.links.map { MathExpr.Relation.Link(it.sign, signed(it.body)) })
            else -> line
        }
    }

    private fun large(expr: MathExpr): MathExpr = when (expr) {
        is MathExpr.Integral -> MathExpr.Integral(expr.sign, expr.lower?.let(::written), expr.upper?.let(::written), expr.body?.let(::written), expr.variable, expr.more)
        is MathExpr.Large -> MathExpr.Large(expr.sign, expr.lower?.let(::written), expr.upper?.let(::written), expr.body?.let(::written))
        else -> expr
    }

    /** The line put right, if it can be shown: not with 180 where somebody wrote pi. */
    fun instead(of: MathExpr, line: MathExpr?): MathExpr? = written(of).takeIf { made -> !made.has { it == MathExpr.Number("180") } || line?.has { it == MathExpr.Number("180") } == true }

    /** A slope is known only for radians, so that is what is done first. */
    fun shown(steps: List<SolvedStep>): List<SolvedStep> {
        val given = steps.firstOrNull() ?: return steps
        if (isAllInRadians) return steps
        val isAngle = arc(given.line) != null
        val all = steps.mapIndexed { i, it -> SolvedStep(it.step, if (i == 0) written(it.line) else found(it.line, isAngle), it.by?.let(::written)) }
        if (!Meaning.isCalculus(given.line)) return all
        val turned = inRadians(given.line)
        return if (MathPrinter.latex(turned) == MathPrinter.latex(given.line)) all else {
            val back = inDegreesAgain(all.last().line)
            listOf(all[0], SolvedStep(Step.IN_RADIANS, turned)) + all.drop(1) + listOfNotNull(if (all.size > 1 && back != all.last().line) SolvedStep(Step.IN_DEGREES, back) else null)
        }
    }

    /** `cos (pi x / 180)` is the `cos x` of whoever counts in degrees. */
    private fun inDegreesAgain(expr: MathExpr): MathExpr {
        val of = (expr as? MathExpr.FunctionCall)?.takeIf { it.isWave }?.argument?.takeIf { letters(it).isNotEmpty() && isInRadians(it) } ?: return expr.rebuilt(::inDegreesAgain)
        val size = try { Form.of(Calc.Div(Meaning.reading(isRadian = true).of(of), Calc.Fixed(kotlin.math.PI / 180))).written() } catch (_: Unclear) { return expr } catch (_: OutOfReach) { return expr }
        if (size.has { it == PI }) return expr
        return MathExpr.FunctionCall(expr.name, if (size is MathExpr.Sum) MathExpr.Group(Bracket.ROUND, size, Bracket.ROUND) else size, expr.lower, expr.power)
    }

    private fun inRadians(expr: MathExpr): MathExpr = when {
        isDegree(expr) && letters(expr).isNotEmpty() -> try { Form.of(Meaning.reading(isRadian = true).of(expr)).written().let { if (it is MathExpr.Sum) MathExpr.Group(Bracket.ROUND, it, Bracket.ROUND) else it } } catch (_: Unclear) { expr } catch (_: OutOfReach) { expr }
        expr is MathExpr.Integral -> MathExpr.Integral(expr.sign, expr.lower, expr.upper, expr.body?.let(::inRadians), expr.variable, expr.more)
        expr is MathExpr.Large -> MathExpr.Large(expr.sign, expr.lower, expr.upper, expr.body?.let(::inRadians))
        else -> expr.rebuilt(::inRadians)
    }

    private val MathExpr.FunctionCall.isInverse get() = (power as? MathExpr.Sum)?.terms?.singleOrNull()?.let { it.sign == MathExpr.Sum.Sign.MINUS && it.body == MathExpr.Number("1") } == true
    private val MathExpr.FunctionCall.isWave get() = name in WAVES && !isInverse
    private val MathExpr.FunctionCall.isArc get() = name in ARCS || name in WAVES && isInverse

    companion object {
        val WAVES = setOf("sin", "cos", "tan", "tg", "cot", "cotg", "sec", "csc")
        val ARCS = setOf("arcsin", "arccos", "arctan", "arctg", "arccot", "arccotg")
        private val SOLUTIONS = setOf("K", "P", "S", "L")
        /** Letters for any whole number: `x = 30° + k 360°`. */
        private val COUNTED = setOf("k", "n", "m")
        private val PI = MathExpr.Symbol("pi")
        private fun isDegree(expr: MathExpr) = expr is Postfix && expr.sign == Postfix.Sign.DEGREE
        private fun product(a: MathExpr, b: MathExpr) = MathExpr.Product(listOf(Factor(Times.NOTHING, a), Factor(Times.DOT, b)))
        private fun letters(expr: MathExpr): Set<String> = when (expr) {
            is MathExpr.Symbol -> if (expr.style == MathExpr.Symbol.Style.PLAIN && expr.name !in setOf("pi", "e", "infty", "emptyset")) setOf(expr.name) else emptySet()
            is MathExpr.Subscript -> letters(expr.base)
            else -> expr.parts.flatMapTo(HashSet(), ::letters)
        }
    }
}
