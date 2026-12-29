package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathToken
import com.example.noteapp.core.math.ReadSign

/** A sign that may be another one: read as [read], and with [instead] the line would be right. */
class Misread(val strokeIds: List<String>, val read: String, val instead: String)

/**
 * A line of handwritten working and what there is to say of it.
 *
 * @param strokeIds all of the line.
 * @param marked where in it, or in the line above, it went wrong. The whole line when no more can be told.
 * @param isDoubtful the line or the one above has signs in it that the recogniser was not sure of, so that what
 *   looks like a mistake may be its own.
 */
class ReadLine(val expr: MathExpr?, val check: LineCheck, val strokeIds: Set<String>, val marked: Set<String>, val isDoubtful: Boolean, val misread: Misread?,
    /** Nothing stood behind its `=`, and it was read as if a 0 did. */
    val isTakenAsZero: Boolean = false,
)

/** Checks working as it was read from handwriting, and takes the doubt in the reading into account. */
class ReadWorking(private val reading: MathReading, private val angles: Angles = Angles()) {
    private class Line(val places: List<Int>, val tokens: List<MathToken>, val expr: MathExpr?)

    private val lines: List<Line> = MathParser().numbered(reading.latex).map { line -> line.map { it.value }.let { tokens -> Line(line.map { it.index }, tokens, understood(tokens)) } }

    /** Whether there are angles in it, and which choice of a unit is for them. */
    val angleUse: AngleUse = AngleUse.of(lines.map { it.expr })
    private val unit = angles.of(angleUse)

    /** Each line as it is meant, null where it is no whole expression. */
    val exprs: List<MathExpr?> by lazy { meant(lines.map { it.expr }) }
    private val whole: List<MathExpr?> by lazy { Unfinished.finished(lines.map { it.expr }) }
    private val degrees: Degrees? by lazy { if (unit == AngleUnit.DEGREES) Degrees(whole) else null }

    private fun meant(lines: List<MathExpr?>): List<MathExpr?> = Unfinished.finished(lines).let { if (unit == AngleUnit.DEGREES) Degrees(it).read() else it }
    private fun check(lines: List<MathExpr?>) = WorkingChecker(isUnitKnown = unit != AngleUnit.AUTOMATIC).check(lines)

    val checks: List<LineCheck> by lazy {
        check(exprs).mapIndexed { i, it -> degrees?.let { by -> LineCheck(it.verdict, it.slip, it.part, it.above, it.partAbove, it.solutions.map { by.found(it) }, it.instead?.let { line -> by.instead(line, lines[i].expr) }) } ?: it }
    }

    /** What to do next, and the whole solution. */
    fun help(): WorkingHelp = WorkingHelp(exprs, checks, unit != AngleUnit.AUTOMATIC) { steps -> degrees?.shown(steps) ?: steps }

    fun checked(): List<ReadLine> = lines.mapIndexed { i, line ->
        val check = checks[i]
        val isBad = check.verdict == Verdict.WRONG
        val part = check.part?.let { strokes(line, it) }.orEmpty() + check.partAbove?.let { part -> check.above?.let { strokes(lines[it], part) } }.orEmpty()
        val signs = signs(line)
        val all = signs.flatMapTo(LinkedHashSet()) { it.strokeIds }
        val doubt = isBad && (signs + check.above?.let { signs(lines[it]) }.orEmpty()).any { it.isDoubtful }
        ReadLine(whole[i], check, all, if (isBad) part.ifEmpty { all } else emptySet(), doubt, if (isBad || check.verdict == Verdict.UNREAD) misread(i) else null, Unfinished.isTakenAsZero(line.expr, whole[i]))
    }

    private fun signs(line: Line): List<ReadSign> = if (reading.signs.isEmpty()) emptyList() else line.places.map { reading.signs[it] }
    private fun strokes(line: Line, part: MathExpr): Set<String> = part.tokens?.takeIf { reading.signs.isNotEmpty() }?.let { range -> signs(line).slice(range.first..minOf(range.last, line.places.lastIndex)).flatMapTo(LinkedHashSet()) { it.strokeIds } }.orEmpty()

