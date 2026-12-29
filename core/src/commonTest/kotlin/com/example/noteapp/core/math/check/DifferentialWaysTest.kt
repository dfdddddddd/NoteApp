package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Differential equations with letters, above the second order, with something put for y, and two that hold together. */
class DifferentialWaysTest {
    private fun lines(text: String) = text.split(";").map { MathParser().parse(it.trim()).orNull() ?: error("not read: $it") }
    private fun last(verdict: Verdict, text: String, slip: Slip? = null) = WorkingChecker().check(lines(text)).last().let { assertEquals(verdict, it.verdict, text); if (slip != null) assertEquals(slip, it.slip, text) }
    private fun right(text: String) = WorkingChecker().check(lines(text)).map { it.verdict }.let { all -> assertEquals(listOf(Verdict.RIGHT), all.filter { it != Verdict.START }.distinct(), "$text $all") }
    private fun wrong(text: String, slip: Slip? = null) = last(Verdict.WRONG, text, slip)
    private fun solved(task: String) = lines(task).let { WorkingHelp(it, WorkingChecker().check(it)).solution() }
    private fun end(task: String, vararg ends: String) = assertEquals(ends.toList(), solved(task)?.takeLast(ends.size)?.map { MathPrinter.latex(it.line) }, task)

    @Test fun lettersForNumbers() {
        end("\\ddot{x} + \\omega^2 x = 0", "x=C_{1}\\cos\\omega t+C_{2}\\sin\\omega t")
        end("\\ddot{x} + \\omega^2 x = 0;x(0) = A;\\dot{x}(0) = 0", "x=A\\cos\\omega t")
        end("\\ddot{x} = -g;x(0) = h;\\dot{x}(0) = v", "x=-\\frac{g t^{2}}{2}+v t+h")
        end("y'' - k^2 y = 0", "y=C_{1}e^{k x}+C_{2}e^{-k x}")
        end("\\ddot{x} + \\omega^2 x = F \\cos(p t)", "x=C_{1}\\cos\\omega t+C_{2}\\sin\\omega t+\\frac{F\\cos p t}{\\omega^{2}-p^{2}}")
        val given = "\\ddot{x} + \\omega^2 x = 0;x(0) = A;\\dot{x}(0) = 0"
        right("$given;\\lambda^2 + \\omega^2 = 0;\\lambda = \\pm i\\omega;x = C_1 \\cos\\omega t + C_2\\sin\\omega t;C_1 = A;C_2 = 0;x = A\\cos\\omega t")
        wrong("$given;\\lambda^2 - \\omega^2 = 0")
        wrong("$given;\\lambda = \\pm\\omega")
        wrong("$given;x = A\\sin\\omega t")
        wrong("$given;x = C_1 \\cos\\omega t + C_2\\sin\\omega t;C_1 = 2A")
        // Whether it swings depends on which letter is greater.
        assertEquals(null, solved("\\ddot{x} + 2 b \\dot{x} + \\omega^2 x = 0"))
    }

    @Test fun aboveTheSecondOrder() {
        end("y''' = 6", "y=x^{3}+C_{1}\\frac{x^{2}}{2}+C_{2}x+C_{3}")
        end("y''' - 6y'' + 11y' - 6y = 0", "(\\lambda-1)(\\lambda-2)(\\lambda-3)=0", "\\lambda_{1}=1, \\lambda_{2}=2, \\lambda_{3}=3", "y=C_{1}e^{x}+C_{2}e^{2x}+C_{3}e^{3x}")
        end("y''' + 4y' = 0;y(0) = 1;y'(0) = 2;y''(0) = 4", "C_{1}=2, C_{2}=-1, C_{3}=1", "y=-\\cos2x+\\sin2x+2")
        end("y^{(4)} + 5y'' + 4y = 0", "y=C_{1}\\cos2x+C_{2}\\sin2x+C_{3}\\cos x+C_{4}\\sin x")
        end("y''' - 3y'' + 3y' - y = e^x", "y=C_{1}e^{x}+C_{2}x e^{x}+C_{3}x^{2}e^{x}+\\frac{x^{3}e^{x}}{6}")
        right("y''' - y' = 0;\\lambda^3 - \\lambda = 0;\\lambda(\\lambda - 1)(\\lambda + 1) = 0;\\lambda_1 = 0, \\lambda_2 = 1, \\lambda_3 = -1;y = C_1 + C_2 e^x + C_3 e^{-x}")
        wrong("y''' - y' = 0;\\lambda^3 + \\lambda = 0")
        last(Verdict.NO_CONSTANT, "y''' - y' = 0;y = C_1 + C_2 e^x")
        last(Verdict.NO_CONSTANT, "y''' - y' = 0;y = C_1 + C_2 e^x + C_3 (e^x + 1)")
        last(Verdict.NO_CONSTANT, "y''' = 6;y' = 3x^2 + C")
    }

