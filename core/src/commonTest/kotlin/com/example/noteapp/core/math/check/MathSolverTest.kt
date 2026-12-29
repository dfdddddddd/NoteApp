package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathLayout
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPrinter
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MathSolverTest {
    private fun parsed(latex: String) = MathParser().parse(latex).orNull() ?: error(latex)
    private fun solved(vararg latex: String) = MathSolver.solve(latex.map(::parsed))?.joinToString("\n") { "${it.step}${it.by?.let { by -> " by ${MathPrinter.latex(by)}" }.orEmpty()}: ${MathPrinter.latex(it.line)}" }
    private fun solves(vararg latex: String, to: String) = assertEquals(to.trimIndent(), solved(*latex)?.substringAfter("\n"), latex.joinToString())

    @Test fun linearEquations() {
        solves("2x + 3 = 11", to = "COLLECT: 2x=8\nDIVIDE by 2: x=4")
        solves("3(x - 2) = 2x + 1", to = "SIMPLIFY: 3x-6=2x+1\nCOLLECT: x=7\nRESULT: x=7")
        solves("\\frac{x}{2} + \\frac{x}{3} = 5", to = "SIMPLIFY: \\frac{5}{6}x=5\nMULTIPLY by 6: 5x=30\nDIVIDE by 5: x=6")
        solves("0.5x = 1.25", to = "DIVIDE by 0.5: x=2.5")
        solves("x + 1 = x + 6", to = "NO_SOLUTION: 0=5")
        solves("2(x + 1) = 2x + 2", to = "SIMPLIFY: 2x+2=2x+2\nALWAYS: 0=0")
    }

    @Test fun quadraticAndHigher() {
        solves("x^2 - 5x + 6 = 0", to = "DISCRIMINANT: D=(-5)^{2}-4\\cdot1\\cdot6=1\nFORMULA: x=\\frac{5\\pm\\sqrt{1}}{2}\nRESULT: x=2, x=3")
        solves("x^2 = 2x + 1", to = "TO_ZERO: x^{2}-2x-1=0\nDISCRIMINANT: D=(-2)^{2}-4\\cdot1\\cdot(-1)=8\nFORMULA: x=\\frac{2\\pm\\sqrt{8}}{2}\nRESULT: x=1-\\sqrt{2}, x=1+\\sqrt{2}\nABOUT: x\\approx-0.4142, x\\approx2.4142")
        solves("x^2 = 5x", to = "TO_ZERO: x^{2}-5x=0\nFACTOR: x(x-5)=0\nRESULT: x=0, x=5")
        solves("4x^2 = 3", to = "TO_ZERO: 4x^{2}-3=0\nCOLLECT: x^{2}=\\frac{3}{4}\nRESULT: x=-\\frac{\\sqrt{3}}{2}, x=\\frac{\\sqrt{3}}{2}\nABOUT: x\\approx-0.866, x\\approx0.866")
        solves("x^2 + x + 1 = 0", to = "DISCRIMINANT: D=1^{2}-4\\cdot1\\cdot1=-3\nNO_SOLUTION: x\\in\\emptyset")
        solves("x^3 = 4x", to = "TO_ZERO: x^{3}-4x=0\nFACTOR: x(x+2)(x-2)=0\nRESULT: x=-2, x=0, x=2")
        solves("x^3 + x = 1", to = "TO_ZERO: x^{3}+x-1=0\nABOUT: x\\approx0.6823")
    }

    @Test fun fractionsRootsAndLogarithms() {
        solves("\\frac{x^2 - 4}{x - 2} = 4", to = "NOT_ALLOWED: x\\ne2\nSIMPLIFY: x+2=4\nCOLLECT: x=2\nRESULT: x=2\nTHROWN_OUT: x=2\nNO_SOLUTION: x\\in\\emptyset")
        solves("\\frac{6}{x} = x - 1", to = "NOT_ALLOWED: x\\ne0\nMULTIPLY by x: 6=x^{2}-x\nTO_ZERO: -x^{2}+x+6=0\nDIVIDE by -1: x^{2}-x-6=0\nDISCRIMINANT: D=(-1)^{2}-4\\cdot1\\cdot(-6)=25\nFORMULA: x=\\frac{1\\pm\\sqrt{25}}{2}\nRESULT: x=-2, x=3")
        solves("\\sqrt{x + 2} = x", to = "RAISE by 2: x+2=x^{2}\nTO_ZERO: -x^{2}+x+2=0\nDIVIDE by -1: x^{2}-x-2=0\nDISCRIMINANT: D=(-1)^{2}-4\\cdot1\\cdot(-2)=9\nFORMULA: x=\\frac{1\\pm\\sqrt{9}}{2}\nRESULT: x=-1, x=2\nTHROWN_OUT: x=-1\nRESULT: x=2")
        solves("2^{3x} = 64", to = "LOGARITHM: 3x=\\log_{2}64\nSIMPLIFY: 3x=6\nDIVIDE by 3: x=2")
        solves("e^{2x + 1} = 5", to = "LOGARITHM: 2x+1=\\ln5\nCOLLECT: x=\\frac{\\ln5-1}{2}\nABOUT: x\\approx0.3047")
        solves("\\ln x = 2", to = "EXPONENTIAL: x=e^{2}\nABOUT: x\\approx7.3891")
        solves("\\cos x = x", to = "BY_TRYING: x\\approx0.7391")
    }

    @Test fun whatStandsBesideAPowerOrALogarithmGoesFirst() {
        solves("e^{x + 2} - 3 = 0", to = "COLLECT: e^{x+2}=3\nLOGARITHM: x+2=\\ln3\nCOLLECT: x=\\ln3-2\nABOUT: x\\approx-0.9014")
        solves("5 - 2e^{3x} = 1", to = "COLLECT: 2e^{3x}=4\nDIVIDE by 2: e^{3x}=2\nLOGARITHM: 3x=\\ln2\nCOLLECT: x=\\frac{\\ln2}{3}\nABOUT: x\\approx0.231")
        solves("4 = \\frac{e^x}{2} + 1", to = "COLLECT: \\frac{e^{x}}{2}=3\nMULTIPLY by 2: e^{x}=6\nLOGARITHM: x=\\ln6\nABOUT: x\\approx1.7918")
        solves("2 \\cdot 3^x - 1 = 17", to = "COLLECT: 2\\cdot3^{x}=18\nDIVIDE by 2: 3^{x}=9\nLOGARITHM: x=\\log_{3}9\nSIMPLIFY: x=2\nRESULT: x=2")
        solves("3\\ln x - 6 = 0", to = "COLLECT: 3\\ln x=6\nDIVIDE by 3: \\ln x=2\nEXPONENTIAL: x=e^{2}\nABOUT: x\\approx7.3891")
        solves("\\sqrt{x + 1} + 1 = x", to = "COLLECT: \\sqrt{x+1}=x-1\nRAISE by 2: x+1=(x-1)^{2}\nSIMPLIFY: x+1=x^{2}-2x+1\nTO_ZERO: -x^{2}+3x=0\nDIVIDE by -1: x^{2}-3x=0\nFACTOR: x(x-3)=0\nRESULT: x=0, x=3\nTHROWN_OUT: x=0\nRESULT: x=3")
        solves("e^x + 3 = 0", to = "COLLECT: e^{x}=-3\nNO_SOLUTION: x\\in\\emptyset")
        solves("e^x - \\ln 2 = 0", to = "COLLECT: e^{x}=\\ln2\nLOGARITHM: x=\\ln(\\ln2)\nABOUT: x\\approx-0.3665")
        // Two of them do not come apart like that, and nothing is left behind of having tried.
        solves("e^{2x} - e^x = 2", to = "SUBSTITUTE_FOR: t=e^{x}\nSIMPLIFY: t^{2}-t-2=0\nDISCRIMINANT: D=(-1)^{2}-4\\cdot1\\cdot(-2)=9\nFORMULA: t=\\frac{1\\pm\\sqrt{9}}{2}\nRESULT: t=-1, t=2\nSUBSTITUTE_BACK: e^{x}=-1, e^{x}=2\nRESULT: x=\\ln2\nABOUT: x\\approx0.6931")
        solves("\\cos x - x = 0", to = "BY_TRYING: x\\approx0.7391")
    }

    @Test fun inequalities() {
        solves("-2x > 6", to = "DIVIDE_AND_TURN by -2: x<-3")
        solves("x^2 < 4", to = "TO_ZERO: x^{2}-4<0\nFACTOR: (x+2)(x-2)<0\nRESULT: -2<x<2")
        solves("x^2 \\ge 4", to = "TO_ZERO: x^{2}-4\\ge0\nFACTOR: (x+2)(x-2)\\ge0\nRESULT: x\\le-2, x\\ge2")
        solves("\\frac{1}{x} > 0", to = "NOT_ALLOWED: x\\ne0\nRESULT: x>0")
        solves("x^2 + 1 > 0", to = "ALWAYS: x\\in\\mathbb{R}")
        solves("x^2 \\le 0", to = "FACTOR: x^{2}\\le0\nRESULT: x=0".substringAfter("\n"))
    }

    @Test fun inequalitiesWithPowersLogarithmsAndRoots() {
        solves("e^{x + 2} - 3 \\ge 5", to = "COLLECT: e^{x+2}\\ge8\nLOGARITHM: x+2\\ge\\ln8\nCOLLECT: x\\ge\\ln8-2\nABOUT: x\\ge0.0794")
        // The unknown below 0, on the right side, and a base below 1: each turns the sign.
        solves("5 - 2e^{3x} > 1", to = "COLLECT: 2e^{3x}<4\nDIVIDE by 2: e^{3x}<2\nLOGARITHM: 3x<\\ln2\nDIVIDE by 3: x<\\frac{\\ln2}{3}\nABOUT: x<0.231")
        solves("-2e^x \\ge -8", to = "COLLECT: 2e^{x}\\le8\nDIVIDE by 2: e^{x}\\le4\nLOGARITHM: x\\le\\ln4\nABOUT: x\\le1.3863")
        solves("5 > e^{-2x + 1}", to = "LOGARITHM: -2x+1<\\ln5\nCOLLECT: -2x<\\ln5-1\nDIVIDE_AND_TURN by -2: x>-\\frac{\\ln5-1}{2}\nABOUT: x>-0.3047")
        solves("(\\frac{1}{2})^x < 8", to = "LOGARITHM_AND_TURN: x>\\log_{\\frac{1}{2}}8\nSIMPLIFY: x>-3")
        solves("(1 - \\sqrt{2})e^x > -5", to = "DIVIDE_AND_TURN by 1-\\sqrt{2}: e^{x}<-\\frac{5}{1-\\sqrt{2}}\nLOGARITHM: x<\\ln(-\\frac{5}{1-\\sqrt{2}})\nABOUT: x<2.4908")
        solves("e^x > -3", to = "ALWAYS: x\\in\\mathbb{R}")
        solves("e^x < -3", to = "NO_SOLUTION: x\\in\\emptyset")
        solves("2^{x^2} \\le 16", to = "LOGARITHM: x^{2}\\le\\log_{2}16\nSIMPLIFY: x^{2}\\le4\nTO_ZERO: x^{2}-4\\le0\nFACTOR: (x+2)(x-2)\\le0\nRESULT: -2\\le x\\le2")
        solves("\\ln x \\le 2", to = "DOMAIN: x>0\nEXPONENTIAL: x\\le e^{2}\nRESULT: 0<x\\le e^{2}\nABOUT: 0<x\\le7.3891")
        solves("\\sqrt{x + 1} < 3", to = "DOMAIN: x\\ge-1\nRAISE by 2: x+1<9\nCOLLECT: x<8\nRESULT: -1\\le x<8")
        solves("\\sqrt{x + 1} > -1", to = "DOMAIN: x\\ge-1\nRESULT: x\\ge-1")
        solves("\\sqrt{x + 2} > x", to = "DOMAIN: x\\ge-2\nSAME_AT: x=2\nRESULT: -2\\le x<2")
        solves("e^{2x} - e^x > 2", to = "BY_TRYING: x>0.6931")
        solves("x e^x > 0", to = "BY_TRYING: x>0")
        solves("x^2 < 2", to = "TO_ZERO: x^{2}-2<0\nRESULT: -\\sqrt{2}<x<\\sqrt{2}\nABOUT: -1.4142<x<1.4142")
        solves("x^3 + x > 1", to = "TO_ZERO: x^{3}+x-1>0\nABOUT: x>0.6823")
        solves("\\sin x > 0.5", to = "SAME_AT: x=\\frac{\\pi}{6}+2\\pi k, x=\\frac{5\\pi}{6}+2\\pi k\nPERIODIC: \\frac{\\pi}{6}+2\\pi k<x<\\frac{5\\pi}{6}+2\\pi k")
        assertNull(solved("\\sin x > \\frac{x}{4}"))
    }

    @Test fun whatTheUnknownMustNotBe() {
        solves("x \\ne 5", "e^{x + 2} - 3 \\ge 5", to = "COLLECT: e^{x+2}\\ge8\nLOGARITHM: x+2\\ge\\ln8\nCOLLECT: x\\ge\\ln8-2\nRESULT: \\ln8-2\\le x<5, x>5\nABOUT: 0.0794\\le x<5, x>5")
        solves("e^{x + 2} - 3 \\ge 5", "x \\ne 0", to = "COLLECT: e^{x+2}\\ge8\nLOGARITHM: x+2\\ge\\ln8\nCOLLECT: x\\ge\\ln8-2\nABOUT: x\\ge0.0794")
        solves("x \\ne 5", "x^2 = 25", to = "TO_ZERO: x^{2}-25=0\nCOLLECT: x^{2}=25\nRESULT: x=-5, x=5\nTHROWN_OUT: x=5\nRESULT: x=-5")
        solves("x > 0", "x \\ne 2", "x^2 < 9", to = "TO_ZERO: x^{2}-9<0\nFACTOR: (x+3)(x-3)<0\nRESULT: 0<x<2, 2<x<3")
        solves("x \\ne 1", "x^3 - x = 0", to = "FACTOR: x(x+1)(x-1)=0\nRESULT: x=-1, x=0")
        solves("x \\ne 1", "x + 1 = x + 1", to = "RESULT: x<1, x>1")
        assertNull(solved("x \\ne 1"))
        assertNull(solved("x \\ne 1", "x \\ne 2"))
    }

    /** What stands in the answer is so, and what does not is not: tried out number by number. */
    @Test fun theAnswerToAnInequalityIsSoWhereItSays() {
        val random = Random(8)
        fun number(to: Int = 9) = random.nextInt(1, to + 1)
        val signs = listOf("<", ">", "\\le", "\\ge")
        var solved = 0
        for (i in 0 until 300) {
            val sign = signs[random.nextInt(4)]
            val (a, b, c) = Triple(number(4) * (if (random.nextBoolean()) 1 else -1), number() - 5, number(20) - 6)
            val inside = "${a}x ${if (b < 0) "-" else "+"} ${kotlin.math.abs(b)}"
            val hard = when (i % 6) { 0 -> "e^{$inside}"; 1 -> "\\ln($inside)"; 2 -> "\\sqrt{$inside}"; 3 -> "0.5^{$inside}"; 4 -> "3^{$inside}"; else -> "\\log($inside)" }
            val left = when (random.nextInt(3)) { 0 -> hard; 1 -> "${number()} - ${number(4)} \\cdot $hard"; else -> "\\frac{$hard}{${number(4)}} + ${number()}" }
            val latex = if (random.nextBoolean()) "$left $sign $c" else "$c $sign $left"
            val lines = if (random.nextInt(3) == 0) listOf("x \\ne ${number() - 4}", latex) else listOf(latex)
            val steps = MathSolver.solve(lines.map(::parsed)) ?: continue
            solved++
            val asked = lines.map { Statement.of(parsed(it)) }
            val end = steps.last { it.step != Step.ABOUT }
            val found = Statement.of(end.line)
            for (at in -60..60) {
                val x = mapOf("x" to Measured(at * 0.25 + 0.0, 1e-16))
                fun holds(it: Statement) = try { it.holds(x) } catch (_: OutOfReach) { null }
                // Too near to being equal to be told in numbers.
                if (asked.last().let { it as Statement.Compare }.difference.at(x).let { it.isThere && kotlin.math.abs(it.value) < 1e-9 }) continue
                val isAsked = asked.map(::holds).let { all -> if (null in all) null else all.all { it == true } } ?: continue
                val isFound = when (end.step) { Step.ALWAYS -> true; Step.NO_SOLUTION -> false; else -> holds(found) }
                assertEquals(isAsked, isFound, "$lines at ${at * 0.25}: ${solved(*lines.toTypedArray())}")
            }
        }
        assertTrue(solved >= 290, "$solved solved")
    }

    @Test fun numbersAndTerms() {
        solves("\\frac{1}{2} + \\frac{1}{3}", to = "RESULT: =\\frac{5}{6}\nABOUT: \\approx0.8333")
        solves("3 + 4 \\cdot 2", to = "RESULT: =11")
        solves("0.1 + 0.2", to = "RESULT: =0.3")
        solves("\\sqrt{2}", to = "ABOUT: \\approx1.4142")
        solves("(x + 2)^2 - 4", to = "SIMPLIFY: =x^{2}+4x\nFACTOR: =x(x+4)")
        solves("\\frac{x^2 - 1}{x - 1}", to = "NOT_ALLOWED: x\\ne1\nSIMPLIFY: =x+1")
    }

    @Test fun systems() {
        solves("x + y = 5", "x - y = 1", to = "ELIMINATE by y: x=3\nSUBSTITUTE by x: y=2\nRESULT: x=3, y=2")
        solves("\\begin{cases}2x + 3y = 12\\\\x = y + 1\\end{cases}", to = "SIMPLIFY: \\begin{cases}2x+3y=12\\\\x-y=1\\end{cases}\nELIMINATE by y: x=3\nSUBSTITUTE by x: y=2\nRESULT: x=3, y=2")
    }

    @Test fun whatItCannotDo() {
        for (it in listOf("\\int e^{x^2} \\mathrm{d}x", "x + y = 3", "\\sin 30", "f'(x) = 2", "x \\in \\mathbb{N}")) assertNull(solved(it), it)
    }

    /** Whatever is solved, the one that checks has nothing against any of its lines. */
    @Test fun everySolutionStandsUpToTheChecker() {
        val random = Random(4)
        fun number(to: Int = 9) = random.nextInt(1, to + 1)
        fun sign() = if (random.nextBoolean()) "+" else "-"
        fun linear() = if (random.nextInt(4) == 0) "${number()}(x ${sign()} ${number()})" else "${number()}x ${sign()} ${number()}"
        val made = List(400) { i ->
            when (i % 8) {
                0 -> "${linear()} = ${linear()}"
                1 -> "\\frac{${linear()}}{${number()}} ${sign()} \\frac{x}{${number()}} = ${number()}"
                2 -> "${number()}x^2 ${sign()} ${number(20)}x ${sign()} ${number(20)} = 0"
                3 -> "(x ${sign()} ${number()})(x ${sign()} ${number()}) = ${number(20)}"
                4 -> "\\frac{${number()}}{x ${sign()} ${number()}} = \\frac{${number()}}{${linear()}}"
                5 -> "\\sqrt{${linear()}} = x ${sign()} ${number()}"
                6 -> "${number()}x ${sign()} 0.${number()} = ${number()}.${number()}"
                else -> "x^3 ${sign()} ${number()}x = ${number()}x^2"
            }
        }
        var solved = 0
        for (latex in made) {
            val steps = MathSolver.solve(parsed(latex)) ?: continue
            solved++
            val lines = steps.filter { it.step != Step.NOT_ALLOWED && it.step != Step.THROWN_OUT }
            val checks = WorkingChecker().check(lines.map { parsed(MathPrinter.latex(it.line)) })
            for ((line, check) in lines.zip(checks)) {
                // A root and a square neither of which has a solution: nothing to compare.
                val isNowhere = check.verdict == Verdict.UNCLEAR && "sqrt" in latex && steps.last().step == Step.NO_SOLUTION && steps.none { it.step == Step.THROWN_OUT }
                val isFine = isNowhere ||  check.verdict == Verdict.RIGHT || check.verdict == Verdict.EXTRA || check.verdict == Verdict.START && line === lines[0]
                assertTrue(isFine, "$latex: ${check.verdict} ${check.slip} at ${line.step} ${MathPrinter.latex(line.line)}")
            }
            assertEquals(Verdict.RIGHT, checks.last().verdict, latex)
        }
        assertTrue(solved >= 395, "$solved solved")
    }
}
