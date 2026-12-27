package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.test.Test
import kotlin.test.assertEquals

class DifferentialEquationsTest {
    private fun line(text: String) = MathParser().parse(text).orNull() ?: error("not read: $text")
    private fun lines(vararg text: String) = text.map(::line)
    private fun checks(vararg text: String) = WorkingChecker().check(lines(*text))
    private fun last(verdict: Verdict, vararg text: String) = checks(*text).last().let { assertEquals(verdict, it.verdict, "${text.toList()} ${it.slip}") }
    private fun right(vararg text: String) = checks(*text).let { all -> assertEquals(listOf(Verdict.RIGHT), all.map { it.verdict }.filter { it != Verdict.START }.distinct(), "${text.toList()} ${all.map { it.verdict }}") }
    private fun wrong(vararg text: String, slip: Slip? = null) = checks(*text).last().let { assertEquals(Verdict.WRONG, it.verdict, "${text.toList()}"); if (slip != null) assertEquals(slip, it.slip, "${text.toList()}") }

    @Test fun separatedStepByStep() {
        right("y' = 2 x y", "\\frac{dy}{dx} = 2 x y", "\\frac{dy}{y} = 2x dx", "\\int \\frac{dy}{y} = \\int 2x dx", "\\ln|y| = x^2 + C", "|y| = e^{x^2 + C}", "y = K e^{x^2}")
        right("y' = 2 x y", "\\int \\frac{1}{y} dy = \\int 2x dx", "\\ln y = x^2 + C", "y = e^{x^2 + C} = e^C e^{x^2}")
        right("y y' = x", "y dy = x dx", "\\frac{y^2}{2} = \\frac{x^2}{2} + C", "y^2 = x^2 + C", "y = \\sqrt{x^2 + C}")
        right("\\frac{dy}{dx} = y^2", "\\frac{dy}{y^2} = dx", "-\\frac{1}{y} = x + C", "y = -\\frac{1}{x + C}")
        wrong("y' = 2 x y", "\\frac{dy}{y} = -2x dx", slip = Slip.SIGN)
        wrong("y' = 2 x y", "y dy = 2x dx")
        wrong("y' = 2 x y", "\\ln|y| = 2x^2 + C")
        wrong("y' = 2 x y", "\\frac{dy}{y} = 2x dx", "\\ln|y| = -x^2 + C", slip = Slip.SIGN)
        wrong("y' = 2 x y", "y = e^{x^2} + C")
        wrong("y' = 2 x y", "y = C e^{-x^2}", slip = Slip.SIGN)
        last(Verdict.NO_CONSTANT, "y' = 2 x y", "\\ln|y| = x^2")
        last(Verdict.NO_CONSTANT, "y' = 2 x y", "y = e^{x^2}")
    }

    @Test fun otherWaysToWriteIt() {
        right("y' + 2y = 4", "y' = 4 - 2y", "y = C e^{-2x} + 2")
        wrong("y' + 2y = 4", "y' = 4 + 2y", slip = Slip.SIGN)
        right("\\dot{x} = -k x", "x = C e^{-k t}")
        right("y' = -k y", "y = C e^{-k t}")
        right("f'(x) = 3 f(x)", "f(x) = C e^{3x}")
        // With a factor before it.
        right("y' + y = x", "(y e^x)' = x e^x", "y e^x = \\int x e^x dx", "y e^x = x e^x - e^x + C", "y = x - 1 + C e^{-x}")
        wrong("y' + y = x", "(y e^x)' = x")
    }

    @Test fun valuesAtTheStart() {
        val given = arrayOf("y' = 3 y", "y(0) = 2", "y = C e^{3x}")
        right(*given, "2 = C e^0", "C = 2", "y = 2 e^{3x}")
        right(*given, "y(0) = C e^0 = 2")
        wrong(*given, "C = 3")
        wrong(*given, "y = 3 e^{3x}")
        assertEquals(1, checks(*given, "y = 3 e^{3x}").last().above)
        right("y' = -\\frac{x}{y}, y(0) = 5".substringBefore(","), "y(0) = 5", "x^2 + y^2 = C", "C = 25", "x^2 + y^2 = 25")
        wrong("y' = -\\frac{x}{y}", "y(0) = 5", "x^2 + y^2 = C", "x^2 + y^2 = 5")
        val second = arrayOf("y'' + y = 0", "y(0) = 1, y'(0) = 3", "y = A \\cos x + B \\sin x", "y' = -A \\sin x + B \\cos x")
        right(*second, "A = 1", "B = 3", "y = \\cos x + 3 \\sin x")
        wrong(*second, "B = 1")
        wrong(*second.take(3).toTypedArray(), "y' = A \\sin x + B \\cos x", slip = Slip.SIGN)
        wrong(*second, "y = 3\\cos x + \\sin x")
    }