    @Test fun constantsThatChange() {
        end("y'' + y = \\frac{1}{\\cos x}", "C_{1}'=-\\frac{\\sin x}{\\cos x}, C_{2}'=1", "C_{1}=\\ln\\left|\\cos x\\right|, C_{2}=x", "y_{p}=\\ln\\left|\\cos x\\right|\\cos x+x\\sin x", "y=C_{1}\\cos x+C_{2}\\sin x+\\ln\\left|\\cos x\\right|\\cos x+x\\sin x")
        assertTrue(solved("y'' + y = \\tan x") != null)
        right("y' + y = e^x;y_h = C e^{-x};C' e^{-x} = e^x;C' = e^{2x};C = \\frac{e^{2x}}{2} + K;y = \\frac{e^x}{2} + K e^{-x}")
        wrong("y' + y = e^x;y_h = C e^{-x};C' = e^x")
        right("y'' + y = \\frac{1}{\\cos x};y_h = C_1 \\cos x + C_2 \\sin x;C_1' \\cos x + C_2' \\sin x = 0;C_1' = -\\tan x, C_2' = 1;C_1 = \\ln|\\cos x|")
        wrong("y'' + y = \\frac{1}{\\cos x};y_h = C_1 \\cos x + C_2 \\sin x;C_1' = \\tan x")
        wrong("y'' + y = \\frac{1}{\\cos x};y_h = C_1 \\cos x + C_2 \\sin x;C_1 = -\\ln|\\cos x|")
    }

    @Test fun anotherLetterPutForY() {
        end("y' = \\frac{x^2 + y^2}{x y}", "u^{2}=2\\ln\\left|x\\right|+K", "\\frac{y^{2}}{x^{2}}=2\\ln\\left|x\\right|+K")
        end("y' + \\frac{y}{x} = x^2 y^2;y(1) = 1", "z=\\frac{3x}{2}-\\frac{x^{3}}{2}", "y=\\frac{2}{3x-x^{3}}")
        end("y' - y = x y^3", "y^{2}=\\frac{2}{-2x+2C e^{-2x}+1}")
        right("y' = \\frac{y}{x} + 1;y = u x;y' = u' x + u;u' x + u = u + 1;du = \\frac{dx}{x};u = \\ln|x| + C;y = x\\ln|x| + C x")
        wrong("y' = \\frac{y}{x} + 1;y = u x;y' = u' x - u")
        wrong("y' = \\frac{y}{x} + 1;u = \\frac{y}{x};u + x u' = u + 1;du = \\frac{dx}{x^2}")
        right("y' + y = y^2;z = \\frac{1}{y};z' = -\\frac{y'}{y^2};z' - z = -1;z = 1 + C e^x;y = \\frac{1}{1 + C e^x}")
        wrong("y' + y = y^2;z = \\frac{1}{y};z' + z = -1")
        wrong("y' + y = y^2;y(0) = 2;z = \\frac{1}{y};z(0) = 2")
    }

