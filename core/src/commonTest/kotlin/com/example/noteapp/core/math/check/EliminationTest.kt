package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Tables turned row by row: systems, the rank, and the vectors a matrix leaves in their direction. */
class EliminationTest {
    /** `[1,2|3;4,5|6]` stands for a table with a bar here, `[1,2;3,4]` for a matrix. */
    private fun latex(line: String) = Regex("\\[([^\\]]*)]").replace(line) { found ->
        val rows = found.groupValues[1].split(";")
        "\\begin{pmatrix}" + rows.joinToString("\\\\") { it.replace(",", "&").replace("|", "&|&") } + "\\end{pmatrix}"
    }.replace("->", "\\vec ")
    private fun parsed(line: String) = MathParser().parse(latex(line)).orNull() ?: error(line)
    private fun checked(vararg lines: String) = WorkingChecker().check(lines.map(::parsed)).map { it.verdict }
    private fun help(vararg lines: String) = lines.map(::parsed).let { WorkingHelp(it, WorkingChecker().check(it)) }
    private fun last(vararg lines: String) = help(*lines).solution()?.last()?.let { "${it.step} ${MathPrinter.latex(it.line)}" }
    private val start = Verdict.START
    private val right = Verdict.RIGHT
    private val wrong = Verdict.WRONG

    @Test fun aTableIsSolved() {
        val steps = help("[1,2|3;4,5|6]").solution()!!
        assertEquals(listOf(Step.GIVEN, Step.SUBTRACT_ROWS, Step.AS_EQUATIONS, Step.SUBSTITUTE_BACK_ROWS, Step.SUBSTITUTE_BACK_ROWS, Step.RESULT), steps.map { it.step })
        assertEquals("\\sim\\left(\\begin{array}{cc|c}1&2&3\\\\0&-3&-6\\end{array}\\right)", MathPrinter.latex(steps[1].line))
        assertEquals("RESULT x=-1, y=2", last("[1,2|3;4,5|6]"))
        assertEquals("NO_SOLUTION 0=-12", last("[1,1|6;2,2|0]"))
        assertEquals("RESULT x_{1}=5-2t, x_{2}=t, x_{3}=0, x_{4}=0", last("[1,2,3,4|5;0,0,1,0|0;0,0,1,1|0]"))
        assertNull(help("[1,a|3;4,5|6]").solution())
    }

    @Test fun aSystemWithEndlessOrNoSolutions() {
        assertEquals("RESULT x=6-t, y=t", last("\\begin{cases}x + y = 6\\\\2x + 2y = 12\\end{cases}"))
        assertEquals("NO_SOLUTION 0=-1", last("\\begin{cases}x + y = 6\\\\2x + 2y = 11\\end{cases}"))
        assertEquals("RESULT x=2, y=1", last("\\begin{cases}x + y = 3\\\\x - y = 1\\end{cases}"))
    }

    @Test fun tablesAreChecked() {
        assertEquals(listOf(start, right, right, wrong, right), checked("[1,2|3;4,5|6]", "\\sim [1,2|3;0,-3|-6]", "y = 2", "x = 0", "x = -1, y = 2"))
        assertEquals(listOf(start, wrong, right), checked("[1,2|3;4,5|6]", "\\sim [1,2|3;0,-3|6]", "y = -2"))
        assertEquals(listOf(start, right), checked("\\begin{cases}x + y = 6\\\\x - y = 2\\end{cases}", "[1,1|6;1,-1|2]"))
        assertEquals(listOf(start, wrong), checked("\\begin{cases}x + y = 6\\\\x - y = 2\\end{cases}", "[1,1|6;1,1|2]"))
        assertEquals(listOf(start, start, right, wrong), checked("[1,1|6;2,2|12]", "y = t", "x = 6 - t", "x = 6 + t"))
        assertEquals(listOf(start, Verdict.LOST), checked("[1,1|6;2,2|12]", "x = 6, y = 0"))
    }