    /** The one sign that, were it what it may as well be, would put line [at] right. */
    private fun misread(at: Int): Misread? {
        if (reading.signs.isEmpty()) return null
        val line = lines[at]
        val tries = signs(line).withIndex().filter { (_, sign) -> sign.sure < NOT_CERTAIN && sign.strokeIds.isNotEmpty() }.sortedBy { it.value.sure }
            .flatMap { (i, sign) -> sign.alternatives.take(2).map { Triple(i, sign, it) } }.take(TRIED)
        for ((i, sign, instead) in tries) {
            val token = line.tokens[i].let { MathToken(instead, it.start, it.end, it.side) }
            val expr = understood(line.tokens.toMutableList().also { it[i] = token }) ?: continue
            val check = check(meant(lines.take(at).map { it.expr } + expr)).last()
            if (check.verdict == Verdict.RIGHT) return Misread(sign.strokeIds, line.tokens[i].text, instead)
        }
        return null
    }

    companion object {
        private const val NOT_CERTAIN = 0.98f
        private const val TRIED = 6

        /** In `2,5` the comma is a decimal one where nothing else makes sense of it. */
        private fun understood(all: List<MathToken>): MathExpr? {
            val tokens = withoutNote(all)
            val plain = MathParser().parse(tokens)
            val hasComma = (1 until tokens.size - 1).any { tokens[it].text == "," && tokens[it - 1].isDigit() && tokens[it + 1].isDigit() }
            if (!hasComma || plain is MathParse.Good && isUnderstood(plain.expr)) return plain.orNull()
            val other = MathParser(decimalComma = true).parse(tokens).orNull()
            return other?.takeIf(::isUnderstood) ?: plain.orNull()
        }
        /** `2x + 3 = 11 | -3`: what is about to be done to both sides is noted at the end, and is no part of the line. */
        private fun withoutNote(tokens: List<MathToken>): List<MathToken> {
            val at = tokens.indexOfLast { it.text == "|" || it.text == "/" }
            if (at < 1 || tokens.getOrNull(at + 1)?.text !in DONE || tokens.take(at).none { it.text in COMPARED } || tokens.drop(at).any { it.text in COMPARED }) return tokens
            // The end of an absolute value is no such bar.
            return if (tokens[at].text == "|" && tokens.count { it.text == "|" } % 2 == 0) tokens else tokens.take(at)
        }
        private val DONE = setOf("+", "-", "\\cdot", "\\times", ":", "\\div", "*")
        private val COMPARED = setOf("=", "<", ">", "\\le", "\\ge")
        /** `(1,5; 2)` or a `2,5` in a table or after a sign: a comma that parts nothing. */
        private fun hasLooseComma(expr: MathExpr): Boolean = expr is MathExpr.Listing && (expr.items.any { it is MathExpr.Listing } || expr.items.any { it is MathExpr.Relation } && expr.items.any { it is MathExpr.Number }) ||
            expr is MathExpr.Matrix && expr.parts.any { it is MathExpr.Listing } || expr.parts.any(::hasLooseComma)
        private fun MathToken.isDigit() = text.singleOrNull()?.isDigit() == true
        private fun isUnderstood(expr: MathExpr) = if (Scene.isPoint(expr) || MatrixMeaning.isAbout(expr) || QuantityMeaning.isAbout(listOf(expr)) || ComplexMeaning.isAbout(listOf(expr)) || StatisticsMeaning.isAbout(listOf(expr))) !hasLooseComma(expr) else try { Statement.of(expr); true } catch (_: Unclear) { false } catch (_: ArithmeticException) { false }
    }
}

/** Lines that end with an `=`: somebody wants to know what comes behind it. */
internal object Unfinished {
    /**
     * `3 + 4 =` and `2x + 3x =` are to be worked out. Where there is nothing to be done to what stands there, as in
     * `e^(x+2) - 3 =`, it is an equation, and what is most often behind one is 0. So it is when the next line is an
     * equation as well. An `x =` is not finished yet and stays as it is.
     */
    fun finished(lines: List<MathExpr?>): List<MathExpr?> = 
        (lines.any { it != null && MatrixMeaning.isAbout(it) } || Scene.of(lines.filterNotNull()) != null || QuantityMeaning.isAbout(lines.filterNotNull())).let { isTables -> lines.mapIndexed { i, line -> if (line is MathExpr.Relation) finished(line, lines.getOrNull(i + 1), isTables) else line } }

