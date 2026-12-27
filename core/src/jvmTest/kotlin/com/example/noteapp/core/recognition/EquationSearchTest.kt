package com.example.noteapp.core.recognition

import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.MathText
import com.example.noteapp.core.math.reading.InkMathRecognizer
import com.example.noteapp.core.math.reading.RealInk
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.search.SearchIndex
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Equations in real single signs, set among words, found by what somebody types. The words are read by a stand-in. */
class EquationSearchTest {
    private val maths = InkMathRecognizer(RealInk.model)
    private var read = 0
    private var corrected = ""
    private val reader = object : EquationReader {
        override val stamp get() = corrected
        override fun stampOf(strokeIds: List<String>) = corrected
        override suspend fun read(ink: List<InkStroke>): MathReading? { read++; return maths.read(ink) }
    }

    /** As one that reads words does with maths: a line of it is some signs, and a piece of a fraction nothing at all. */
    private val words = object : HandwritingRecognizer {
        override suspend fun isReady(language: String) = true
        override suspend fun recognise(group: StrokeGroup, language: String) = when {
            group.strokeIds.any { it.startsWith("word") } -> RecognitionResult("remember to buy milk")
            group.strokes.size >= 4 -> RecognitionResult("X2t = 1", listOf("x2+=1"))
            else -> null
        }
    }
    private fun ink(latex: String, name: String, down: Float, random: Random) =
        RealInk.ink(latex, random).map { InkStroke("$name-${it.id}", it.x, FloatArray(it.y.size) { i -> it.y[i] + down }, it.timeMillis) }
    private fun line(name: String, top: Float) = List(6) { InkStroke("$name$it", floatArrayOf(it * 20f, it * 20f + 14), floatArrayOf(top, top + 20), longArrayOf(0, 10)) }

    private suspend fun update(ink: List<InkStroke>, before: NoteRecognition? = null, equations: EquationReader? = reader) =
        HandwritingIndexer.update(listOf(HandwritingIndexer.PageInk("p", HandwritingIndexer.pageStampOf(ink.map { it.id })) { HandwritingIndexer.PageInk.Ink(ink) }), before, words, "en", equations = equations)

    @Test
    fun equationsAreFoundAmongWords() = runBlocking {
        val random = Random(5)
        var found = 0
        val all = listOf("2x + 3 = 11", "\\frac{x + 1}{2} = 3", "x^2 - 5x + 6 = 0", "a^2 + b^2 = c^2", "\\frac{3}{4} + \\frac{1}{4} = 1")
        for (latex in all) repeat(4) { n ->
            val equation = ink(latex, "maths", 200f, random)
            val result = update(line("word", 0f) + equation + line("wordy", 600f)).recognition
            // The words are left alone.
            assertTrue(result.maths["p"].orEmpty().all { block -> block.strokeIds.all { it.startsWith("maths") } }, "$latex $n")
            assertEquals(2, result.text().lines().count { it == "remember to buy milk" })
            val typed = MathText.of(com.example.noteapp.core.math.MathParser().parse(latex).orNull()!!)
            if (result.maths["p"].orEmpty().any { FindInNote(typed).isIn(it) }) found++
        }
        assertTrue(found >= all.size * 4 * 0.7, "$found of ${all.size * 4}")
    }

    @Test
    fun nothingIsReadTwiceThatHasNotChanged() = runBlocking {
        val random = Random(5)
        val first = ink("2x + 3 = 11", "one", 0f, random)
        val second = ink("x = 4", "two", 150f, random)
        val once = update(first + second)
        assertEquals(2, read)
        update(first + second, once.recognition)
        assertEquals(2, read, "the page is as it was")
        val more = update(first + second + ink("y = 7", "three", 300f, random), once.recognition)
        assertEquals(3, read, "only the new line")
        assertEquals(3, more.recognition.maths.getValue("p").size)
        // Put right by hand: all it was said of is read anew.
        corrected = "a sign"
        update(first + second, once.recognition)
        assertEquals(5, read)
        // And where maths is not read, none is.
        assertTrue(update(first + second, equations = null).recognition.maths.isEmpty())
        assertEquals(5, read)
    }
}
