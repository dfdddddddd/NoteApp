package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Distributions, tables of frequencies, the line of best fit and tests. */
class DistributionsTest {
    private fun lines(task: String) = task.split(";").map { MathParser().parse(it.trim()).orNull() ?: error("not read: $it") }
    private fun last(verdict: Verdict, task: String, slip: Slip? = null) = WorkingChecker().check(lines(task)).last().let { assertEquals(verdict, it.verdict, task); if (slip != null) assertEquals(slip, it.slip, task) }
    private fun right(task: String) = WorkingChecker().check(lines(task)).map { it.verdict }.let { all -> assertEquals(Verdict.RIGHT, all.last(), "$task $all"); assertTrue(all.all { it == Verdict.RIGHT || it == Verdict.START }, "$task $all") }
    private fun wrong(task: String, slip: Slip? = null) = last(Verdict.WRONG, task, slip)
    private fun solved(task: String) = lines(task).let { WorkingHelp(it, WorkingChecker().check(it)).solution() }
    private fun end(task: String, vararg ends: String) = assertEquals(ends.toList(), solved(task)?.takeLast(ends.size)?.map { MathPrinter.latex(it.line) }, task)

    @Test fun tablesOfTheBook() {
        fun near(a: Double, b: Double) = assertTrue(abs(a - b) < 6e-4, "$a $b")
        near(Tables.normal(1.96), 0.975); near(Tables.normal(-1.0), 0.1587); near(Tables.normalAt(0.95), 1.6449)
        near(Tables.studentAt(0.975, 15.0), 2.1314); near(Tables.studentAt(0.95, 1.0), 6.3138); near(Tables.studentAt(0.995, 120.0), 2.6174)
        near(Tables.chiAt(0.95, 1.0), 3.8415); near(Tables.chiAt(0.95, 10.0), 18.307); near(Tables.chiAt(0.01, 5.0), 0.5543)
    }

    @Test fun normal() {
        val given = "X \\sim N(100, 15^2);"
        end("${given}P(X < 115)", "P(X<115)=\\Phi(\\frac{115-100}{15})", "P(X<115)=\\Phi(1)", "P(X<115)\\approx0.8413")
        end("X \\sim N(100, 225);P(90 < X \\le 120)", "P(90<X\\le120)\\approx0.6563")
        end("${given}P(X < k) = 0.9", "\\Phi(\\frac{k-100}{15})=0.9", "\\frac{k-100}{15}\\approx1.2816", "k\\approx119.2233")
        right("${given}P(X < 115) = P(Z < \\frac{115 - 100}{15}) = P(Z < 1) = \\Phi(1) = 0.8413")
        // The edge is rounded to two places before one looks it up.
        right("${given}P(X < 110) = \\Phi(0.67) = 0.7486")
        right("${given}P(X < k) = 0.9;\\frac{k - 100}{15} = 1.28;k = 119.2")
        wrong("${given}P(X > 110) = 0.7486")
        // Divided by the variance.
        wrong("${given}P(X < 115) = \\Phi(\\frac{115-100}{225})")
        wrong("${given}P(X < k) = 0.9;k = 125")
        wrong("\\Phi(1) = 0.9")
    }

    @Test fun otherDistributions() {
        end("X \\sim Po(3);P(X \\ge 2)", "P(X\\ge2)=1-(P(X=0)+P(X=1))", "P(X\\ge2)=1-(e^{-3}+3\\cdot e^{-3})", "P(X\\ge2)\\approx0.8009")
        end("X \\sim Hg(32, 4, 5);P(X = 2)", "P(X=2)=\\frac{\\binom{4}{2}\\cdot\\binom{28}{3}}{\\binom{32}{5}}", "P(X=2)\\approx0.0976")
        end("X \\sim Exp(0.5);P(X > 3)", "P(X>3)=e^{-0.5\\cdot3}", "P(X>3)\\approx0.2231")
        end("X \\sim U(0, 10);P(2 < X < 5)", "P(2<X<5)=\\frac{5-2}{10-0}", "P(2<X<5)=\\frac{3}{10}")
        right("X \\sim Po(3);P(X = 2) = \\frac{3^2}{2!} e^{-3} = 0.224;E(X) = 3")
        wrong("X \\sim Po(3);P(X = 1) = 0.3")
        wrong("X \\sim U(0, 10);P(X < 3) = 0.4")
    }

