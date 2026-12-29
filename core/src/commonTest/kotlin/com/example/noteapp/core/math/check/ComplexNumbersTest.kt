package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals

class ComplexNumbersTest {
    private fun line(text: String) = MathParser().parse(text).orNull() ?: error("not read: $text")
    private fun lines(vararg text: String) = text.map(::line)
    private fun checks(vararg text: String) = WorkingChecker().check(lines(*text))
    private fun right(vararg text: String) = checks(*text).last().let { assertEquals(Verdict.RIGHT, it.verdict, "${text.toList()} ${it.slip}") }
    private fun wrong(vararg text: String, slip: Slip? = null, instead: String? = null) = checks(*text).last().let {
        assertEquals(Verdict.WRONG, it.verdict, "${text.toList()}")
        if (slip != null) assertEquals(slip, it.slip, "${text.toList()}")
        if (instead != null) assertEquals(instead, it.instead?.let(MathPrinter::latex), "${text.toList()}")
    }

    @Test fun sumsAndProducts() {
        right("(2 + 3i) + (1 - i) = 3 + 2i")
        right("(2 + 3i)(1 - i) = 2 - 2i + 3i - 3i^2 = 2 + i + 3 = 5 + i")
        right("i^2 = -1")
        right("i^{15} = -i")
        right("(1 + i)^2 = 2i")
        right("(2 + 3i)(1 - i)", "= 2 - 2i + 3i - 3 i^2", "= 5 + i")
        right("(1 + i)^8", "16")
        wrong("(2 + 3i) + (1 - i) = 3 + 4i", instead = "(2+3i)+(1-i)=3+2i")
        wrong("(2 + 3i)(1 - i) = -1 + i", slip = Slip.I_SQUARED, instead = "(2+3i)(1-i)=5+i")
        wrong("(1 + i)^2 = 2 + 2i", slip = Slip.I_SQUARED)
        wrong("(2 + 3i)(1 - i)", "= 2 - 2i + 3i - 3 i^2", "= 5 - i", slip = Slip.SIGN)
    }

    @Test fun quotientsAndLengths() {
        right("\\frac{1 + 2i}{3 - i} = \\frac{(1 + 2i)(3 + i)}{(3 - i)(3 + i)} = \\frac{1 + 7i}{10} = 0.1 + 0.7i")
        wrong("\\frac{1 + 2i}{3 - i} = \\frac{1 + 7i}{8}")
        right("|3 + 4i| = \\sqrt{3^2 + 4^2} = 5")
        wrong("|3 + 4i| = 7", instead = "\\left|3+4i\\right|=5")
        right("\\overline{3 + 4i} = 3 - 4i")
        right("\\sqrt{-9} = 3i")
    }

    @Test fun aLetterKeepsItsNumber() {
        val z = "z = 3 + 4i"
        assertEquals(Verdict.START, checks(z)[0].verdict)
        right(z, "|z| = 5")
        right(z, "\\bar{z} = 3 - 4i")
        right(z, "z^2 = 9 + 24i - 16 = -7 + 24i")
        right(z, "\\Re z = 3")
        right(z, "\\Im z = 4")
        right(z, "\\arg z = 0.927")
        right(z, "\\arg z = 53.13^\\circ")
        right(z, "z = 5(\\cos 53.13^\\circ + i \\sin 53.13^\\circ)")
        right(z, "z = 5 e^{0.927i}")
        right(z, "w = 1 - i", "z w = 7 + i")
        right(z, "w = z^2 = -7 + 24i", "|w| = 25")
        // The next exercise.
        assertEquals(Verdict.START, checks(z, "z = 1 - i").last().verdict)
        right(z, "z = 1 - i", "|z| = \\sqrt{2}")
        wrong(z, "\\bar{z} = -3 + 4i")
        wrong(z, "\\Im z = 4i")
        wrong(z, "|z| = 25")
        wrong(z, "z = 5(\\cos 36.87^\\circ + i \\sin 36.87^\\circ)")
    }

    @Test fun anglesAndPowers() {
        right("e^{i \\pi} = -1")
        right("e^{i x} = \\cos x + i \\sin x")
        wrong("e^{i x} = \\cos x - i \\sin x = 1", slip = Slip.SIGN)
        right("2(\\cos \\frac{\\pi}{3} + i \\sin \\frac{\\pi}{3}) = 1 + \\sqrt{3} i")
        right("(x + i y)^2 = x^2 + 2 i x y - y^2")
        right("|x + i y| = \\sqrt{x^2 + y^2}")
        // Nobody says of what.
        assertEquals(Verdict.UNCLEAR, checks("2(\\cos 60 + i \\sin 60) = 1 + \\sqrt{3} i")[0].verdict)
        assertEquals(Verdict.WRONG, WorkingChecker(isUnitKnown = true).check(lines("2(\\cos 60 + i \\sin 60) = 1 + \\sqrt{3} i"))[0].verdict)
    }

