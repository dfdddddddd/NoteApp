package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.E
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkingCheckerTest {
    @Test fun aWaveThatOnlyTouchesIsTheSameAfterMovingANumberOver() {
        assertEquals(listOf(Verdict.START, Verdict.RIGHT), check("\\cos x - 1 = 0", "\\cos x = 1").map { it.verdict })
    }

    private fun check(vararg lines: String) = WorkingChecker().check(lines.map { MathParser().parse(it).orNull() })
    private fun LineCheck.told() = listOfNotNull(verdict.name, slip?.name, part?.let { "at " + MathPrinter.latex(it) }, partAbove?.let { "from " + MathPrinter.latex(it) },
        solutions.takeIf { it.isNotEmpty() }?.joinToString { MathPrinter.latex(it) }).joinToString(" ")
    /** Each line with what is to be said about it behind `::`. */
    private fun told(vararg lines: String) {
        val (texts, expected) = lines.map { it.substringBefore("::").trim() } to lines.map { it.substringAfter("::").trim() }
        assertEquals(expected.joinToString("\n"), check(*texts.toTypedArray()).joinToString("\n") { it.told() }, texts.joinToString(" | "))
    }
    private fun right(vararg lines: String) = told(*lines.mapIndexed { i, it -> "$it :: ${if (i == 0) "START" else "RIGHT"}" }.toTypedArray())

    @Test fun aLinearEquationSolvedRight() {
        right("2x + 3 = 11", "2x = 11 - 3", "2x = 8", "x = 4")
        right("3(x - 2) = 2x + 1", "3x - 6 = 2x + 1", "3x - 2x = 1 + 6", "x = 7")
        right("\\frac{x}{2} + \\frac{x}{3} = 5", "3x + 2x = 30", "5x = 30", "x = 6")
        right("0.5x = 1.25", "x = 2.5")
    }

    @Test fun whatTheUnknownMustNotBeIsSaidBesideTheTask() {
        told("x \\ne 5 :: START", "e^{x + 2} - 3 \\ge 5 :: START", "e^{x + 2} \\ge 8 :: RIGHT", "x + 2 \\ge \\ln 8 :: RIGHT", "x \\ge \\ln 8 - 2 :: RIGHT", "\\ln 8 - 2 \\le x < 5, x > 5 :: RIGHT")
        told("e^{x + 2} - 3 \\ge 5 :: START", "x \\ne 5 :: START", "e^{x + 2} \\ge 2 :: WRONG")
        told("x \\ne 5 :: START", "x \\ne 2 :: START", "x^2 = 25 :: START", "x = -5 :: RIGHT")
        told("x > 0 :: START", "x^2 = 9 :: START", "x = 3 :: RIGHT")
        // This is no new task but a step that went wrong.
        assertEquals(listOf(Verdict.START, Verdict.WRONG), check("x > 3", "x + 1 > 3").map { it.verdict })
        right("x > 3", "2x > 6")
    }

    @Test fun anInequalityWithItsEndRounded() {
        right("e^x > 8", "x > \\ln 8", "x > 2.08")
        right("x^2 < 2", "-1.41 < x < 1.41")
        assertEquals(Verdict.WRONG, check("e^x > 8", "x > 2.2").last().verdict)
        assertEquals(Verdict.WRONG, check("e^x > 8", "x < 2.08").last().verdict)
        assertEquals(Verdict.WRONG, check("2x > 5", "x > 2").last().verdict)
    }

    @Test fun aSignThatWasNotTurned() {
        told("2x + 3 = 11 :: START", "2x = 11 + 3 :: WRONG SIGN at +3", "2x = 14 :: RIGHT", "x = 7 :: RIGHT")
        told("5 - (x - 3) = 2 :: START", "5 - x - 3 = 2 :: WRONG MINUS_BEFORE_BRACKET from 5-(x-3)")
    }

    @Test fun otherSlipsHaveNames() {
        told("2(x + 3) = 10 :: START", "2x + 3 = 10 :: WRONG BRACKET from 2(x+3)", "2x = 7 :: RIGHT")
        told("(x - 1) \\cdot 3 = 6 :: START", "3x - 1 = 6 :: WRONG BRACKET from (x-1)\\cdot3")
        told("(x + 3)^2 = 25 :: START", "x^2 + 9 = 25 :: WRONG SQUARE_OF_SUM from (x+3)^{2}")
        told("\\sqrt{x^2 + 9} = 5 :: START", "\\sqrt{x^2} + \\sqrt{9} = 5 :: WRONG ROOT_OF_SUM from \\sqrt{x^{2}+9}")
        told("-2x > 6 :: START", "x > -3 :: WRONG DIRECTION")
        told("\\frac{2}{3}x = 4 :: START", "x = 4 \\cdot \\frac{2}{3} :: WRONG UPSIDE_DOWN at \\frac{2}{3}")
        told("2x + 1 = 9 :: START", "2x = 9 :: WRONG ONE_SIDE")
        told("3x = 12 :: START", "x = 5 :: WRONG NUMBER at 5")
    }

    @Test fun expressions() {
        right("(x + 2)^2 - 4", "x^2 + 4x + 4 - 4", "x^2 + 4x", "x(x + 4)")
        told("(x + 2)^2 :: START", "= x^2 + 4x + 4 :: RIGHT", "= x^2 + 4(x + 1) :: RIGHT")
        told("(x + 2)^2 :: START", "= x^2 + 4 :: WRONG SQUARE_OF_SUM at x^{2}+4 from (x+2)^{2}")
        told("(x + 2)^2 = x^2 + 4 :: WRONG SQUARE_OF_SUM at x^{2}+4 from (x+2)^{2}")
        told("\\frac{x^2 - 1}{x - 1} :: START", "\\frac{(x-1)(x+1)}{x-1} :: RIGHT", "x + 1 :: RIGHT")
        told("\\frac{1}{2} + \\frac{1}{3} = \\frac{2}{5} :: WRONG ADDED_FRACTIONS at \\frac{2}{5} from \\frac{1}{2}+\\frac{1}{3}")
        told("\\frac{1}{2} + \\frac{1}{3} = \\frac{3}{6} + \\frac{2}{6} = \\frac{5}{6} :: RIGHT")
        told("3 + 4 \\cdot 2 = 7 \\cdot 2 = 14 :: WRONG at 7\\cdot2")
        told("\\frac{x + 3}{x} :: START", "3 :: UNCLEAR")
        told("\\sqrt{x^2} :: START", "x :: WHERE_POSITIVE")
        right("\\sin^2 x + \\cos^2 x", "1")
        right("\\ln x^2 + \\ln x", "3 \\ln x")
        right("2^{x} \\cdot 2^{3}", "2^{x+3}")
    }

    @Test fun quadratics() {
        right("x^2 - 5x + 6 = 0", "(x - 2)(x - 3) = 0", "x = 2, x = 3")
        right("x^2 - 5x + 6 = 0", "D = 25 - 24 = 1", "x_{1,2} = \\frac{5 \\pm 1}{2}", "x_1 = 3", "x_2 = 2")
        right("x^2 - 5x + 6 = 0", "x_{1,2} = \\frac{5 \\pm \\sqrt{1}}{2}", "x_1 = \\frac{5 + 1}{2} = 3, x_2 = \\frac{5-1}{2} = 2", "K = \\{2, 3\\}")
        told("x^2 - 5x + 6 = 0 :: START", "D = 25 + 24 = 49 :: WRONG DISCRIMINANT at 25+24")
        told("x^2 - 5x + 6 = 0 :: START", "(x + 2)(x - 3) = 0 :: WRONG SIGN at +2")
        told("x^2 - 2x - 1 = 0 :: START", "x = 1 \\pm \\sqrt{2} :: RIGHT", "x_1 \\approx 2.41 :: RIGHT", "x_2 \\approx -0.41 :: RIGHT")
        told("x^2 = 2 :: START", "x = \\sqrt{2} :: LOST x\\approx-1.4142")
        right("x^2 + 1 = 0", "x^2 = -1", "x \\in \\emptyset")
        right("x^2 + 1 = 0", "K = \\{\\}")
    }

    @Test fun solutionsThatGoAndCome() {
        told("x^2 = 5x :: START", "x = 5 :: LOST x=0")
        told("\\sqrt{x + 2} = x :: START", "x + 2 = x^2 :: EXTRA x=-1", "x^2 - x - 2 = 0 :: RIGHT", "x = 2, x = -1 :: EXTRA x=-1")
        told("\\sqrt{x + 2} = x :: START", "x + 2 = x^2 :: EXTRA x=-1", "(x - 2)(x + 1) = 0 :: RIGHT", "x = 2 :: RIGHT")
        told("\\frac{x^2 - 4}{x - 2} = 4 :: START", "x + 2 = 4 :: EXTRA x=2")
    }

    @Test fun inequalities() {
        right("x^2 - 4 < 0", "(x - 2)(x + 2) < 0", "-2 < x < 2", "x \\in (-2, 2)")
        right("x^2 \\geq 4", "x \\in (-\\infty, -2] \\cup [2, \\infty)")
        told("x^2 < 4 :: START", "x < 2 :: WRONG")
        told("x^2 \\le 4 :: START", "x \\in (-2, 2) :: LOST x=-2, x=2")
    }

    @Test fun withFunctions() {
        right("2^x = 8", "x = \\log_2 8", "x = 3")
        right("e^{2x} = 5", "2x = \\ln 5", "x = \\frac{\\ln 5}{2}", "x \\approx 0.80")
        right("e^{x} > 5", "x > \\ln 5")
        told("\\log x + \\log(x - 3) = 1 :: START", "\\log(x^2 - 3x) = 1 :: EXTRA x=-2", "x^2 - 3x = 10 :: RIGHT", "x = 5 :: RIGHT")
        told("\\ln(x + 1) = 2 :: START", "\\ln x + \\ln 1 = 2 :: WRONG")
        told("\\sin x = \\frac{1}{2} :: START", "x = \\frac{\\pi}{6} + 2k\\pi, x = \\frac{5\\pi}{6} + 2k\\pi :: RIGHT")
        right("(x - 1)^3 = 0", "x - 1 = 0", "x = 1")
        right("\\sqrt[3]{x} = -2", "x = -8")
    }

    @Test fun formulasAndSystems() {
        right("y - 2x = 3", "y = 2x + 3", "x = \\frac{y - 3}{2}")
        told("y - 2x = 3 :: START", "y = 3 - 2x :: WRONG SIGN at -2x")
        right("v = \\frac{s}{t}", "s = v t")
        told("x + y = 5 :: START", "x - y = 1 :: START", "2x = 6 :: RIGHT", "x = 3 :: RIGHT", "y = 2 :: RIGHT")
        told("x + y = 5 :: START", "x - y = 1 :: START", "2x = 4 :: WRONG NUMBER at 4", "x = 2 :: RIGHT")
        right("\\begin{cases}x + y = 5\\\\x - y = 1\\end{cases}", "x = 3, y = 2")
        told("S = \\pi r^2 = \\pi \\cdot 4 = 12.57 :: START")
    }

    @Test fun whatCannotBeTold() {
        told("2x + 3 = 11 :: START", "x = \\sin 30 :: UNCLEAR", "x = 4 :: RIGHT")
        told("\\iint x \\mathrm{d}x :: UNCLEAR")
        assertEquals(listOf(Verdict.START, Verdict.UNREAD, Verdict.RIGHT), check("2x = 8", "2x = \\frac{3", "x = 4").map { it.verdict })
        told("x = 2 :: START", "y^2 = 9 :: START", "y = 3 :: LOST y=-3")
        told("x + 1 = x + 6 :: START", "1 = 6 :: RIGHT")
        told("2x + 1 = 7 :: START", "2 \\cdot 3 + 1 = 7 :: RIGHT", "x = 3 :: RIGHT")
    }

    /** By plain sums, not by anything the checker itself uses. */
    @Test fun aLineIsRightExactlyWhenItsSolutionIsStillTheSame() {
        val random = kotlin.random.Random(9)
        var (rights, wrongs) = 0 to 0
        repeat(600) {
            val x = random.nextInt(-9, 10)
            val (a, b, c) = Triple(random.nextInt(2, 9), random.nextInt(1, 12), random.nextInt(1, 9))
            // a x + b = c x + d
            if (a == c) return@repeat
            val d = a * x + b - c * x
            fun signed(n: Int) = if (n < 0) "- ${-n}" else "+ $n"
            val first = "${a}x ${signed(b)} = ${c}x ${signed(d)}"
            val rest = d - b + random.nextInt(-2, 3) * random.nextInt(0, 2)
            val by = a - c + random.nextInt(0, 2) * random.nextInt(-1, 2)
            if (by == 0) return@repeat
            val isRight = by * x == rest
            val verdict = check(first, "${if (by < 0) "-" else ""}${kotlin.math.abs(by)}x = $rest")[1].verdict
            assertEquals(if (isRight) Verdict.RIGHT else Verdict.WRONG, verdict, "$first, then ${by}x = $rest")
            if (isRight) rights++ else wrongs++
        }
        kotlin.test.assertTrue(rights > 100 && wrongs > 100, "$rights $wrongs")
    }

    /** Whatever is read, it neither fails nor takes for ever. */
    @Test fun aNumberThatIsNoneIsNotCalledWrong() {
        told("\\frac{1}{0} = 5 :: UNCLEAR")
        told("\\sqrt{-4} = 2 :: UNCLEAR")
    }

    @Test fun theDiscriminantMayBeThatOfTheEquationMadeSimpler() {
        told("3x^2 - 6x - 9 = 0 :: START", "D = 4 + 12 = 16 :: RIGHT")
        told("3x^2 - 6x - 9 = 0 :: START", "D = 36 + 108 = 144 :: RIGHT")
        told("3x^2 - 6x - 9 = 0 :: START", "D = 36 - 108 = -72 :: WRONG DISCRIMINANT at 36-108")
    }

    /** Once what came in has been thrown out, it is not right to go back to it. */
    @Test fun whatWasThrownOutStaysOut() {
        told("\\sqrt{x + 1} = x - 1 :: START", "x + 1 = x^2 - 2x + 1 :: EXTRA x=0", "x = 3 :: RIGHT", "x^2 = 3x :: EXTRA x=0")
        told("\\sqrt{x + 1} = x - 1 :: START", "x + 1 = x^2 - 2x + 1 :: EXTRA x=0", "x = 3 :: RIGHT", "x = 0 :: WRONG NUMBER at 0")
    }

    @Test fun solutionsThatAreHardToFindByTrying() {
        fun found(of: String, at: Double) = RootFinder.turns(Meaning.of(MathParser().parse(of).orNull()!!), "x").points.any { it isAt Measured(at, 1e-12) }
        // Close to where a logarithm ends.
        assertTrue(found("\\ln x + 8", exp(-8.0)))
        // Where the two sides only touch.
        assertTrue(found("(\\ln x - 1)^2", E))
        assertFalse(found("(\\ln x - 1)^2 + 0.001", E))
    }

    /** What was only copied from the line above is not what is wrong. */
    @Test fun aNumberThatWasCopiedIsNotBlamed() {
        told("3x = 12 :: START", "x = 12 + 3 :: WRONG")
    }

    @Test fun nonsenseIsNoTrouble() {
        val random = kotlin.random.Random(3)
        val signs = listOf("x", "y", "2", "3", "0", "+", "-", "=", "=", "(", ")", "^", "\\frac{1}{x}", "\\sqrt{x}", "\\sin x", "\\ln", "\\pm", "<", "x^2", "\\approx", ",", "9999999999", "!", "^{99}", "\\in", "0.5", "x_1", "|", "\\pi", "e^{x}")
        val lines = generateSequence { List(random.nextInt(1, 8)) { signs[random.nextInt(signs.size)] }.joinToString(" ") }.filter { MathParser().parse(it).orNull() != null }.take(4000).toList()
        for (some in lines.chunked(4)) {
            val at = kotlin.time.TimeSource.Monotonic.markNow()
            check(*some.toTypedArray())
            some.forEach { MathSolver.solve(MathParser().parse(it).orNull()!!) }
            kotlin.test.assertTrue(at.elapsedNow().inWholeSeconds < 8, some.joinToString(" | "))
        }
    }
}
