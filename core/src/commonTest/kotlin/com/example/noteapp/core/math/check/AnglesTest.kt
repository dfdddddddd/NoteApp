package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.ReadSign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnglesTest {
    private val degrees = Angles(AngleUnit.DEGREES, AngleUnit.DEGREES)
    private val radians = Angles(AngleUnit.RADIANS, AngleUnit.RADIANS)

    private fun read(latex: String, angles: Angles) = ReadWorking(MathReading(latex), angles)
    private fun verdicts(latex: String, angles: Angles = Angles()) = read(latex, angles).checks.map { it.verdict }
    private fun solved(latex: String, angles: Angles = Angles()) = read(latex, angles).help().solution()?.map { "${it.step}: ${MathPrinter.latex(it.line)}" }
    private fun isRight(latex: String, angles: Angles) = assertTrue(verdicts(latex, angles).let { it.last() == Verdict.RIGHT && Verdict.WRONG !in it }, "$latex: ${verdicts(latex, angles)}")
    private fun isWrong(latex: String, angles: Angles) = assertEquals(Verdict.WRONG, verdicts(latex, angles).last(), latex)

    @Test fun aPlainNumberIsWhatWasChosen() {
        assertEquals(listOf(Verdict.UNCLEAR), verdicts("\\sin 30 = \\frac{1}{2}"))
        isRight("\\sin 30 = \\frac{1}{2}", degrees)
        isWrong("\\sin 30 = \\frac{1}{2}", radians)
        isWrong("\\sin 30 = \\frac{1}{3}", degrees)
        assertNull(solved("\\sin 30 ="))
        assertEquals(listOf("GIVEN: \\sin30", "RESULT: =\\frac{1}{2}"), solved("\\sin 30 =", degrees))
        assertEquals(listOf("GIVEN: \\sin30", "ABOUT: \\approx-0.988"), solved("\\sin 30 =", radians))
    }

    @Test fun whatIsWrittenWithADegreeSignOrPiIsThatWhateverWasChosen() {
        for (angles in listOf(Angles(), degrees, radians)) {
            for (it in listOf("\\sin 30^{\\circ} = \\frac{1}{2}", "\\sin\\frac{\\pi}{6} = \\frac{1}{2}", "30^{\\circ} = \\frac{\\pi}{6}", "\\sin(\\pi - x) = \\sin x", "\\sin(90^{\\circ} - x) = \\cos x")) isRight(it, angles)
            isRight("\\int_0^{\\pi} \\sin x dx = 2", angles)
            assertTrue(Verdict.WRONG !in verdicts("\\omega = 2\\pi f \\\\ y = A\\sin \\omega t \\\\ y = A \\sin 2\\pi f t", angles))
        }
    }

    /** Each as it is in radians, and in degrees: what is said must be the same. */
    @Test fun aWorkingInDegreesIsJudgedAsTheSameInRadians() {
        val pairs = listOf(
            "\\cos x = \\frac{1}{2} \\\\ x = \\frac{\\pi}{3}" to "\\cos x = \\frac{1}{2} \\\\ x = 60^{\\circ}",
            "\\cos x = \\frac{1}{2} \\\\ x = \\frac{\\pi}{3} + 2k\\pi" to "\\cos x = \\frac{1}{2} \\\\ x = 60^{\\circ} + k \\cdot 360^{\\circ}",
            "\\sin x = 1 \\\\ x = \\frac{\\pi}{2}" to "\\sin x = 1 \\\\ x = 90",
            "\\sin x = 1 \\\\ x = \\frac{\\pi}{3}" to "\\sin x = 1 \\\\ x = 60",
            "\\sin(x + \\frac{\\pi}{6}) = 1 \\\\ x + \\frac{\\pi}{6} = \\frac{\\pi}{2} \\\\ x = \\frac{\\pi}{3}" to "\\sin(x + 30^{\\circ}) = 1 \\\\ x + 30^{\\circ} = 90^{\\circ} \\\\ x = 60^{\\circ}",
            "\\sin x = \\frac{1}{2} \\\\ x_1 = \\frac{\\pi}{6}, x_2 = \\frac{5\\pi}{6}" to "\\sin x = \\frac{1}{2} \\\\ x_1 = 30^{\\circ}, x_2 = 150^{\\circ}",
            "\\sin x = \\frac{1}{2} \\\\ K = \\{\\frac{\\pi}{6}; \\frac{5\\pi}{6}\\}" to "\\sin x = \\frac{1}{2} \\\\ K = \\{30^{\\circ}; 150^{\\circ}\\}",
            "\\tan \\alpha = \\frac{3}{4} \\\\ \\alpha = \\arctan \\frac{3}{4} \\\\ \\alpha \\approx 0.6435" to "\\tan \\alpha = \\frac{3}{4} \\\\ \\alpha = \\arctan \\frac{3}{4} \\\\ \\alpha \\approx 36.87^{\\circ}",
            "\\beta = \\frac{\\pi}{2} - \\alpha \\\\ \\sin \\beta = \\cos \\alpha" to "\\beta = 90^{\\circ} - \\alpha \\\\ \\sin \\beta = \\cos \\alpha",
            "\\sin 2x = 1 \\\\ 2x = \\frac{\\pi}{2} \\\\ x = \\frac{\\pi}{4}" to "\\sin 2x = 1 \\\\ 2x = 90^{\\circ} \\\\ x = 45^{\\circ}",
            "\\frac{a}{\\sin\\frac{\\pi}{6}} = \\frac{4}{\\sin\\frac{\\pi}{2}} \\\\ a = 2" to "\\frac{a}{\\sin 30} = \\frac{4}{\\sin 90} \\\\ a = 2",
            "\\frac{a}{\\sin\\frac{\\pi}{6}} = \\frac{4}{\\sin\\frac{\\pi}{2}} \\\\ a = 3" to "\\frac{a}{\\sin 30} = \\frac{4}{\\sin 90} \\\\ a = 3",
            "c^2 = a^2 + b^2 - 2ab \\cos\\frac{\\pi}{3} \\\\ c^2 = a^2 + b^2 - ab" to "c^2 = a^2 + b^2 - 2ab \\cos 60 \\\\ c^2 = a^2 + b^2 - ab",
            "\\arcsin\\frac{1}{2} = \\frac{\\pi}{6}" to "\\arcsin\\frac{1}{2} = 30^{\\circ}",
            "\\sin^{-1}\\frac{1}{2} = \\frac{\\pi}{4}" to "\\sin^{-1}\\frac{1}{2} = 45^{\\circ}",
        )
        for ((one, other) in pairs) assertEquals(verdicts(one), verdicts(other, degrees), other)
        // And the same answer may be given in either.
        isRight("\\arcsin\\frac{1}{2} = \\frac{\\pi}{6}", degrees)
        assertEquals(verdicts(pairs[0].first), verdicts(pairs[0].first, degrees))
    }

    /** beta stands in no sine, but it is an angle all the same. */
    @Test fun anAngleIsKnownByWhatItIsAddedTo() {
        val right = listOf(
            "\\sin \\alpha = \\frac{1}{2} \\\\ \\beta = 90^{\\circ} - \\alpha \\\\ \\alpha = 30^{\\circ} \\\\ \\beta = 60^{\\circ}",
            "\\beta = 90^{\\circ} - \\alpha \\\\ \\alpha = 30^{\\circ} \\\\ \\beta = 60^{\\circ} \\\\ \\sin \\alpha = \\frac{1}{2}",
            "\\alpha + \\beta + \\gamma = 180 \\\\ \\alpha = 30^{\\circ} \\\\ \\beta = 60^{\\circ} \\\\ \\gamma = 90^{\\circ} \\\\ \\sin \\alpha = \\frac{1}{2}",
            "\\sin \\alpha = \\frac{1}{2} \\\\ \\beta = 90 - 30 \\\\ \\beta = 60^{\\circ}",
        )
        for (it in right) assertTrue(Verdict.WRONG !in verdicts(it, degrees), "$it: ${verdicts(it, degrees)}")
        fun meant(latex: String) = read(latex, degrees).exprs.map { it?.let(MathPrinter::latex) }
        assertEquals(listOf<String?>("\\beta=90-\\alpha", "\\beta=60", "\\sin\\alpha^{\\circ}=\\frac{1}{2}"), meant("\\beta = 90^{\\circ} - \\alpha \\\\ \\beta = 60^{\\circ} \\\\ \\sin \\alpha = \\frac{1}{2}"))
        assertEquals("\\beta=60", meant("\\sin \\alpha = \\frac{1}{2} \\\\ \\beta = 90 - 30 \\\\ \\beta = 60^{\\circ}").last())
        // An area is none, though there is an angle and a pi in the working.
        assertEquals("S=\\pi r^{2}", meant("\\sin x = 1 \\\\ S = \\pi r^2").last())
    }

    @Test fun aSignReadWrongIsFoundWithTheAnglesInDegreesToo() {
        val latex = "\\sin 30 = \\frac{1}{3}"
        val tokens = MathLexer.tokens(latex)
        val last = tokens.indexOfLast { it.text == "3" }
        val reading = MathReading(latex, tokens.mapIndexed { i, _ -> ReadSign(if (i == last) 0.6f else 0.99f, if (i == last) listOf("2") else emptyList(), listOf("s$i")) })
        assertEquals("2", ReadWorking(reading, degrees).checked().single().misread?.instead)
    }

    /** So far out only some numbers are tried. */
    @Test fun aSolutionTheAppDidNotFindItselfIsNotCalledWrong() {
        assertEquals(listOf(Verdict.START, Verdict.LOST), verdicts("\\sin 5x = \\frac{1}{2} \\\\ x \\approx 100.636"))
        isWrong("\\sin 5x = \\frac{1}{2} \\\\ x \\approx 100.936", Angles())
    }

    @Test fun anAngleRoundedIsRightAsAnyOtherNumber() {
        for ((latex, angles) in listOf("\\alpha = 36.87^{\\circ}" to degrees, "\\alpha = 0.6435" to Angles())) assertEquals(listOf(Verdict.START, Verdict.LOST), verdicts("\\tan \\alpha = \\frac{3}{4} \\\\ $latex", angles))
        for ((latex, angles) in listOf("\\alpha = 36.97^{\\circ}" to degrees, "\\alpha = 0.6535" to Angles())) isWrong("\\tan \\alpha = \\frac{3}{4} \\\\ $latex", angles)
    }

    @Test fun answersAreGivenInDegreesAndShownAsTheyWereWritten() {
        assertEquals(listOf("GIVEN: \\sin x=\\frac{1}{2}", "PERIODIC: x=30^{\\circ}+360^{\\circ}k, x=150^{\\circ}+360^{\\circ}k"), solved("\\sin x = \\frac{1}{2}", degrees))
        assertEquals(listOf("GIVEN: \\arcsin\\frac{1}{2}", "RESULT: =30^{\\circ}"), solved("\\arcsin\\frac{1}{2} =", degrees))
        assertEquals("GIVEN: \\sin\\frac{\\pi}{6}", solved("\\sin\\frac{\\pi}{6} =", degrees)!!.first())
        assertEquals("a=2", read("\\frac{a}{\\sin 30} = \\frac{4}{\\sin 90} \\\\ a = 3", degrees).checks.last().instead?.let(MathPrinter::latex))
        assertTrue(read("\\cos x = \\frac{1}{2} \\\\ x = 60^{\\circ}", degrees).checks.last().solutions.all { "^{\\circ}" in MathPrinter.latex(it) })
    }

    @Test fun calculusHasItsOwnChoice() {
        val triangles = Angles(elsewhere = AngleUnit.DEGREES)
        isRight("(\\sin x)' = \\cos x", triangles)
        isRight("\\sin 30 = \\frac{1}{2}", triangles)
        isWrong("(\\sin x)' = \\cos x", degrees)
        isRight("(\\sin x)' = \\frac{\\pi}{180} \\cos x", degrees)
        isRight("\\int \\frac{1}{1 + x^2} dx = \\arctan x + C", degrees)
        isRight("\\int_0^{180} \\sin x dx = [-\\frac{180}{\\pi} \\cos x]_0^{180} = \\frac{360}{\\pi}", degrees)
        assertEquals(listOf("GIVEN: (\\sin x)'", "DERIVE: =\\cos x"), solved("(\\sin x)' =", triangles))
        assertEquals(
            listOf("GIVEN: (\\sin x)'", "IN_RADIANS: (\\sin\\frac{\\pi x}{180})'", "CHAIN_RULE: =\\cos\\frac{\\pi x}{180}\\cdot(\\frac{\\pi x}{180})'", "DERIVE: =\\frac{\\pi\\cos\\frac{\\pi x}{180}}{180}", "IN_DEGREES: =\\frac{\\pi\\cos x}{180}"),
            solved("(\\sin x)' =", degrees),
        )
    }

    /** What is worked out in degrees has to be right to the one that checks in degrees. */
    @Test fun whatIsSolvedInDegreesIsRightInDegrees() {
        for (task in listOf("(\\sin 2x)'", "(x \\cos x)'", "\\int \\sin x dx", "\\int \\sin^2 x dx", "\\lim_{x \\to 0} \\frac{\\sin x}{x}", "\\int_0^{90} \\cos x dx")) {
            val last = read(task, degrees).help().solution()!!.last { it.step != Step.ABOUT }.line
            isRight("$task ${MathPrinter.latex(last)}", degrees)
        }
    }

    @Test fun whichChoiceItIsFor() {
        fun use(latex: String) = ReadWorking(MathReading(latex)).angleUse
        assertEquals(AngleUse.NONE, use("e^{x + 2} - 3 = 0"))
        assertEquals(AngleUse.NONE, use("(x^2)' = 2x"))
        assertEquals(AngleUse.ELSEWHERE, use("x = 1 \\\\ \\sin x = 1"))
        assertEquals(AngleUse.ELSEWHERE, use("\\arctan 1"))
        assertEquals(AngleUse.CALCULUS, use("\\int \\cos x dx"))
        val chosen = Angles().with(AngleUse.CALCULUS, AngleUnit.DEGREES)
        assertEquals(Angles(AngleUnit.AUTOMATIC, AngleUnit.DEGREES), chosen)
        assertEquals(Angles(AngleUnit.RADIANS, AngleUnit.DEGREES), chosen.with(AngleUse.ELSEWHERE, AngleUnit.RADIANS))
    }
}
