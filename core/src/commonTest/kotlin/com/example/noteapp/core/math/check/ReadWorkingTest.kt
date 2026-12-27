package com.example.noteapp.core.math.check

import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathPrinter
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.ReadSign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReadWorkingTest {
    /** Each sign is a stroke called after its place; [doubtful] says how sure some are and what else they may be. */
    private fun read(latex: String, doubtful: Map<Int, ReadSign> = emptyMap()) = MathReading(latex, MathLexer.tokens(latex).mapIndexed { i, token ->
        val sign = doubtful[i]
        if (token.text in setOf("{", "}", "\\\\", "^")) ReadSign(1f) else ReadSign(sign?.sure ?: 0.99f, sign?.alternatives.orEmpty(), listOf("s$i"))
    })
    private fun signsOf(reading: MathReading, ids: Set<String>) = reading.tokens.filterIndexed { i, _ -> "s$i" in ids }.joinToString("") { it.text }

    @Test fun theStrokesThatAreWrongAreThoseOfTheirOwnLine() {
        val reading = read("2x + 3 = 11 \\\\ 2x = 11 + 3 \\\\ x = 7")
        val lines = ReadWorking(reading).checked()
        assertEquals(listOf(Verdict.START, Verdict.WRONG, Verdict.RIGHT), lines.map { it.check.verdict })
        assertEquals("+3", signsOf(reading, lines[1].marked))
        // Not those of the first line, which are the same signs.
        assertTrue(lines[1].marked.all { it in lines[1].strokeIds })
        assertEquals("2x=11+3", signsOf(reading, lines[1].strokeIds))
        assertTrue(lines[2].marked.isEmpty())
        assertFalse(lines[1].isDoubtful)
        assertNull(lines[1].misread)
    }

    @Test fun whatWasNotDoneRightIsMarkedInTheLineAbove() {
        val reading = read("2(x + 3) = 10 \\\\ 2x + 3 = 10")
        assertEquals("2(x+3)", signsOf(reading, ReadWorking(reading).checked()[1].marked))
        // When no more can be told, all of the line.
        val other = read("2x = 8 \\\\ x^2 = 7x")
        assertEquals("x2=7x", signsOf(other, ReadWorking(other).checked()[1].marked))
    }

    @Test fun aSignThatWasPerhapsMisreadIsNoMistake() {
        // The 1 in the second line is a 7 written fast.
        val reading = read("2x = 14 \\\\ x = 1", mapOf(8 to ReadSign(0.6f, listOf("7", "l"))))
        val line = ReadWorking(reading).checked()[1]
        assertTrue(line.isDoubtful)
        assertEquals(listOf("1", "7", "s8"), assertNotNull(line.misread).let { listOf(it.read, it.instead) + it.strokeIds })
        // It is as well the one above that may have been read wrong.
        val above = read("2x = 14 \\\\ x = 1", mapOf(3 to ReadSign(0.6f)))
        assertTrue(ReadWorking(above).checked()[1].isDoubtful)
        // A sign that is quite certain is not explained away.
        assertNull(ReadWorking(read("2x = 14 \\\\ x = 1", mapOf(8 to ReadSign(0.99f, listOf("7"))))).checked()[1].misread)
        // Nor is one that would put nothing right.
        assertNull(ReadWorking(read("2x = 14 \\\\ x = 1", mapOf(8 to ReadSign(0.5f, listOf("4"))))).checked()[1].misread)
    }

    @Test fun aDecimalCommaIsTakenForOneWhereNothingElseMakesSense() {
        fun verdicts(latex: String) = ReadWorking(read(latex)).checked().map { it.check.verdict }
        assertEquals(listOf(Verdict.START, Verdict.RIGHT), verdicts("0,5x = 1,25 \\\\ x = 2,5"))
        assertEquals(listOf(Verdict.START, Verdict.WRONG), verdicts("0,5x = 1,25 \\\\ x = 2,6"))
        assertEquals(listOf(Verdict.START, Verdict.RIGHT), verdicts("x^2 - 5x + 6 = 0 \\\\ K = \\{2,3\\}"))
    }

    @Test fun theBarOfAnAbsoluteValueIsNoNoteAtTheEnd() {
        assertEquals(listOf(Verdict.START, Verdict.RIGHT), ReadWorking(read("5 = |x| - 3 \\\\ |x| = 8")).checks.map { it.verdict })
        assertEquals(listOf(Verdict.START, Verdict.RIGHT), ReadWorking(read("x + 3 = 5 | - 3 \\\\ x = 2")).checks.map { it.verdict })
    }

    @Test fun aReadingWithoutStrokesIsCheckedAsWell() {
        val lines = ReadWorking(MathReading("x + 1 = 3 \\\\ x = 4")).checked()
        assertEquals(Verdict.WRONG, lines[1].check.verdict)
        assertTrue(lines[1].marked.isEmpty())
    }

    @Test fun whatEndsWithAnEqualsSignIsWorkedOutOrTakenAsAnEquation() {
        fun meant(latex: String) = ReadWorking(MathReading(latex)).exprs.map { it?.let(MathPrinter::latex) }
        fun zeros(latex: String) = ReadWorking(MathReading(latex)).checked().map { it.isTakenAsZero }
        assertEquals(listOf<String?>("3+4"), meant("3 + 4 ="))
        assertEquals(listOf<String?>("2x+3x"), meant("2x + 3x ="))
        assertEquals(listOf<String?>("2+3=5"), meant("2 + 3 = 5 ="))
        assertEquals(listOf<String?>("a^{2}-b^{2}"), meant("a^2 - b^2 ="))
        assertEquals(listOf<String?>("e^{x}"), meant("e^x ="))
        assertEquals(listOf<String?>("(\\sin x)'"), meant("(\\sin x)' ="))
        assertEquals(listOf<String?>("2x+3=7", "x=\\square"), meant("2x + 3 = 7 \\\\ x ="))
        for (it in listOf("e^{x+2}-3", "x^{2}-4", "3x+1", "\\frac{x}{2}-1", "\\frac{1}{x}-2")) { assertEquals(listOf<String?>("$it=0"), meant("$it=")); assertEquals(listOf(true), zeros("$it=")) }
        assertEquals(listOf(false), zeros("3 + 4 ="))
        assertEquals(listOf(false), zeros("x^2 - 4 = 0"))
        assertEquals(listOf(false), zeros("2 + 3 = 5 ="))
        // The next line says which it is.
        assertEquals(listOf<String?>("x^{2}-4", "=(x-2)(x+2)"), meant("x^2 - 4 = \\\\ = (x-2)(x+2)"))
        assertEquals(listOf<String?>("(x+2)^{2}-4=0", "x+2=2"), meant("(x+2)^2 - 4 = \\\\ x + 2 = 2"))
    }

    @Test fun anUnfinishedEquationIsSolvedAndCheckedAsAnyOther() {
        assertEquals("COLLECT e^{x+2}=3", hint("e^{x+2} - 3 ="))
        assertEquals(listOf("e^{x+2}-3=0", "e^{x+2}=3", "x+2=\\ln3", "x=\\ln3-2", "x\\approx-0.9014"), help("e^{x+2} - 3 =").solution()!!.map { MathPrinter.latex(it.line) })
        assertEquals(listOf(Verdict.START, Verdict.RIGHT, Verdict.RIGHT), ReadWorking(MathReading("e^{x+2} - 3 = \\\\ e^{x+2} = 3 \\\\ x = \\ln 3 - 2")).checks.map { it.verdict })
        assertEquals(listOf(Verdict.START, Verdict.WRONG), ReadWorking(MathReading("e^{x+2} - 3 = \\\\ e^{x+2} = 2")).checks.map { it.verdict })
        assertEquals("=7", MathPrinter.latex(help("3 + 4 =").solution()!!.last().line))
    }

    private fun help(latex: String) = ReadWorking(MathReading(latex)).let { WorkingHelp(it.exprs, it.checks) }
    private fun hint(latex: String) = help(latex).hint()?.let { "${it.step} ${MathPrinter.latex(it.line)}" }

    @Test fun aHintIsTheNextStepFromWhereItIsStillRight() {
        assertEquals("COLLECT 2x=8", hint("2x + 3 = 11"))
        assertEquals("DIVIDE x=4", hint("2x + 3 = 11 \\\\ 2x = 8"))
        assertEquals("COLLECT 2x=8", hint("2x + 3 = 11 \\\\ 2x = 14"))
        assertEquals("ELIMINATE x=3", hint("x + y = 5 \\\\ x - y = 1"))
        assertEquals("ELIMINATE x=3", hint("x + y = 5 \\\\ x - y = 1 \\\\ x = 5 - y"))
        assertNull(hint("\\int e^{x^2} \\mathrm{d}x"))
    }

    @Test fun theSolutionIsThatOfTheFirstLineOrOfAllThatBelongTogether() {
        assertEquals("x=4", MathPrinter.latex(help("2x + 3 = 11 \\\\ 2x = 14").solution()!!.last().line))
        assertEquals("x=3, y=2", MathPrinter.latex(help("x + y = 5 \\\\ x - y = 1 \\\\ 2x = 6").solution()!!.last().line))
        assertNull(help("\\int e^{x^2} \\mathrm{d}x").solution())
    }

    @Test fun aHintGoesOnWithASlopeOrAnIntegral() {
        val parts = "BY_PARTS x e^{x}-\\int e^{x}"
        fun hinted(latex: String) = hint(latex)?.replace("\\mathrm{d}x", "")?.replace(" =", " ")
        assertEquals(parts, hinted("\\int x e^x dx"))
        assertEquals(parts, hinted("\\int_0^1 x e^x dx"))
        assertEquals(parts, hinted("\\int x e^x dx \\\\ u = x, v' = e^x"))
        assertEquals("INTEGRATE x e^{x}-e^{x}+C", hinted("\\int x e^x dx \\\\ = x e^x - \\int e^x dx"))
        assertEquals("SUBSTITUTE_FOR \\int\\cos t\\mathrm{d}t", hinted("\\int 2x \\cos x^2 dx \\\\ t = x^2 \\\\ dt = 2x dx"))
        assertEquals("INTEGRATE \\sin t+C", hinted("\\int 2x \\cos x^2 dx \\\\ t = x^2 \\\\ dt = 2x dx \\\\ = \\int \\cos t dt"))
        assertEquals("BOUNDS \\frac{1}{3}-0", hinted("\\int_0^1 x^2 dx = [\\frac{x^3}{3}]_0^1"))
        assertEquals("PUT_IN 4", hinted("\\lim_{x \\to 2} \\frac{x^2-4}{x-2} = \\lim_{x \\to 2} (x+2)"))
        // From where it was still right.
        assertEquals("PRODUCT_RULE (x^{2})'\\sin x+x^{2}(\\sin x)'", hinted("(x^2 \\sin x)' = 2x \\cos x"))
        assertEquals("INTEGRATE \\frac{x^{3}}{3}+C", hinted("\\int x^2 dx = x^3"))
        // An equation that comes of a slope is solved as any other.
        assertEquals("DIVIDE x^{2}-1=0", hinted("f(x) = x^3 - 3x \\\\ f'(x) = 3x^2 - 3 \\\\ 3x^2 - 3 = 0"))
    }

    @Test fun aSlopeOrAnIntegralIsDoneOnceItStandsThere() {
        for (it in listOf("(x^2)' = 2x", "\\int_0^1 x^2 dx = [\\frac{x^3}{3}]_0^1 = \\frac{1}{3}", "\\int x e^x dx \\\\ = x e^x - \\int e^x dx \\\\ = x e^x - e^x + C", "S = \\int_0^2 x dx = 2")) {
            assertTrue(help(it).isDone, it)
            assertNull(hint(it), it)
        }
        for (it in listOf("(x^2)'", "(x^2)' = x", "\\int x e^x dx = x e^x - \\int e^x dx", "f(x) = x^3 - 3x \\\\ f'(x) = 3x^2 - 3")) assertFalse(help(it).isDone, it)
    }

    @Test fun aConditionAndAnInequalityAreSolvedTogether() {
        val lines = "x \\ne 5 \\\\ e^{x + 2} - 3 \\ge 5"
        val start = ReadWorking(read(lines)).help()
        assertEquals("\\ln8-2\\le x<5, x>5", MathPrinter.latex(assertNotNull(start.solution()).last { it.step == Step.RESULT }.line))
        assertEquals("e^{x+2}\\ge8", MathPrinter.latex(assertNotNull(start.hint()).line))
        assertFalse(start.isDone)
        val further = ReadWorking(read("$lines \\\\ e^{x + 2} \\ge 8"))
        assertEquals(listOf(Verdict.START, Verdict.START, Verdict.RIGHT), further.checks.map { it.verdict })
        assertEquals("x+2\\ge\\ln8", MathPrinter.latex(assertNotNull(further.help().hint()).line))
        // What is left out is said again at the end.
        val end = ReadWorking(read("$lines \\\\ e^{x + 2} \\ge 8 \\\\ x \\ge \\ln 8 - 2")).help()
        assertEquals("\\ln8-2\\le x<5, x>5", MathPrinter.latex(assertNotNull(end.hint()).line))
        // The other way round it is the same.
        assertEquals(Step.RESULT, assertNotNull(ReadWorking(read("e^{x + 2} - 3 \\ge 5 \\\\ x \\ne 5")).help().solution()).dropLast(1).last().step)
    }
}