    @Test fun equations() {
        val given = "z^2 + 2z + 5 = 0"
        right(given, "D = 4 - 20 = -16", "z = \\frac{-2 \\pm 4i}{2} = -1 \\pm 2i")
        right(given, "z_1 = -1 + 2i", "z_2 = -1 - 2i")
        right(given, "z_1 = -1 + 2i, z_2 = -1 - 2i")
        right(given, "z_{1,2} = -1 \\pm 2i")
        right("x^2 + 4 = 0", "x^2 = -4", "x = \\pm 2i")
        right("(1 + i) z = 2", "z = \\frac{2}{1 + i} = 1 - i")
        right("z^3 = 8", "z_1 = 2, z_2 = -1 + \\sqrt{3} i, z_3 = -1 - \\sqrt{3} i")
        right("z^2 = 3 + 4i", "z = \\pm (2 + i)")
        right("z + 2 \\bar{z} = 6 + i", "z = 2 - i")
        wrong(given, "D = 4 - 5 = -1", "z = 2i", slip = null)
        assertEquals(Slip.DISCRIMINANT, checks(given, "D = 4 + 20 = 24", "z = i")[1].slip)
        wrong(given, "z = 1 \\pm 2i", slip = Slip.SIGN)
        wrong("x^2 + 4 = 0", "x^2 = 4i")
        wrong("(1 + i) z = 2", "z = \\frac{2}{1 + i} = 1 + i")
        checks("z^2 = -4", "z = 2i").last().let { assertEquals(Verdict.LOST, it.verdict); assertEquals(listOf("z=-2i"), it.solutions.map(MathPrinter::latex)) }
        checks("z^2 = i z", "z = i").last().let { assertEquals(Verdict.LOST, it.verdict); assertEquals(listOf("z=0"), it.solutions.map(MathPrinter::latex)) }
    }

