package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Points, lines and planes by their numbers. */
class GeometryTest {
    private fun parsed(line: String) = MathParser().parse(line).orNull() ?: error(line)
    private fun checked(vararg lines: String) = WorkingChecker().check(lines.map(::parsed)).drop(2).map { it.verdict }
    private fun help(vararg lines: String) = lines.map(::parsed).let { WorkingHelp(it, WorkingChecker().check(it)) }
    private fun last(vararg lines: String) = help(*lines).solution()?.last()?.let { "${it.step} ${MathPrinter.latex(it.line)}" }
    private val right = Verdict.RIGHT
    private val wrong = Verdict.WRONG
    private val p = "p: x = 1 + t, y = 2 - t, z = 3t"
    private val rho = "\\rho: 2x - y + 3z - 5 = 0"

    @Test fun whatTheyHaveInCommon() {
        assertEquals("INTERSECTION p\\cap\\rho=\\{[\\frac{17}{12}; \\frac{19}{12}; \\frac{5}{4}]\\}", last(p, rho))
        assertEquals("INTERSECTION p\\cap q=\\{[2; 1; 3]\\}", last(p, "q: x = 2 + t, y = 1 + t, z = 3 - t"))
        assertEquals("SKEW p\\cap q=\\emptyset", last(p, "q: x = 2 + s, y = 4 + s, z = 3 - s"))
        assertEquals("PARALLEL p\\parallel q", last(p, "q: x = 2 - 2s, y = 4 + 2s, z = 3 - 6s", "p \\cap q"))
        assertEquals("PARALLEL p\\parallel\\rho", last("p: x = 1 + t, y = 2 - t, z = 3", "\\rho: x + y + 3z = 1"))
        assertEquals("LIES_IN p\\subset\\rho", last("p: x = 1 + t, y = 2 - t, z = 3", "\\rho: x + y + 3z = 12"))
        assertEquals("RESULT x=2-\\frac{3}{2}t, y=1+\\frac{1}{2}t, z=t", last("\\rho: x + y + z = 3", "\\sigma: x - y + 2z = 1"))
        assertEquals("INTERSECTION p\\cap q=\\{[8; -5]\\}", last("p: x = 1 + t, y = 2 - t", "q: 2x + 3y - 1 = 0"))
    }

    @Test fun distancesAndAngles() {
        assertEquals("RESULT =2", last("A = [1; 2; 3]", "\\rho: 2x - 2y + z + 5 = 0", "|A \\rho|"))
        assertEquals("RESULT =3", last("A = [1; 2; 3]", "B = [2; 4; 5]", "|AB|"))
        assertEquals("ABOUT \\approx3.3166", last("A = [1; 2; 3]", "p: x = 1 + t, y = t, z = 0", "d(A, p)"))
        assertEquals("RESULT \\varphi=90^{\\circ}", last("\\rho: x + y + z = 3", "\\sigma: x - y = 1", "\\angle(\\rho, \\sigma)"))
        assertEquals("RESULT \\varphi\\approx75.24^{\\circ}", last(p, rho, "\\angle(p, \\rho)"))
    }

    @Test fun throughPoints() {
        assertEquals("RESULT \\rho:6x+3y+2z-6=0", last("A[1; 0; 0]", "B[0; 2; 0]", "C[0; 0; 3]", "\\rho = ABC"))
        assertEquals("RESULT p:x=1+2t, y=2+3t", last("A = [1, 2]", "B = [3, 5]", "p: AB"))
        assertEquals(null, last("A = [1, 2]", "B = [1, 2]", "p: AB"))
    }

