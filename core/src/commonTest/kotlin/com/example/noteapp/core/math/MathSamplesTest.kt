package com.example.noteapp.core.math

import com.example.noteapp.core.recognition.InkStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

class MathSamplesTest {
    private val files = FakeFileSystem()
    private val root = "/samples".toPath()
    private val store = MathSampleStore(files, root)
    private val first = MathPrompts.ALL.first()

    private fun stroke(vararg points: Triple<Float, Float, Long>) = InkStroke("s", FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second }, LongArray(points.size) { points[it].third })
    private fun prompt(latex: String) = MathPrompts.ALL.single { it.latex == latex }
    private fun sample(latex: String) = MathSample("x", latex, emptyList())
    private fun score(expected: String, vararg read: String) = MathEvaluation.score(sample(expected), read.toList(), 5)

    @Test
    fun everythingAPersonIsAskedToWriteIsUnderstood() {
        assertEquals(MathPrompts.ALL.size, MathPrompts.ALL.map { it.id }.toSet().size)
        assertEquals(MathPrompts.ALL.size, MathPrompts.ALL.map { it.latex }.toSet().size)
        for (prompt in MathPrompts.ALL) {
            val lines = MathParser().parseLines(prompt.latex)
            assertTrue(lines.isNotEmpty() && lines.all { it is MathParse.Good }, "${prompt.id} ${prompt.latex}: $lines")
            assertEquals(if (prompt.level == MathPrompt.Level.WORKING) 3 else 1, lines.size, prompt.id)
        }
    }

    @Test
    fun everyDigitIsAskedFor() {
        val signs = MathPrompts.ALL.flatMap { MathLexer.tokens(it.latex) }.map { it.text }.toSet()
        for (digit in '0'..'9') assertTrue(signs.any { digit in it && it.none(Char::isLetter) }, "$digit")
    }

    @Test
    fun aSampleComesBackAsItWasWritten() {
        assertEquals(emptySet(), store.written())
        store.save(first, listOf(stroke(Triple(1.23456f, 2f, 5_000L), Triple(3f, 4f, 5_010L)), stroke(Triple(9f, 9f, 5_500L))))
        assertEquals(setOf(first.id), store.written())
        val sample = store.load(first)!!
        assertEquals(first.latex, sample.latex)
        assertEquals(listOf(SampleStroke(listOf(1.23f, 3f), listOf(2f, 4f), listOf(0, 10)), SampleStroke(listOf(9f), listOf(9f), listOf(500))), sample.strokes, "times from its first point: nothing says when it was written")
        assertEquals(listOf("${first.id}-0", "${first.id}-1"), sample.ink().map { it.id })
        assertEquals(500L, sample.ink()[1].timeMillis.single())
    }

    @Test
    fun aSampleIsReplacedTakenBackAndAllAreDeleted() {
        val a = listOf(stroke(Triple(1f, 1f, 0L)))
        store.save(first, a)
        store.save(first, a + a)
        assertEquals(2, store.load(first)!!.strokes.size)
        store.save(first, emptyList())
        assertEquals(emptySet(), store.written())
        assertNull(store.load(first))
        store.save(MathPrompts.ALL[3], a)
        store.deleteAll()
        assertEquals(emptySet(), store.written())
        store.deleteAll()
    }

    @Test
    fun aBrokenFileOrOneForAnotherTextIsNoSample() {
        store.save(first, listOf(stroke(Triple(1f, 1f, 0L))))
        assertNull(store.load(first.copy(latex = "1+1")))
        files.write(root / "${first.id}.json") { writeUtf8("{") }
        assertNull(store.load(first))
        assertEquals(emptyList(), store.set().samples)
    }

    @Test
    fun whatGoesOutCanBeScoredByAnotherProgram() {
        store.save(MathPrompts.ALL[0], listOf(stroke(Triple(1f, 1f, 0L))))
        store.save(MathPrompts.ALL[1], listOf(stroke(Triple(1f, 1f, 0L))))
        val report = MathEvaluation.report(store.export(), """{"readings":{"a01":{"latex":["3x + 5 = 20"],"millis":40}}}""")
        assertTrue(Regex("""all +2 +50 % +50 % +50 %""").containsMatchIn(report), report)
        assertTrue("a02  7-4=3\n     nothing" in report, report)
        assertFalse("a01 " in report, report)
    }

    @Test
    fun whatLooksTheSameIsRight() {
        for ((written, read) in listOf(
            "x^2" to "x^{2}", "\\frac{1}{2}" to "\\dfrac 12", "\\varphi" to "\\phi", "\\varepsilon_0" to "\\epsilon_{0}", "\\le" to "\\leq",
            "\\int_0^1 x\\,dx" to "\\int_{0}^{1} x \\mathrm{d} x", "\\bar{x}" to "\\overline{x}", "3x=15\\\\x=5" to "3 x = 15 \\\\ x = 5", "x\\text{ab}" to "xab", "a\\cdot\\mathrm{d}\\vec{S}" to "a\\cdot d\\vec{S}",
        )) {
            val a = if (written == "\\le") "a\\le b" else written
            val b = if (written == "\\le") "a\\leq b" else read
            val score = score(a, b)
            assertTrue(score.isRight && score.isStructureRight && score.wrongSigns == 0, "$a / $b")
        }
    }

    @Test
    fun aWrongSignAWrongPlaceAndNothingAreToldApart() {
        val sign = score("x^2+1", "x^2+7")
        assertEquals(listOf(false, true, 1, 5), listOf(sign.isRight, sign.isStructureRight, sign.wrongSigns, sign.signs))
        val place = score("x^2+1", "x2+1")
        assertEquals(listOf(false, false, 1), listOf(place.isRight, place.isStructureRight, place.wrongSigns))
        val nothing = score("x^2+1")
        assertEquals(listOf(false, false, 5), listOf(nothing.isRight, nothing.isStructureRight, nothing.wrongSigns))
        val unreadable = score("x^2+1", "x^{2+1")
        assertEquals(listOf(false, false), listOf(unreadable.isRight, unreadable.isStructureRight))
        assertEquals(0, unreadable.wrongSigns, "each sign was read, only their places make no sense")
    }

    @Test
    fun onlyTheFirstThreeReadingsAreAChoice() {
        assertTrue(score("x", "y", "z", "x").let { !it.isRight && it.isInFirstThree })
        assertFalse(score("x", "y", "z", "u", "x").isInFirstThree)
    }

    @Test
    fun aScoreIsNeverBelowNothing() {
        val score = MathScore(listOf(score("x", "1+2+3+4+5"), score("y", "y")))
        assertEquals(0.5f, score.signsRight)
        assertEquals(0.5f, score.right)
        assertEquals(0f, MathScore(emptyList()).right)
        assertEquals(0L, MathScore(emptyList()).middleMillis)
    }

    @Test
    fun aRecogniserIsTimedAndAskedForEverySample() = runTest {
        var clock = 0L
        val asked = ArrayList<List<String>>()
        val samples = listOf(MathSample("a01", "x", listOf(SampleStroke(listOf(1f), listOf(1f), listOf(0)))), MathSample("a02", "y", emptyList()))
        val score = MathEvaluation.run(object : MathRecognizer {
            override suspend fun read(ink: List<InkStroke>): MathReading? { clock += 30; asked += ink.map { it.id }; return if (ink.isEmpty()) null else MathReading("z", others = listOf("x")) }
        }, samples) { clock }
        assertEquals(listOf(listOf("a01-0"), emptyList()), asked)
        assertEquals(listOf(30L, 30L), score.samples.map { it.millis })
        assertEquals(listOf(true, false), score.samples.map { it.isInFirstThree })
    }

    @Test
    fun aPartOfAReadingKnowsItsStrokesAndItsDoubt() {
        // \frac { 1 } { x } + 2
        val sure = listOf(0.9f, 1f, 0.8f, 1f, 1f, 0.4f, 1f, 0.95f, 0.99f)
        val ids = listOf("bar", null, "one", null, null, "ex", null, "plus", "two")
        val reading = MathReading("\\frac{1}{x}+2", sure.mapIndexed { i, s -> ReadSign(s, strokeIds = listOfNotNull(ids[i])) })
        val sum = (reading.expr as MathParse.Good).expr as MathExpr.Sum
        val fraction = sum.terms[0].body as MathExpr.Fraction
        assertEquals(setOf("bar", "one", "ex"), reading.strokesOf(fraction))
        assertEquals(setOf("ex"), reading.strokesOf(fraction.under))
        assertEquals(0.4f, reading.surenessOf(fraction))
        assertEquals(0.99f, reading.surenessOf(sum.terms[1].body))
        assertEquals(ids.filterNotNull().toSet(), reading.strokesOf(sum))
        assertNull(MathReading("x").let { it.surenessOf((it.expr as MathParse.Good).expr) })
        assertFailsWith<IllegalArgumentException> { MathReading("x+1", listOf(ReadSign(1f))) }
    }

    @Test
    fun aPromptIsFoundByItsText() = assertEquals(MathPrompt.Level.UPPER_SCHOOL, prompt("F=ma").level)
}
