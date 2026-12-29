package com.example.noteapp.core.recognition

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.group
import com.example.noteapp.core.doc.groupOf
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraph
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Handwriting to typed text, against a real (in-memory) note. */
class WritingToTextTest {
    private val note = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(5)).create(NoteId("note000000000004"), ACTOR_A, "Words")
    private val document = note.document
    private val state = note.state
    private val cache = PageInkCache(note)
    private val committer = InkCommitter(note, cache)
    private val page = state.pages().single()

    /** Reads each line as what [say] makes of how far down the page it is. */
    private class Reader(val say: (Float) -> String?) : HandwritingRecognizer {
        override suspend fun isReady(language: String) = true
        override suspend fun recognise(group: StrokeGroup, language: String) = say(group.bounds.top)?.let { RecognitionResult(it) }
    }

    /** Three letters beside each other: a line. */
    private fun line(y: Float): List<ObjectId> = (0 until 3).map {
        assertNotNull(committer.commitStroke(page, StrokePoints(floatArrayOf(100f + it * 12f, 110f + it * 12f), floatArrayOf(y, y + 16f)), BrushSpec.DEFAULT_BALLPOINT))
    }

    private suspend fun read(reader: HandwritingRecognizer) = WritingToText.read(cache.strokesInDrawOrder(page).forRecognition(), reader, "en")
    private fun boxes() = state.children(page, ObjectTypes.TEXT_BOX)
    private fun textOf(box: ObjectId) = state.paragraphIdsOf(box).map { state.richParagraph(it).text }

    @Test
    fun linesAreReadFromTheTopAndTakeThePlaceOfTheirInkInOneStep() = runTest {
        val second = line(200f)
        val first = line(100f)
        val read = assertNotNull(read(Reader { if (it < 150f) "Buy milk" else "and bread" }))
        assertEquals("Buy milk\nand bread", read.text)
        assertEquals((first + second).toSet(), read.strokes.toSet())
        assertEquals(0, read.left)

        val box = assertNotNull(document.typeWriting(page, read, read.text, kept = false, pageWidth = 595f))
        assertEquals(listOf("Buy milk", "and bread"), textOf(box))
        assertEquals(read.bounds.top, state.transformOfObject(box).y)
        assertTrue((first + second).all(state::isDeleted))
        document.undo()
        assertTrue((first + second).none(state::isDeleted))
        assertEquals(emptyList(), boxes())
    }

    @Test
    fun aLineThatCannotBeReadStaysAsInk() = runTest {
        val words = line(100f)
        val drawing = line(200f)
        val failing = Reader { if (it < 150f) "words" else error("broken") }
        val read = assertNotNull(read(failing))
        assertEquals(3, read.left)
        document.typeWriting(page, read, read.text, kept = false)
        assertTrue(words.all(state::isDeleted))
        assertTrue(drawing.none(state::isDeleted))
        assertNull(read(Reader { null }))
        assertNull(read(Reader { "  " }))
    }

    @Test
    fun beingStoppedIsNotTakenForALineThatCannotBeRead() = runTest {
        line(100f)
        assertFailsWith<CancellationException> { read(Reader { throw CancellationException("stopped") }) }
    }

    @Test
    fun keptWritingStaysAndTheTextGoesBelowIt() = runTest {
        val ink = line(100f)
        val read = assertNotNull(read(Reader { "Hello" }))
        val box = assertNotNull(document.typeWriting(page, read, "Hallo", kept = true, pageWidth = 595f))
        assertEquals(listOf("Hallo"), textOf(box))
        assertTrue(ink.none(state::isDeleted))
        assertTrue(state.transformOfObject(box).y > read.bounds.bottom)
    }

    @Test
    fun nothingHappensToTheInkWhenTheTextIsEmpty() = runTest {
        val ink = line(100f)
        val read = assertNotNull(read(Reader { "Hello" }))
        assertNull(document.typeWriting(page, read, " \n ", kept = false))
        assertTrue(ink.none(state::isDeleted))
    }

    @Test
    fun theTextStaysInTheGroupOfItsInkAndOnThePage() = runTest {
        val ink = line(100f)
        document.group(page, ink)
        val group = assertNotNull(state.groupOf(ink.first()))
        val read = assertNotNull(read(Reader { "Hello" }))
        val box = assertNotNull(document.typeWriting(page, read, read.text, kept = false, pageWidth = 150f))
        assertEquals(group, state.groupOf(box))
        val at = state.transformOfObject(box)
        assertTrue(at.x >= 0f && at.x + at.width <= 150f, "$at")
    }

    @Test
    fun inkErasedWhileItWasReadIsNoTrouble() = runTest {
        val ink = line(100f)
        val read = assertNotNull(read(Reader { "Hello" }))
        document.edit("Erase") { delete(ink.first()) }
        assertNotNull(document.typeWriting(page, read, read.text, kept = false))
        assertTrue(ink.all(state::isDeleted))
    }
}
