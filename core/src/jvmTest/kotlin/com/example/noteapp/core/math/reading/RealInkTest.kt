package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathEvaluation
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.core.math.MathSample
import com.example.noteapp.core.recognition.InkStroke
import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The network in the app, on signs that people drew. The numbers are a little below what was measured, so that a
 * change for the worse shows. They say nothing of one person's writing: see [RealInk].
 */
class RealInkTest {
    @Test
    fun theAppComputesWhatTheNetworkWasTrainedToSay() {
        assertTrue(RealInk.check.difference(RealInk.model) < 0.0001f)
    }

    @Test
    fun mostEquationsAreReadWholly() = runBlocking { check(MathPrompts.ALL.map { it.latex }, 0.78f, 0.93f) }

    @Test
    fun soAreThoseNoRuleWasMadeFor() = runBlocking { check(InkMathRecognizerTest.UNSEEN, 0.76f, 0.9f) }

    private suspend fun check(equations: List<String>, right: Float, signs: Float) {
        val score = RealInk.score(equations, 2)
        System.getenv("OUT")?.let { File(it).appendText(score.report() + "\n") }
        assertTrue(score.right > right && score.signsRight > signs, score.report())
    }

    /** Else its size and place would count for nothing. */
    @Test
    fun everySignThatCanBeChosenHasAShapeTheNetworkKnows() {
        val choices = with(MathSignChoices) { DIGITS + OPERATORS + SMALL + CAPITAL + GREEK }
        assertEquals(emptyList(), choices.filter { SignMeaning.shapeOf(it) !in RealInk.model.labels })
    }

    /** The network was never shown one. */
    @Test
    fun anLIsReadAlthoughTheNetworkHasNoSuchSign() = runBlocking {
        val ink = InkStroke("L", FloatArray(20) { if (it < 10) 3f - it / 3f else (it - 9) * 4f }, FloatArray(20) { if (it < 10) it * 7.7f else 70f }, LongArray(20))
        val read = InkMathRecognizer(RealInk.model).read(listOf(ink))!!
        assertEquals("L", read.latex)
        assertTrue("\\angle" in read.signs[0].alternatives)
    }

    /** What is read wrong nearly always has a sign that is marked, and most signs that are right are not. */
    @Test
    fun whatIsReadWrongIsMarkedAsDoubtful() = runBlocking {
        val random = Random(3)
        val readings = (MathPrompts.ALL.map { it.latex } + InkMathRecognizerTest.UNSEEN).map { latex ->
            val read = InkMathRecognizer(RealInk.model).read(RealInk.ink(latex, random))!!
            MathEvaluation.score(MathSample("", latex, emptyList()), listOf(read.latex), 0).isRight to read.signs.filter { it.strokeIds.isNotEmpty() }
        }
        val (right, wrong) = readings.partition { it.first }
        val seen = wrong.count { (_, signs) -> signs.any { it.isDoubtful } }
        val needless = right.flatMap { it.second }.let { all -> all.count { it.isDoubtful }.toFloat() / all.size }
        assertTrue(seen > wrong.size * 0.85f, "$seen of ${wrong.size}")
        assertTrue(needless < 0.15f, "$needless")
    }

    @Test
    fun likelihoodsAndPointsAreRead() = runBlocking {
        val random = Random(4)
        val parse = com.example.noteapp.core.math.MathParser()
        for ((latex, times) in listOf("0.3" to 4, "12.75" to 4, "x=2.5" to 4, "P(A \\cup B)=0.7" to 3, "P(A \\cap B)=0.1" to 3, "P(A|B)=\\frac{1}{5}" to 3, "P(\\bar{A}|B)=0.7" to 3, "5!=120" to 2, "z=\\pm 2i" to 2, "y''+4y=0" to 1)) repeat(times) {
            assertEquals(parse.parse(latex).orNull(), parse.parse(InkMathRecognizer(RealInk.model).read(RealInk.ink(latex, random))!!.latex).orNull(), latex)
        }
        // A u stays one outside of P( ).
        assertEquals(parse.parse("AuB=5").orNull(), parse.parse(InkMathRecognizer(RealInk.model).read(RealInk.ink("AuB=5", random))!!.latex).orNull())
    }

    /** A letter that looks like a digit is the unit where a unit has to be. */
    @Test
    fun unitsBehindNumbersAreRead() = runBlocking {
        val random = Random(4)
        for (latex in listOf("s=100 m", "v=10.2 m/s", "v=72 km/h", "a=2 m/s^2", "F=ma=10 N", "U=230 V", "R=46 \\Omega", "t=5 min", "f=50 Hz", "W=36 MJ")) {
            val read = InkMathRecognizer(RealInk.model).read(RealInk.ink(latex, random))!!
            assertEquals(com.example.noteapp.core.math.MathParser().parse(latex).orNull(), com.example.noteapp.core.math.MathParser().parse(read.latex).orNull(), latex)
        }
        // And stays a digit elsewhere.
        for (latex in listOf("5=2x", "x=5m", "y=9k+5")) assertEquals(com.example.noteapp.core.math.MathParser().parse(latex).orNull(), com.example.noteapp.core.math.MathParser().parse(InkMathRecognizer(RealInk.model).read(RealInk.ink(latex, random))!!.latex).orNull(), latex)
    }
}
