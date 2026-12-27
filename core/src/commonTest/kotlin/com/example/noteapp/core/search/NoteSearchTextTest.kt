package com.example.noteapp.core.search

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.recognition.RecognisedBlock
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteSearchTextTest {
    private fun note() = testDocument().first.also { it.initialiseNewNote("N") }

    @Test
    fun anEmptyNoteHasNoText() = assertEquals("", NoteSearchText.of(note().state))

    @Test
    fun typedBodyBoxesAndTableCellsAreAllThere() {
        val d = note()
        val page = d.state.firstPage()!!
        val body = d.addTextBlock(page)
        d.setParagraph(d.state.paragraphIdsOf(body).first(), RichParagraph.of("body words"))
        d.addTextBox(page, RectPt(0f, 300f, 100f, 340f), initial = RichParagraph.of("box words"))
        val table = d.addTable(page, RectPt(0f, 400f, 200f, 440f), TableSpec.of(rows = 1, columns = 1))
        d.setParagraph(d.state.paragraphIdsOf(d.state.cellAt(table, 0, 0)!!).first(), RichParagraph.of("cell words"))
        val text = NoteSearchText.of(d.state)
        listOf("body words", "box words", "cell words").forEach { assertTrue(it in text, "missing '$it' in '$text'") }
    }

    @Test
    fun recognisedHandwritingFollowsTheTypedText() {
        val d = note()
        val body = d.addTextBlock(d.state.firstPage()!!)
        d.setParagraph(d.state.paragraphIdsOf(body).first(), RichParagraph.of("typed"))
        assertEquals("typed\nwritten", NoteSearchText.of(d.state, read("written")))
    }

    @Test
    fun aNoteOfOnlyHandwritingIsItsRecognisedText() {
        assertEquals("written", NoteSearchText.of(note().state, read("written")))
    }

    private fun read(text: String, vararg others: String) = NoteRecognition(
        pages = mapOf("p" to listOf(RecognisedBlock(listOf("s"), RectPt(0f, 0f, 10f, 10f), text, others.toList(), "en", "x"))),
    )

    private fun search(text: String, query: String) = SearchIndex().apply { put("n", "Untitled", text) }.search(query)

    @Test
    fun aWordTheRecogniserPutSecondIsStillFound() {
        val text = NoteSearchText.of(note().state, read("Ai", "Hi", "tti"))
        val hit = search(text, "hi").single()
        assertEquals("hi", hit.snippet, "only the reading that matched")
        assertEquals(1, search(text, "ai").size)
    }

    @Test
    fun aWordWrittenWideIsFoundWithoutItsGaps() {
        assertEquals(1, search(NoteSearchText.of(note().state, read("H i")), "hi").size)
        assertEquals("H i", search(NoteSearchText.of(note().state, read("H i", "Hi")), "h").single().snippet)
    }

    @Test
    fun whatMightHaveBeenWrittenIsNeverShownAsWhatWas() {
        val text = NoteSearchText.of(note().state, read("zákon síly", "zákon silg"))
        assertEquals("zákon síly", search(text, "zakon").single().snippet)
    }

    @Test
    fun anEquationInTheHandwritingIsFoundAndNotShownAsWords() {
        val words = read("X2t = 1", "x2+=1")
        val text = NoteSearchText.of(note().state, words.copy(maths = mapOf("p" to listOf(words.pages.values.first().first().copy(text = "x^2 + y = 1")))))
        assertEquals("x^2 + y = 1", search(text, "x² + y").single().snippet)
        assertEquals("X2t = 1", text.substringBefore(NoteSearchText.OTHER_READINGS))
        assertEquals("x^2 + y = 1", text.substringAfter(NoteSearchText.OTHER_READINGS).lines().last())
    }

    @Test
    fun aSureReadingComesBeforeAPossibleOne() {
        val index = SearchIndex()
        index.put("a", "A", NoteSearchText.of(note().state, read("Ai", "Hi")))
        index.put("b", "B", NoteSearchText.of(note().state, read("Hi", "Ai")))
        assertEquals(listOf("b", "a"), index.search("hi").map { it.noteId })
    }
}