    @Test fun ofTheSecondOrder() {
        right("y'' - 3y' + 2y = 0", "\\lambda^2 - 3\\lambda + 2 = 0", "(\\lambda - 1)(\\lambda - 2) = 0", "\\lambda_1 = 1, \\lambda_2 = 2", "y = C_1 e^x + C_2 e^{2x}")
        right("y'' + 2y' + y = 0", "r^2 + 2r + 1 = 0", "r = -1", "y = (C_1 + C_2 x) e^{-x}")
        right("y'' + 4y = 0", "\\lambda^2 + 4 = 0", "\\lambda = \\pm 2 i", "y = C_1 \\cos 2x + C_2 \\sin 2x")
        right("\\ddot{x} + \\omega^2 x = 0", "x = A \\sin(\\omega t + B)")
        right("\\frac{d^2 y}{dx^2} = 6x", "y' = 3x^2 + C", "y = x^3 + C x + D")
        right("y'' - y = x", "y_p = -x", "y = C_1 e^x + C_2 e^{-x} - x")
        assertEquals(Verdict.START, checks("y'' - 3y' + 2y = 0", "y = e^{\\lambda x}")[1].verdict)
        wrong("y'' - 3y' + 2y = 0", "\\lambda^2 + 3\\lambda + 2 = 0", slip = Slip.SIGN)
        wrong("y'' - 3y' + 2y = 0", "\\lambda^2 - 3\\lambda + 2 = 0", "\\lambda_1 = -1, \\lambda_2 = 2")
        wrong("y'' + 2y' + y = 0", "y = C_1 e^{x} + C_2 e^{-x}")
        // The same solution twice is not all of them.
        last(Verdict.NO_CONSTANT, "y'' + 2y' + y = 0", "y = C_1 e^{-x} + C_2 e^{-x}")
        last(Verdict.NO_CONSTANT, "y'' - 3y' + 2y = 0", "y = C e^{x}")
        last(Verdict.NO_CONSTANT, "y'' = 6x", "y' = 3x^2")
        last(Verdict.UNCLEAR, "y'' - y = x", "y = C_1 e^x + C_2 e^{-x}")
    }

    private fun solved(task: String) = DifferentialSolver.solve(task.split(";").map(::line))
    private fun end(task: String, end: String) = assertEquals(end, solved(task)?.last()?.let { MathPrinter.latex(it.line) }, task)
    private fun solution(task: String, steps: String) = assertEquals(steps.trimIndent(), solved(task)?.filter { it.step != Step.GIVEN }?.joinToString("\n") { "${it.step} ${MathPrinter.latex(it.line).replace("\\mathrm{d}", "d")}" }, task)

    @Test fun solutions() {
        solution("y' = 2 x y;y(0) = 3", """
            SEPARATE \frac{dy}{y}=2xdx
            INTEGRATE_BOTH \int\frac{1}{y}dy=\int2xdx
            INTEGRATE \ln\left|y\right|=x^{2}+C
            EXPONENTIAL y=K e^{x^{2}}
            CONSTANT K=3
            RESULT y=3e^{x^{2}}""")
        solution("y' + 2y = 4;y(0) = 5", """
            INTEGRATING_FACTOR (y e^{2x})'=4e^{2x}
            INTEGRATE_BOTH y e^{2x}=\int4e^{2x}dx
            INTEGRATE y e^{2x}=2e^{2x}+C
            REARRANGE y=2+C e^{-2x}
            PUT_IN_VALUES 5=2+C
            CONSTANT C=3
            RESULT y=3e^{-2x}+2""")
        solution("y'' + 3y' + 2y = 4;y(0) = 0;y'(0) = 0", """
            CHARACTERISTIC \lambda^{2}+3\lambda+2=0
            DISCRIMINANT D=1
            FORMULA \lambda_{1}=-1, \lambda_{2}=-2
            WITHOUT_RIGHT_SIDE y_{h}=C_{1}e^{-x}+C_{2}e^{-2x}
            PARTICULAR y_{p}=2
            ADD_BOTH y=C_{1}e^{-x}+C_{2}e^{-2x}+2
            DERIVE y'=-C_{1}e^{-x}-2C_{2}e^{-2x}
            PUT_IN_VALUES 0=C_{1}+C_{2}+2
            PUT_IN_VALUES 0=-C_{1}-2C_{2}
            CONSTANT C_{1}=-4, C_{2}=2
            RESULT y=-4e^{-x}+2e^{-2x}+2""")
        end("y' = 2x;y(1) = 4", "y=x^{2}+3")
        end("\\frac{dy}{dx} = \\frac{x}{y}", "y^{2}=x^{2}+K")
        end("y' = -\\frac{x}{y};y(0) = 5", "y^{2}=25-x^{2}")
        end("y' = y^2;y(0) = 1", "y=-\\frac{1}{x-1}")
        end("y' = x(1 + y^2)", "y=\\tan(\\frac{x^{2}}{2}+C)")
        end("y' = \\sqrt{y}", "y=\\frac{(x+C)^{2}}{4}")
        end("y' = e^{x + y}", "-e^{-y}=e^{x}+C")
        end("y' + \\frac{2}{x} y = x", "y=\\frac{x^{2}}{4}+\\frac{C}{x^{2}}")
        end("x y' = 2y", "y=K x^{2}")
        end("\\dot{x} = -k x", "x=K e^{-k t}")
        end("f'(x) = 3f(x)", "f=K e^{3x}")
        end("y' \\cos x + y \\sin x = 1", "y=\\sin x+C\\cos x")
        end("y'' = 6x;y(0) = 1;y'(0) = 2", "y=x^{3}+2x+1")
        end("y'' + 2y' + y = 0", "y=C_{1}e^{-x}+C_{2}x e^{-x}")
        end("y'' + 4y = 0;y(0) = 1;y(\\frac{\\pi}{4}) = 2", "y=\\cos2x+2\\sin2x")
        end("y'' + 2y' + 5y = 0", "y=C_{1}e^{-x}\\cos2x+C_{2}e^{-x}\\sin2x")
        end("y'' - y = x", "y=C_{1}e^{x}+C_{2}e^{-x}-x")
        end("y'' - y = e^x", "y=C_{1}e^{x}+C_{2}e^{-x}+\\frac{x e^{x}}{2}")
        end("y'' + y = \\sin x", "y=C_{1}\\cos x+C_{2}\\sin x-\\frac{x\\cos x}{2}")
        for (none in listOf("y y'' = 1", "y' = \\sin(x y)", "y' = 3y;y'(0) = 2", "y'' + y = 0;y(0) = 1")) assertEquals(null, solved(none), none)
    }

