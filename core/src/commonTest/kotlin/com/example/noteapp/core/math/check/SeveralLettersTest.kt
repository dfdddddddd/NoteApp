package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `x = sin t`, slopes along one of several letters, and one integral in another. */
class SeveralLettersTest {
    private fun parsed(latex: String) = MathParser().parse(latex).orNull() ?: error(latex)
    private fun solve(latex: String) = MathSolver.solve(parsed(latex))
    private fun line(latex: String, step: Step) = solve(latex)?.lastOrNull { it.step == step }?.let { (it.by?.let { by -> MathPrinter.latex(by) + ": " } ?: "") + MathPrinter.latex(it.line) }
    private fun checked(vararg latex: String) = WorkingChecker().check(latex.map(::parsed)).map { it.verdict }
    private val start = Verdict.START
    private val right = Verdict.RIGHT

    @Test fun aRootGoesWithASine() {
        assertEquals("x=\\sin t: =\\int\\sin^{2}t\\mathrm{d}t", line("\\int \\frac{x^2}{\\sqrt{1 - x^2}} dx", Step.SUBSTITUTE_FOR))
        assertEquals("=\\frac{\\arcsin x}{2}-\\frac{x\\sqrt{1-x^{2}}}{2}+C", line("\\int \\frac{x^2}{\\sqrt{1 - x^2}} dx", Step.SUBSTITUTE_BACK))
        assertEquals("=-\\frac{\\sqrt{x^{2}+4}}{4x}+C", line("\\int \\frac{1}{x^2 \\sqrt{x^2 + 4}} dx", Step.SUBSTITUTE_BACK))
        assertEquals("=\\frac{\\arctan x}{2}+\\frac{x}{2(x^{2}+1)}+C", line("\\int \\frac{1}{(x^2 + 1)^2} dx", Step.SUBSTITUTE_BACK))
        assertEquals("=\\frac{\\pi}{16}", line("\\int_0^1 x^2 \\sqrt{1 - x^2} dx", Step.RESULT))
        assertNull(solve("\\int \\sqrt{1 - x^4} dx"))
    }

    @Test fun whatIsPutForXIsChecked() {
        val integral = "\\int \\sqrt{1 - x^2} dx"
        assertEquals(listOf(start, start, right, right, right), checked(integral, "x = \\sin t", "dx = \\cos t dt", "= \\int \\cos^2 t dt", "= \\frac{t}{2} + \\frac{\\sin 2t}{4} + C"))
        assertEquals(Verdict.WRONG, checked(integral, "x = \\sin t", "dx = -\\cos t dt").last())
        assertEquals(Verdict.WRONG, checked(integral, "x = \\sin t", "= \\int \\cos t dt").last())
        assertEquals(listOf(start, start, right), checked("\\int \\frac{1}{1 + \\sqrt{x}} dx", "x = t^2", "= \\int \\frac{2t}{1 + t} dt"))
    }

    @Test fun slopesAlongOneLetter() {
        val steps = solve("f(x, y) = x^2 y + y^3")!!.drop(1).map { MathPrinter.latex(it.line) }
        assertEquals(listOf("\\frac{\\partial f}{\\partial x}=2y x", "\\frac{\\partial f}{\\partial y}=x^{2}+3y^{2}", "\\frac{\\partial^{2}f}{\\partial x^{2}}=2y", "\\frac{\\partial^{2}f}{\\partial x\\partial y}=2x", "\\frac{\\partial^{2}f}{\\partial y^{2}}=6y"), steps)
        assertEquals("=6x y^{2}", line("\\frac{\\partial^2}{\\partial x \\partial y}(x^2 y^3 + x)", Step.DERIVE))
    }