    @Test fun howOftenOrHowLikely() {
        end("x = 1, 2, 3, 4;n_i = 4, 5, 6, 5", "n=4+5+6+5=20", "\\bar{x}=\\frac{4\\cdot1+5\\cdot2+6\\cdot3+5\\cdot4}{20}=\\frac{13}{5}", "\\tilde{x}=3",
            "\\sigma^{2}=\\frac{4\\cdot(1-\\frac{13}{5})^{2}+5\\cdot(2-\\frac{13}{5})^{2}+6\\cdot(3-\\frac{13}{5})^{2}+5\\cdot(4-\\frac{13}{5})^{2}}{20}=\\frac{57}{50}", "\\sigma=\\sqrt{\\frac{57}{50}}\\approx1.0677")
        end("x = 0, 1, 2;p = 0.2, 0.5, 0.3", "E(X)=0\\cdot0.2+1\\cdot0.5+2\\cdot0.3=1.1", "D(X)=(0-1.1)^{2}\\cdot0.2+(1-1.1)^{2}\\cdot0.5+(2-1.1)^{2}\\cdot0.3=0.49", "\\sigma=\\sqrt{0.49}=0.7")
        right("x = 1, 2, 3, 4;n = 4, 5, 6, 5;\\bar{x} = \\frac{1 \\cdot 4 + 2 \\cdot 5 + 3\\cdot 6 + 4 \\cdot 5}{20} = 2.6;\\hat{x} = 3")
        // The mean of the numbers, as if each were there once.
        wrong("x = 1, 2, 3, 4;n = 4, 5, 6, 5;\\bar{x} = 2.5")
        wrong("x = 0, 1, 2;p = 0.2, 0.5, 0.4")
    }

    @Test fun lineOfBestFit() {
        val given = "x = 1, 2, 3, 4;y = 2, 3, 5, 6;"
        end(given.dropLast(1), "a=\\frac{S_{x y}}{S_{x x}}=\\frac{7}{5}", "b=\\bar{y}-a\\bar{x}=4-\\frac{7}{5}\\cdot\\frac{5}{2}=\\frac{1}{2}", "y=\\frac{7}{5}x+\\frac{1}{2}")
        end("${given}r", "r=\\frac{S_{x y}}{\\sqrt{S_{x x}S_{y y}}}=\\frac{7}{\\sqrt{5\\cdot10}}\\approx0.9899")
        right("$given\\bar{x} = 2.5;\\bar{y} = 4;\\sum x_i y_i = 47;a = 1.4;b = 0.5;y = 1.4x + 0.5")
        // Whichever letter is taken for the slope.
        right("${given}b = 1.4;a = 0.5;y = 0.5 + 1.4x")
        right("${given}r = \\frac{s_{xy}}{s_x s_y} = 0.99")
        wrong("${given}y = 1.4x - 0.5", Slip.SIGN)
        wrong("${given}r = 0.9")
        assertEquals(true, lines("${given}y = 1.4x + 0.5").let { WorkingHelp(it, WorkingChecker().check(it)) }.isDone)
    }