    @Test fun workingsAreChecked() {
        assertEquals(listOf(right, right, wrong, right, wrong, right, wrong), checked(p, rho, "2(1+t) - (2-t) + 9t - 5 = 0", "12t = 5", "t = 2", "P = [17/12; 19/12; 5/4]", "p \\parallel \\rho", "p \\cap \\rho = \\{P\\}", "P = [1; 2; 3]"))
        assertEquals(listOf(right, wrong, wrong, right, right), checked(p, "q: X = [2,1,3] + s(1,1,-1)", "p \\cap q = \\{[2,1,3]\\}", "p \\perp q", "\\angle(p,q) = 60°", "\\cos\\varphi = \\frac{3}{\\sqrt{33}}", "\\varphi = 58.5°"))
        assertEquals(listOf(right, wrong), checked("\\rho: x + y + z = 3", "\\sigma: x - y + 2z = 1", "x = 2 - 3t, y = 1 + t, z = 2t", "x = 2 - 3t, y = 1 + t, z = t"))
        assertEquals(listOf(right, wrong, wrong), checked("A = [1; 2; 3]", "\\rho: 2x - 2y + z + 5 = 0", "|A \\rho| = \\frac{|2 - 4 + 3 + 5|}{\\sqrt{9}} = 2", "v(A, \\rho) = 3", "A \\in \\rho"))
        assertEquals(listOf(right, Verdict.START, right, wrong), checked("A = [1,2]", "B = [3,5]", "\\vec u = B - A = (2, 3)", "p: x = 1 + 2t, y = 2 + 3t", "p: 3x - 2y + 1 = 0", "p: 3x + 2y + 1 = 0"))
    }

    @Test fun otherLinesAreLeftAlone() {
        assertEquals(listOf(right), checked("a : b = 3 : 4", "2x = 4", "x = 2"))
        assertEquals("A=[1, 2]", ReadWorking(MathReading("A=[1,2]")).exprs.single()?.let(MathPrinter::latex))
    }

    /** Every line that is shown is one the checker calls right. */
    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(23)
        fun n() = random.nextInt(-4, 5)
        fun some(count: Int): List<Int> = List(count) { n() }.let { if (it.all { one -> one == 0 }) some(count) else it }
        fun line(name: String, letter: String, size: Int) = some(size).let { u -> "$name: " + List(size) { "${"xyz"[it]} = ${n()} + (${u[it]})$letter" }.joinToString(", ") }
        fun plane(name: String, size: Int) = some(size).let { a -> "$name: " + List(size) { "(${a[it]})${"xyz"[it]}" }.joinToString(" + ") + " = ${n()}" }
        fun point(name: String, size: Int) = "$name = [${List(size) { n() }.joinToString("; ")}]"
        val kinds = listOf(
            { listOf(line("p", "t", 3), plane("\\rho", 3)) }, { listOf(line("p", "t", 3), line("q", "s", 3), "p \\cap q") }, { listOf(plane("\\rho", 3), plane("\\sigma", 3), "\\rho \\cap \\sigma") },
            { listOf(point("A", 3), plane("\\rho", 3), "|A\\rho|") }, { listOf(point("A", 3), line("p", "t", 3), "|Ap|") }, { listOf(line("p", "t", 3), line("q", "t", 3), "d(p, q)") },
            { listOf(line("p", "t", 3), plane("\\rho", 3), "\\angle(p, \\rho)") }, { listOf(plane("p", 2), plane("q", 2), "p \\cap q") }, { listOf(point("A", 2), line("p", "t", 2), "|Ap|") },
        )
        var solved = 0
        for (kind in kinds) repeat(15) {
            val given = kind()
            // A plane that is named by one letter only looks like a plane where there is a z.
            val steps = help(*given.toTypedArray()).solution() ?: return@repeat
            solved++
            val before = given.map(::parsed)
            val checks = WorkingChecker().check(before + steps.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() }).drop(before.size)
            for ((step, check) in steps.zip(checks)) assertTrue(check.verdict == right || check.verdict == Verdict.START && step.step in setOf(Step.GIVEN, Step.PARAMETER, Step.AS_EQUATIONS, Step.AS_TABLE), "$given: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        assertTrue(solved > 120, "$solved")
    }
}
