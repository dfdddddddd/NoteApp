package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathExpr.Relation.Sign
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathPrinter

/** What there is to say about a line of working. */
enum class Verdict {
    /** Something begins here. There is nothing above to compare it with. */
    START,
    /** It follows from the line above. */
    RIGHT,
    /** It does not. */
    WRONG,
    /** It is true, but a solution is gone, as after dividing by x. */
    LOST,
    /** Allowed, but something has come in that is no solution of the first line, as after squaring. */
    EXTRA,
    /** True for positive numbers only. */
    WHERE_POSITIVE,
    /** Two sides that are not the same for every number. That is as it should be in an equation, and wrong when one was to be rewritten as the other. */
    NOT_ALWAYS,
    /** Right, but an integral is known only up to a number that is added, and that was not written. */
    NO_CONSTANT,
    /** The app cannot tell. */
    UNCLEAR,
    /** Not a whole expression. */
    UNREAD,
}

/**
 * @param part where in the line it is wrong, if that can be told.
 * @param above the line it was compared with.
 * @param partAbove what in that line was not done as it should be.
 * @param solutions those lost or that came in: `x = 0`.
 * @param instead the whole line as it should be, when one small change puts it right.
 */
class LineCheck(
    val verdict: Verdict, val slip: Slip? = null, val part: MathExpr? = null, val above: Int? = null, val partAbove: MathExpr? = null,
    val solutions: List<MathExpr> = emptyList(), val instead: MathExpr? = null,
)

/**
 * Goes through a working line by line and finds where it stops being true. Each line is compared with
 * the one above, so one that rightly follows from a wrong one is right.
 *
 * It says [Verdict.UNCLEAR] rather than guess. Whoever is told of a mistake must have made one.
 */
class WorkingChecker(/** What a number is that has no degree sign: see [AngleUnit]. */ private val isUnitKnown: Boolean = false) {
    fun check(lines: List<MathExpr?>): List<LineCheck> {
        val run = Run(lines, isUnitKnown)
        val checks = lines.mapIndexed { i, line -> if (line == null) run.unread() else run.next(i, line) }
        // An equation is written down to be gone on with. One that is not was perhaps meant to be more.
        return checks.mapIndexed { i, check -> if (check.verdict != Verdict.START || (checks.getOrNull(i + 1)?.verdict ?: Verdict.START) != Verdict.START) check else lines[i]?.let(run::asClaim) ?: check }
    }

    fun checkRead(lines: List<MathParse>): List<LineCheck> = check(lines.map { it.orNull() })

    private class Line(val at: Int, val expr: MathExpr, val says: Statement)

    private class Run(private val lines: List<MathExpr?>, isUnitKnown: Boolean) {
        private val meaning = Meaning.fit(lines, isUnitKnown)
        private val calculus = Calculus(lines, meaning) { left, a, sign, right, sameAs, of -> wrongPart(left, a, sign, right, sameAs, of) }
        private val geometry = lines.filterNotNull().let { all -> Scene.of(all)?.let { GeometryWorking(all, meaning, it) } }
        private val matrices = if (geometry != null || lines.any { it != null && MatrixMeaning.isAbout(it) }) Matrices(meaning) { left, a, sign, right -> wrongPart(left, a, sign, right) } else null
        private val rows = if (lines.any { line -> line != null && line.has { it is MathExpr.Matrix && it.bar != null } }) RowsWorking(lines, meaning) else null
        private val quantities = lines.filterNotNull().let { all -> if (QuantityMeaning.isAbout(all)) Quantities(meaning, all) else null }
        private val complex = lines.filterNotNull().let { all -> if (matrices == null && quantities == null && ComplexMeaning.isAbout(all)) ComplexWorking(isUnitKnown || all.any { ComplexFunctions.isWaved(it) }) else null }
        private val flow = if (quantities == null) Flow.find(lines.filterNotNull())?.let { FlowWorking(it, isUnitKnown) } else null
        private val slopes = if (flow == null && matrices == null && quantities == null) Slopes.find(lines.filterNotNull())?.let { DifferentialEquations(it, isUnitKnown) } else null
        private val statistics = lines.filterNotNull().let { all -> if (matrices == null && quantities == null && complex == null && flow == null && slopes == null && StatisticsMeaning.isAbout(all)) try { Statistics(all) } catch (_: Unclear) { null } else null }
        /** What the next line has to follow from. */
        private var last: Line? = null
        /** The last line that has exactly the solutions of the first. Differs from [last] once some have come in. */
        private var strict: Line? = null
        /** Equations of several unknowns that hold together. */
        private val system = ArrayList<Statement.Compare>()
        /** The same as they are written. */
        private val equations = ArrayList<MathExpr>()
        /** Where all of them meet, once there are as many as unknowns, one of them with a curve. Null while that is not known. */
        private var meeting: List<Map<String, Measured>>? = null
        private var met = -1
        /** Those that have been written down as pairs. */
        private val named = HashSet<Int>()
        private var hasGoneWrong = false
        /** `x_1 = 2`, and in the next line `x_2 = 3`. */
        private var oneByOne: Statement? = null
        /** What was being solved before something else was put for a part of it: `t = x^2`. */
        private var earlier: Line? = null
        private var earlierConditions = emptyList<Statement>()
        /** What the numbers must be for the lines above to say anything: `x > 0`. */
        private var conditions = emptyList<Statement>()
        /** Where what is being solved was written down. */
        private var began = -1
        /** The last thing written, for a line that begins with `=`. */
        private var end: Pair<Calc, MathExpr>? = null

        fun unread(): LineCheck { end = null; return LineCheck(Verdict.UNREAD) }