    /** What the app writes is what it would call right, the constant included. */
    @Test fun everyStepIsRightByTheChecker() {
        for (task in listOf("y' = 2x;y(1) = 4", "y' = 2 x y;y(0) = 3", "y' = -\\frac{x}{y};y(0) = 5", "y' = y^2;y(0) = 1", "y' = y(1 - y);y(0) = 2", "y' + y = x;y(0) = 0", "y' + \\frac{2}{x} y = x;y(1) = 1", "y'' = 6x;y(0) = 1;y'(0) = 2", "y'' + 4y = 0;y(0) = 1;y'(0) = 6", "y'' + 3y' + 2y = 4;y(0) = 0;y'(0) = 0", "y'' - 2y' + y = e^x", "y'' + 4y = \\cos 2x")) {
            val steps = solved(task) ?: error("not solved: $task")
            for ((step, check) in steps.zip(WorkingChecker().check(steps.map { it.line }))) assertEquals(if (step.step == Step.GIVEN) Verdict.START else Verdict.RIGHT, check.verdict, "$task: ${step.step} ${MathPrinter.latex(step.line)}")
        }
    }

    @Test fun helpGoesOnWhereTheWorkingStops() {
        fun help(vararg text: String) = lines(*text).let { WorkingHelp(it, WorkingChecker().check(it)) }
        assertEquals(Step.SEPARATE, help("y' = 2 x y").hint()?.step)
        assertEquals(Step.INTEGRATE_BOTH, help("y' = 2 x y", "\\frac{dy}{y} = 2x dx").hint()?.step)
        assertEquals(Step.INTEGRATE_BOTH, help("y' = 2x").hint()?.step)
        assertEquals(true, help("y' = 2 x y", "y = K e^{x^2}").isDone)
        assertEquals(false, help("y(0) = 3", "y' = 2 x y", "y = K e^{x^2}").isDone)
        assertEquals("y=3e^{x^{2}}", help("y(0) = 3", "y' = 2 x y", "y = K e^{x^2}").solution()?.last()?.let { MathPrinter.latex(it.line) })
        assertEquals(true, help("y(0) = 3", "y' = 2 x y", "y = K e^{x^2}", "K = 3", "y = 3 e^{x^2}").isDone)
        // The roots have an i, which makes it no matter of complex numbers.
        assertEquals("y=C_{1}\\cos2x+C_{2}\\sin2x", help("y'' + 4y = 0", "\\lambda^2 + 4 = 0", "\\lambda = \\pm 2 i").solution()?.last()?.let { MathPrinter.latex(it.line) })
        // A slope that was only worked out.
        assertEquals(null, Slopes.find(lines("y = x^2", "y' = 2x"), isAlone = true))
    }

    @Test fun onlyWhereAFunctionIsLookedFor() {
        fun isAbout(vararg text: String) = Slopes.find(lines(*text)) != null
        assertEquals(false, isAbout("x^2 + y^2 = 25", "2x + 2y y' = 0"))
        assertEquals(false, isAbout("y = e^x", "y' = y"))
        assertEquals(false, isAbout("y' = 2x"))
        assertEquals(true, isAbout("y' = 2x + y"))
        assertEquals(true, isAbout("y(0) = 1", "y' = y"))
        assertEquals("t", Slopes.find(lines("\\dot{x} = x"))?.x)
        assertEquals("t", Slopes.find(lines("y' = -2 y", "y = C e^{-2 t}"))?.x)
        assertEquals("x", Slopes.find(lines("y' = -2 y"))?.x)
    }
}
