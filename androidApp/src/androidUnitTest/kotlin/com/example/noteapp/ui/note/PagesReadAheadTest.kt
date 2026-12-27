package com.example.noteapp.ui.note

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setCanvasMode
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.ui.library.LibraryFixture
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The ink of a page is there before the page is drawn, so that drawing does not have to wait for the files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class PagesReadAheadTest {
    private val library = LibraryFixture()
    @After fun tearDown() = library.close()

    private fun until(what: String, holds: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!holds()) {
            check(System.currentTimeMillis() < end) { "never: $what" }
            library.idle(); Thread.sleep(5)
        }
    }

    @Test
    fun theFirstPagesAreThereAtOnceAndTheNextOnesBeforeTheyAreReached() {
        var pages = emptyList<ObjectId>()
        val note = library.note(1, "Many pages") { note ->
            repeat(9) { note.document.addPage() }
            pages = note.state.pages()
            for (page in pages) note.document.addStroke(page, note.writeStrokeData(StrokePoints(floatArrayOf(1f, 2f), floatArrayOf(1f, 2f))), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        }
        val editor = library.editor(note)
        until("open") { !editor.state.value.loading }
        val cache = editor.inkController!!.cache
        fun isHere(at: Int) = runBlocking { library.koin.get<NoteSessions>().withNote(note) { cache.holds(it, pages[at]) } }
        assertEquals(listOf(true, true, false), listOf(0, 1, 2).map(::isHere))
        editor.setCurrentPage(pages[4])
        until("read ahead") { (2..8).all(::isHere) }
        assertFalse(isHere(9))
        assertTrue(cache.strokesInDrawOrder(pages[7]).size == 1)
        // Neither does anything that changes the pages.
        editor.addPage(after = null)
        until("added") { editor.state.value.pages.size == 11 }
        assertFalse(isHere(9))
    }

    /** How long an endless note is depends on what is written in it, wherever that is. */
    @Test
    fun anEndlessNoteIsReadWhole() {
        val note = library.note(2, "Endless") { note ->
            note.document.setCanvasMode(CanvasMode.INFINITE_SCROLL)
            val page = note.state.pages().first()
            note.document.addStroke(page, note.writeStrokeData(StrokePoints(floatArrayOf(1f, 2f), floatArrayOf(5000f, 5001f))), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        }
        val editor = library.editor(note)
        until("open") { !editor.state.value.loading && editor.state.value.pages.isNotEmpty() }
        assertTrue(editor.state.value.layout.bounds.height > 5001f)
        assertEquals(5000f, editor.state.value.layout.written!!.top, 5f)
    }
}
