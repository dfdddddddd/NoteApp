package com.example.noteapp.core.recognition

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.search.NoteSearchText
import com.example.noteapp.core.search.SearchIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EquationFinderTest {
    private fun group(name: String, left: Float, top: Float, width: Float = 60f, height: Float = 20f): StrokeGroup {
        val stroke = InkStroke(name, floatArrayOf(left, left + width), floatArrayOf(top, top + height), longArrayOf(0, 1))
        return StrokeGroup(listOf(stroke), stroke.bounds)
    }
    private fun find(vararg said: Pair<StrokeGroup, List<String>>) = EquationFinder.find(said.map { it.first }, said.map { it.second }).map { it.strokeIds.sorted() }

    @Test
    fun wordsAreNotMaths() {
        for (words in listOf("second law", "page 5", "12. května 2026", "milk + bread + butter", "- eggs", "Hi", "5", "see p. 12/13 for the answer", "Petr = brother of Anna"))
            assertEquals(emptyList(), find(group("a", 0f, 0f) to listOf(words)), words)
        for (maths in listOf("2x+3=11", "X = 4", "a2 + b2 = c2", "sin x", "F = m a", "3/4"))
            assertEquals(listOf(listOf("a")), find(group("a", 0f, 0f) to listOf(maths)), maths)
        assertEquals(listOf(listOf("a")), find(group("a", 0f, 0f) to listOf("Xt3", "x+3")), "it may as well be")
    }

    @Test
    fun aFractionIsOneEquationAndWordsBesideItAreNone() {
        val over = group("over", 0f, 0f); val bar = group("bar", 0f, 26f, 60f, 1f); val under = group("under", 20f, 34f, 12f)
        val rest = group("rest", 75f, 16f); val words = group("words", 0f, 75f)
        assertEquals(listOf(listOf("bar", "over", "rest", "under")), find(over to listOf("x + 1"), bar to emptyList(), under to listOf("2"), rest to listOf("= 3"), words to listOf("which is the answer")))
        // Far away, and nothing said of it: a drawing.
        assertEquals(listOf(listOf("rest")), find(rest to listOf("= 3"), group("far", 0f, 300f) to emptyList()))
        assertEquals(emptyList(), find(bar to emptyList(), under to listOf("2")))
    }

    @Test
    fun whatIsNoEquationHasNoText() {
        fun text(latex: String) = EquationFinder.textOf(MathReading(latex))
        assertEquals("x^2 = 4", text("x^2 = 4"))
        assertEquals("x = 2 y = 3", text("x = 2 \\\\ y = 3"))
        for (none in listOf("5", "x", "ab", "x = = 3", "", "= )")) assertEquals("", text(none), none)
        assertEquals("", EquationFinder.textOf(null))
    }

    private fun equation(text: String) = RecognisedBlock(listOf("s"), RectPt(0f, 0f, 9f, 9f), text, language = "maths", stamp = "")

    @Test
    fun anEquationIsFoundHoweverItIsTyped() {
        val it = equation("(x + 1)/2 = x^2")
        for (query in listOf("x²", "x^2", "(x+1)/2", "x+1 : 2", "1/2=X^2")) assertTrue(FindInNote(query).isIn(it), query)
        for (query in listOf("x", "", "x^3", "y+1")) assertFalse(FindInNote(query).isIn(it), query)
        assertFalse(FindInNote("ab").isIn(equation("")))
    }

    @Test
    fun aNoteIsFoundByItsEquationBeforeOneWithOnlyItsParts() {
        val index = SearchIndex()
        val read = NoteRecognition(maths = mapOf("p" to listOf(equation("x^2 + 3x = 5"), equation(""))))
        index.put("maths", "Homework", "Lesson" + NoteSearchText.OTHER_READINGS + read.equations())
        index.put("parts", "2 of 5", "x and 5 apples, 3x a day")
        index.put("neither", "Shopping", "milk")
        val hits = index.search("x^2+3x=5")
        assertEquals(listOf("maths", "parts"), hits.map { it.noteId })
        assertEquals("x^2 + 3x = 5", hits.first().snippet)
        assertEquals(listOf("maths"), index.search("x²+3x=5").map { it.noteId })
        assertEquals(listOf("maths"), index.search("3x = 5").map { it.noteId }.take(1))
        assertEquals(emptyList(), index.search("="))
        // Typed ones as well.
        index.put("typed", "Rules", "We know that E = mc² holds.")
        assertEquals("typed", index.search("mc^2").first().noteId)
    }
}