        fun next(at: Int, expr: MathExpr): LineCheck {
            if (expr !is MathExpr.Relation || !expr.joinsStatements) return one(at, expr)
            // `2x = 8 => x = 4`
            val checks = (listOfNotNull(expr.first) + expr.links.map { it.body }).map { one(at, it) }
            return checks.firstOrNull { it.verdict == Verdict.WRONG } ?: checks.firstOrNull { it.verdict != Verdict.RIGHT && it.verdict != Verdict.START } ?: checks.last()
        }

        private fun one(at: Int, expr: MathExpr): LineCheck = try { periodic(at, expr) ?: checked(at, expr) } catch (_: Unclear) { unclear() } catch (_: KindsDoNotFit) { unclear() } catch (_: OutOfReach) { unclear() } catch (_: ArithmeticException) { unclear() }

        private fun unclear(): LineCheck { end = null; return LineCheck(Verdict.UNCLEAR) }

        /** `sin x = 1/2` with `0 <= x <= 2 pi` in one brace is that equation, and the range beside it. */
        private fun inBrace(line: Line): Pair<Line, List<Statement>>? {
            val (says, rows) = (line.says as? Statement.AllOf ?: return null) to ((line.expr as? MathExpr.Matrix)?.rows ?: return null)
            if (says.vars.size != 1 || says.of.none(MathSolver::isRange)) return null
            val at = says.of.indices.singleOrNull { MathSolver.bounds(says.of[it]) == null } ?: return null
            return Line(line.at, rows[at][0], says.of[at]) to says.of.filterIndexed { i, _ -> i != at }
        }

        private fun begin(of: Line, verdict: Verdict = Verdict.START): LineCheck {
            val (line, beside) = inBrace(of) ?: (of to emptyList())
            last = line
            strict = line
            began = line.at
            clearSystem()
            when (val says = line.says) {
                is Statement.Compare -> if (says.isEquation && says.vars.size > 1) { system += says; equations += line.expr }
                is Statement.AllOf -> { system += says.of.filterIsInstance<Statement.Compare>(); (line.expr as? MathExpr.Matrix)?.takeIf { it.kind == MathExpr.Matrix.Kind.CASES }?.rows?.forEach { equations += it[0] } }
                else -> Unit
            }
            oneByOne = null
            conditions = beside
            return LineCheck(verdict)
        }

        private fun clearSystem() { system.clear(); equations.clear(); named.clear(); meeting = null; met = -1; hasGoneWrong = false }

        /** What comes next is no step of an equation from above. */
        private fun forget() {
            last = null
            strict = null
            earlier = null
            oneByOne = null
            clearSystem()
            conditions = emptyList()
        }

        private fun checked(at: Int, expr: MathExpr): LineCheck {
            val before = last
            quantities?.next(at, expr)?.let { end = null; forget(); return it }
            if (flow != null) return flow.next(at, expr)
            if (slopes != null) return slopes.next(at, expr)
            if (complex != null) return complex.next(at, expr)
            if (statistics != null) return statistics.next(at, expr)
            if (matrices == null && areVectorsAfterAll(expr)) throw Unclear()
            geometry?.next(expr)?.let { matrices!!.know(geometry.points); end = null; forget(); return it }
            rows?.next(at, expr, system)?.let { end = null; forget(); return it }
            val table = matrices?.next(at, expr)
            if (table is Matrices.Found.Check) { end = null; forget(); return table.check }
            var says = (table as? Matrices.Found.Says)?.let { found ->
                if (found.check != null) { end = null; begin(Line(at, expr, found.says)); return found.check }
                found.says
            } ?: run {
                calculus.beside(expr)?.let { end = null; return it }
                val plain = Statement.of(expr, meaning)
                when (val found = calculus.next(at, expr, plain)) {
                    null -> Unit
                    is Calculus.Found.Check -> { end = null; forget(); return found.check }
                    // A slope put equal to a number is an equation from here on.
                    is Calculus.Found.Equation -> { end = null; begin(Line(at, expr, found.says)); return found.check }
                }
                plain
            }
            val previousEnd = end
            end = ending(says, expr)
            if (says is Statement.Compare && says.first == null) {
                val (from, _) = previousEnd ?: throw Unclear()
                val whole = Statement.Compare(from, says.links, says.places)
                chain(whole, expr, from = previousEnd.second)?.let { bad -> goOn(says, expr, at); return LineCheck(bad.verdict, bad.slip, bad.part, before?.at, bad.partAbove, instead = bad.instead) }
                goOn(says, expr, at)
                return LineCheck(if (isChecked(whole)) Verdict.RIGHT else Verdict.UNCLEAR, above = before?.at)
            }
            if (before != null) says = says.renamed { variable -> if (variable.base != null && variable.base in before.says.vars && variable.name !in before.says.vars) variable.base else variable.name }
            val line = Line(at, expr, says)
            if (before == null) return first(line)

            condition(before, says)?.let { found -> if (before.says is Statement.Value) end = previousEnd; return found }
            if (before.says is Statement.Value) return afterValue(before, line)
            if (says is Statement.Value) return begin(line)

            val compare = says as? Statement.Compare
            if (system.size > 1 && says.vars.isNotEmpty() && says.vars.all { name -> system.any { name in it.vars } }) return afterMany(before, line)
            if (compare != null && before.says.vars.isNotEmpty()) {
                // The sides are numbers: something worked out beside, or all that is left of an equation.
                if (compare.vars.isEmpty()) {
                    if (compare.links.size == 1 && Comparison.of(before.says, compare) == Outcome.Same) return LineCheck(Verdict.RIGHT, above = before.at).also { last = line }
                    chain(compare, expr)?.let { return if (compare.holdsNowhere() && before.says.isNeverSo()) LineCheck(Verdict.RIGHT) else it }
                    return LineCheck(Verdict.RIGHT)
                }
                val named = compare.first as? Calc.Var
                if (named != null && named.name !in before.says.vars) return aside(before, compare, named, expr)
            }
            if (before.says.vars.isNotEmpty() && says.vars.isNotEmpty() && (before.says.vars intersect says.vars).isEmpty()) {
                // `a = 1, b = -5, c = 6` is noted beside the equation.
                val isNote = says is Statement.AllOf && says.of.all { it is Statement.Compare && it.first is Calc.Var && it.links.all { (_, side) -> side.vars.isEmpty() } }
                if (isNote) return LineCheck(Verdict.START)
                val whole = earlier?.takeIf { it.says.vars.containsAll(says.vars) } ?: return conditions.let { all -> begin(line).also { earlier = before; earlierConditions = all } }
                last = whole
                strict = whole
                conditions = earlierConditions
                earlier = null
                return afterOne(whole, line)
            }
            if (before.says.vars.isEmpty()) return first(line)
            compare?.let { chain(it, expr) }?.let { bad -> last = line; return LineCheck(bad.verdict, bad.slip, bad.part, before.at, bad.partAbove, instead = bad.instead) }
            return if (before.says.vars.size > 1 || system.size > 1) afterMany(before, line) else afterOne(before, line)
        }

