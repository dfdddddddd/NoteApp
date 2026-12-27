package com.example.noteapp.previews

import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.doc.setBackgroundOfEveryPage
import com.example.noteapp.core.doc.BackgroundSpec
import android.graphics.Bitmap
import android.graphics.Color
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setCoverPage
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.export.NoteExporter
import com.example.noteapp.export.OriginalsMerger
import com.example.noteapp.ui.note.canvas.TestClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotePreviewsTest {
    private val folder = java.nio.file.Files.createTempDirectory("previews").toFile().also { it.deleteOnExit() }
    private val id = NoteId("note00000000000a")
    private fun entry(modified: Long = 1, id: NoteId = this.id) = NoteEntry(id, "n", modifiedAtMillis = modified)

    private var drawn = 0
    private fun previews(result: () -> Bitmap? = { Bitmap.createBitmap(30, 40, Bitmap.Config.ARGB_8888) }) =
        NotePreviews(folder) { _, _ -> drawn++; result() }

    @Test
    fun aNoteIsDrawnOnceForEachVersionOfIt() = runBlocking {
        val previews = previews()
        assertNotNull(previews.current(entry(1), PreviewSpec()))
        assertNotNull(previews.current(entry(1), PreviewSpec()))
        assertEquals(1, drawn)
        previews.current(entry(2), PreviewSpec())
        assertEquals(2, drawn)
        assertEquals(1, folder.listFiles()!!.size, "the old version's picture is still there")
    }

    @Test
    fun afterARestartThePictureIsReadAndNotDrawn() = runBlocking {
        previews().current(entry(), PreviewSpec())
        assertNotNull(previews().current(entry(), PreviewSpec()))
        assertEquals(1, drawn)
    }

    @Test
    fun aChangedNoteStillHasItsPreviousPictureToShow() = runBlocking {
        previews().current(entry(1), PreviewSpec())
        val later = previews()
        assertNull(later.atHand(entry(2), PreviewSpec()))
        assertNotNull(later.previous(entry(2)))
        assertEquals(1, drawn)
    }

    @Test
    fun twoRowsWantingTheSamePictureDrawItOnce() = runBlocking {
        val previews = previews()
        val both = List(2) { async(Dispatchers.Default) { previews.current(entry(), PreviewSpec()) } }
        both.forEach { assertNotNull(it.await()) }
        assertEquals(1, drawn)
    }

    @Test
    fun aNoteThatCannotBeDrawnIsNotTriedAgainUntilItChanges() = runBlocking {
        val previews = previews { error("damaged") }
        repeat(3) { assertNull(previews.current(entry(1), PreviewSpec())) }
        assertEquals(1, drawn)
        previews.current(entry(2), PreviewSpec())
        assertEquals(2, drawn)
    }

    @Test
    fun aDeletedNoteLeavesNoPictureBehind() = runBlocking {
        val previews = previews()
        val other = NoteId("note00000000000b")
        previews.current(entry(), PreviewSpec())
        previews.current(entry(id = other), PreviewSpec())
        previews.keepOnly(setOf(other))
        assertNull(previews.atHand(entry(), PreviewSpec()))
        assertEquals(listOf(other.value), folder.listFiles()!!.map { it.name.substringBefore("@") })
    }

    // ---- what is drawn ----

    private val clock = TestClock()
    private val store = NoteStore(
        FakeFileSystem().apply { allowDeletingOpenFiles = true; allowClobberingEmptyDirectories = true },
        "/library".toPath(), clock, random = kotlin.random.Random(3),
    )
    private val sessions = NoteSessions(store, clock, { ActorId("actorAAAAAAA") }, CoroutineScope(Dispatchers.Unconfined))

    private fun drawing(): NotePreviewDrawing {
        val service = NoteExportService(
            NoteExporter(sessions, FileSystem.SYSTEM, folder.toOkioPath()), merger = OriginalsMerger { _, _, _ -> error("no PDF") }, settleTimeoutMs = 200,
        )
        return NotePreviewDrawing(NoteExportRunner(sessions, clock, service), service)
    }

    private fun darkPixels(bitmap: Bitmap): Int {
        var dark = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) if (Color.red(bitmap.getPixel(x, y)) < 120) dark++
        return dark
    }

    private fun NoteStore.OpenNote.type(page: com.example.noteapp.core.common.ObjectId, at: RectPt) {
        val box = document.addTextBox(page, at)
        document.setParagraph(state.paragraphIdsOf(box).single(), RichParagraph.of("Written in big enough a sentence to leave marks on the page"))
    }

    @Test
    fun theFirstTheLastViewedOrTheChosenPageIsShown() = runBlocking {
        val note = store.create(noteId = id, actor = ActorId("actorAAAAAAA"), title = "n")
        val second = note.document.addPage()
        note.type(second, RectPt(60f, 60f, 400f, 200f))
        note.document.setCoverPage(second)
        note.close()
        val drawing = drawing()
        assertEquals(0, darkPixels(drawing.draw(id, PreviewSpec(PreviewPage.FIRST))!!))
        assertTrue(darkPixels(drawing.draw(id, PreviewSpec(PreviewPage.CHOSEN))!!) > 20)
        assertTrue(darkPixels(drawing.draw(id, PreviewSpec(PreviewPage.LAST_VIEWED, second.value))!!) > 20)
        assertEquals(0, darkPixels(drawing.draw(id, PreviewSpec(PreviewPage.LAST_VIEWED, "gone"))!!))
        assertTrue(darkPixels(drawing.draw(id, PreviewSpec(PreviewPage.FIRST, darkPaper = true))!!) > 1000, "dark paper is dark")
    }

    @Test
    fun aCanvasWithoutEdgesIsShownWhereItWasWrittenOn() = runBlocking {
        val note = store.create(noteId = id, actor = ActorId("actorAAAAAAA"), title = "n", canvasMode = CanvasMode.INFINITE_CANVAS)
        note.type(note.state.firstPage()!!, RectPt(5000f, 7000f, 5300f, 7200f))
        note.close()
        assertTrue(darkPixels(drawing().draw(id, PreviewSpec())!!) > 20)
    }

    /** Black on dark paper, it could not be read; in the note itself it is light. */
    @Test
    fun typedTextIsLightOnDarkPaper() = runBlocking {
        val note = store.create(noteId = id, actor = ActorId("actorAAAAAAA"), title = "n")
        note.type(note.state.firstPage()!!, RectPt(60f, 60f, 400f, 200f))
        note.close()
        val bitmap = drawing().draw(id, PreviewSpec(darkPaper = true))!!
        val light = (0 until bitmap.height).sumOf { y -> (0 until bitmap.width).count { x -> Color.red(bitmap.getPixel(x, y)) > 140 } }
        assertTrue(light > 20, "$light light pixels")
    }

    @Test
    fun colouredPaperIsShownInItsColour() = runBlocking {
        val note = store.create(noteId = id, actor = ActorId("actorAAAAAAA"), title = "n")
        val yellow = com.example.noteapp.core.doc.ArgbColor.parse("#FFF3B0")
        note.document.setBackgroundOfEveryPage(BackgroundSpec.BLANK.withPaperColor(yellow))
        note.close()
        for (dark in listOf(false, true)) {
            assertEquals(yellow.packed, drawing().draw(id, PreviewSpec(darkPaper = dark))!!.getPixel(180, 200))
        }
    }
}
