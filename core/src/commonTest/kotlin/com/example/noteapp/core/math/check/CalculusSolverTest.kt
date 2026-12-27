package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CalculusSolverTest {
    private fun parsed(latex: String) = MathParser().parse(latex).orNull() ?: error(latex)
    private fun solved(latex: String) = MathSolver.solve(parsed(latex))?.drop(1)
    private fun solves(latex: String, vararg to: String) = assertEquals(to.toList(), solved(latex)?.map { "${it.step}${it.by?.let { by -> " by ${MathPrinter.latex(by)}" }.orEmpty()}: ${MathPrinter.latex(it.line).replace("\\mathrm{d}", " d").removePrefix("=")}" }, latex)
    /** What it comes to, whichever way. */
    private fun ends(latex: String, to: String) = assertEquals(to, solved(latex)?.last { it.step != Step.ABOUT }?.let { MathPrinter.latex(it.line).removePrefix("=") }, latex)

    @Test fun slopes() {
        solves("(3x^2 - 5x + 1)'", "DERIVE: 6x-5")
        solves("(x^2 \\sin x)'", "PRODUCT_RULE: (x^{2})'\\sin x+x^{2}(\\sin x)'", "DERIVE: 2x\\sin x+x^{2}\\cos x", "FACTOR: x(2\\sin x+x\\cos x)")
        solves("(\\frac{x^2}{x-1})'", "QUOTIENT_RULE: \\frac{(x^{2})'(x-1)-x^{2}(x-1)'}{(x-1)^{2}}", "DERIVE: \\frac{x^{2}-2x}{(x-1)^{2}}", "FACTOR: \\frac{x(x-2)}{(x-1)^{2}}")
        solves("((2x+1)^5)'", "CHAIN_RULE: 5(2x+1)^{4}(2x+1)'", "DERIVE: 10(2x+1)^{4}")
        solves("(e^{\\sin x})'", "CHAIN_RULE: e^{\\sin x}(\\sin x)'", "DERIVE: e^{\\sin x}\\cos x")
        ends("(\\ln \\frac{x+1}{x-1})'", "-\\frac{2}{(x+1)(x-1)}")
        ends("(\\sqrt[3]{x^2})'", "\\frac{2}{3\\sqrt[3]{x}}")
        ends("(x e^{-x})''", "e^{-x}(x-2)")
        ends("(\\frac{ax+b}{cx+d})'", "\\frac{a d-b c}{(c x+d)^{2}}")
        ends("(2^x + \\log_2 x)'", "2^{x}\\ln2+\\frac{1}{x\\ln2}")
    }

    @Test fun theRootOfANegativeLetter() {
        ends("(\\sqrt{-x})'", "-\\frac{1}{2\\sqrt{-x}}")
        ends("\\int \\sqrt{-4x} dx", "-\\frac{4(-x)^{\\frac{3}{2}}}{3}+C")
    }

    @Test fun integrals() {
        solves("\\int (3x^2 + 2x - 1) dx", "INTEGRATE: x^{3}+x^{2}-x+C")
        solves("\\int x e^x dx", "BY_PARTS by u=x, v'=e^{x}: x e^{x}-\\int e^{x} dx", "INTEGRATE: x e^{x}-e^{x}+C")
        solves("\\int 2x \\cos x^2 dx", "SUBSTITUTE_FOR by t=x^{2}: \\int\\cos t dt", "INTEGRATE: \\sin t+C", "SUBSTITUTE_BACK: \\sin x^{2}+C")
        solves("\\int \\frac{1}{x^2-1} dx", "PARTIAL_FRACTIONS: \\int(\\frac{1}{2(x-1)}-\\frac{1}{2(x+1)}) dx", "INTEGRATE: \\frac{\\ln\\left|x-1\\right|}{2}-\\frac{\\ln\\left|x+1\\right|}{2}+C")
        ends("\\int \\sin^3 x dx", "\\frac{\\cos^{3}x}{3}-\\cos x+C")
        ends("\\int \\sin 2x \\cos 3x dx", "\\frac{\\cos x}{2}-\\frac{\\cos5x}{10}+C")
        ends("\\int \\tan x dx", "-\\ln\\left|\\cos x\\right|+C")
        ends("\\int \\arctan x dx", "x\\arctan x-\\frac{\\ln(x^{2}+1)}{2}+C")
        ends("\\int \\frac{1}{x^2+a^2} dx", "\\frac{\\arctan\\frac{x}{a}}{a}+C")
        ends("\\int \\sqrt{4-x^2} dx", "\\frac{x\\sqrt{4-x^{2}}}{2}+2\\arcsin\\frac{x}{2}+C")
        ends("\\int e^{2x} \\cos 3x dx", "\\frac{2e^{2x}\\cos3x}{13}+\\frac{3e^{2x}\\sin3x}{13}+C")
    }

    @Test fun integralsWithBounds() {
        solves("\\int_1^4 \\frac{1}{\\sqrt{x}} dx", "INTEGRATE: [2\\sqrt{x}]_{1}^{4}", "BOUNDS: 4-2", "RESULT: 2")
        solves("\\int_0^1 x e^x dx", "WITHOUT_BOUNDS: \\int x e^{x} dx", "BY_PARTS by u=x, v'=e^{x}: x e^{x}-\\int e^{x} dx", "INTEGRATE: x e^{x}-e^{x}+C",
            "WITH_BOUNDS: \\int_{0}^{1}x e^{x} dx=[x e^{x}-e^{x}]_{0}^{1}", "BOUNDS: 0-(-1)", "RESULT: 1")
        solves("\\int_1^{\\infty} \\frac{1}{x^2} dx", "INTEGRATE: [-\\frac{1}{x}]_{1}^{\\infty}", "RESULT: 1")
        ends("\\int_0^R 2 \\pi r dr", "\\pi R^{2}")
        ends("\\int_{-\\infty}^{\\infty} e^{-x^2} dx", "\\sqrt{\\pi}")
        ends("\\int_1^{\\infty} \\frac{1}{x} dx", "\\infty")
        ends("\\int_0^1 \\ln x dx", "-1")
        // Nothing found, and nothing it is known as.
        assertEquals(Step.NUMERICALLY, solved("\\int_0^1 e^{x^2} dx")?.last()?.step)
    }

    @Test fun limits() {
        solves("\\lim_{x \\to 1} \\frac{x^3 - 1}{x^2 - 1}", "FACTOR: \\lim_{x\\to1}\\frac{(x-1)(x^{2}+x+1)}{(x+1)(x-1)}", "CANCEL: \\lim_{x\\to1}\\frac{x^{2}+x+1}{x+1}", "PUT_IN: \\frac{3}{2}")
        solves("\\lim_{h \\to 0} \\frac{(x+h)^2 - x^2}{h}", "SIMPLIFY: \\lim_{h\\to0}(2x+h)", "PUT_IN: 2x")
        solves("\\lim_{x \\to \\infty} \\frac{x}{x^2+1}", "DIVIDE_BY_HIGHEST by x^{2}: \\lim_{x\\to\\infty}\\frac{\\frac{1}{x}}{1+\\frac{1}{x^{2}}}", "RESULT: 0")
        solves("\\lim_{x \\to 0} \\frac{\\sin 3x}{\\sin 5x}", "L_HOPITAL: \\lim_{x\\to0}\\frac{3\\cos3x}{5\\cos5x}", "PUT_IN: \\frac{3}{5}")
        // The third time round no one would follow by hand.
        assertEquals(listOf(Step.L_HOPITAL, Step.L_HOPITAL, Step.RESULT), solved("\\lim_{x \\to 0} \\frac{\\tan x - x}{x^3}")?.map { it.step })
        ends("\\lim_{n \\to \\infty} (1 + \\frac{2}{n})^n", "e^{2}")
        ends("\\lim_{x \\to 2^{+}} \\frac{1}{x-2}", "\\infty")
    }

    @Test fun sums() {
        solves("\\sum_{k=1}^{4} \\frac{1}{k}", "ADD_UP: 1+\\frac{1}{2}+\\frac{1}{3}+\\frac{1}{4}", "RESULT: \\frac{25}{12}", "ABOUT: \\approx2.0833")
        solves("\\prod_{k=1}^{4} k", "ADD_UP: 1\\cdot2\\cdot3\\cdot4", "RESULT: 24")
        solves("\\sum_{k=1}^{n} (2k-1)", "SUM_FORMULA: n^{2}")
        solves("\\sum_{k=0}^{n} 2^k", "SUM_FORMULA: 2^{n+1}-1")
        solves("\\sum_{k=1}^{n} q^k", "SUM_FORMULA: q\\cdot\\frac{q^{n}-1}{q-1}")
        ends("\\sum_{k=0}^{\\infty} \\frac{1}{k!}", "e")
        ends("\\sum_{k=1}^{\\infty} \\frac{1}{k^2}", "\\frac{\\pi^{2}}{6}")
    }

    @Test fun whatItCannotDo() {
        // No way is known, there is no value, or it is another one from each side.
        for (it in listOf("\\int e^{x^2} dx", "\\int_{-1}^1 \\frac{1}{x^2} dx", "\\lim_{x \\to 0} \\frac{1}{x}", "\\lim_{x \\to 0} \\frac{x}{|x|}", "\\lim_{x \\to \\infty} \\sin x", "\\iint x dx dy")) assertNull(solved(it), it)
    }

    /** Whatever is solved, the one that checks has nothing against any of its lines, and what stands at the end is worked out. */
    @Test fun everySolutionStandsUpToTheChecker() {
        val inside = listOf("x", "2x", "x^2", "3x+1", "-x")
        val simple = inside.flatMap { u -> listOf("\\sin($u)", "\\cos($u)", "e^{$u}", "($u)^3", "\\sqrt{$u}", "\\ln($u)", "\\frac{1}{$u}") }
        val twice = simple.flatMapIndexed { i, a -> listOf("x $a", "$a + ${simple[(i * 7 + 3) % simple.size]}", "$a \\cdot ${simple[(i * 5 + 2) % simple.size]}") }
        var count = 0
        for (of in simple + twice) {
            for (task in listOf("($of)'", "\\int $of dx")) {
                val lines = MathSolver.solve(parsed(task))?.flatMap { if (it.step == Step.SUBSTITUTE_FOR) listOf(it.by!!, it.line) else listOf(it.line) } ?: if (task.startsWith("(")) error(task) else continue
                count++
                val checks = WorkingChecker().check(lines)
                assertTrue(checks.none { it.verdict == Verdict.WRONG || it.verdict == Verdict.UNCLEAR || it.verdict == Verdict.NO_CONSTANT }, "$task\n" + lines.zip(checks).joinToString("\n") { (line, check) -> "${check.verdict} ${MathPrinter.latex(line)}" })
                assertTrue(!Meaning.fit(lines).of(lines.last().let { (it as? MathExpr.Relation)?.links?.last()?.body ?: it }).isTask, task)
            }
        }
        assertTrue(count > 200, "$count")
    }
}