        /** `x > 0` beside an equation or an inequality is no step, but says for which numbers it means anything. */
        private fun condition(before: Line, says: Statement): LineCheck? {
            // `x != 5` with what is to be solved still to come.
            if (before.at == began && MathSolver.bounds(before.says) != null) return null
            val signs = (says as? Statement.Compare)?.links?.map { it.first } ?: (says as? Statement.AllOf)?.of?.flatMap { (it as? Statement.Compare)?.links?.map { link -> link.first }.orEmpty() } ?: return null
            if (says.vars.size != 1 || before.says.vars != says.vars || signs.isEmpty() || signs.none { it == Sign.NOT_EQUAL || it in ORDERED }) return null
            // What is left out has to be something, or it is a step like any other.
            val isEquation = before.says !is Statement.Compare || before.says.links.none { it.first in ORDERED }
            // `0 <= x <= 2 pi` below what is to be solved for these x only.
            if (isEquation && before === strict && before.at == began && MathSolver.isRange(says) && before.says is Statement.Compare) {
                conditions = conditions + says
                return LineCheck(Verdict.START)
            }
            if (before.says is Statement.Value) return if (Comparison.isCondition(says, before.says)) LineCheck(Verdict.RIGHT, above = before.at) else null
            if (Comparison.of(before.says, says) != Outcome.Same && (Comparison.isCondition(says, before.says) || isEquation && Comparison.isCondition(says, before.says, holds = true))) {
                conditions = conditions + says
                return LineCheck(Verdict.RIGHT, above = before.at)
            }
            // Written under the line that is to be solved, before anything is done to it, and not what comes of it.
            if (before === strict && before.at == began && before.says is Statement.Compare && signs == listOf(Sign.NOT_EQUAL) && MathSolver.isCondition(says)) {
                conditions = conditions + says
                return LineCheck(Verdict.START)
            }
            return if (isEquation && before.says !is Statement.Among || Sign.NOT_EQUAL in signs) LineCheck(Verdict.UNCLEAR, above = before.at) else null
        }

        /** [line] is written as if its sides were the same. Null when it may well be an equation, or they are. */
        fun asClaim(line: MathExpr): LineCheck? {
            val relation = (line as? MathExpr.Relation)?.takeIf { !Meaning.isCalculus(it) } ?: return null
            val (left, right) = (relation.first?.takeIf(::isToBeWorkedOut) ?: return null) to (relation.links.singleOrNull()?.takeIf { it.sign == Sign.EQUAL }?.body ?: return null)
            val (a, b) = attemptOrNull { meaning.of(left) to meaning.of(right) } ?: return null
            if (a.vars.isEmpty() || a.vars != b.vars || attemptOrNull { Comparison.equality(a, b) } != Equality.NOT) return null
            return wrongPart(left, a, Sign.EQUAL, right).let { LineCheck(Verdict.NOT_ALWAYS, it.slip, it.part, partAbove = it.partAbove, instead = it.instead) }
        }

        private fun isToBeWorkedOut(expr: MathExpr): Boolean = expr is MathExpr.Group || expr is MathExpr.Fraction || expr is MathExpr.Root || expr is MathExpr.FunctionCall ||
            expr is MathExpr.Product && expr.factors.count { factor -> attempt { meaning.of(factor.body).vars.isNotEmpty() } } > 1 || expr is MathExpr.Power && expr.base !is MathExpr.Symbol || expr is MathExpr.Sum && expr.terms.any { isToBeWorkedOut(it.body) }

        private fun Statement.Compare.holdsNowhere() = !holds(emptyMap())
        private fun Statement.isNeverSo() = vars.size == 1 && turns(vars.single()).let { it.isAll } && Comparison.of(this, NEVER) == Outcome.Same

        private fun ending(says: Statement, expr: MathExpr): Pair<Calc, MathExpr>? = when {
            says is Statement.Value -> says.of to expr
            says is Statement.Compare && expr is MathExpr.Relation -> says.sides.last() to expr.links.last().body
            else -> null
        }

        /** A line that begins with `=` belongs to the statement above it. */
        private fun goOn(says: Statement.Compare, expr: MathExpr, at: Int) {
            val before = last ?: return
            val links = (expr as MathExpr.Relation).links
            last = when (val above = before.says) {
                is Statement.Compare -> Line(at, MathExpr.Relation((before.expr as MathExpr.Relation).first, before.expr.links + links), above.followedBy(says))
                else -> Line(at, links.last().body, Statement.Value(says.sides.last()))
            }
            if (strict?.at == before.at) strict = last
        }

        // ---------------------------------------------------------------- within one line

        private fun isChecked(chain: Statement.Compare) = chain.pairs().all { (a, _, b) -> a.vars == b.vars || attemptOrNull { Comparison.equality(a, b) } == Equality.ALWAYS }

