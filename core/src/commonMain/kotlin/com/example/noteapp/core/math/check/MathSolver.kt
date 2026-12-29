package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Product.Factor
import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.math.MathExpr.Relation.Link
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathExpr.Sum
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** What is done in a step, for whoever puts it into words. */
enum class Step {
    /** What is to be solved. */
    GIVEN,
    /** What the unknown must not be, since something is divided by it. */
    NOT_ALLOWED,
    /** Both sides times something, to be rid of the fractions. */
    MULTIPLY,
    /** Brackets multiplied out, what belongs together put together. */
    SIMPLIFY,
    /** What has the unknown on one side, the rest on the other. */
    COLLECT,
    /** Everything on one side. */
    TO_ZERO,
    DIVIDE,
    /** Divided by a negative number, which turns < round. */
    DIVIDE_AND_TURN,
    FACTOR,
    DISCRIMINANT,
    FORMULA,
    /** Both sides squared, or to a higher power. Something may come in by it. */
    RAISE,
    LOGARITHM,
    /** To a base below 1, which turns < round. */
    LOGARITHM_AND_TURN,
    EXPONENTIAL,
    /** For which numbers a logarithm or a root means anything. */
    DOMAIN,
    /** Where both sides of an inequality are the same: only there can it begin or cease to be so. */
    SAME_AT,
    /** One unknown got rid of. */
    ELIMINATE,
    /** What is known put in. */
    SUBSTITUTE,
    RESULT,
    /** The result as a decimal number. */
    ABOUT,
    /** Found, but it solves only the later lines and not the first. */
    THROWN_OUT,
    NO_SOLUTION,
    ALWAYS,
    /** Found by trying numbers. There may be more of them. */
    BY_TRYING,
    /** `(u + v)' = u' + v'` */
    SUM_RULE,
    PRODUCT_RULE,
    QUOTIENT_RULE,
    CHAIN_RULE,
    /** The slopes that everyone knows put in. */
    DERIVE,
    /** An integral for each term. */
    TERM_BY_TERM,
    /** Another letter for a part of it: `t = x^2`. */
    SUBSTITUTE_FOR,
    SUBSTITUTE_BACK,
    /** `int u v' = u v - int u' v` */
    BY_PARTS,
    PARTIAL_FRACTIONS,
    /** What has this slope is known. */
    INTEGRATE,
    /** The integral is found first, and its bounds put in after that. */
    WITHOUT_BOUNDS,
    WITH_BOUNDS,
    /** The upper bound put in, less the lower one. */
    BOUNDS,
    /** What the letter goes to put in for it. */
    PUT_IN,
    /** What is above and below the line taken out of both. */
    CANCEL,
    /** Both above and below divided by the highest power. */
    DIVIDE_BY_HIGHEST,
    /** The slopes of both in the place of what is above and below. */
    L_HOPITAL,
    /** Each term of a sum written out. */
    ADD_UP,
    /** By the formula for a sum of powers. */
    SUM_FORMULA,
    /** By numbers, with no other way known. */
    NUMERICALLY,
    /** Degrees written as radians, for which alone the slopes are known. */
    IN_RADIANS,
    /** And what came of it, in degrees again. */
    IN_DEGREES,
    /** The tables in the place of their letters. */
    SUBSTITUTE_KNOWN,
    /** Two tables added place by place. */
    EACH_ADDED,
    /** Everything in the table times a number. */
    EACH_TIMES,
    ROWS_BY_COLUMNS,
    /** What was written out added up. */
    ADDED_UP,
    /** A power of a matrix as a product. */
    AS_PRODUCT,
    /** Rows written as columns. */
    TRANSPOSE,
    /** `ad - bc` */
    DETERMINANT,
    /** A determinant along its first row. */
    EXPAND,
    /** One over the determinant, times what the smaller determinants make. */
    INVERSE,
    /** The determinant is 0. */
    NO_INVERSE,
    DOT,
    CROSS,
    LENGTH,
    /** An equation for each row. */
    AS_EQUATIONS,
    /** Everything in metres, kilograms and seconds. */
    IN_BASE_UNITS,
    /** Another law that is needed. */
    LAW,
    /** One that goes with what is given and what is asked for. */
    KNOWN_FORMULA,
    /** `g h = 1/2 v^2` */
    CANCEL_LETTER,
    /** The law turned round, so that what is looked for stands alone. */
    REARRANGE,
    /** The numbers with their units for the letters. */
    PUT_IN_NUMBERS,
    /** Every part of one complex number times every part of the other. */
    MULTIPLY_OUT,
    /** `i^2 = -1` put in. */
    I_SQUARED,
    /** Over and under times what is under with its other sign: `3 + i` for `3 - i`. */
    CONJUGATE,
    /** `3 - 4i` for `3 + 4i` */
    MIRROR,
    /** The length of a complex number. */
    MODULUS,
    /** Its angle. */
    ARGUMENT,
    /** A power by way of the square. */
    AS_SQUARES,
    /** What has y on one side with dy, what has x on the other with dx. */
    SEPARATE,
    INTEGRATE_BOTH,
    /** Both sides times what makes the left one the slope of a product. */
    INTEGRATING_FACTOR,
    /** The values that are given for x and y. */
    PUT_IN_VALUES,
    CONSTANT,
    /** `lambda^2` for `y''`, `lambda` for `y'` and 1 for y. */
    CHARACTERISTIC,
    /** The solution that belongs to the roots. */
    FROM_ROOTS,
    /** First with 0 on the right side. */
    WITHOUT_RIGHT_SIDE,
    /** One solution of the whole equation. */
    PARTICULAR,
    /** Both of them together. */
    ADD_BOTH,
    /** The equation for the letter that was put for something else. */
    NEW_EQUATION,
    /** What the slopes of the constants have to do when those may go along with x. */
    VARY_CONSTANTS,
    CONSTANT_SLOPES,
    /** One equation for one of two functions. */
    ONE_FUNCTION,
    /** The other one, by way of the first. */
    OTHER_FUNCTION,
    /** `n! / (k! (n - k)!)` */
    COUNT_WAYS,
    /** All numbers added up, by how many there are. */
    MEAN,
    /** The numbers in order, and the one in the middle. */
    MEDIAN,
    /** The one that is there most often. */
    MODE,
    /** How far they are from the mean, squared, on average. */
    VARIANCE,
    DEVIATION,
    /** One less how likely the opposite is. */
    OPPOSITE,
    /** Both added, less what was counted twice. */
    EITHER,
    BOTH,
    /** How likely both are, by how likely the condition is. */
    GIVEN_THAT,
    /** Each way it can come about, added up. */
    EACH_CASE,
    /** So often it happens in n tries. */
    BINOMIAL,
    /** The formula of another distribution. */
    DISTRIBUTION,
    /** So many standard deviations from the mean, which is what the table is for. */
    STANDARDIZE,
    COUNT_ALL,
    /** `S_xy`: how x and y are away from their means at once. */
    SPREAD_TOGETHER,
    SPREAD_OF_ONE,
    CORRELATION,
    SLOPE_OF_LINE,
    START_OF_LINE,
    LINE_OF_BEST_FIT,
    TEST_VALUE,
    /** Out of the table. */
    CRITICAL_VALUE,
    REJECTED,
    NOT_REJECTED,
    /** Where the mean lies. */
    INTERVAL,
    /** Each way it can be so, as an equation by itself. */
    CASES,
    /** Two powers of the same number are equal when what stands over them is. */
    COMPARE_EXPONENTS,
    /** Several logarithms as one. */
    LOG_RULES,
    /** `sin^2 x + cos^2 x = 1` and `sin 2x = 2 sin x cos x` */
    WAVE_RULES,
    /** One solution, and the same again and again after each turn. */
    PERIODIC,
    /** Over and under times what is under with its other sign, to be rid of the root there. */
    TIMES_OTHER_SIGN,
    /** A whole number as a product of primes. */
    PRIME_FACTORS,
    /** The primes that all of them have. */
    COMMON_PRIMES,
    /** One polynomial by another, with what is left over. */
    DIVIDE_OUT,
    /** One letter of an equation by way of the others. */
    EXPRESS,
    /** Where a function is zero. */
    ZEROS,
    /** Where its slope is. */
    STATIONARY,
    MAXIMUM,
    MINIMUM,
    /** Where it bends the other way. */
    INFLECTION,
    /** Those of all the turns that are between the two numbers that were given. */
    IN_RANGE,
    /** `\\iint` as one integral in another. */
    ONE_BY_ONE,
    /** The inner integral, with the other letters as if they were numbers. */
    INNER,
    /** The slope along one letter, with the others as if they were numbers. */
    PARTIAL,
    /** The numbers of the equations alone, in rows. */
    AS_TABLE,
    SWAP_ROWS,
    /** So much of one row taken from those below that zeros come there. */
    SUBTRACT_ROWS,
    /** From the last row up, each with what is known by then. */
    SUBSTITUTE_BACK_ROWS,
    /** One letter that may be any number. */
    PARAMETER,
    /** As many as there are rows that are not zero. */
    RANK,
    /** Where `A - lambda E` has the determinant 0 it leaves some vectors as they are, but for their length. */
    EIGENVALUES,
    /** One of the lambdas put into `A - lambda E`. */
    FOR_EIGENVALUE,
    EIGENVECTOR,
    /** From one point to another. */
    BETWEEN_POINTS,
    /** A vector at right angles to the plane. */
    NORMAL,
    /** A line or a plane by its equation. */
    AS_EQUATION,
    PARALLEL,
    LIES_IN,
    /** Neither parallel nor meeting. */
    SKEW,
    /** The point or the line that both have. */
    INTERSECTION,
    DISTANCE,
    ANGLE,
    /** Every n-th root of a complex number: the root of its length, and its angle and all turns by n. */
    ALL_ROOTS,
    /** `r^n (cos n phi + i sin n phi)` */
    MOIVRE,
    /** `e^(a + bi) = e^a (cos b + i sin b)` */
    EULER,
    /** `ln z = ln |z| + i phi` */
    COMPLEX_LOGARITHM,
    /** `sin(a + bi) = sin a cosh b + i cos a sinh b` and its like. */
    COMPLEX_WAVE,
    /** x + iy for z. */
    X_AND_Y,
    /** The square of a length is that of both parts together. */
    SQUARED_LENGTHS,
    CIRCLE,
    DISC,
    OUTSIDE_CIRCLE,
    RING,
    STRAIGHT_LINE,
    HALF_PLANE,
}