    /** `x/2 - 1` can be written as one fraction, but that is not what anybody would ask for. */
    private fun isShortened(expr: MathExpr): Boolean {
        val line = MathSolver.solve(expr)?.firstOrNull { it.step == Step.SIMPLIFY }?.line as? MathExpr.Relation ?: return false
        return MathPrinter.latex(line.links[0].body).length < MathPrinter.latex(expr).length
    }

    fun isTakenAsZero(read: MathExpr?, whole: MathExpr?) = read is MathExpr.Relation && whole is MathExpr.Relation && read !== whole && read.links.size == whole.links.size

    private fun finished(line: MathExpr.Relation, next: MathExpr?, isTables: Boolean): MathExpr {
        val last = line.links.last()
        if (last.sign != MathExpr.Relation.Sign.EQUAL || last.body !is MathExpr.Missing || line.first?.has { it is MathExpr.Missing } == true || line.links.dropLast(1).any { it.body.has { part -> part is MathExpr.Missing } }) return line
        if (line.links.size > 1) return MathExpr.Relation(line.first, line.links.dropLast(1)).also { it.tokens = line.tokens }
        val first = line.first ?: return line
        if (first is MathExpr.Symbol || first is MathExpr.Subscript) return line
        // `e^x =` was going to be something else than 0.
        val isSum = first is MathExpr.Sum && first.terms.size > 1
        val vars = try { Statement.of(first, Meaning.fit(first, isUnitKnown = true)).vars } catch (_: Unclear) { emptySet() } catch (_: OutOfReach) { emptySet() } catch (_: ArithmeticException) { emptySet() }
        val isToBeWorkedOut = isTables || !isSum || vars.size != 1 || Meaning.isCalculus(first) || (if (next == null) isShortened(first) else next !is MathExpr.Relation || next.first == null)
        return if (isToBeWorkedOut) first else MathExpr.Relation(first, listOf(MathExpr.Relation.Link(MathExpr.Relation.Sign.EQUAL, MathExpr.Number("0")))).also { it.tokens = line.tokens }
    }
}

/** What to do next, and the whole way from the problem to its solution. */
class WorkingHelp(private val lines: List<MathExpr?>, checks: List<LineCheck>, private val isUnitKnown: Boolean = false, private val shown: (List<SolvedStep>) -> List<SolvedStep> = { it }) {
    private val meaning = Meaning.fit(lines, isUnitKnown)
    private fun solve(problem: List<MathExpr>): List<SolvedStep>? = MathSolver.solve(problem, isUnitKnown)?.let(shown)
    private fun solve(problem: MathExpr) = solve(listOf(problem))
    /** Matrices and vectors have a way of their own. */
    private val isGeometry = Scene.of(lines.filterNotNull()) != null
    private val isTables = !isGeometry && lines.any { it != null && MatrixMeaning.isAbout(it) }
    /** Physics, with units. */
    private val isMeasured = !isTables && !isGeometry && QuantityMeaning.isAbout(lines.filterNotNull())
    private val measured = if (isMeasured) QuantitySolver.problem(lines, checks) else emptyList()
    /** An equation for a function, with its slopes. */
    private val isDifferential = !isTables && !isGeometry && !isMeasured && (Flow.find(lines.filterNotNull()) != null || Slopes.find(lines.filterNotNull(), isAlone = true) != null)
    /** With `i`, or an equation for a z that no real number solves. */
    private val isComplex = !isTables && !isGeometry && !isMeasured && lines.filterNotNull().let { all -> ComplexMeaning.isAbout(all) || all.isNotEmpty() && ComplexSolver.isMeant(all[0]) }
    /** How likely something is, or what a row of numbers has in common. */
    private val isStatistics = !isTables && !isGeometry && !isMeasured && !isDifferential && !isComplex && lines.filterNotNull().let { all -> StatisticsMeaning.isAbout(all) || all.lastOrNull()?.let(StatisticsSolver::isWays) == true }
    private val isCalculus = !isComplex && !isGeometry && !isDifferential && !isStatistics && lines.any { it != null && Meaning.isCalculus(it) }

    /** As far as it is right. */
    private val good = lines.zip(checks).takeWhile { (_, check) -> check.verdict != Verdict.WRONG }
        .mapNotNull { (line, check) -> line?.takeIf { check.verdict != Verdict.UNREAD && check.verdict != Verdict.UNCLEAR }?.let { it to check } }