        /** The first link that is not so whatever the letters are, in what claims to be. Null if there is none. */
        private fun chain(says: Statement.Compare, expr: MathExpr, from: MathExpr? = null): LineCheck? {
            val relation = expr as? MathExpr.Relation ?: return null
            var isPositive = false
            for ((i, pair) in says.pairs().withIndex()) {
                val (a, sign, b) = pair
                val part = relation.links[i].body
                if (a.vars.isEmpty() && b.vars.isEmpty()) {
                    val link = Statement.Compare(a, listOf(sign to b), listOf(says.places[i], says.places[i + 1]))
                    if (!link.holds(emptyMap())) {
                        if (!a.at(emptyMap()).isThere || !b.at(emptyMap()).isThere) throw Unclear()
                        val left = if (i > 0) relation.links[i - 1].body else relation.first ?: from
                        return wrongPart(left, a, sign, part)
                    }
                } else if ((sign == Sign.EQUAL || sign == Sign.IDENTICAL) && a.vars == b.vars && (from != null || says.links.size > 1 || sign == Sign.IDENTICAL)) {
                    when (Comparison.equality(a, b)) {
                        Equality.NOT -> return wrongPart(if (i > 0) relation.links[i - 1].body else relation.first ?: from, a, sign, part)
                        Equality.WHERE_POSITIVE -> isPositive = true
                        else -> Unit
                    }
                }
            }
            return if (isPositive) LineCheck(Verdict.WHERE_POSITIVE) else null
        }

        private fun wrongPart(left: MathExpr?, a: Calc, sign: Sign, right: MathExpr, sameAs: (Calc, Calc) -> Boolean = ::isEqual, of: (MathExpr) -> Calc = meaning::of): LineCheck {
            fun isRight(whole: MathExpr) = attempt { if (sign == Sign.EQUAL || sign == Sign.IDENTICAL) sameAs(a, of(whole)) else false }
            val b = attemptOrNull { of(right) }
            val slip = Slips.find(left, right, ::isRight, { other -> attempt { b != null && sameAs(of(other), b) } }) { false } ?: number(right, left) { k, name ->
                RootFinder.turns(Calc.difference(a, of(k)), name, a.vars.withIndex().associate { (i, it) -> it to KNOWN[i % KNOWN.size] })
            }?.takeIf { isRight(it.instead!!) }
            return LineCheck(Verdict.WRONG, slip?.slip, slip?.part ?: right, partAbove = slip?.source, instead = slip?.instead)
        }

        private fun isEqual(a: Calc, b: Calc) = Comparison.equality(a, b) == Equality.ALWAYS

        // ------------------------------------------------------------ line after line

        private fun first(line: Line): LineCheck {
            val says = line.says
            if (says !is Statement.Compare || line.expr !is MathExpr.Relation) return begin(line)
            chain(says, line.expr)?.let { bad -> begin(line); return bad }
            if (says.vars.isEmpty()) return begin(line, Verdict.RIGHT)
            if (says.links.size > 1) return begin(line, if (isChecked(says)) Verdict.RIGHT else Verdict.START)
            val (a, sign, b) = says.pairs().single()
            if (sign == Sign.EQUAL && a.vars == b.vars) {
                if (isEqual(a, b)) return begin(line, Verdict.RIGHT)
                // It might be an equation to be solved, were it not just what comes of a well-known slip.
                val slip = Slips.misconception(line.expr.first!!) { other -> attempt { isEqual(meaning.of(other), b) } }
                if (slip != null) { begin(line); return LineCheck(Verdict.WRONG, slip.slip, line.expr.links[0].body, partAbove = slip.source) }
            }
            return begin(line)
        }

        private fun afterValue(before: Line, line: Line): LineCheck {
            val value = (before.says as Statement.Value).of
            val says = line.says
            val next = (says as? Statement.Value)?.of ?: (says as? Statement.Compare)?.first
            if (next == null) return begin(line)
            val equality = if (value.vars == next.vars || value.vars.size + next.vars.size > 0 && (value.vars.isEmpty() || next.vars.isEmpty())) Comparison.equality(value, next) else Equality.UNKNOWN
            if (says is Statement.Compare) {
                // The same once more and then what it is equal to.
                if (equality != Equality.ALWAYS || says.links.any { it.first != Sign.EQUAL && it.first != Sign.ABOUT }) return first(line)
                val whole = Statement.Compare(value, listOf(Sign.EQUAL to says.first!!) + says.links, listOf(null) + says.places)
                val relation = line.expr as MathExpr.Relation
                val bad = chain(whole, MathExpr.Relation(before.expr, listOf(MathExpr.Relation.Link(Sign.EQUAL, relation.first!!)) + relation.links))
                begin(Line(line.at, relation.links.last().body, Statement.Value(says.sides.last())))
                return bad?.let { LineCheck(it.verdict, it.slip, it.part, before.at, it.partAbove, instead = it.instead) } ?: LineCheck(Verdict.RIGHT, above = before.at)
            }
            if (value.vars.isNotEmpty() && next.vars.isNotEmpty() && value.vars != next.vars && equality != Equality.ALWAYS) return begin(line)
            begin(line)
            return when (equality) {
                Equality.ALWAYS -> LineCheck(Verdict.RIGHT, above = before.at)
                Equality.WHERE_POSITIVE -> LineCheck(Verdict.WHERE_POSITIVE, above = before.at)
                Equality.NOT -> if (value.vars.isEmpty() != next.vars.isEmpty()) LineCheck(Verdict.UNCLEAR, above = before.at) else
                    wrongPart(before.expr, value, Sign.EQUAL, line.expr).let { LineCheck(it.verdict, it.slip, it.part.takeIf { part -> part !== line.expr }, before.at, it.partAbove, instead = it.instead) }
                Equality.UNKNOWN -> LineCheck(Verdict.UNCLEAR, above = before.at)
            }
        }