    @Test fun rank() {
        assertEquals("RANK h(A)=2", last("A = [1,2,3;2,4,6;1,0,1]", "h(A)"))
        assertEquals("RANK \\operatorname{rank}A=1", last("A = [1,2;2,4]", "\\operatorname{rank} A"))
        assertEquals(listOf(start, right, right, wrong), checked("A = [1,2;2,4]", "A \\sim [1,2;0,0]", "h(A) = 1", "\\operatorname{rank} A = 2"))
        assertEquals(listOf(start, wrong), checked("A = [1,2;2,4]", "A \\sim [1,2;0,1]"))
        // By adding columns, which is allowed for the rank and is not known to be meant.
        assertEquals(listOf(start, Verdict.UNCLEAR), checked("A = [1,2;2,4]", "A \\sim [1,0;2,0]"))
    }

    @Test fun vectorsThatKeepTheirDirection() {
        val lines = help("A = [2,1;1,2]", "A ->v = \\lambda ->v").solution()!!.filter { it.step == Step.EIGENVECTOR }.map { MathPrinter.latex(it.by!!) + " " + MathPrinter.latex(it.line) }
        assertEquals(listOf("\\lambda=1 \\vec{v}_{1}=t\\begin{pmatrix}1\\\\-1\\end{pmatrix}", "\\lambda=3 \\vec{v}_{2}=t\\begin{pmatrix}1\\\\1\\end{pmatrix}"), lines)
        assertEquals("EIGENVECTOR \\vec{v}_{2}=t\\begin{pmatrix}0\\\\1\\\\0\\end{pmatrix}+s\\begin{pmatrix}1\\\\0\\\\-1\\end{pmatrix}", last("A = [2,0,0;1,2,1;-1,0,1]", "A ->v = \\lambda ->v"))
        assertEquals("NO_SOLUTION \\lambda\\in\\emptyset", last("A = [0,-1;1,0]", "A ->v = \\lambda ->v"))
        assertEquals(listOf(start, start, right, right, wrong), checked("A = [2,1;1,2]", "\\det(A - \\lambda E) = 0", "\\lambda_1 = 1, \\lambda_2 = 3", "->v_1 = [1;-1]", "->v_2 = [1;2]"))
    }

    /** Every line of a solution goes through the checker, and what comes out solves what was given. */
    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(11)
        fun n() = random.nextInt(-4, 5)
        fun rows(height: Int, width: Int) = List(height) { List(width) { n() } }.let { all -> if (random.nextInt(3) == 0) all.dropLast(1).plusElement(all[0].map { it * 2 }) else all }
        fun check(given: List<String>, name: String) {
            val steps = assertNotNull(help(*given.toTypedArray()).solution(), name)
            val before = if (given.size > 1) given.dropLast(1).map(::parsed) else emptyList()
            val checks = WorkingChecker().check(before + steps.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() }).drop(before.size)
            for ((step, check) in steps.zip(checks)) assertTrue(check.verdict == right || check.verdict == start && step.step in setOf(Step.GIVEN, Step.PARAMETER, Step.EIGENVALUES, Step.FOR_EIGENVALUE), "$name: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        repeat(60) {
            val size = 2 + it % 3
            val rows = rows(size - it % 2 + random.nextInt(0, 2), size + 1).filter { row -> row.any { it != 0 } }.ifEmpty { listOf(List(size + 1) { 1 }) }
            val table = rows.joinToString(";", "[", "]") { it.dropLast(1).joinToString(",") + "|" + it.last() }
            check(listOf(table), table)
            if (rows.size > 1) check(listOf("A = " + table.replace("|", ","), "h(A)"), "h $table")
        }
        // Built from the lambdas, so that they are whole.
        repeat(20) {
            val (a, b, k) = Triple(n(), n(), n())
            val matrix = "[$a,${k * (b - a)};0,$b]"
            check(listOf("A = $matrix", "A ->v = \\lambda ->v"), matrix)
        }
    }
}