/** One line of a solution, and [by] what was multiplied, divided or raised, or which unknown went. */
class SolvedStep(val step: Step, val line: MathExpr, val by: MathExpr? = null)

/** Solves what is written, a line for each step, as one would by hand. */
object MathSolver {
    /** Null for what it does not know how to solve. */
    fun solve(problem: MathExpr, isUnitKnown: Boolean = false): List<SolvedStep>? = solve(listOf(problem), isUnitKnown)

    /** Several lines are equations that hold together. */
    fun solve(problem: List<MathExpr>, isUnitKnown: Boolean = false): List<SolvedStep>? = (try { problem.singleOrNull()?.let { MoreTasks.wholeNumbers(it) ?: MoreTasks.function(it) } } catch (_: Unclear) { null } catch (_: ArithmeticException) { null }) ?: try {
        val says = problem.map { Statement.of(it, Meaning.fit(it, isUnitKnown)) }
        val equations = says.flatMap { if (it is Statement.AllOf) it.of else listOf(it) }
        when {
            // Nobody said which function.
            equations.any { it is Statement.Compare && it.sides.any { side -> side.any { part -> part is Calc.Var && part.call != null } } } -> null
            equations.size > 1 -> withConditions(problem, equations, isUnitKnown) ?: system(problem, equations) ?: equations.map { it as? Statement.Compare ?: throw Unclear() }.let { all -> MoreTasks.system(problem, all) ?: Elimination.system(problem.singleOrNull() ?: MathExpr.Matrix(problem.map { listOf(it) }, MathExpr.Matrix.Kind.CASES), all) }
            says.single() is Statement.Value && (says[0] as Statement.Value).of.isTask -> CalculusSolver.solve(problem[0])
            says.single().let { it is Statement.Compare && it.isEquation && it.first is Calc.Var && it.links[0].second.isTask } -> CalculusSolver.solve(problem[0])
            says.single() is Statement.Value -> value(problem[0], (says[0] as Statement.Value).of)
            else -> (says[0] as? Statement.Compare)?.takeIf { it.links.size == 1 && it.first != null }?.let { if (it.vars.size > 1) MoreTasks.rearranged(problem[0] as MathExpr.Relation, it) else OneUnknown(problem[0] as MathExpr.Relation, it, Meaning.fit(problem[0], isUnitKnown)).solve() }
        }
    } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }

    /** `x != 5`, `x > 0`: what the unknown is said to be before the rest, and no riddle by itself. */
    internal fun isCondition(says: Statement): Boolean = says is Statement.Compare && says.links.size == 1 && says.first is Calc.Var && says.links[0].let { (sign, side) -> (sign == Sign.NOT_EQUAL || sign in TURNED) && side.vars.isEmpty() }

    /** `0 <= x <= 2 pi` and `x in [0, 2 pi]`, one side after the other. Null for what only says something of an unknown that is to be solved. */
    internal fun bounds(says: Statement): List<Statement.Compare>? {
        fun one(letter: Calc, sign: Sign, side: Calc) = Statement.Compare(letter, listOf(sign to side), listOf(null, null))
        return when {
            isCondition(says) -> listOf(says as Statement.Compare)
            says is Statement.Compare -> {
                val (low, first) = (says.first ?: return null) to (says.links.takeIf { it.size == 2 }?.get(0) ?: return null)
                val (sign, high) = says.links[1]
                val isOneWay = listOf(first.first, sign).let { signs -> signs.all { it == Sign.LESS || it == Sign.AT_MOST } || signs.all { it == Sign.GREATER || it == Sign.AT_LEAST } }
                if (!isOneWay || first.second !is Calc.Var || low.vars.isNotEmpty() || high.vars.isNotEmpty()) null else listOf(one(first.second, TURNED.getValue(first.first), low), one(first.second, sign, high))
            }
            says is Statement.Among -> {
                val (letter, range) = (says.unknown ?: return null) to (says.ranges.singleOrNull() ?: return null)
                if (range.from === range.to || range.calcs.any { it.vars.isNotEmpty() }) null
                else listOfNotNull(range.from?.let { one(letter, if (range.withFrom) Sign.AT_LEAST else Sign.GREATER, it) }, range.to?.let { one(letter, if (range.withTo) Sign.AT_MOST else Sign.LESS, it) })
            }
            else -> null
        }
    }

    /** From one number to another, and so more than a condition. */
    internal fun isRange(says: Statement) = bounds(says)?.size == 2

    /** One line to be solved, and beside it what the unknown must be or must not be. Null for anything else. */
    private fun withConditions(given: List<MathExpr>, lines: List<Statement>, isUnitKnown: Boolean): List<SolvedStep>? {
        val problem = (given.singleOrNull() as? MathExpr.Matrix)?.takeIf { it.kind == MathExpr.Matrix.Kind.CASES }?.rows?.map { it.singleOrNull() ?: return null } ?: given
        if (lines.size != problem.size || lines.flatMap { it.vars }.distinct().size != 1) return null
        // All that is left may be to put them together.
        val at = lines.indices.filter { bounds(lines[it]) == null }.let { if (it.isEmpty()) lines.lastIndex else it.singleOrNull() ?: return null }
        val says = (lines[at] as? Statement.Compare)?.takeIf { it.links.size == 1 && it.first != null } ?: return null
        val all = MathExpr.Matrix(problem.map { listOf(it) }, MathExpr.Matrix.Kind.CASES)
        return OneUnknown(problem[at] as MathExpr.Relation, says, Meaning.fit(problem[at], isUnitKnown), lines.filterIndexed { i, _ -> i != at }.flatMap { bounds(it)!! }, all).solve()
    }

    // ---------------------------------------------------------------------- building

    private val ZERO = MathExpr.Number("0")
    internal fun number(of: Rational, decimals: Boolean = false): MathExpr = Polynomial.sum(listOf(of.sign to of.written(decimals)))
    internal fun relation(a: MathExpr, sign: Sign, b: MathExpr) = MathExpr.Relation(a, listOf(Link(sign, b)))
    private fun equation(a: MathExpr, b: MathExpr) = relation(a, Sign.EQUAL, b)
    internal fun list(of: List<MathExpr>) = of.singleOrNull() ?: MathExpr.Listing(of)
    internal fun negative(of: MathExpr) = Sum(listOf(Sum.Term(Sum.Sign.MINUS, of)))
    internal fun grouped(of: MathExpr) = if (of is Sum) MathExpr.Group(MathExpr.Bracket.ROUND, of, MathExpr.Bracket.ROUND) else of
    private fun same(a: MathExpr, b: MathExpr) = MathPrinter.latex(a) == MathPrinter.latex(b)
    internal fun name(of: String): MathExpr = MathParser().parse(of).orNull() ?: throw Unclear()
    private fun usesDecimals(expr: MathExpr): Boolean = expr is MathExpr.Number && '.' in expr.digits || expr.parts.any(::usesDecimals)
    private fun usesFractions(expr: MathExpr): Boolean = expr is MathExpr.Fraction || expr.parts.any(::usesFractions)

    // ----------------------------------------------------------------------- numbers and terms

    private fun value(expr: MathExpr, of: Calc): List<SolvedStep>? {
        val steps = arrayListOf(SolvedStep(Step.GIVEN, expr))
        fun goOn(step: Step, line: MathExpr, sign: Sign = Sign.EQUAL) { steps += SolvedStep(step, MathExpr.Relation(null, listOf(Link(sign, line)))) }
        val decimals = usesDecimals(expr) && !usesFractions(expr)
        if (of.vars.isEmpty()) {
            val exact = of.number()
            if (exact != null) goOn(Step.RESULT, number(exact, decimals))
            if (exact == null || !exact.isWhole && !(decimals && exact.written(true) is MathExpr.Number)) {
                val value = of.at(emptyMap())
                if (!value.isThere) throw Unclear()
                val (written, isAll) = Comparison.written(value)
                val surd = if (exact == null && !isAll) MoreTasks.exact(expr, of) else null
                if (surd != null) steps += surd
                if (exact == null && isAll) goOn(Step.RESULT, written) else goOn(Step.ABOUT, Comparison.decimal(value), Sign.ABOUT)
            }
            return steps
        }
        val unknown = of.vars.singleOrNull() ?: return MoreTasks.letters(expr, of)
        val name = name(unknown)
        val quotient = of.quotient(unknown) ?: return MoreTasks.letters(expr, of)
        excluded(quotient, name)?.let { steps += SolvedStep(Step.NOT_ALLOWED, it) }
        val (over, under) = whole(quotient, decimals)
        fun over(a: MathExpr, b: MathExpr) = if (under.degree == 0 && under.lead == Rational.ONE) a else MathExpr.Fraction(a, b)
        val plain = over(over.written(name, decimals), under.written(name, decimals))
        if (!same(plain, expr)) goOn(Step.SIMPLIFY, plain)
        val factored = over(factored(over, name) ?: over.written(name, decimals), factored(under, name) ?: under.written(name, decimals))
        if (!same(factored, plain) && !same(factored, expr)) goOn(Step.FACTOR, factored)
        if (!decimals) MoreTasks.dividedOut(quotient, name)?.let { goOn(Step.DIVIDE_OUT, it) }
        return steps.takeIf { it.any { step -> step.step != Step.GIVEN && step.step != Step.NOT_ALLOWED } }
    }

    /** With whole coefficients above and below. */
    internal fun whole(quotient: Quotient, decimals: Boolean): Pair<Polynomial, Polynomial> {
        if (quotient.under.degree == 0 && decimals) return quotient.over * quotient.under.lead.inverse() to Polynomial.ONE
        if (quotient.over.isZero) return quotient.over to Polynomial.ONE
        val (over, a) = quotient.over.tidied()
        val (under, b) = quotient.under.tidied()
        val left = b / a
        return over * Rational.of(left.over) to under * Rational.of(left.under)
    }

    internal fun excluded(quotient: Quotient, name: MathExpr): MathExpr? =
        quotient.unders.flatMap { roots(it) }.distinctBy { MathPrinter.latex(it.written) }.sortedBy { it.value }.takeIf { it.isNotEmpty() }?.let { all -> list(all.map { relation(name, Sign.NOT_EQUAL, it.written) }) }

    /** As a product, when it is one of more than itself. */
    internal fun factored(of: Polynomial, name: MathExpr): MathExpr? {
        if (of.degree < 2) return null
        val (roots, rest) = of.exactRoots()
        if (roots.isEmpty()) return null
        val factors = roots.groupingBy { it }.eachCount().map { (root, times) ->
            Polynomial(listOf(-root, Rational.ONE)).tidied().first to times
        }.sortedBy { (factor, _) -> if (factor[0].isZero) 0 else 1 } + if (rest.degree > 0) listOf(rest to 1) else emptyList()
        val number = of.lead / factors.fold(Rational.ONE) { all, (factor, times) -> all * factor.lead.power(times) }
        val written = factors.map { (factor, times) -> grouped(factor.written(name)).let { if (times == 1) it else MathExpr.Power(it, MathExpr.Number("$times")) } }
        if (written.size + (if (number == Rational.ONE) 0 else 1) < 2) return written.singleOrNull()
        val size = if (number.sign < 0) -number else number
        val all = (if (size == Rational.ONE) written else listOf(size.written()) + written).let { it.singleOrNull() ?: MathExpr.Product(it.map { factor -> Factor(Times.NOTHING, factor) }) }
        return if (number.sign < 0) negative(all) else all
    }

    // ------------------------------------------------------------------------ roots

    internal class Root(val value: Double, val written: MathExpr, val isExact: Boolean) {
        val measured get() = Measured(value, abs(value) * 1e-14 + 1e-15)
    }

    internal fun root(of: Rational, decimals: Boolean = false) = Root(of.toDouble(), number(of, decimals), true)

    /** Every root once, in order. */
    internal fun roots(of: Polynomial, decimals: Boolean = false): List<Root> {
        val (exact, rest) = of.exactRoots()
        val more = when {
            rest.degree < 1 -> emptyList()
            rest.degree == 2 -> surds(rest)
            else -> rest.roots().map { Root(it, Comparison.written(Measured(it, 1e-15)).first, false) }
        }
        return (exact.distinct().map { root(it, decimals) } + more).sortedBy { it.value }
    }

    /** `(p - q sqrt(r)) / n` and with a plus, for one that has no fractions for roots. */
    private fun surds(of: Polynomial): List<Root> {
        val discriminant = discriminant(of)
        if (discriminant.sign <= 0) return emptyList()
        val (outside, inside) = squareOut(discriminant.over)
        var (p, q, n) = Triple(-of[1].over, outside, 2 * of[2].over)
        val shared = Rational.common(Rational.common(p, q), n) * if (n < 0) -1 else 1
        p /= shared; q /= shared; n /= shared
        q = abs(q)
        return listOf(-1, 1).map { sign ->
            val surd = Polynomial.times(Rational.of(q), MathExpr.Root(MathExpr.Number("$inside")))
            val over = Polynomial.sum((if (p == 0L) emptyList() else listOf((if (p < 0) -1 else 1) to MathExpr.Number("${abs(p)}"))) + (sign to surd))
            val written = if (n == 1L) over else if (p == 0L && sign < 0) negative(MathExpr.Fraction(surd, MathExpr.Number("$n"))) else MathExpr.Fraction(over, MathExpr.Number("$n"))
            Root((p + sign * q * sqrt(inside.toDouble())) / n, written, true)
        }
    }

    private fun discriminant(of: Polynomial) = of[1] * of[1] - Rational.of(4) * of[2] * of[0]

    /** 12 is 2 squared times 3. */
    internal fun squareOut(of: Long): Pair<Long, Long> {
        var (outside, inside) = 1L to of
        var i = 2L
        while (i * i <= inside && i < 100_000) { if (inside % (i * i) == 0L) { inside /= i * i; outside *= i } else i++ }
        return outside to inside
    }

    // --------------------------------------------------------------- one unknown

    internal class OneUnknown(val given: MathExpr.Relation, val says: Statement.Compare, val meaning: Meaning, val conditions: List<Statement.Compare> = emptyList(), start: MathExpr = given) {
        val steps = arrayListOf(SolvedStep(Step.GIVEN, start))
        val decimals = usesDecimals(given) && !usesFractions(given)
        val sign = says.links[0].first
        val unknown = says.vars.singleOrNull()
        val name = unknown?.let(::name) ?: ZERO
        /** As it stands now. It turns when something negative is divided by. */
        var now = sign
        /** Those that came out, when they are few. */
        var roots: List<Root>? = null
        /** Whether a number is among what came out. */
        var found: ((Measured) -> Boolean)? = null
        /** Where it may begin or cease to be so besides where the sides are equal. */
        val borders = ArrayList<Root>()

        fun holds(x: Measured): Boolean = mapOf(unknown!! to x).let { known -> says.holds(known) && conditions.all { it.holds(known) } }
        fun related(a: MathExpr, b: MathExpr) = relation(a, now, b)

        fun solve(): List<SolvedStep>? {
            if (unknown == null) return null
            if (sign !in TURNED && sign != Sign.EQUAL) return null
            for (condition in conditions) borders += condition.difference.quotient(unknown)?.let { roots(it.over) } ?: condition.links[0].second.let { side -> listOf(Root(side.at(emptyMap()).value, Form.of(side).written(), true)) }
            val (left, right) = says.first!!.quotient(unknown) to says.links[0].second.quotient(unknown)
            if (left == null || right == null) return transcendent()
            if (sign != Sign.EQUAL) return if (left.under.degree == 0 && right.under.degree == 0 && left.unders.isEmpty() && right.unders.isEmpty()) inequality(left.over, right.over) else edges()
            rational(left, right)
            return steps
        }

        fun add(step: Step, line: MathExpr, by: MathExpr? = null) {
            // What is there already is no step.
            if (step == Step.RESULT || step == Step.ABOUT || !same(if (steps.size == 1) given else steps.last().line, line)) steps += SolvedStep(step, line, by)
        }

        fun rational(left: Quotient, right: Quotient) {
            excluded(Quotient(left.over, unders = left.unders + right.unders), name)?.let { add(Step.NOT_ALLOWED, it) }
            var (a, b) = left.over to right.over
            if (left.under.degree > 0 || right.under.degree > 0) {
                val shared = left.under.common(right.under)
                val times = (left.under.dividedBy(shared).first * right.under).tidied().first
                a = (left.over * times).dividedBy(left.under).first
                b = (right.over * times).dividedBy(right.under).first
                // Without the numbers that go round by themselves.
                add(Step.MULTIPLY, equation(a.written(name, decimals), b.written(name, decimals)), factored(times, name) ?: times.written(name))
            }
            polynomials(a, b)
        }

        /** Both sides are sums of powers. */
        fun polynomials(left: Polynomial, right: Polynomial) {
            var (a, b) = left to right
            fun show(step: Step, by: MathExpr? = null) = add(step, equation(a.written(name, decimals), b.written(name, decimals)), by)
            show(Step.SIMPLIFY)
            if (!decimals) {
                val under = (a.coefficients + b.coefficients).fold(1L) { all, it -> Rational.product(all / Rational.common(all, it.under), it.under) }
                if (under > 1) { a *= Rational.of(under); b *= Rational.of(under); show(Step.MULTIPLY, MathExpr.Number("$under")) }
            }
            val all = a - b
            when {
                all.isZero -> if (conditions.isNotEmpty()) { ranges(emptyList()); return } else { add(Step.ALWAYS, equation(ZERO, ZERO)); return }
                all.degree == 0 -> { found = { false }; add(Step.NO_SOLUTION, equation(a.written(name, decimals), b.written(name, decimals)).let { if (a.degree < 1 && b.degree < 1) it else equation(ZERO, number(-all[0], decimals)) }); return }
                all.degree == 1 -> {
                    // On the side where there is more of it, so that fewer signs change.
                    val isLeft = a[1] >= b[1] || b[1].isZero
                    val (by, rest) = if (isLeft) a[1] - b[1] to b[0] - a[0] else b[1] - a[1] to a[0] - b[0]
                    add(Step.COLLECT, equation(Polynomial(listOf(Rational.ZERO, by)).written(name, decimals), number(rest, decimals)))
                    if (by != Rational.ONE) results(listOf(root(rest / by, decimals)), Step.DIVIDE, number(by, decimals)) else results(listOf(root(rest)), null)
                }
                all.degree == 2 -> quadratic(all)
                else -> {
                    add(Step.TO_ZERO, equation(all.written(name, decimals), ZERO))
                    if (!decimals && MoreWays(this).inPowers(all)) return
                    factored(all, name)?.let { add(Step.FACTOR, equation(it, ZERO)) }
                    val roots = roots(all, decimals).filter { conditions.isEmpty() || holds(it.measured) }
                    if (roots.isEmpty() && conditions.isNotEmpty()) return none()
                    if (roots.any { !it.isExact }) steps += SolvedStep(Step.ABOUT, list(roots.map { relation(name, if (it.isExact) Sign.EQUAL else Sign.ABOUT, it.written) })) else results(roots, null)
                }
            }
        }

        fun quadratic(all: Polynomial) {
            add(Step.TO_ZERO, equation(all.written(name, decimals), ZERO))
            val whole = all.tidied().first
            if (!decimals && whole != all) add(Step.DIVIDE, equation(whole.written(name), ZERO), number(all.lead / whole.lead))
            val of = if (decimals) all else whole
            if (of[0].isZero) {
                add(Step.FACTOR, equation(factored(of, name)!!, ZERO))
                return results(roots(of, decimals), null)
            }
            if (of[1].isZero) {
                val square = -of[0] / of[2]
                add(Step.COLLECT, equation(MathExpr.Power(name, MathExpr.Number("2")), number(square, decimals)))
                return if (square.sign < 0) none() else results(roots(of, decimals), null)
            }
            val discriminant = discriminant(of)
            // b^2 - 4ac with the numbers in it.
            fun inBrackets(it: Rational) = if (it.sign < 0) MathExpr.Group(MathExpr.Bracket.ROUND, number(it, decimals), MathExpr.Bracket.ROUND) else it.written(decimals)
            val sum = Sum(listOf(Sum.Term(null, MathExpr.Power(inBrackets(of[1]), MathExpr.Number("2"))),
                Sum.Term(Sum.Sign.MINUS, MathExpr.Product(listOf(Factor(Times.NOTHING, MathExpr.Number("4")), Factor(Times.DOT, inBrackets(of[2])), Factor(Times.DOT, inBrackets(of[0])))))))
            add(Step.DISCRIMINANT, MathExpr.Relation(MathExpr.Symbol("D"), listOf(Link(Sign.EQUAL, sum), Link(Sign.EQUAL, number(discriminant, decimals)))))
            if (discriminant.sign < 0) return none()
            val surd = MathExpr.Root(number(discriminant, decimals))
            val over = Sum(listOf(Sum.Term(if (of[1].sign > 0) Sum.Sign.MINUS else null, of[1].written(decimals)), Sum.Term(Sum.Sign.PLUS_MINUS, surd)))
            if (discriminant.sign > 0) add(Step.FORMULA, equation(name, MathExpr.Fraction(over, number(Rational.of(2) * of[2], decimals))))
            results(roots(of, decimals), null)
        }

        fun none() { found = { false }; roots = emptyList(); steps += SolvedStep(Step.NO_SOLUTION, relation(name, Sign.IN, MathExpr.Symbol("emptyset"))) }

        /** Those that solve the first line, and which do not. */
        fun results(roots: List<Root>, step: Step?, by: MathExpr? = null) {
            fun line(of: List<Root>) = list(of.map { equation(name, it.written) })
            val (right, wrong) = roots.partition { holds(it.measured) }
            this.roots = right
            found = { point -> right.any { abs(it.value - point.value) <= 1e-6 * (1 + abs(point.value)) } }
            if (step != null) add(step, line(roots), by)
            if (wrong.isNotEmpty()) {
                if (step == null) add(Step.RESULT, line(roots))
                steps += SolvedStep(Step.THROWN_OUT, line(wrong))
            }
            if (right.isEmpty()) return none()
            if (step == null || wrong.isNotEmpty()) add(Step.RESULT, line(right))
            if (right.any { Comparison.nice(Measured(it.value, 1e-15)) == null }) steps += SolvedStep(Step.ABOUT, list(right.map { root ->
                val (written, isAll) = Comparison.written(Measured(root.value, 1e-15))
                relation(name, if (isAll) Sign.EQUAL else Sign.ABOUT, written)
            }))
        }

        // ------------------------------------------------ roots, powers and logarithms

        fun transcendent(): List<SolvedStep>? {
            if (sign != Sign.EQUAL) return hardInequality()
            if (conditions.isEmpty() && Comparison.equality(says.first!!, says.links[0].second) == Equality.ALWAYS) { steps += SolvedStep(Step.ALWAYS, relation(name, Sign.IN, MathExpr.Symbol("R", MathExpr.Symbol.Style.BLACKBOARD))); return steps }
            val (a, b) = given.first!! to given.links[0].body
            if (simpler(a, b) || simpler(b, a) || alone(a, b) || alone(b, a)) return steps
            if (MoreWays(this).solve()) return steps
            return byTrying()
        }

        private fun hardInequality(): List<SolvedStep>? {
            if (isCondition(says)) return if (conditions.isEmpty()) null else ranges(listOf(Root(says.links[0].second.at(emptyMap()).value, given.links[0].body, true)))
            val isDomainKnown = domain()
            val before = steps.size
            val (a, b) = given.first!! to given.links[0].body
            if (isDomainKnown) for (way in listOf(::simpler, ::alone)) for ((side, other, sign) in listOf(Triple(a, b, sign), Triple(b, a, TURNED.getValue(sign)))) {
                now = sign
                if (way(side, other)) return steps
                while (steps.size > before) steps.removeAt(steps.size - 1)
            }
            now = sign
            if (MoreWays(this).solve()) return steps
            now = sign
            // A sine goes up and down without end.
            if (hasWaves(says.difference)) {
                if (MoreWays(this).waveRanges()) return steps
                while (steps.size > before) steps.removeAt(steps.size - 1)
                return null
            }
            val edges = says.turns(unknown!!).points.filter(::isToldApart).map { point -> Comparison.written(point).let { (written, isAll) -> Root(point.value, written, isAll) } }
            return if (edges.size > MOST) null else ranges(edges, Step.BY_TRYING)
        }

        /** Not where the numbers only grow too large or too small for the machine. */
        private fun isToldApart(point: Measured): Boolean = try {
            listOf(-1, 1).all { side -> says.difference.at(mapOf(unknown!! to Measured(point.value + side * 1e-3 * (1 + abs(point.value)), 1e-15))).let { !it.isThere || abs(it.value) > 1e-200 } }
        } catch (_: OutOfReach) { false }

        private fun hasWaves(of: Calc): Boolean = of is Calc.Fn && of.name !in LOGARITHMS && of.name != "abs" && of.a.vars.isNotEmpty() || of.parts.any(::hasWaves)

        /** Where the logarithms and roots mean anything. False if that cannot be told. */
        private fun domain(): Boolean {
            val needed = ArrayList<Pair<Calc, Sign>>()
            val unders = ArrayList<Calc>()
            fun look(of: Calc) {
                if (of is Calc.Fn && of.name in LOGARITHMS) needed += of.a to Sign.GREATER
                if (of is Calc.Root && of.degree % 2 == 0) needed += of.a to Sign.AT_LEAST
                if (of is Calc.Div) unders += of.b
                of.parts.forEach(::look)
            }
            says.sides.forEach(::look)
            val zero = Calc.Num(Rational.ZERO)
            val asked = needed.filter { it.first.vars.isNotEmpty() }.map { (of, sign) -> Statement.Compare(of, listOf(sign to zero), listOf(null, null)) } +
                unders.filter { it.vars.isNotEmpty() }.map { Statement.Compare(it, listOf(Sign.NOT_EQUAL to zero), listOf(null, null)) }
            if (asked.isEmpty()) return true
            val edges = asked.flatMap { one -> (one.first!!.quotient(unknown) ?: return false).let { listOf(it.over) + it.unders }.flatMap { roots(it, decimals) } }.inOrder()
            if (edges.any { !it.isExact }) return false
            borders += edges
            val parts = stretches(edges) { x -> asked.all { it.holds(mapOf(unknown!! to x)) } }
            if (parts.isNotEmpty() && !isEverywhere(parts)) steps += SolvedStep(if (needed.any { it.first.vars.isNotEmpty() }) Step.DOMAIN else Step.NOT_ALLOWED, if (needed.none { it.first.vars.isNotEmpty() }) list(edges.map { relation(name, Sign.NOT_EQUAL, it.written) }) else list(parts))
            return true
        }

        /** As a sum of powers if it is one, and as it is otherwise. */
        private fun plain(of: Calc): MathExpr = of.number()?.let { number(it, decimals) }
            ?: of.quotient(unknown)?.takeIf { it.under.degree == 0 }?.let { (it.over * it.under.lead.inverse()).written(name, decimals) } ?: Form.of(of).written()

        /** `2 e^x - 3 = 5`: gets the one part that is no sum of powers to stand by itself. Leaves no step behind if that is of no use. */
        private fun alone(from: MathExpr, to: MathExpr): Boolean {
            val before = steps.size
            var (side, other) = from to meaning.of(to)
            fun isHard(part: MathExpr) = meaning.of(part).let { unknown in it.vars && it.quotient(unknown) == null }
            fun goOn(step: Step, part: MathExpr, rest: Calc, by: MathExpr? = null) { side = part; other = rest; add(step, related(part, plain(rest)), by) }
            fun turn() { now = TURNED[now] ?: now }
            while (true) {
                val now = side
                when {
                    now is MathExpr.Group && now.open == MathExpr.Bracket.ROUND && now.close == MathExpr.Bracket.ROUND -> side = now.body
                    now is Sum -> {
                        val term = now.terms.singleOrNull { isHard(it.body) } ?: break
                        val rest = now.terms.filter { it !== term }
                        if (now.terms.any { it.sign != null && it.sign != Sum.Sign.PLUS && it.sign != Sum.Sign.MINUS }) break
                        var left = rest.fold(other) { all, it -> meaning.of(it.body).let { of -> if (it.sign == Sum.Sign.MINUS) Calc.Add(listOf(all, of)) else Calc.difference(all, of) } }
                        if (term.sign == Sum.Sign.MINUS) { left = Calc.negative(left); turn() }
                        goOn(Step.COLLECT, term.body, left)
                    }
                    now is MathExpr.Product -> {
                        val factor = now.factors.singleOrNull { isHard(it.body) } ?: break
                        val rest = now.factors.filter { it !== factor }
                        if (factor.times in OVER || rest.any { meaning.of(it.body).vars.isNotEmpty() }) break
                        val by = rest.fold(Calc.ONE as Calc) { all, it -> meaning.of(it.body).let { of -> if (it.times in OVER) Calc.Div(all, of) else Calc.Mul(all, of) } }
                        val size = by.at(emptyMap())
                        if (!size.isThere || abs(size.value) < 1e-12) break
                        val isTurned = size.value < 0 && sign != Sign.EQUAL
                        if (isTurned) turn()
                        goOn(if (isTurned) Step.DIVIDE_AND_TURN else Step.DIVIDE, factor.body, Calc.Div(other, by), plain(by))
                    }
                    now is MathExpr.Fraction && isHard(now.over) && meaning.of(now.under).let { it.vars.isEmpty() && (sign == Sign.EQUAL || it.at(emptyMap()).value > 0) } -> goOn(Step.MULTIPLY, now.over, Calc.Mul(other, meaning.of(now.under)), now.under)
                    else -> break
                }
            }
            if (steps.size > before && simpler(side, plain(other))) return true
            while (steps.size > before) steps.removeAt(steps.size - 1)
            return false
        }

        private fun simpler(side: MathExpr, other: MathExpr): Boolean {
            val (inside, rest) = meaning.of(side) to meaning.of(other)
            when {
                side is MathExpr.Root && inside is Calc.Root -> {
                    val body = inside.a.quotient(unknown) ?: return false
                    if (sign != Sign.EQUAL) return rootInequality(side, other, inside, body, rest)
                    val up = rest.quotient(unknown)?.power(inside.degree) ?: return false
                    val power = MathExpr.Number("${inside.degree}")
                    add(Step.RAISE, equation(side.body, if (other is MathExpr.Number) number(up.over[0]) else MathExpr.Power(grouped(other), power)), power)
                    rational(body, up)
                    return true
                }
                // 2^(3x) = 8
                side is MathExpr.Power && inside is Calc.Pow && inside.a.vars.isEmpty() && rest.vars.isEmpty() -> {
                    val (base, value) = inside.a.at(emptyMap()) to rest.at(emptyMap())
                    if (!(base.value > 0) || base.value == 1.0 || !value.isThere) return false
                    // No power is negative.
                    if (value.value <= 0) { if (sign == Sign.EQUAL) none() else ranges(emptyList()); return true }
                    val isNatural = side.base == MathExpr.Symbol("e")
                    val log = (if (other is Sum || other is MathExpr.FunctionCall || other is MathExpr.Product) MathExpr.Group(MathExpr.Bracket.ROUND, other, MathExpr.Bracket.ROUND) else other).let { if (isNatural) MathExpr.FunctionCall("ln", it) else MathExpr.FunctionCall("log", it, lower = (side.base as? MathExpr.Group)?.body ?: side.base) }
                    val isTurned = base.value < 1 && sign != Sign.EQUAL
                    if (isTurned) now = TURNED.getValue(now)
                    return inverse(if (isTurned) Step.LOGARITHM_AND_TURN else Step.LOGARITHM, inside.b, side.exponent, log, ln(value.value) / ln(base.value))
                }
                side is MathExpr.FunctionCall && side.name in setOf("ln", "log", "lg") && side.power == null && rest.vars.isEmpty() -> {
                    val argument = side.argument ?: return false
                    val base = if (side.name == "ln") MathExpr.Symbol("e") else side.lower ?: MathExpr.Number("10")
                    val size = meaning.of(base).at(emptyMap()).value
                    if (!(size > 0) || size == 1.0 || size < 1 && sign != Sign.EQUAL) return false
                    return inverse(Step.EXPONENTIAL, meaning.of(argument), (argument as? MathExpr.Group)?.body ?: argument, MathExpr.Power(base, other), exp(rest.at(emptyMap()).value * ln(size)))
                }
            }
            return false
        }

        /** `sqrt(x + 1) < 3` and `sqrt(x + 2) > x` */
        private fun rootInequality(side: MathExpr.Root, other: MathExpr, inside: Calc.Root, body: Quotient, rest: Calc): Boolean {
            if (body.under.degree > 0) return false
            val to = rest.quotient(unknown) ?: return false
            val up = to.power(inside.degree)
            val number = rest.number()
            if (number != null) {
                if (number.sign < 0 && inside.degree % 2 == 0) { ranges(emptyList()); return true }
                add(Step.RAISE, related(side.body, number(up.over[0], decimals)), MathExpr.Number("${inside.degree}"))
                return inequality(body.over, up.over) != null
            }
            if (to.under.degree > 0) return false
            // Squared it would not say the same where the other side is negative.
            val edges = roots(body.over - up.over, decimals)
            if (edges.any { !it.isExact }) return false
            val same = edges.filter { edge -> mapOf(unknown!! to edge.measured).let { inside.at(it).isThere && inside.at(it) isAt rest.at(it) } }
            if (same.isNotEmpty()) add(Step.SAME_AT, list(same.map { equation(name, it.written) }))
            ranges(edges)
            return true
        }

        /** [inside] is [value], which is written as [written]. */
        private fun inverse(step: Step, inside: Calc, body: MathExpr, written: MathExpr, value: Double): Boolean {
            val left = inside.quotient(unknown) ?: return false
            val exact = Comparison.nice(Measured(value, abs(value) * 1e-15))
            if (exact == null && left.over.degree != 1 || left.under.degree > 0) return false
            if (exact == null && left.over.degree != 1) return false
            add(step, related(body, written))
            if (exact != null) { if (sign == Sign.EQUAL) rational(left, Quotient(Polynomial.of(exact))) else inequality(left.over, Polynomial.of(exact)); return true }
            // (written - b) / a
            val (by, less) = left.over[1] to left.over[0]
            val over = if (less.isZero) written else Sum(listOf(Sum.Term(null, written), Sum.Term(if (less.sign > 0) Sum.Sign.MINUS else Sum.Sign.PLUS, less.written(decimals))))
            if (sign != Sign.EQUAL) {
                if (!less.isZero) add(Step.COLLECT, related(Polynomial(listOf(Rational.ZERO, by)).written(name, decimals), over))
                val size = if (by.sign < 0) -by else by
                val divided = (if (size == Rational.ONE) over else MathExpr.Fraction(over, number(size, decimals))).let { if (by.sign > 0) it else negative(if (size == Rational.ONE) grouped(it) else it) }
                if (by.sign < 0) now = TURNED.getValue(now)
                if (by != Rational.ONE) add(if (by.sign < 0) Step.DIVIDE_AND_TURN else Step.DIVIDE, related(name, divided), number(by, decimals))
                return ranges(listOf(Root((value - less.toDouble()) / by.toDouble(), divided, true))) != null
            }
            val line = if (by == Rational.ONE) over else MathExpr.Fraction(over, number(by, decimals))
            add(Step.COLLECT, equation(name, line))
            steps += SolvedStep(Step.ABOUT, relation(name, Sign.ABOUT, Comparison.written(Measured((value - less.toDouble()) / by.toDouble(), 1e-15)).first))
            return true
        }

        private fun byTrying(): List<SolvedStep>? {
            // Where it is so for a whole stretch, single numbers say nothing.
            if (listOf(-731.3, -23.7, -1.93, -0.37, 0.37, 1.93, 23.7, 731.3).any { try { holds(Measured(it, 1e-13)) } catch (_: OutOfReach) { false } }) return null
            val points = says.turns(unknown!!).points.filter { try { holds(it) } catch (_: OutOfReach) { false } }.distinctBy { MathPrinter.latex(Comparison.written(it).first) }
            if (points.isEmpty()) return null
            val nearest = points.sortedBy { abs(it.value) }.take(MOST).sortedBy { it.value }
            steps += SolvedStep(Step.BY_TRYING, list(nearest.map { point -> Comparison.written(point).let { (written, isAll) -> relation(name, if (isAll) Sign.EQUAL else Sign.ABOUT, written) } }))
            return steps
        }

        // --------------------------------------------------------------- inequalities

        fun inequality(a: Polynomial, b: Polynomial): List<SolvedStep>? {
            fun show(step: Step, left: Polynomial, right: Polynomial) = add(step, related(left.written(name, decimals), right.written(name, decimals)))
            show(Step.SIMPLIFY, a, b)
            val all = a - b
            if (all.degree == 1) {
                val (by, rest) = all[1] to -all[0]
                show(Step.COLLECT, Polynomial(listOf(Rational.ZERO, by)), Polynomial.of(rest))
                if (by.sign < 0) now = TURNED.getValue(now)
                if (by != Rational.ONE) add(if (by.sign < 0) Step.DIVIDE_AND_TURN else Step.DIVIDE, related(name, number(rest / by, decimals)), number(by, decimals))
                return if (borders.isEmpty()) steps else ranges(listOf(root(rest / by, decimals)))
            }
            if (all.degree > 0) show(Step.TO_ZERO, all, Polynomial.ZERO)
            factored(all, name)?.let { add(Step.FACTOR, related(it, ZERO)) }
            return ranges(roots(all, decimals))
        }

        /** A quotient of polynomials: it changes only where one of them is zero. */
        fun edges(): List<SolvedStep>? {
            val quotient = says.difference.quotient(unknown) ?: return null
            excluded(quotient, name)?.let { add(Step.NOT_ALLOWED, it) }
            val roots = (listOf(quotient.over) + quotient.unders).flatMap { roots(it, decimals) }.distinctBy { MathPrinter.latex(it.written) }.sortedBy { it.value }
            return ranges(roots)
        }

        private fun List<Root>.inOrder() = sortedBy { it.value }.fold(emptyList<Root>()) { all, it -> if (all.isNotEmpty() && all.last().measured isAt it.measured) { if (all.last().isExact) all else all.dropLast(1) + it } else all + it }
        private val everywhere = relation(name, Sign.IN, MathExpr.Symbol("R", MathExpr.Symbol.Style.BLACKBOARD))
        private fun isEverywhere(parts: List<MathExpr>) = parts.singleOrNull() === everywhere

        /** The answer, when what is asked can change at [edges] and at no other place but the [borders]. */
        fun ranges(edges: List<Root>, step: Step = Step.RESULT, /** Whether decimals would say more than what is written. */ isRounded: Boolean = true): List<SolvedStep>? {
            val all = (edges + borders).inOrder()
            val parts = stretches(all, ::holds)
            if (isEverywhere(parts)) { steps += SolvedStep(Step.ALWAYS, everywhere); return steps }
            if (parts.isEmpty()) { none(); return steps }
            val used = all.filter { edge -> parts.any { part -> part.has { it === edge.written } } }
            // Only as good as the decimals that are known of them.
            if (used.any { !it.isExact }) { steps += SolvedStep(if (step == Step.RESULT) Step.ABOUT else step, list(parts)); return steps }
            if (steps.last().step == Step.DOMAIN || !same(steps.last().line, list(parts))) steps += SolvedStep(step, list(parts))
            if (isRounded && used.any { Comparison.nice(Measured(it.value, 1e-15)) == null })
                steps += SolvedStep(Step.ABOUT, list(stretches(all.map { Root(it.value, Comparison.written(Measured(it.value, 1e-15)).first, true) }, ::holds)))
            return steps
        }

        /** Where it [holds], which can change at [edges] only. */
        private fun stretches(edges: List<Root>, holds: (Measured) -> Boolean): List<MathExpr> {
            fun between(i: Int): Double = when {
                edges.isEmpty() -> 0.37
                i == 0 -> edges[0].value - 1.37
                i == edges.size -> edges.last().value + 1.37
                else -> (edges[i - 1].value + edges[i].value) / 2
            }
            val inside = (0..edges.size).map { holds(Measured(between(it), 1e-15)) }
            val at = edges.map { holds(it.measured) }
            if (inside.all { it } && at.all { it }) return listOf(everywhere)
            val parts = ArrayList<MathExpr>()
            var i = 0
            while (i <= edges.size) {
                if (!inside[i]) {
                    // A single point between two stretches where it is not so.
                    if (i < edges.size && at[i] && !inside[i + 1]) parts += equation(name, edges[i].written)
                    i++
                    continue
                }
                val from = i
                while (i < edges.size && at[i] && inside[i + 1]) i++
                val (low, high) = edges.getOrNull(from - 1) to edges.getOrNull(i)
                fun sign(isIn: Boolean) = if (isIn) Sign.AT_MOST else Sign.LESS
                parts += when {
                    low == null && high == null -> everywhere
                    low == null -> relation(name, sign(at[i]), high!!.written)
                    high == null -> relation(name, if (at[from - 1]) Sign.AT_LEAST else Sign.GREATER, low.written)
                    else -> MathExpr.Relation(low.written, listOf(Link(sign(at[from - 1]), name), Link(sign(at[i]), high.written)))
                }
                i++
            }
            return parts
        }
    }

    // ------------------------------------------------------------ several equations

    private fun system(problem: List<MathExpr>, equations: List<Statement>): List<SolvedStep>? {
        val compared = equations.map { it as? Statement.Compare ?: return null }
        val solution = LinearSystem.solution(compared)
        val names = compared.flatMap { it.vars }.distinct().sorted()
        if (names.size < 2 || solution == null) return null
        fun written(row: LinearSystem.Row): MathExpr {
            val coefficients = names.filter { it in row.by }.map { row.by.getValue(it) }
            val by = coefficients.fold(1L) { all, it -> Rational.product(all / Rational.common(all, it.under), it.under) }.let { under ->
                val shared = (coefficients + row.value).fold(0L) { all, it -> Rational.common(all, (it * Rational.of(under)).over) }
                Rational.of(under, shared.coerceAtLeast(1)) * Rational.of(coefficients.firstOrNull()?.sign?.toLong() ?: 1L)
            }
            return equation(Polynomial.sum(names.filter { it in row.by }.map { name -> (row.by.getValue(name) * by).let { it.sign to Polynomial.times(if (it.sign < 0) -it else it, name(name)) } }), number(row.value * by))
        }
        fun together(rows: List<MathExpr>) = rows.singleOrNull() ?: MathExpr.Matrix(rows.map { listOf(it) }, MathExpr.Matrix.Kind.CASES)
        val steps = arrayListOf(SolvedStep(Step.GIVEN, if (problem.size == 1) problem[0] else together(problem)))
        fun add(step: Step, line: MathExpr, by: MathExpr? = null) { if (!same(steps.last().line, line)) steps += SolvedStep(step, line, by) }
        var rows = compared.map { LinearSystem.row(it)!! }
        if (rows.any { it.by.isEmpty() }) return null
        add(Step.SIMPLIFY, together(rows.map(::written)))
        val pivots = ArrayList<Pair<String, LinearSystem.Row>>()
        // The last letters first, so that what is left is the first.
        for (name in names.reversed()) {
            val pivot = rows.firstOrNull { name in it.by } ?: return null
            rows = rows.filter { it !== pivot }.map { LinearSystem.without(name, it, pivot) }.filter { it.by.isNotEmpty() }
            pivots += name to pivot
            if (rows.isNotEmpty()) add(Step.ELIMINATE, together(rows.map(::written).distinctBy { MathPrinter.latex(it) }), name(name))
        }
        for ((name, _) in pivots.reversed()) add(if (name == names[0]) Step.DIVIDE else Step.SUBSTITUTE, equation(name(name), number(solution.getValue(name))), if (name == names[0]) null else name(names[0]))
        add(Step.RESULT, list(names.map { equation(name(it), number(solution.getValue(it))) }))
        return steps
    }

    internal val TURNED = mapOf(Sign.LESS to Sign.GREATER, Sign.GREATER to Sign.LESS, Sign.AT_MOST to Sign.AT_LEAST, Sign.AT_LEAST to Sign.AT_MOST)
    private const val MOST = 4
    private val LOGARITHMS = setOf("ln", "log", "lg")
    private val OVER = setOf(Times.DIVIDED, Times.COLON, Times.SLASH)
}