        /** `x = pi/6 + 2k pi` below an equation with a sine. Those of several lines go together. */
        private val turns = ArrayList<Periodic>()

        private fun periodic(at: Int, expr: MathExpr): LineCheck? {
            val before = last?.takeIf { it.says.vars.size == 1 && Periodic.hasWave(it.says) } ?: return null.also { turns.clear() }
            val unknown = before.says.vars.single()
            val size = Periodic.size(before.says, unknown)
            fun read(line: MathExpr) = try { Periodic.of(withoutIndex(line, unknown), unknown, meaning, size) } catch (_: Unclear) { null } catch (_: ArithmeticException) { null }
            val asked = before.says
            if (asked is Statement.Compare && !asked.isEquation) return ranges(before, asked, expr, unknown, size).also { turns.clear() }
            val found = read(expr) ?: return null.also { turns.clear() }
            val solutions = Periodic.solutions(before.says, unknown, size)
            if (found.points.any { point -> !before.says.holds(mapOf(unknown to Measured(point, 1e-12 * size)), unknown) && solutions.none { found.has(it) && kotlin.math.abs(it - point) < 0.05 * size } })
                return LineCheck(Verdict.WRONG, part = expr, above = before.at)
            turns += found
            val lost = solutions.filter { solution -> turns.none { it.has(solution) } }
            // The rest may stand in the next line.
            return if (lost.isEmpty() || lines.getOrNull(at + 1)?.let(::read) != null) LineCheck(Verdict.RIGHT, above = before.at)
                else LineCheck(Verdict.LOST, above = before.at, solutions = lost.sortedBy { kotlin.math.abs(it) }.take(2).sorted().map { solution(unknown, Measured(it, 1e-12)) })
        }

        /** `pi/6 + 2k pi < x < 5 pi/6 + 2k pi` below an inequality with a sine. */
        private fun ranges(before: Line, asked: Statement.Compare, expr: MathExpr, unknown: String, size: Double): LineCheck? {
            val found = try { Periodic.ranges(expr, unknown, meaning, size) } catch (_: Unclear) { null }?.takeIf { asked.links.size == 1 } ?: return null
            if (found.isSame(asked)) return LineCheck(Verdict.RIGHT, above = before.at)
            // Where both sides are equal is where it may begin or end, and is looked for first.
            if (found.isOfPoints) return LineCheck(if (found.isSame(asked.equal())) Verdict.START else Verdict.UNCLEAR)
            return LineCheck(Verdict.WRONG, part = expr, above = before.at)
        }
        private fun Statement.Compare.equal() = Statement.Compare(first, listOf(Sign.EQUAL to links[0].second), places)
        private fun Statement.isOfEquations(): Boolean = this is Statement.Compare && isEquation || this is Statement.AnyOf && of.all { it.isOfEquations() }

        /** Below an equation that is to be solved for the numbers in a range only. Null where there is none. */
        private fun inRange(before: Line, line: Line): LineCheck? {
            if (conditions.none(MathSolver::isRange)) return null
            val unknown = before.says.vars.single()
            val bounds = conditions.flatMap { MathSolver.bounds(it) ?: return null }
            val size = if (Periodic.hasWave(before.says)) Periodic.size(before.says, unknown) else 1.0
            // Where a sine only touches the line, no more than that is known of it.
            fun isIn(x: Double) = Measured(x, 2e-8 * (size + kotlin.math.abs(x))).let { at -> bounds.all { it.holds(mapOf(unknown to at)) } }
            // Farther out not every solution is found.
            if (bounds.any { kotlin.math.abs(it.links[0].second.at(emptyMap()).value) > 18 * size }) return null
            val values = line.says.values()?.map { it.second }
            val equations = if (before.says.isOfEquations()) before.says else (before.says as? Statement.Compare)?.takeIf { it.links.size == 1 }?.equal()
            if (values != null && equations != null) {
                val all = Periodic.solutions(equations, unknown, size).filter(::isIn)
                fun fits(solution: Double, value: Pair<Measured, Double?>) = kotlin.math.abs(solution - value.first.value).let { apart -> apart <= 1e-7 * (size + kotlin.math.abs(solution)) || apart <= (value.second?.takeIf { it < 1 } ?: 0.0) * 1.0001 }
                val wrong = values.filter { value -> all.none { fits(it, value) } }.map { it.first }
                val lost = all.filter { solution -> values.none { fits(solution, it) } }.map { Measured(it, 1e-12) }
                // `x = pi/6` is where `sin x > 1/2` begins.
                if (equations !== before.says) return if (wrong.isEmpty() && lost.isEmpty()) LineCheck(Verdict.START) else null
                if (isIndexed(line.expr) && values.size == 1) return LineCheck(if (wrong.isEmpty()) Verdict.RIGHT else Verdict.WRONG, above = before.at)
                if (wrong.isEmpty() && lost.isEmpty()) return LineCheck(Verdict.RIGHT, above = before.at)
                // A solution, but none that was asked for.
                if (lost.isEmpty() && wrong.all { before.says.holds(mapOf(unknown to it)) }) return LineCheck(Verdict.EXTRA, above = before.at, solutions = wrong.nearest().map { solution(unknown, it) })
                return if (wrong.isEmpty()) LineCheck(Verdict.LOST, above = before.at, solutions = lost.nearest().map { solution(unknown, it) }) else LineCheck(Verdict.WRONG, part = line.expr, above = before.at)
            }
            fun near(of: Statement): Statement = when (of) {
                is Statement.Among -> Statement.AnyOf(of.ranges.map { range -> MathSolver.bounds(Statement.Among(of.unknown ?: Calc.Var(unknown), listOf(range)))?.let { Statement.AllOf(it.map(::near)) } ?: throw Unclear() })
                else -> of.replaced { if (it.name == unknown) Calc.Mul(Calc.Fixed(size), it) else null }
            }
            val asked = Statement.AllOf(bounds + before.says)
            val outcome = Comparison.of(near(asked), near(Statement.AllOf(bounds + line.says)))
            if (outcome != Outcome.Same) return if (Comparison.of(asked, line.says) == Outcome.Rounded) LineCheck(Verdict.RIGHT, above = before.at) else null
            if (line.says.isOfEquations()) last = line
            return LineCheck(Verdict.RIGHT, above = before.at)
        }