    @Test fun testsAndIntervals() {
        val given = "\\bar{x} = 52, s = 4, n = 16;"
        end("$given\\mu_0 = 50;\\alpha = 0.05", "t=\\frac{\\bar{x}-\\mu_{0}}{\\frac{s}{\\sqrt{n}}}=\\frac{52-50}{\\frac{4}{\\sqrt{16}}}=2", "t_{0.975}\\approx2.1314", "\\left|t\\right|<t_{0.975}")
        assertEquals(Step.NOT_REJECTED, solved("$given\\mu_0 = 50;\\alpha = 0.05")?.last()?.step)
        assertEquals(Step.REJECTED, solved("\\bar{x} = 53, \\sigma = 4, n = 16;H_0: \\mu = 50;\\alpha = 0.05")?.last()?.step)
        end("$given\\alpha = 0.05", "\\mu\\approx52\\pm2.1314\\cdot\\frac{4}{\\sqrt{16}}", "49.8686<\\mu<54.1314")
        end("O = 30, 10, 20;E = 20, 20, 20;\\alpha = 0.05", "\\chi^{2}=\\frac{(30-20)^{2}}{20}+\\frac{(10-20)^{2}}{20}+\\frac{(20-20)^{2}}{20}=10", "\\chi_{0.95}^{2}\\approx5.9915", "\\chi^{2}>\\chi_{0.95}^{2}")
        right("$given\\mu_0 = 50;t = \\frac{52 - 50}{4/\\sqrt{16}} = 2;t_{0.975} = 2.131;2 < 2.131;p = 0.064")
        right("$given\\alpha = 0.05;\\mu = 52 \\pm 2.13;49.87 < \\mu < 54.13")
        wrong("$given\\alpha = 0.05;49 < \\mu < 55")
        wrong("$given\\mu_0 = 50;t = \\frac{52 - 50}{4} = 0.5")
        wrong("$given\\mu_0 = 50;t = 2;t > t_{0.975}", Slip.DIRECTION)
    }

    /** Lists of solutions and other lines stay what they were. */
    @Test fun whatIsNoneOfThis() {
        for (it in listOf("x = 2, y = 3", "x = 1, 2;y = 3, 4", "\\Phi = B S", "N(t) = 100 e^{-t}", "\\mu = 0.3")) assertEquals(false, StatisticsMeaning.isAbout(lines(it)), it)
    }

    @Test fun everyLineStandsUpToTheChecker() {
        val random = Random(8)
        fun n(to: Int = 9) = random.nextInt(-to, to + 1)
        fun up(to: Int = 9) = random.nextInt(1, to + 1)
        fun row(size: Int, of: () -> Any) = List(size) { of() }.joinToString(", ")
        val kinds = listOf(
            { "X \\sim N(${n(20)}, ${up()}${if (random.nextBoolean()) "^2" else ""});P(X ${listOf("<", ">", "\\le").random(random)} ${n(20)}.${up()})" }, { "X \\sim N(${n(20)}, ${up()});P(X ${listOf("<", ">").random(random)} k) = 0.${up()}" },
            { "X \\sim Po(${up(5)}.${up()});P(X ${listOf("=", "\\le", ">").random(random)} ${up(4)})" }, { "X \\sim Hg(${20 + up()}, ${up()}, ${up(6)});P(X ${listOf("=", "\\le", ">").random(random)} 1)" },
            { "X \\sim Exp(0.${up()});P(${up(3)} < X < ${3 + up()})" }, { "x = ${row(4) { n() }};n = ${row(4) { up() }}" }, { "x = ${row(3) { n() }};p = 0.2, 0.7, 0.1;D(X)" },
            { "x = ${row(5) { n() }};y = ${row(5) { n() }}" }, { "x = ${row(4) { "${up()}.${up()}" }};y = ${row(4) { "${up()}.${up()}" }};r" },
            { "\\bar{x} = ${up(50)}.${up()}, ${listOf("s", "\\sigma").random(random)} = ${up()}, n = ${4 + up(40)};\\mu_0 = ${up(50)};\\alpha = 0.05" }, { "\\bar{x} = ${up(50)}, s = ${up()}.${up()}, n = ${4 + up(40)};\\alpha = 0.0${up()}" },
            { "${row(6) { n(20) }};\\mu_0 = ${n()};\\alpha = 0.1" }, { "2, 4, 4, 6;\\sigma = ${up()};H_0: \\mu = ${n()};\\alpha = 0.05" }, { "O = ${row(4) { up(40) }};E = ${row(4) { up(40) }};\\alpha = 0.01" },
        )
        var solved = 0
        for (kind in kinds) repeat(12) {
            val task = kind()
            val steps = solved(task) ?: return@repeat
            solved++
            val checks = WorkingChecker().check(steps.map { MathParser().parse(MathPrinter.latex(it.line)).orNull() })
            for ((step, check) in steps.zip(checks)) assertTrue(check.verdict == (if (step.step == Step.GIVEN) Verdict.START else Verdict.RIGHT), "$task: ${check.verdict} at ${step.step} ${MathPrinter.latex(step.line)}")
        }
        assertTrue(solved > 135, "$solved")
    }
}