    @Test fun slopesAlongOneLetterAreChecked() {
        val function = "f(x, y) = x^2 y + y^3"
        assertEquals(listOf(start, right, right, right), checked(function, "\\frac{\\partial f}{\\partial x} = 2xy", "\\frac{\\partial f}{\\partial y} = x^2 + 3y^2", "\\frac{\\partial^2 f}{\\partial x \\partial y} = 2x"))
        assertEquals(listOf(start, right, right, right), checked(function, "f_x = 2xy", "f(1, 2) = 10", "f_x(1, 2) = 4"))
        assertEquals(Verdict.WRONG, checked(function, "f_y = x^2 + 3y").last())
        assertEquals(Verdict.WRONG, checked(function, "\\frac{\\partial f}{\\partial x} = x^2 + 3y^2").last())
        assertEquals(Verdict.WRONG, checked(function, "f(1, 2) = 11").last())
        assertEquals(right, checked("\\frac{\\partial}{\\partial y}(x^2 y)", "= x^2").last())
    }

    @Test fun oneIntegralInAnother() {
        assertEquals("=\\int_{0}^{1}[\\frac{y x^{2}}{2}]_{x=0}^{x=2}\\mathrm{d}y", line("\\int_0^1 \\int_0^2 x y dx dy", Step.INNER))
        assertEquals("=1", line("\\int_0^1 \\int_0^2 x y dx dy", Step.RESULT))
        assertEquals("=\\frac{1}{2}", line("\\int_0^1 \\int_0^x (x + y) dy dx", Step.RESULT))
        assertEquals("=\\int_{0}^{2}\\int_{0}^{1}x^{2}y\\mathrm{d}x\\mathrm{d}y", line("\\iint_{[0,1] \\times [0,2]} x^2 y dx dy", Step.ONE_BY_ONE))
        assertEquals("=\\frac{1}{8}", line("\\int_0^1 \\int_0^1 \\int_0^1 xyz dx dy dz", Step.RESULT))
        // Nobody said what D is.
        assertNull(solve("\\iint_D x y dx dy"))
        assertEquals(listOf(start, right, right), checked("\\int_0^1 \\int_0^2 x y dx dy", "= \\int_0^1 2y dy", "= 1"))
        assertEquals(listOf(start, Verdict.WRONG), checked("\\int_0^1 \\int_0^2 x y dx dy", "= \\int_0^1 4y dy"))
    }

    /** Every line that is shown is one the checker calls right. */
    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(6)
        fun n(to: Int = 5) = random.nextInt(1, to + 1)
        fun sign() = if (random.nextBoolean()) "+" else "-"
        val kinds = listOf(
            { "\\int x^2 \\sqrt{${n() * n()} - x^2} dx" }, { "\\int \\sqrt{${n()}x^2 ${sign()} ${n()}} dx" }, { "\\int \\frac{${n()}}{x^2 \\sqrt{x^2 ${sign()} ${n()}}} dx" },
            { "f(x, y) = ${n()}x^${n(4)} y^${n(3)} ${sign()} ${n()}x ${sign()} \\sin(${n()}y)" }, { "f(x, y) = \\frac{${n()}x}{x^2 + ${n()}y^2}" }, { "f(x, y) = e^{${n()}x} \\cos y ${sign()} ${n()}y^2" },
            { "\\int_0^${n()} \\int_0^${n()} (${n()}x^2 ${sign()} ${n()}xy) dx dy" }, { "\\int_0^1 \\int_{x^2}^x ${n()}xy^${n(3)} dy dx" }, { "\\int_0^{\\pi} \\int_0^${n()} r^${n(3)} \\sin t dr dt" },
        )
        for (kind in kinds) repeat(8) {
            val latex = kind()
            val steps = assertNotNull(solve(latex), latex)
            val lines = steps.flatMap { step -> listOfNotNull(step.by?.takeIf { step.step == Step.SUBSTITUTE_FOR }?.let { it to null }, step.line to step) }
            for ((line, check) in lines.zip(WorkingChecker().check(lines.map { parsed(MathPrinter.latex(it.first)) })))
                assertTrue(check.verdict == right || check.verdict == start && (line.second == null || line.second!!.step in setOf(Step.GIVEN, Step.WITHOUT_BOUNDS)), "$latex: ${check.verdict} at ${MathPrinter.latex(line.first)}")
        }
    }
}