    /** The first line, or all the equations of a system. */
    private val problem: List<MathExpr> = run {
        val first = lines.firstOrNull() ?: return@run emptyList()
        val equations = lines.zip(checks).takeWhile { (line, check) -> check.verdict == Verdict.START && line is MathExpr.Relation && variables(line) > 1 }.mapNotNull { it.first }
        if (equations.size > 1) equations else withConditions(checks) ?: listOf(first)
    }

    /** `x != 5` and what is to be solved, as long as nothing has been done to it. */
    private fun withConditions(checks: List<LineCheck>): List<MathExpr>? {
        val begun = lines.zip(checks).takeWhile { (line, check) -> line != null && check.verdict == Verdict.START }.mapNotNull { it.first }
        val (beside, asked) = begun.partition(::isCondition)
        return if (beside.isNotEmpty() && asked.size == 1) begun else null
    }
    private fun isCondition(line: MathExpr) = line is MathExpr.Relation && try { MathSolver.bounds(Statement.of(line, meaning)) != null } catch (_: Unclear) { false } catch (_: ArithmeticException) { false }

    fun solution(): List<SolvedStep>? = if (isGeometry) Geometry.solve(lines.filterNotNull())?.let(shown) else if (isTables) MatrixSolver.solve(lines.filterNotNull(), isUnitKnown)?.let(shown) else if (isMeasured) QuantitySolver.solve(measured, isUnitKnown)?.let(shown) else if (isDifferential) DifferentialSolver.solve(DifferentialSolver.problem(lines.filterNotNull())) else if (isStatistics) StatisticsSolver.solve(lines.filterNotNull()) else if (isComplex) ComplexSolver.solve(ComplexSolver.problem(lines.filterNotNull())) else if (problem.isEmpty()) null else solve(problem.singleOrNull()?.let(::task)?.let(::listOf) ?: problem)?.takeIf { steps -> steps.any { MathPrinter.latex(it.line) != MathPrinter.latex(steps[0].line) } }

    /** Something to be worked out: a slope, an integral, a limit or a sum. */
    private fun isTask(expr: MathExpr): Boolean = read(expr)?.isTask == true
    private fun read(expr: MathExpr): Calc? = try { meaning.of(expr) } catch (_: Unclear) { null } catch (_: ArithmeticException) { null }
    /** The task in a line, whatever was already found for it: `A = int ... = ...`. */
    private fun task(line: MathExpr): MathExpr? = if (line !is MathExpr.Relation) line.takeIf(::isTask) else line.first?.takeIf(::isTask) ?: line.links.first().body.takeIf { isTask(it) && line.first is MathExpr.Symbol }?.let { MathExpr.Relation(line.first, line.links.take(1)) }

    /** Where it has got to: what stands behind the last `=`. Null once it is an equation that is solved, and where there is nothing of the kind. */
    private val reached: MathExpr? = if (!isCalculus) null else run {
        val line = good.lastOrNull()?.first ?: return@run lines.firstOrNull()?.let(::task)
        val relation = line as? MathExpr.Relation
        fun end(of: MathExpr) = if (of is MathExpr.Relation) of.links.last().body else of
        if (relation == null && line !is MathExpr.Listing) return@run line
        val isChain = relation != null && relation.links.all { it.sign == MathExpr.Relation.Sign.EQUAL || it.sign == MathExpr.Relation.Sign.ABOUT }
        if (isChain && (relation.first == null || listOfNotNull(relation.first).plus(relation.links.map { it.body }).any(::isTask)) && read(end(relation)) != null) return@run end(relation)
        // `t = x^2`, `dt = 2x dx` and `u = x, v' = e^x` stand beside what is worked out.
        val isBeside = relation == null || isChain && (read(relation.links[0].body)?.let { it.vars.isNotEmpty() } ?: true) && (relation.first is MathExpr.Symbol || relation.first is MathExpr.Product || relation.first is MathExpr.Differential)
        if (isBeside) good.lastOrNull { (it, _) -> task(it) != null || it is MathExpr.Relation && it.first == null }?.first?.let(::end) else null
    }

    /** The last line that says something of what is to be solved, and not one worked out beside it. */
    private val last: MathExpr? = good.lastOrNull { (line, check) -> (line !is MathExpr.Relation || line.first != null) && (check.above != null || line in problem || isCalculus && !Meaning.isCalculus(line)) }?.first