        /** `x_1` is one of the x. */
        private fun withoutIndex(line: MathExpr, unknown: String): MathExpr = if (line is MathExpr.Subscript && line.index is MathExpr.Number && line.base is MathExpr.Symbol && com.example.noteapp.core.math.MathPrinter.latex(line.base) == unknown) line.base else line.rebuilt { withoutIndex(it, unknown) }

        private fun afterOne(before: Line, line: Line): LineCheck {
            val origin = strict ?: before
            inRange(before, line)?.let { return it }
            val indexed = isIndexed(line.expr) && line.says.values()?.size == 1
            if (indexed) return oneOfThem(before, line)
            // Those found one by one go together from here on.
            oneByOne = null
            val outcome = Comparison.of(before.says, line.says)
            // `x != 5` and then what is to be solved.
            if (outcome != Outcome.Same && outcome != Outcome.Rounded && before.at == began && isSaidBefore(before.says, line.says)) {
                val all = conditions + before.says
                return begin(line).also { conditions = all }
            }
            // `x < 10` where `x > 0` has been said before.
            if (conditions.isNotEmpty() && outcome != Outcome.Same && outcome != Outcome.Rounded && Comparison.of(Statement.AllOf(conditions + before.says), Statement.AllOf(conditions + line.says)).let { it == Outcome.Same || it == Outcome.Rounded }) {
                if (outcome is Outcome.Extra) last = line
                return LineCheck(Verdict.RIGHT, above = before.at)
            }
            // What came in on the way has been thrown out again, or has been kept.
            if (origin !== before) {
                val whole = Comparison.of(origin.says, line.says)
                if (whole == Outcome.Same || whole == Outcome.Rounded) { if (whole == Outcome.Same) { last = line; strict = line }; return LineCheck(Verdict.RIGHT, above = before.at) }
                if (outcome == Outcome.Same || outcome == Outcome.Rounded) {
                    last = line
                    return if (whole is Outcome.Extra && line.says.values() != null) LineCheck(Verdict.EXTRA, above = origin.at, solutions = whole.points.map { solution(whole.unknown, it) }) else LineCheck(Verdict.RIGHT, above = before.at)
                }
            }
            return when (outcome) {
                Outcome.Same -> { last = line; strict = line; LineCheck(Verdict.RIGHT, above = before.at) }
                Outcome.Rounded -> LineCheck(Verdict.RIGHT, above = before.at)
                is Outcome.Lost -> {
                    last = line
                    strict = line
                    // A slip may leave one of the solutions as it was.
                    LineCheck(Verdict.LOST, above = before.at, solutions = outcome.points.nearest().map { solution(outcome.unknown, it) })
                }
                is Outcome.Extra -> {
                    last = line
                    LineCheck(Verdict.EXTRA, above = before.at, solutions = outcome.points.nearest().map { solution(outcome.unknown, it) })
                }
                Outcome.Different -> { last = line; strict = line; wrongLine(before, line) }
                Outcome.NotAlways -> { last = line; strict = line; LineCheck(Verdict.NOT_ALWAYS, above = before.at) }
                Outcome.WherePositive, Outcome.Unknown -> { last = line; strict = line; LineCheck(Verdict.UNCLEAR, above = before.at) }
            }
        }

        /** Whether [condition] only says which numbers are meant in [next], and is not solved by it. */
        private fun isSaidBefore(condition: Statement, next: Statement): Boolean {
            if (next !is Statement.Compare || next.links.size != 1 || next.first == null || MathSolver.bounds(condition) == null) return false
            if (MathSolver.isRange(condition)) return MathSolver.bounds(next) == null
            if ((condition as? Statement.Compare)?.links?.get(0)?.first == Sign.NOT_EQUAL || next.links[0].first == Sign.NOT_EQUAL && MathSolver.isCondition(next)) return true
            // `x > 3` and `x + 1 > 3` may well be a step gone wrong.
            return !MathSolver.isCondition(next) && next.difference.quotient(next.vars.singleOrNull() ?: return false).let { it == null || it.over.degree > 1 || it.under.degree > 0 }
        }

        private fun List<Measured>.nearest() = sortedBy { kotlin.math.abs(it.value) }.take(MOST).sortedBy { it.value }

        private fun isIndexed(expr: MathExpr) = (expr as? MathExpr.Relation)?.first.let { it is MathExpr.Subscript && it.index is MathExpr.Number }

        /** `x_1 = 2`: one of the solutions, and the others are to come in the lines below. */
        private fun oneOfThem(before: Line, line: Line): LineCheck {
            val outcome = Comparison.of(before.says, line.says)
            val found = oneByOne?.let { Statement.AnyOf(listOf(it, line.says)) } ?: line.says
            return when (outcome) {
                Outcome.Same, Outcome.Rounded, is Outcome.Lost -> {
                    oneByOne = found
                    val value = line.says.values()!!.single().let { it.first.name to it.second.first }
                    // It came in on the way, and does not solve the first line.
                    val origin = strict?.takeIf { it !== before }?.takeIf { Comparison.of(it.says, line.says).let { whole -> whole is Outcome.Extra || whole == Outcome.Different } }
                    if (origin != null) LineCheck(Verdict.EXTRA, above = origin.at, solutions = listOf(solution(value.first, value.second))) else LineCheck(Verdict.RIGHT, above = before.at)
                }
                Outcome.Unknown -> LineCheck(Verdict.UNCLEAR, above = before.at)
                else -> wrongLine(before, line)
            }
        }

