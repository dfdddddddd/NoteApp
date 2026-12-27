package com.example.noteapp.export

import android.graphics.BitmapFactory
import android.graphics.Color
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.note.canvas.TestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** A note exported by id, through the same open-note machinery the editor and the library share. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NoteExportRunnerTest {

    private val clock = TestClock()
    private val actor = ActorId("actorAAAAAAA")
    private val id = NoteId("note00000000000a")
    private val store = NoteStore(
        FakeFileSystem().apply { allowDeletingOpenFiles = true; allowClobberingEmptyDirectories = true },
        "/library".toPath(), clock, random = kotlin.random.Random(3),
    )
    private val sessions = NoteSessions(store, clock, { actor }, CoroutineScope(Dispatchers.Unconfined))

    private fun runner(): NoteExportRunner {
        val staging = java.nio.file.Files.createTempDirectory("runner-test").toFile().also { it.deleteOnExit() }
        val exporter = NoteExporter(sessions, FileSystem.SYSTEM, staging.toOkioPath())
        val service = NoteExportService(
            exporter = exporter,
            merger = OriginalsMerger { _, _, _ -> error("no PDF in this note") },
            settleTimeoutMs = 200,
        )
        return NoteExportRunner(sessions, clock, service)
    }

    private fun createNoteWithText(text: String) {
        val note = store.create(noteId = id, actor = actor, title = "Runner note")
        val box = note.document.addTextBox(note.state.firstPage()!!, RectPt(60f, 60f, 400f, 200f))
        note.document.setParagraph(note.state.paragraphIdsOf(box).single(), RichParagraph.of(text))
        note.close()
    }

    @Test
    fun aNoteNobodyHasOpenIsExportedByItsId() = runBlocking {
        createNoteWithText("Written down")
        val outcome = runner().run(id, ExportOptions(ExportFormat.TXT))
        assertEquals("Runner note\n\nWritten down\n", outcome.files.single().file.readText())
    }

    @Test
    fun theTypedTextIsInThePicture() = runBlocking {
        createNoteWithText("Written down in a big enough sentence to leave marks")
        val png = runner().run(id, ExportOptions(ExportFormat.PNG, dpi = 72)).files.single()
        val bitmap = BitmapFactory.decodeFile(png.file.path)
        var dark = 0
        for (y in 0 until bitmap.height step 2) for (x in 0 until bitmap.width step 2) if (Color.red(bitmap.getPixel(x, y)) < 100) dark++
        assertTrue(dark > 30, "the text is not in the picture ($dark)")
    }

    @Test
    fun anOpenEditorKeepsItsNoteWhenTheExportIsDone() = runBlocking {
        createNoteWithText("Hello")
        val held = sessions.acquire(id) // the editor
        runner().run(id, ExportOptions(ExportFormat.TXT))
        // The export's own hold was released and the editor's was not: the same open note.
        assertSame(held, sessions.acquire(id))
        sessions.release(id)
        sessions.release(id)
    }

    @Test
    fun anEditorsUnsavedLookingWorkIsInTheExport() = runBlocking {
        createNoteWithText("Hello")
        val held = sessions.acquire(id)
        val box = held.document.addTextBox(held.state.firstPage()!!, RectPt(60f, 300f, 400f, 400f))
        held.document.setParagraph(held.state.paragraphIdsOf(box).single(), RichParagraph.of("Typed a moment ago"))
        val text = runner().run(id, ExportOptions(ExportFormat.TXT)).files.single().file.readText()
        assertTrue("Typed a moment ago" in text, text)
        sessions.release(id)
    }

    @Test
    fun theFactsAreTheNotesOwn() = runBlocking {
        createNoteWithText("x")
        val facts = runner().facts(id)
        assertEquals("Runner note", facts.title)
        assertEquals(1, facts.pageCount)
        assertTrue(facts.isPaged)
    }
}
