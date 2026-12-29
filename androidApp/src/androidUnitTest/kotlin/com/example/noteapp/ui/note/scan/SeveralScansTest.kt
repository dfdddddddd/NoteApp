package com.example.noteapp.ui.note.scan

import android.graphics.Bitmap
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.NoteEditorViewModel
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeveralScansTest {
    private val library = LibraryFixture()
    private lateinit var editor: NoteEditorViewModel

    @After
    fun close() = library.close()

    private fun scan(width: Int, height: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(-0x10000 + width) }.compress(Bitmap.CompressFormat.PNG, 90, it)
    }.toByteArray()

    private fun waitFor(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out" }
            library.idle()
            Thread.sleep(10)
        }
    }

    private fun open(mode: CanvasMode) {
        val id = NoteId("note000000000077")
        library.store.create(id, ActorId("actorAAAAAAA"), "Scans", canvasMode = mode).use { library.repository.registerNote(it.manifest(), null) }
        editor = library.editor(id)
        waitFor { editor.state.value.pages.isNotEmpty() && editor.textController != null }
    }

    private fun <T> read(block: (DocumentState) -> T): T = library.koin.get<NoteSessions>().let { sessions ->
        val id = editor.state.value.noteId!!
        runBlocking { sessions.acquire(id).let { note -> block(note.state).also { sessions.release(id) } } }
    }

    /** Scans one after the other, as the screen does it. */
    private fun scanAll(vararg sizes: Pair<Int, Int>): List<ObjectId> {
        val current = editor.state.value.pages.first().id
        var last: ObjectId? = null
        return sizes.map { (w, h) -> assertNotNull(editor.insertScan(scan(w, h), current, last)).also { last = it; library.idle() } }
    }

    @Test
    fun eachScanGetsAPageAndTheEmptyOneIsUsedFirst() {
        open(CanvasMode.PAGED)
        val added = scanAll(300 to 400, 400 to 300, 310 to 400)

        read { state ->
            assertEquals(added, state.pages())
            assertEquals(listOf(1, 1, 1), added.map { state.imagesOn(it).size })
            // The paper lies as the scan does, and the scan fills it in one direction and is in the middle.
            val paper = PageSize.DEFAULT
            assertEquals(listOf(paper.widthPoints, paper.heightPoints, paper.widthPoints), added.map { state.pageSize(it).widthPoints })
            for (page in added) {
                val size = state.pageSize(page)
                val at = state.transformOfObject(state.imagesOn(page).single())
                assertEquals(minOf(size.widthPoints / at.width, size.heightPoints / at.height), 1f, 0.001f)
                assertEquals(size.widthPoints / 2, at.x + at.width / 2, 0.01f)
                assertEquals(size.heightPoints / 2, at.y + at.height / 2, 0.01f)
            }
        }
        editor.undo()
        waitFor { read { it.pages().size } == 2 }
    }

    @Test
    fun aPageWithSomethingOnItIsLeftAloneAndTheScansFollowIt() {
        open(CanvasMode.PAGED)
        val first = editor.state.value.pages.single().id
        assertTrue(editor.insertImage(first, scan(50, 50)))
        editor.addPage()
        waitFor { editor.state.value.pages.size == 2 }
        val last = editor.state.value.pages.last().id
        val added = scanAll(300 to 400, 320 to 400)
        read { state ->
            assertEquals(listOf(first) + added + last, state.pages())
            assertEquals(1, state.imagesOn(first).size)
        }
    }

    @Test
    fun onOneEndlessPageTheyLieOneBelowTheOther() {
        checkBelow(CanvasMode.INFINITE_SCROLL)
    }

    @Test
    fun onACanvasToo() = checkBelow(CanvasMode.INFINITE_CANVAS)

    private fun checkBelow(mode: CanvasMode) {
        open(mode)
        val added = scanAll(300 to 400, 400 to 300, 310 to 400)
        read { state ->
            assertEquals(1, state.pages().size)
            val places = added.map { state.transformOfObject(it) }
            assertTrue(places.zipWithNext().all { (a, b) -> b.y >= a.y + a.height && a.x == b.x }, "$places")
        }
    }

    @Test
    fun whatIsNoPictureChangesNothing() {
        open(CanvasMode.PAGED)
        assertNull(editor.insertScan(byteArrayOf(1, 2, 3), editor.state.value.pages.single().id, null))
        assertEquals(1, read { it.pages().size })
    }
}