    /** It has not yet come to plain equations. */
    private val isAboutTables = isGeometry || isTables && MatrixSolver.isLastOfTables(lines) || isMeasured || isComplex || isDifferential || isStatistics

    /** All that was to be found has been. */
    val isDone: Boolean = if (isGeometry) checks.none { it.verdict == Verdict.WRONG } && checks.lastOrNull()?.verdict == Verdict.RIGHT && nextOfTables() == null else if (isMeasured) checks.none { it.verdict == Verdict.WRONG } && checks.last().verdict == Verdict.RIGHT && QuantitySolver.isWorkedOut(lines.last(), lines.filterNotNull()) else if (isDifferential) DifferentialSolver.isWorkedOut(lines.filterNotNull(), checks) else if (isStatistics) checks.none { it.verdict == Verdict.WRONG } && StatisticsSolver.isWorkedOut(lines.lastOrNull()) else if (isComplex) checks.none { it.verdict == Verdict.WRONG } && checks.last().verdict == Verdict.RIGHT && ComplexSolver.isWorkedOut(lines.last(), solution()) else if (isAboutTables) checks.none { it.verdict == Verdict.WRONG } && checks.last().verdict == Verdict.RIGHT && solution()?.first()?.line !is MathExpr.Relation && (lines.last() as? MathExpr.Relation)?.links?.last()?.body?.let(MatrixSolver::isWorkedOut) == true else checks.none { it.verdict == Verdict.WRONG } && (checks.any { it.above != null } || reached != null && checks.lastOrNull()?.verdict == Verdict.RIGHT) &&
        try { if (reached != null) !isTask(reached) && lines.firstOrNull()?.let(::task) != null else last?.let { Statement.of(it) }?.let { it.values() != null || isPoint(it) } == true } catch (_: Unclear) { false } catch (_: ArithmeticException) { false }

    /** `x = 2, y = 1`: a number for each letter. */
    private fun isPoint(says: Statement) = says is Statement.AllOf && says.of.all { it.values()?.size == 1 } && says.vars.size == says.of.size && says.vars.containsAll(problem.flatMapTo(HashSet()) { lettersOf(it) })
    private fun lettersOf(expr: MathExpr): Set<String> = try { Statement.of(expr).vars } catch (_: Unclear) { emptySet() } catch (_: ArithmeticException) { emptySet() }

    /** Null when there is no more to be done, or it does not know what. */
    fun hint(): SolvedStep? {
        if (isDone) return null
        if (isAboutTables) return nextOfTables()
        if (reached != null) return if (isTask(reached)) solve(reached)?.firstOrNull { it.step !in NO_HINT } else null
        val from = last ?: return null
        val beside = problem.filter { problem.size > 1 && it !== from && isCondition(it) }
        val steps = (if (problem.size > 1 && variables(from) > 1) solution() else if (from in problem && isCondition(from)) solution() else solve(beside + from) ?: solve(from)) ?: return null
        return steps.firstOrNull { it.step !in NO_HINT && MathPrinter.latex(it.line) != MathPrinter.latex(from) }
    }

    /** With the d of `dx` no other than that of a letter. */
    private fun plain(line: MathExpr) = MathPrinter.latex(line).replace("\\mathrm{d}", "d").replace("{d}", "d").replace(" ", "")

    /** The step after the last one that is written already. */
    private fun nextOfTables(): SolvedStep? {
        val steps = solution() ?: return null
        val written = good.flatMap { (line, _) -> if (line is MathExpr.Relation) line.links.map { it.body } else listOf(line) }.mapTo(HashSet(), ::plain)
        val at = steps.indexOfLast { step -> step.step != Step.GIVEN && plain((step.line as? MathExpr.Relation)?.links?.last()?.body ?: step.line) in written }
        return steps.drop(at + 1).firstOrNull { it.step !in NO_HINT }
    }

    private fun variables(expr: MathExpr) = try { Statement.of(expr).vars.size } catch (_: Unclear) { 0 } catch (_: ArithmeticException) { 0 }

    private companion object { val NO_HINT = setOf(Step.GIVEN, Step.NOT_ALLOWED, Step.ABOUT, Step.WITHOUT_BOUNDS, Step.DOMAIN) }
}
