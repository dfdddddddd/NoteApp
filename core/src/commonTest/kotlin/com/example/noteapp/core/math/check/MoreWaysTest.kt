package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MoreWaysTest {
    private val degrees = Angles(AngleUnit.DEGREES, AngleUnit.DEGREES)
    private fun parsed(latex: String) = MathParser().parse(latex).orNull() ?: error(latex)
    private fun solve(vararg latex: String) = MathSolver.solve(latex.map(::parsed))
    private fun written(steps: List<SolvedStep>?) = steps?.drop(1)?.joinToString("\n") { "${it.step}: ${MathPrinter.latex(it.line)}" }
    private fun solves(vararg latex: String, to: String) = assertEquals(to, written(solve(*latex)), latex.joinToString())
    private fun ends(vararg latex: String, step: Step, with: String) = assertEquals(with, solve(*latex)?.lastOrNull { it.step == step }?.let { MathPrinter.latex(it.line) }, latex.joinToString())
    private fun turns(latex: String, to: String) = ends(latex, step = Step.PERIODIC, with = to)
    private fun checked(vararg latex: String) = WorkingChecker().check(latex.map(::parsed)).map { check -> check.verdict.name + check.solutions.joinToString("") { " " + MathPrinter.latex(it) } }

    @Test fun absoluteValues() {
        solves("|x - 3| = 5", to = "CASES: x-3=5, x-3=-5\nRESULT: x=-2, x=8")
        solves("2|x - 1| + 3 = 7", to = "COLLECT: \\left|x-1\\right|=2\nCASES: x-1=2, x-1=-2\nRESULT: x=-1, x=3")
        solves("|x - 4| = 2x + 1", to = "CASES: x-4=2x+1, x-4=-2x-1\nRESULT: x=-5, x=1\nTHROWN_OUT: x=-5\nRESULT: x=1")
        solves("|x + 1| = |2x - 3|", to = "CASES: x+1=2x-3, x+1=-2x+3\nRESULT: x=\\frac{2}{3}, x=4")
        solves("|x + 1| = -2", to = "NO_SOLUTION: x\\in\\emptyset")
        solves("|x - 3| < 5", to = "CASES: -5<x-3<5\nRESULT: -2<x<8")
        solves("|x - 2| \\geq 3", to = "CASES: x-2\\le-3, x-2\\ge3\nRESULT: x\\le-1, x\\ge5")
    }

    @Test fun oneThatIsSoForAWholeStretchIsNotAnsweredWithSingleNumbers() {
        solves("|x| = x", to = "CASES: x\\ge0")
        solves("|x - 1| = 1 - x", to = "CASES: x-1\\le0\nRESULT: x\\le1")
        assertNull(solve("|x + 1| + |x - 2| = 3"))
        assertNull(solve("|x + 1| + |x - 2| = 2x - 1"))
    }

    @Test fun powersAndLogarithms() {
        solves("2^{x + 1} = 2^{3x - 5}", to = "COMPARE_EXPONENTS: x+1=3x-5\nCOLLECT: 2x=6\nDIVIDE: x=3")
        ends("4^{x - 1} = 8^x", step = Step.RESULT, with = "x=-2")
        ends("2^x = 3^{x - 1}", step = Step.RESULT, with = "x=\\frac{\\ln3}{\\ln3-\\ln2}")
        ends("e^{2x} - e^x - 2 = 0", step = Step.RESULT, with = "x=\\ln2")
        ends("4^x - 5 \\cdot 2^x + 4 = 0", step = Step.RESULT, with = "x=0, x=2")
        ends("9^x - 3^{x + 1} = 54", step = Step.RESULT, with = "x=2")
        ends("\\log_2 x + \\log_2(x - 2) = 3", step = Step.RESULT, with = "x=4")
        ends("\\log_2 x + \\log_2(x - 2) = 3", step = Step.THROWN_OUT, with = "x=-2")
        ends("\\ln^2 x - 3\\ln x + 2 = 0", step = Step.RESULT, with = "x=e, x=e^{2}")
        ends("\\ln x - \\ln(x + 1) = 0", step = Step.NO_SOLUTION, with = "0=1")
        ends("x^4 - 5x^2 + 6 = 0", step = Step.RESULT, with = "x=-\\sqrt{3}, x=-\\sqrt{2}, x=\\sqrt{2}, x=\\sqrt{3}")
        ends("x^4 + x^2 + 1 = 0", step = Step.NO_SOLUTION, with = "x\\in\\emptyset")
    }

    @Test fun sinesHaveAllTheirSolutions() {
        turns("\\sin x = \\frac{1}{2}", "x=\\frac{\\pi}{6}+2\\pi k, x=\\frac{5\\pi}{6}+2\\pi k")
        turns("\\cos x = 0", "x=\\frac{\\pi}{2}+\\pi k")
        turns("\\tan x = 1", "x=\\frac{\\pi}{4}+\\pi k")
        turns("\\sin(2x) = 1", "x=\\frac{\\pi}{4}+\\pi k")
        turns("\\cos(3x + \\frac{\\pi}{4}) = \\frac{1}{2}", "x=-\\frac{7\\pi}{36}+\\frac{2\\pi k}{3}, x=\\frac{\\pi}{36}+\\frac{2\\pi k}{3}")
        turns("2\\cos^2 x - \\cos x - 1 = 0", "x=-\\frac{2\\pi}{3}+2\\pi k, x=2\\pi k, x=\\frac{2\\pi}{3}+2\\pi k")
        turns("2\\sin^2 x + 3\\cos x - 3 = 0", "x=-\\frac{\\pi}{3}+2\\pi k, x=2\\pi k, x=\\frac{\\pi}{3}+2\\pi k")
        turns("\\sin 2x = \\sin x", "x=-\\frac{\\pi}{3}+2\\pi k, x=\\pi k, x=\\frac{\\pi}{3}+2\\pi k")
        turns("\\sin x - \\sqrt{3}\\cos x = 0", "x=\\frac{\\pi}{3}+\\pi k")
        turns("\\sin x + \\cos x = 1", "x=2\\pi k, x=\\frac{\\pi}{2}+2\\pi k")
        ends("\\cos x = 0.3", step = Step.ABOUT, with = "x\\approx-1.2661+2\\pi k, x\\approx1.2661+2\\pi k")
        solves("\\sin x = 2", to = "NO_SOLUTION: x\\in\\emptyset")
        solves("\\sin x = x", to = "BY_TRYING: x=0")
    }

    @Test fun solutionsWithTurnsAreChecked() {
        val equation = "\\sin x = \\frac{1}{2}"
        assertEquals(listOf("START", "RIGHT"), checked(equation, "x = \\frac{\\pi}{6} + 2k\\pi, x = \\frac{5\\pi}{6} + 2k\\pi"))
        assertEquals(listOf("START", "RIGHT", "RIGHT"), checked(equation, "x_1 = \\frac{\\pi}{6} + 2k\\pi", "x_2 = \\frac{5\\pi}{6} + 2k\\pi"))
        assertEquals(listOf("START", "WRONG"), checked(equation, "x = \\frac{\\pi}{3} + 2k\\pi"))
        assertEquals("WRONG", checked(equation, "x = \\frac{\\pi}{6} + k\\pi").last())
        assertTrue(checked(equation, "x = \\frac{\\pi}{6} + 2k\\pi").last().startsWith("LOST x\\approx"))
        assertEquals("RIGHT", checked("\\cos x = 0", "x = \\frac{\\pi}{2} + k\\pi").last())
        assertEquals("RIGHT", checked("\\sin(2x) = 0", "2x = k\\pi", "x = \\frac{k\\pi}{2}").last())
        assertEquals("RIGHT", checked("\\cos x = 0.3", "x = 1.27 + 2k\\pi, x = -1.27 + 2k\\pi").last())
        // A k that is no counter.
        assertTrue("RIGHT" !in checked("x + 1 = 3", "x = 2 + k").last())
    }

    @Test fun inDegreesTheTurnsAreDegreesToo() {
        fun last(latex: String) = ReadWorking(MathReading(latex), degrees).help().solution()!!.last().let { "${it.step}: ${MathPrinter.latex(it.line)}" }
        assertEquals("PERIODIC: x=30^{\\circ}+360^{\\circ}k, x=150^{\\circ}+360^{\\circ}k", last("\\sin x = \\frac{1}{2}"))
        assertEquals("PERIODIC: x=45^{\\circ}+180^{\\circ}k", last("\\tan x = 1"))
        assertEquals(Verdict.RIGHT, ReadWorking(MathReading("\\tan x = 1 \\\\ x = 45^{\\circ} + k \\cdot 180^{\\circ}"), degrees).checks.last().verdict)
        assertEquals(Verdict.WRONG, ReadWorking(MathReading("\\tan x = 1 \\\\ x = 45^{\\circ} + k \\cdot 90^{\\circ}"), degrees).checks.last().verdict)
    }

    @Test fun exactValues() {
        solves("\\sqrt{72}", to = "RESULT: =6\\sqrt{2}\nABOUT: \\approx8.4853")
        solves("\\sqrt{12} + \\sqrt{27}", to = "RESULT: =5\\sqrt{3}\nABOUT: \\approx8.6603")
        solves("\\sqrt{2} \\cdot \\sqrt{3}", to = "RESULT: =\\sqrt{6}\nABOUT: \\approx2.4495")
        solves("\\frac{1}{\\sqrt{2}}", to = "RESULT: =\\frac{\\sqrt{2}}{2}\nABOUT: \\approx0.7071")
        solves("\\frac{1}{\\sqrt{3} - 1}", to = "TIMES_OTHER_SIGN: =\\frac{\\sqrt{3}+1}{(\\sqrt{3}-1)(\\sqrt{3}+1)}\nRESULT: =\\frac{\\sqrt{3}+1}{2}\nABOUT: \\approx1.366")
        solves("\\sin\\frac{\\pi}{3}", to = "RESULT: =\\frac{\\sqrt{3}}{2}\nABOUT: \\approx0.866")
        solves("\\sqrt{2}", to = "ABOUT: \\approx1.4142")
    }

    @Test fun severalLetters() {
        solves("(a + b)^2", to = "SIMPLIFY: =a^{2}+2a b+b^{2}")
        solves("2ab + 3ab", to = "SIMPLIFY: =5a b")
        solves("a^2 - b^2", to = "FACTOR: =(a+b)(a-b)")
        solves("a^3 - b^3", to = "FACTOR: =(a-b)(a^{2}+a b+b^{2})")
        solves("4a^2 - 12ab + 9b^2", to = "FACTOR: =(2a-3b)^{2}")
        solves("\\frac{a^2 - b^2}{a - b}", to = "NOT_ALLOWED: a-b\\ne0\nCANCEL: =a+b")
        solves("\\frac{x^2 - y^2}{xy + y^2}", to = "NOT_ALLOWED: y\\ne0, x+y\\ne0\nCANCEL: =\\frac{x-y}{y}")
        solves("\\frac{x^2 y}{x y^2}", to = "NOT_ALLOWED: x\\ne0, y\\ne0\nCANCEL: =\\frac{x}{y}")
        solves("\\frac{a}{b} + \\frac{c}{d}", to = "NOT_ALLOWED: b\\ne0, d\\ne0\nSIMPLIFY: =\\frac{a d+c b}{b d}")
        solves("\\sin^2 x + \\cos^2 x", to = "SIMPLIFY: =1")
        solves("\\frac{x^3 + 2x^2 - 5}{x + 1}", to = "NOT_ALLOWED: x\\ne-1\nDIVIDE_OUT: =x^{2}+x-1-\\frac{4}{x+1}")
    }

    @Test fun equationsAndFormulasWithLetters() {
        solves("ax + b = 0", to = "COLLECT: a x=-b\nNOT_ALLOWED: a\\ne0\nRESULT: x=-\\frac{b}{a}")
        solves("x^2 + bx + c = 0", to = "DISCRIMINANT: D=b^{2}-4c\nFORMULA: x=\\frac{-b\\pm\\sqrt{b^{2}-4c}}{2}")
        solves("x^2 - a^2 = 0", to = "COLLECT: x^{2}=a^{2}\nRESULT: x=\\pm a")
        solves("S = \\pi r^2", to = "REARRANGE: r=\\sqrt{\\frac{S}{\\pi}}")
        solves("E = \\frac{1}{2}mv^2", to = "REARRANGE: m=\\frac{2E}{v^{2}}\nREARRANGE: v=\\sqrt{\\frac{2E}{m}}")
        solves("\\frac{1}{f} = \\frac{1}{a} + \\frac{1}{b}", to = "REARRANGE: a=\\frac{f b}{b-f}\nREARRANGE: b=\\frac{f a}{a-f}\nREARRANGE: f=\\frac{a b}{b+a}")
        assertNull(solve("x + y = 3"))
    }

    @Test fun twoUnknownsWithACurve() {
        fun pairs(vararg latex: String) = solve(*latex)!!.takeLastWhile { it.step == Step.RESULT }.map { MathPrinter.latex(it.line) }.filter { "y" in it }
        assertEquals(listOf("x=-1, y=1", "x=2, y=4"), pairs("y = x^2", "y = x + 2"))
        assertEquals(listOf("x=3, y=4", "x=4, y=3"), pairs("x^2 + y^2 = 25", "x + y = 7"))
        assertEquals(listOf("x=2, y=3", "x=3, y=2"), pairs("xy = 6", "x + y = 5"))
        assertEquals(listOf("x=-1, y=1", "x=1, y=1"), pairs("x^2 - y = 0", "x^2 + y^2 = 2"))
        // Nothing is lost where the letter that would be divided by is 0.
        assertNull(solve("xy = x", "x^2 + y^2 = 5"))
        assertNull(solve("xy - x - y + 1 = 0", "x^2 + y^2 = 5"))
        ends("xy = 4", "x + y = 1", step = Step.NO_SOLUTION, with = "x\\in\\emptyset")
    }

    @Test fun wholeNumbers() {
        solves("360", to = "PRIME_FACTORS: =2^{3}\\cdot3^{2}\\cdot5")
        solves("7", to = "RESULT: =7")
        solves("\\gcd(84, 36)", to = "PRIME_FACTORS: 84=2^{2}\\cdot3\\cdot7, 36=2^{2}\\cdot3^{2}\nCOMMON_PRIMES: =2^{2}\\cdot3\nRESULT: =12")
    }

    @Test fun whatAFunctionLooksLike() {
        solves("f(x) = x^3 - 3x", to = "ZEROS: x=-\\sqrt{3}, x=0, x=\\sqrt{3}\nDERIVE: f'(x)=3x^{2}-3\nSTATIONARY: x=-1, x=1\nMAXIMUM: f(-1)=2\nMINIMUM: f(1)=-2\nDERIVE: f''(x)=6x\nINFLECTION: f(0)=0")
        solves("f(x) = \\frac{x^2 + 1}{x}", to = "NOT_ALLOWED: x\\ne0\nZEROS: x\\in\\emptyset\nDERIVE: f'(x)=\\frac{(x+1)(x-1)}{x^{2}}\nSTATIONARY: x=-1, x=1\nMAXIMUM: f(-1)=-2\nMINIMUM: f(1)=2\nDERIVE: f''(x)=\\frac{2}{x^{3}}")
        // Flat there, and no turning.
        solves("f(x) = x^3", to = "ZEROS: x=0\nDERIVE: f'(x)=3x^{2}\nSTATIONARY: x=0\nDERIVE: f''(x)=6x\nINFLECTION: f(0)=0")
        solves("f(x) = x^4", to = "ZEROS: x=0\nDERIVE: f'(x)=4x^{3}\nSTATIONARY: x=0\nMINIMUM: f(0)=0\nDERIVE: f''(x)=12x^{2}")
    }

    /** Whatever comes out, the checker must not find anything wrong or missing in it. */
    @Test fun everyWayStandsUpToTheChecker() {
        val random = Random(21)
        fun n(to: Int = 6) = random.nextInt(1, to + 1)
        fun sign() = if (random.nextBoolean()) "+" else "-"
        fun wave() = listOf("\\sin", "\\cos", "\\tan").random(random)
        fun angle() = listOf("x", "(2x)", "(3x)", "(x ${sign()} \\frac{\\pi}{${n()}})", "(2x ${sign()} \\frac{\\pi}{${n(4)}})").random(random)
        val kinds = listOf(
            { "|${n()}x ${sign()} ${n()}| = ${n(9)}" }, { "|${n()}x ${sign()} ${n()}| = ${n()}x ${sign()} ${n()}" }, { "|x ${sign()} ${n()}| = |${n()}x ${sign()} ${n()}|" },
            { "|${n()}x ${sign()} ${n()}| ${listOf("<", ">", "\\le", "\\ge").random(random)} ${n(9)}" },
            { "${n(4) + 1}^{x ${sign()} ${n()}} = ${n(4) + 1}^{${n(3)}x}" }, { (n() to n()).let { (a, b) -> "e^{2x} - ${a + b}e^x + ${a * b} = 0" } }, { "\\ln x + \\ln(x + ${n()}) = \\ln ${n(9) + 1}" },
            { "x^4 - ${n(9)}x^2 + ${n()} = 0" },
            { "${wave()} ${angle()} = ${listOf("\\frac{1}{2}", "0", "1", "-1", "-\\frac{\\sqrt{3}}{2}", "\\frac{\\sqrt{2}}{2}", "\\sqrt{3}", "0.${n(9)}").random(random)}" },
            { "${n()}\\sin x ${sign()} ${n()}\\cos x = ${listOf("0", "1", "${n()}").random(random)}" }, { wave().let { "${n(3)}$it^2 x ${sign()} ${n()}$it x ${sign()} ${n(3)} = 0" } }, { "\\sin 2x = ${n(3)}${listOf("\\sin", "\\cos").random(random)} x" },
        )
        val fine = setOf(Verdict.START, Verdict.RIGHT)
        var many = 0
        for (kind in kinds) repeat(25) {
            val latex = kind()
            val steps = solve(latex) ?: return@repeat
            many++
            // In between, the new letter is another unknown, and what is thrown out is no solution.
            val said = listOf(steps.first(), steps.last { it.step != Step.ABOUT && it.step != Step.THROWN_OUT })
            val check = WorkingChecker().check(said.map { parsed(MathPrinter.latex(it.line)) })
            assertTrue(check.all { it.verdict in fine } || steps.last().step == Step.NO_SOLUTION && check.last().verdict == Verdict.UNCLEAR || steps.last().step == Step.BY_TRYING, "$latex: ${check.map { it.verdict }}\n${written(steps)}")
        }
        assertTrue(many >= 280, "$many")
    }

    /** Letters and values: the last line is worth what the first one is. */
    @Test fun everyTermIsWorthTheSame() {
        val random = Random(5)
        fun n(to: Int = 9) = random.nextInt(1, to + 1)
        fun sign() = if (random.nextBoolean()) "+" else "-"
        val kinds = listOf(
            { "\\sqrt{${n(200)}} ${sign()} \\sqrt{${n(200)}}" }, { "\\frac{${n()} ${sign()} \\sqrt{${n(20)}}}{${n()} + \\sqrt{${n(20)}}}" }, { "\\frac{${n()}}{\\sqrt{${n(50)}}}" },
            { "(${n()}a ${sign()} ${n()}b)^${n(3)} ${sign()} ${n()}ab" }, { "${n()}a^2 ${sign()} ${n()}ab ${sign()} ${n()}b^2" }, { "\\frac{${n()}a}{b} ${sign()} \\frac{${n()}b}{a}" }, { "\\frac{a^2 ${sign()} ${n(3)}ab}{${n()}a}" },
            { "\\frac{x^3 ${sign()} ${n()}x ${sign()} ${n()}}{x ${sign()} ${n()}}" },
        )
        var many = 0
        for (kind in kinds) repeat(25) {
            val latex = kind()
            val steps = solve(latex) ?: return@repeat
            val meaning = Meaning.fit(steps[0].line)
            for (step in steps.drop(1)) if (step.step != Step.NOT_ALLOWED && step.step != Step.ABOUT) {
                many++
                val is_ = (Statement.of(MathSolver.relation(steps[0].line, com.example.noteapp.core.math.MathExpr.Relation.Sign.EQUAL, (step.line as com.example.noteapp.core.math.MathExpr.Relation).links.last().body), meaning) as Statement.Compare)
                assertEquals(Equality.ALWAYS, Comparison.equality(is_.first!!, is_.links[0].second), "$latex: ${written(steps)}")
            }
        }
        assertNotNull(many.takeIf { it > 150 }, "$many")
    }
}