        /** Something named and worked out beside the equation: `D = 25 - 24 = 1`. */
        private fun aside(before: Line, says: Statement.Compare, named: Calc.Var, expr: MathExpr): LineCheck {
            chain(says, expr)?.let { return it }
            val value = says.sides.last()
            if (named.name in setOf("D", "\\Delta") && value.vars.isEmpty()) {
                val square = quadratic(before.says)
                if (square != null) {
                    val written = value.at(emptyMap())
                    // Some take out what the numbers share first, and some halve the middle one.
                    val right = listOf(square, square.tidied().first).map { it[1] * it[1] - Rational.of(4) * it[2] * it[0] }.flatMap { listOf(it, it / Rational.of(4)) }
                    if (right.none { Measured(it.toDouble(), 1e-15) isAt written })
                        return LineCheck(Verdict.WRONG, Slip.DISCRIMINANT, (expr as MathExpr.Relation).links[0].body, before.at)
                    return LineCheck(Verdict.RIGHT, above = before.at)
                }
            }
            return LineCheck(if (says.links.size > 1 && says.pairs().drop(1).all { (a, _, b) -> a.vars == b.vars }) Verdict.RIGHT else Verdict.START)
        }

        private fun quadratic(says: Statement): Polynomial? {
            val equation = (says as? Statement.Compare)?.takeIf { it.isEquation && it.vars.size == 1 } ?: return null
            return equation.difference.quotient(equation.vars.single())?.over?.takeIf { it.degree == 2 }
        }

        /** With several unknowns, the line may as well be another equation. */
        private fun afterMany(before: Line, line: Line): LineCheck {
            val says = line.says
            whereTheyMeet()?.let { points -> onCurves(points, before, line)?.let { return it } }
            val outcome = if (before.says.vars.size > 1) Comparison.of(before.says, says) else Outcome.Unknown
            if (outcome == Outcome.Same) { last = line; return LineCheck(Verdict.RIGHT, above = before.at) }
            if (outcome == Outcome.WherePositive) { last = line; return LineCheck(Verdict.WHERE_POSITIVE, above = before.at) }
            val point = LinearSystem.solution(system)
            if (point != null && says.vars.all { it in point }) {
                val known = point.mapValues { (_, it) -> Measured(it.toDouble(), kotlin.math.abs(it.toDouble()) * 1e-16) }
                last = line
                // One that rightly follows from a wrong one is right.
                if (says.holds(known) || before.says.vars == says.vars && Comparison.of(before.says, says) == Outcome.Same) return LineCheck(Verdict.RIGHT, above = before.at)
                return if (says.vars.size == 1 || system.size > 1) wrongLine(before, line, point) else LineCheck(Verdict.WRONG, above = before.at)
            }
            if (outcome != Outcome.Different) { last = line; return LineCheck(Verdict.UNCLEAR, above = before.at) }
            val compare = says as? Statement.Compare
            if (compare == null || !compare.isEquation) { last = line; return LineCheck(Verdict.UNCLEAR, above = before.at) }
            // One letter on its own now that was not before: this is the line above, solved for it.
            fun Statement.alone() = (this as? Statement.Compare)?.sides?.firstNotNullOfOrNull { (it as? Calc.Var)?.name }
            val isSolved = compare.alone().let { it != null && it != before.says.alone() } && (before.says.alone() == null || says.vars.size > 2)
            if (isSolved && system.size == 1) { last = line; return wrongLine(before, line) }
            system += compare
            equations += line.expr
            last = line
            return LineCheck(Verdict.START)
        }

        /** Null for lines alone, which have their own way, and where the points cannot be found. */
        private fun whereTheyMeet(): List<Map<String, Measured>>? {
            if (met != system.size) {
                met = system.size
                val isWhole = system.size > 1 && equations.size == system.size && system.size == system.flatMap { it.vars }.distinct().size
                meeting = if (!isWhole || LinearSystem.solution(system) != null) null else MoreTasks.points(equations.zip(system))?.map { point -> point.mapValues { it.value.measured } }
            }
            return meeting?.takeIf { it.isNotEmpty() }
        }

        /** What is so at every point where the curves meet follows from them. Null where that says nothing. */
        private fun onCurves(points: List<Map<String, Measured>>, before: Line, line: Line): LineCheck? {
            val says = line.says
            if (says is Statement.Value) return null
            fun isAt(point: Map<String, Measured>) = says.holds(point, says.vars.singleOrNull())
            val at = points.indices.filter { attempt { isAt(points[it]) } }
            val isOfValues = says is Statement.AllOf && says.of.all { it.values()?.size == 1 }
            val isPoint = isOfValues && says.vars == points[0].keys
            last = line
            val isRight = LineCheck(Verdict.RIGHT, above = before.at)
            if (isPoint && at.isNotEmpty()) {
                named += at
                val isGoingOn = lines.getOrNull(line.at + 1)?.let { next -> attemptOrNull { Statement.of(next, meaning) } } is Statement.AllOf
                if (isGoingOn || named.size == points.size) return isRight
                return LineCheck(Verdict.LOST, above = before.at, solutions = points.indices.filter { it !in named }.take(1).flatMap { i -> points[i].map { (name, value) -> solution(name, value) } })
            }
            // `x = 2` is one of them, and what belongs to it comes next.
            if (at.size == points.size || at.isNotEmpty() && (isOfValues || says.values()?.map { it.first.name }?.distinct()?.size == 1)) return isRight
            // One that rightly follows from a wrong one is right.
            if (hasGoneWrong) return if (before.says.vars == says.vars && Comparison.of(before.says, says) == Outcome.Same) isRight else LineCheck(Verdict.UNCLEAR, above = before.at)
            if (says.values() == null && !isOfValues && (says as? Statement.Compare)?.isEquation != true) return LineCheck(Verdict.UNCLEAR, above = before.at)
            hasGoneWrong = true
            return if (before.says.vars == says.vars) wrongLine(before, line) else LineCheck(Verdict.WRONG, above = before.at)
        }