    @Test fun twoThatHoldTogether() {
        end("x' = x + 2y;y' = 3x + 2y", "x=C_{1}e^{4t}+C_{2}e^{-t}", "y=\\frac{x'-x}{2}", "y=\\frac{3C_{1}e^{4t}}{2}-C_{2}e^{-t}")
        end("x' = x + 2y;y' = 3x + 2y;x(0) = 5;y(0) = 0", "x=2e^{4t}+3e^{-t}", "y=\\frac{x'-x}{2}", "y=3e^{4t}-3e^{-t}")
        end("x' = y, y' = -x", "y=C_{2}\\cos t-C_{1}\\sin t")
        end("\\begin{cases} x' = 2x \\\\ y' = x + y \\end{cases}", "x=C_{1}e^{2t}")
        val given = "x' = x + 2y;y' = 3x + 2y"
        right("$given;y = \\frac{x' - x}{2};x'' - x' = 6x + 4y;x'' = 3x' + 4x;\\lambda^2 - 3\\lambda - 4 = 0;\\lambda_1 = 4, \\lambda_2 = -1;x = C_1 e^{4t} + C_2 e^{-t};y = \\frac{3}{2}C_1 e^{4t} - C_2 e^{-t}")
        wrong("$given;x'' = 3x' - 4x")
        wrong("$given;x = C_1 e^{4t} + C_2 e^{-t};y = \\frac{3}{2}C_1 e^{4t} + C_2 e^{-t}")
        wrong("$given;x(0) = 5;y(0) = 0;x = 2e^{4t} + 2e^{-t}")
        fun help(text: String) = lines(text).let { WorkingHelp(it, WorkingChecker().check(it)) }
        assertEquals(false, help("$given;x = C_1 e^{4t} + C_2 e^{-t}").isDone)
        assertEquals(true, help("$given;x = C_1 e^{4t} + C_2 e^{-t};y = \\frac{3}{2}C_1 e^{4t} - C_2 e^{-t}").isDone)
        // A curve and its slopes are nothing to be solved.
        assertEquals(null, Flow.find(lines("x = \\cos t;y = \\sin t;x' = -\\sin t;y' = \\cos t")))
        assertEquals(null, Flow.find(lines("x' = 2t;y' = 3t^2")))
    }

    /** Every line that is shown is one the checker calls right, once it is printed and read again. */
    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(6)
        fun n(to: Int = 4) = random.nextInt(-to, to + 1)
        fun up(to: Int = 4) = random.nextInt(1, to + 1)
        fun of(size: Int, what: String) = if (size < 0) "- ${-size}$what" else "+ $size$what"
        val kinds = listOf(
            { val (a, b, c) = List(3) { n(3) }; "y''' ${of(-(a + b + c), "y''")} ${of(a * b + b * c + a * c, "y'")} ${of(-a * b * c, "y")} = ${listOf("0", "x", "e^x", "2").random(random)};y(0) = ${n()};y'(0) = ${n()};y''(0) = ${n()}" },
            { "x' = ${n()}x ${of(up(), "y")};y' = ${n()}x ${of(n(), "y")};x(0) = ${n()};y(0) = ${n()}" },
            { "x' = ${n()}x ${of(up(), "y")} ${of(n(), "")};y' = ${n()}x ${of(n(), "y")} ${of(n(), "t")}" },
            { "y' ${of(up(), "y")} = ${listOf("", "x", "e^x").random(random)} y^${1 + up(3)}" },
            { "y' = \\frac{${up()}x^2 + ${up()}y^2}{${up()}x y}" }, { "y' = \\frac{${up()}x + y}{x};y(1) = ${n()}" },
            { "y'' ${of(up(), "")}k^2 y = ${listOf("0", "x", "e^x").random(random)}" }, { "m y'' = ${n()} k y;y(0) = ${n()};y'(0) = v" },
            { val a = n(2); "y'' ${of(-2 * a, "y'")} ${of(a * a, "y")} = \\frac{${up()}e^{${a}x}}{x}" }, { "y'' ${of(up(2).let { it * it }, "y")} = ${up()}\\tan x" },
        )
        var solved = 0
        for (kind in kinds) repeat(12) {
            val task = kind()
            val steps = solved(task) ?: return@repeat
            solved++
            val checks = WorkingChecker().check(steps.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() })
            for ((step, check) in steps.zip(checks)) assertTrue(check.verdict == Verdict.RIGHT || check.verdict == Verdict.START && step.step in setOf(Step.GIVEN, Step.SUBSTITUTE_FOR), "$task: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        assertTrue(solved > 80, "$solved")
    }
}