    private fun solved(vararg task: String) = ComplexSolver.solve(ComplexSolver.problem(lines(*task)))
    private fun solution(vararg task: String, steps: String) = assertEquals(steps.trimIndent(), solved(*task)?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line)}" }, "${task.toList()}")

    @Test fun solutions() {
        solution("\\frac{1 + 2i}{3 - i}", steps = """
            GIVEN \frac{1+2i}{3-i}
            CONJUGATE =\frac{(1+2i)(3+i)}{(3-i)(3+i)}
            MULTIPLY_OUT =\frac{3+i+6i+2i^{2}}{(3-i)(3+i)}
            I_SQUARED =\frac{1+7i}{(3-i)(3+i)}
            MULTIPLY_OUT =\frac{1+7i}{9+3i-3i-i^{2}}
            I_SQUARED =\frac{1+7i}{10}
            RESULT =\frac{1}{10}+\frac{7}{10}i""")
        solution("(1 + i)^8", steps = """
            GIVEN (1+i)^{8}
            AS_SQUARES =((1+i)^{2})^{4}
            MULTIPLY_OUT =(1+i+i+i^{2})^{4}
            I_SQUARED =(2i)^{4}
            AS_SQUARES =((2i)^{2})^{2}
            SIMPLIFY =(-4)^{2}
            RESULT =16""")
        solution("z = 3 + 4i", "w = z + 1", steps = """
            GIVEN w=z+1
            SUBSTITUTE w=3+4i+1
            RESULT w=4+4i""")
        solution("z = 3 + 4i", steps = """
            GIVEN z=3+4i
            MODULUS \left|z\right|=\sqrt{3^{2}+4^{2}}=5
            ARGUMENT \varphi\approx53.13^{\circ}
            RESULT z\approx5(\cos53.13^{\circ}+i\sin53.13^{\circ})""")
        solution("z^2 + z + 1 = 0", steps = """
            GIVEN z^{2}+z+1=0
            DISCRIMINANT D=-3
            FORMULA z=\frac{-1\pm\sqrt{3}i}{2}
            RESULT z=-\frac{1}{2}\pm\frac{\sqrt{3}}{2}i""")
        solution("z^2 - (3 + i) z + 2 + 2i = 0", steps = """
            GIVEN z^{2}-(3+i)z+2+2i=0
            TO_ZERO z^{2}+(-3-i)z+2+2i=0
            DISCRIMINANT D=-2i
            FORMULA z=\frac{3+i\pm(1-i)}{2}
            RESULT z_{1}=2, z_{2}=1+i""")
        for (none in listOf("z = 2i + w", "e^{2i + w}", "\\frac{1}{0 i}", "z^5 + z = i")) assertEquals(null, solved(none), none)
    }

    /** What the app writes is what it would call right. */
    @Test fun everyStepIsRightByTheChecker() {
        for (task in listOf("(2 + 3i)(1 - i)", "\\frac{1 + 2i}{3 - i}", "(1 + i)^8", "(2 - i)^3", "(1 - 2i)^5", "|3 + 4i|", "|1 + 2i|", "|\\frac{1}{2} + i|", "\\overline{3 + 4i} + i", "i^{15}", "2(1 + i) - 3i", "\\frac{2}{i}", "\\frac{(1 + i)^2}{1 - i}", "(1 + i) / (2 - i)",
            "3 - (2 - i)", "i(2 + i)(1 - i)", "z = 1 - i", "z = -1 - i", "z = -2i", "z = 2 - 5i", "z^2 + 2z + 5 = 0", "z^2 + z + 1 = 0", "x^2 + 4 = 0 i", "z^2 = -8", "z^2 = 3 + 4i", "(1 + i) z = 2", "2z + 3i = 5", "z^2 - 3 i z - 2 = 0", "2z^2 - 2z + 3 = 0", "z^2 - (3 + i) z + 2 + 2i = 0", "z(z - 2) = -10")) {
            val steps = solved(task) ?: error("not solved: $task")
            // An `i` beside it, so that it is read as one of these.
            val checks = WorkingChecker().check(steps.map { it.line } + line("i^2 = -1")).dropLast(1)
            for ((step, check) in steps.zip(checks).drop(1)) assertEquals(true, check.verdict == Verdict.RIGHT || step.step == Step.ARGUMENT && check.verdict == Verdict.START, "$task: ${step.step} ${MathPrinter.latex(step.line)} is ${check.verdict}")
        }
    }

    @Test fun helpGoesOnWhereTheWorkingStops() {
        fun help(vararg lines: String) = lines(*lines).let { WorkingHelp(it, WorkingChecker().check(it)) }
        assertEquals(Step.CONJUGATE, help("\\frac{1 + 2i}{3 - i}").hint()?.step)
        assertEquals(Step.MULTIPLY_OUT, help("\\frac{1 + 2i}{3 - i}", "= \\frac{(1 + 2i)(3 + i)}{(3 - i)(3 + i)}").hint()?.step)
        assertEquals(true, help("\\frac{2}{1 + i} = 1 - i").isDone)
        assertEquals(false, help("\\frac{2}{1 + i} = \\frac{2(1 - i)}{2}").isDone)
        assertEquals(true, help("z^2 = -8", "z = \\pm 2\\sqrt{2} i").isDone)
        // No `i` yet, but it is called z.
        assertEquals("z=-1\\pm2i", help("z^2 + 2z + 5 = 0").solution()?.last()?.let { MathPrinter.latex(it.line) })
        assertEquals(listOf(true, false, false), listOf("z^2 + 2z + 5 = 0", "z^2 - 3z + 2 = 0", "x^2 + 2x + 5 = 0").map { ComplexSolver.isMeant(line(it)) })
        assertEquals(Step.NO_SOLUTION, help("x^2 + 2x + 5 = 0").solution()?.last()?.step)
        // What a wrong line says comes out is no equation to solve.
        assertEquals("5+i", help("(2 + 3i)(1 - i) = -1 + i").solution()?.last()?.let { MathPrinter.latex(it.line).substringAfterLast("=") })
        assertEquals("-7+24i", help("z = 3 + 4i", "z^2 = 25").solution()?.last()?.let { MathPrinter.latex(it.line).substringAfterLast("=") })
    }

    @Test fun otherUsesOfTheLetter() {
        // A current, what a sum goes by, and an index.
        assertEquals(false, ComplexMeaning.isAbout(lines("i = 5", "u = 2 i")))
        assertEquals(false, ComplexMeaning.isAbout(lines("\\sum_{i = 1}^{3} i = 6")))
        assertEquals(false, ComplexMeaning.isAbout(lines("x_i = 2")))
        assertEquals(true, ComplexMeaning.isAbout(lines("i^2 = -1")))
        right("\\sum_{i = 1}^{3} i = 6")
    }
}