        private fun wrongLine(before: Line, line: Line, point: Map<String, Rational>? = null): LineCheck {
            val names = before.says.vars
            val known = point?.mapValues { (_, it) -> Measured(it.toDouble(), kotlin.math.abs(it.toDouble()) * 1e-16) }
            fun meaning(expr: MathExpr) = Statement.of(expr, meaning).renamed { if (it.base != null && it.base in names && it.name !in names) it.base else it.name }
            fun follows(expr: MathExpr) = attempt { meaning(expr).let { if (known != null) it.holds(known) else Comparison.of(before.says, it) == Outcome.Same } }
            val slip = Slips.find(before.expr, line.expr, ::follows, { other -> attempt { Comparison.of(Statement.of(other, meaning), line.says) == Outcome.Same } }) { isOneSided(before, line) }
                ?: number(line.expr, before.expr) { k, name -> if (point != null) meaning(k).turns(name, point) else places(before.says, meaning(k), name) }?.takeIf { follows(it.instead!!) }
            return LineCheck(Verdict.WRONG, slip?.slip, slip?.part, before.at, slip?.source, instead = slip?.instead)
        }

        /** One side is as it was or has been multiplied, and the other has not. */
        private fun isOneSided(old: Line, new: Line): Boolean {
            val (a, b) = ((old.says as? Statement.Compare)?.takeIf { it.isEquation } ?: return false) to ((new.says as? Statement.Compare)?.takeIf { it.isEquation } ?: return false)
            val same = listOf(0, 1).map { attempt { isEqual(a.sides[it], b.sides[it]) } }
            // `x = 5` under `x = 4` is no more one-sided than any other.
            if (same.count { it } != 1) return false
            val (was, now) = a.sides[same.indexOf(false)] to b.sides[same.indexOf(false)]
            // The number is gone, or there is one more. Where there is another instead, that is what is wrong.
            if (size(old.expr) == size(new.expr)) return false
            // A number has been added to it, or it has been multiplied by one.
            return (a.sides[same.indexOf(true)] !is Calc.Var || now.vars.isNotEmpty()) && (isNumber(Calc.difference(now, was)) || isNumber(Calc.Div(now, was)))
        }

        private fun size(expr: MathExpr): Int = 1 + expr.parts.sumOf(::size)

        private fun isNumber(of: Calc) = attempt { isEqual(of, Calc.Num(Comparison.nice(of.at(of.vars.associateWith { Measured(1.71, 1e-16) })) ?: return false)) }

        /** With [name] in the place of a number: what it has to be for a solution of [old] to stay one. */
        private fun places(old: Statement, new: Statement, name: String): Turns {
            val unknown = old.vars.singleOrNull() ?: return NOWHERE
            val solution = old.turns(unknown).points.filter { attempt { old.holds(mapOf(unknown to it)) } }.firstNotNullOfOrNull { Comparison.nice(it)?.takeIf { value -> !value.isZero } } ?: return NOWHERE
            return new.turns(name, mapOf(unknown to solution))
        }

        /** The one number that is wrong, if there is just one that could be another whole one instead. */
        private fun number(expr: MathExpr, above: MathExpr?, turns: (MathExpr, String) -> Turns): FoundSlip? {
            val letter = LETTERS.first { it !in MathPrinter.latex(expr) }
            val unknown = MathExpr.Symbol(letter)
            return Slips.numbers(expr, above, unknown).mapNotNull { (whole, part, isKept) ->
                val points = attemptOrNull { turns(whole, letter).points } ?: return@mapNotNull null
                val value = points.mapNotNull { Comparison.nice(it) }.firstOrNull { it.isWhole && it.sign > 0 && "$it" != part.digits } ?: return@mapNotNull null
                FoundSlip(Slip.NUMBER, part, instead = Slips.variants(whole) { if (it === unknown) listOf(value.written()) else emptyList() }.first().first) to isKept
            }.singleOrNull()?.takeIf { (_, isKept) -> !isKept }?.first
        }

        private fun solution(unknown: String, value: Measured): MathExpr {
            val (written, isExact) = Comparison.written(value)
            val name = com.example.noteapp.core.math.MathParser().parse(unknown).orNull()!!
            return MathExpr.Relation(name, listOf(MathExpr.Relation.Link(if (isExact) Sign.EQUAL else Sign.ABOUT, written)))
        }

        private inline fun attempt(what: () -> Boolean): Boolean = attemptOrNull(what) == true
        private inline fun <T> attemptOrNull(what: () -> T): T? = try { what() } catch (_: Unclear) { null } catch (_: OutOfReach) { null } catch (_: ArithmeticException) { null }
    }

    private companion object {
        /** Of solutions that are listed. */
        const val MOST = 4
        val KNOWN = listOf(Rational.of(7, 3), Rational.of(13, 5), Rational.of(17, 7), Rational.of(5, 19))
        val ORDERED = setOf(Sign.LESS, Sign.GREATER, Sign.AT_MOST, Sign.AT_LEAST)
        val NOWHERE = Turns(emptyList(), true)
        val LETTERS = listOf("k", "m", "n", "p", "q", "r", "s", "t", "u", "v", "w")
        val NEVER = Statement.Compare(Calc.Num(Rational.ZERO), listOf(Sign.EQUAL to Calc.Num(Rational.ONE)), listOf(null, null))
    }
}
