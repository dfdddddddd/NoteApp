package com.example.noteapp.ui.history

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.noteMenuEntries
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.util.TimeZone
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private var now = 1_700_000_000_000L
    private val library = LibraryFixture({ now })
    private val history: NoteHistory get() = library.koin.get()
    private val changed = mutableListOf<NoteId>()
    private val opened = mutableListOf<NoteId>()
    private var back = 0
    private lateinit var model: HistoryViewModel
    private val zone = TimeZone.getDefault()

    @Before fun utc() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    @After fun close() { library.close(); TimeZone.setDefault(zone) }

    private fun NoteStore.OpenNote.draw(page: ObjectId = state.pages().first(), y: Float = 100f) {
        val points = StrokePoints(FloatArray(40) { 50f + it * 10f }, FloatArray(40) { y })
        document.addStroke(page, writeStrokeData(points), BrushSpec.DEFAULT_BALLPOINT.copy(sizePoints = 12f), points.bounds())
    }

    private fun edit(note: NoteId, block: NoteStore.OpenNote.() -> Unit) = runBlocking {
        now += 60_000
        library.koin.get<NoteSessions>().withNote(note) { it.block() }
    }

    private fun strokes(note: NoteId): Int = runBlocking { library.koin.get<NoteSessions>().withNote(note) { n -> n.state.pages().sumOf { n.state.strokesOn(it).size } } }

    /** A note with one stroke, kept, and then a second one, not kept yet. */
    private fun noteWithPast(): NoteId = library.note(1, "Lecture").also { note ->
        edit(note) { draw() }
        runBlocking { history.keep(note) }
        edit(note) { draw(y = 300f) }
    }

    private fun show(note: NoteId) {
        val koin = library.koin
        model = HistoryViewModel(note, koin.get(), koin.get(), koin.get(), koin.get(), koin.get()) { changed += it }
        compose.setContent { HistoryScreen(model, darkPaper = false, onBack = { back++ }, onOpenNote = { opened += it }) }
        waitFor { !model.state.value.loading }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) { library.idle(); condition() }

    private fun tap(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun tapText(text: String) { compose.onNodeWithText(text).performClick(); compose.waitForIdle() }
    private fun versions() = model.state.value.versions
    private fun choose(index: Int) { tap(historyVersionTag(versions()[index].id)); waitFor { model.state.value.view != null } }

    private fun dark(bitmap: Bitmap) = (0 until bitmap.height step 2).sumOf { y -> (0 until bitmap.width step 2).count { x -> Color.red(bitmap.getPixel(x, y)) < 100 } }

    @Test
    fun theTopOfTheListIsHowTheNoteIsNowAndCannotBeRestored() {
        show(noteWithPast())
        assertEquals(listOf(2, 1), versions().map { it.strokeCount })
        choose(0)
        compose.onNodeWithTag(HISTORY_RESTORE_TAG).assertDoesNotExist()
        choose(1)
        compose.onNodeWithTag(historyVersionTag(versions()[1].id)).assertIsSelected()
        compose.onNodeWithTag(HISTORY_RESTORE_TAG).assertExists()
    }

    @Test
    fun aVersionShowsWhatWasInIt() {
        show(noteWithPast())
        choose(0)
        fun drawn() = runBlocking { model.state.value.view!!.let { it.picture(it.sheets.single(), 300)!! } }
        val both = dark(drawn())
        choose(1)
        val one = dark(drawn())
        assertTrue(one > 20 && both > one * 3 / 2, "$one dark in the first, $both in the second")
        compose.onNodeWithTag(historyPageTag(0)).assertExists()
    }

    @Test
    fun aClosedViewDrawsNothingAndDoesNotFail() {
        show(noteWithPast())
        choose(1)
        val view = model.state.value.view!!
        choose(0)
        waitFor { runBlocking { view.picture(view.sheets.single(), 100) } == null }
    }

    @Test
    fun restoringChangesTheNoteAndKeepsHowItWas() {
        val note = noteWithPast()
        show(note)
        choose(1)
        now += 60_000
        tap(HISTORY_RESTORE_TAG)
        waitFor { !model.state.value.busy && versions().size == 3 }
        assertEquals(1, strokes(note))
        assertEquals(listOf(1, 2, 1), versions().map { it.strokeCount })
        assertEquals(1, library.repository.note(note)?.strokeCount)
        assertEquals(listOf(note), changed)
        waitFor { compose.onAllNodesWithText("Open").fetchSemanticsNodes().isNotEmpty() }
        tapText("Open")
        waitFor { opened == listOf(note) }
    }

    @Test
    fun aVersionIsSavedAsANoteBesideTheOneItCameFrom() {
        val note = noteWithPast()
        val folder = library.folder("School")
        library.repository.moveNote(note, folder)
        show(note)
        choose(1)
        tap(HISTORY_MENU_TAG)
        tapText("Save as a new note")
        waitFor { !model.state.value.busy && changed.isNotEmpty() }
        val copy = changed.single()
        assertEquals(2, strokes(note))
        assertEquals(1, strokes(copy))
        val row = assertNotNull(library.repository.note(copy))
        assertEquals(folder, row.folderId)
        assertTrue(row.title.startsWith("Lecture ("), row.title)
    }

    @Test
    fun aNameIsShownInPlaceOfTheTimeAndCanBeTakenOff() {
        show(noteWithPast())
        choose(1)
        tap(HISTORY_MENU_TAG)
        tapText("Name this version…")
        compose.onNode(hasSetTextAction()).performTextReplacement("Before the exam")
        tapText("Save")
        waitFor { versions().last().name == "Before the exam" }
        waitFor { compose.onAllNodesWithText("Before the exam").fetchSemanticsNodes().size == 2 }
        tap(HISTORY_MENU_TAG)
        tapText("Take the name off")
        waitFor { versions().last().name == null }
    }

    @Test
    fun deletingAsksFirstAndTheNoteStays() {
        val note = noteWithPast()
        show(note)
        choose(1)
        tap(HISTORY_MENU_TAG)
        tapText("Delete")
        assertEquals(2, versions().size)
        tapText("Delete")
        waitFor { versions().size == 1 && !model.state.value.busy }
        assertNull(model.state.value.selected)
        assertEquals(2, strokes(note))
        choose(0)
        tap(HISTORY_MENU_TAG)
        compose.onNodeWithText("Delete").assertDoesNotExist()
    }

    @Test
    fun aDamagedVersionSaysSo() {
        val note = library.note(1, "Lecture")
        edit(note) { draw() }
        runBlocking { history.keep(note) }
        edit(note) { draw() }
        show(note)
        val path = library.store.noteDirectory(note) / "versions" / "${versions()[1].id}.version"
        okio.FileSystem.SYSTEM.write(path) { writeUtf8("x") }
        tap(historyVersionTag(versions()[1].id))
        waitFor { model.state.value.viewFailed }
        compose.onNodeWithText("This version cannot be opened. Its file may be damaged.").assertExists()
    }

    @Test
    fun aNoteWithNothingInItHasNoHistory() {
        show(library.note(1, "Empty"))
        compose.onNodeWithText("Nothing has been kept yet.", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "w400dp-h800dp")
    fun onAPhoneTheListComesFirstAndBackGoesToIt() {
        show(noteWithPast())
        compose.onNodeWithTag(HISTORY_LIST_TAG).assertExists()
        choose(1)
        compose.onNodeWithTag(HISTORY_LIST_TAG).assertDoesNotExist()
        compose.onNodeWithTag(HISTORY_RESTORE_TAG).assertExists()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("Back")).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(HISTORY_LIST_TAG).assertExists()
        assertEquals(0, back)
    }

    // ---- when versions are kept ----

    @Test
    fun leavingANoteKeepsAVersionAndSoDoesOpeningOneThatIsNotAsItWas() {
        val note = library.note(1, "Lecture") { it.draw() }
        val editor = library.editor(note)
        waitFor { runBlocking { history.versions(note) }.size == 1 }
        waitFor { editor.state.value.noteId == note && !editor.state.value.loading }
        edit(note) { draw() }
        assertEquals(1, runBlocking { history.versions(note) }.size)
        editor.open(library.note(2, "Other"))
        waitFor { runBlocking { history.versions(note) }.map { it.strokeCount } == listOf(2, 1) }
    }

    @Test
    fun anOpenEditorShowsWhatWasRestoredAndCanUndoIt() {
        val note = noteWithPast()
        val editor = library.editor(note)
        waitFor { editor.state.value.strokeCount == 2 && runBlocking { history.versions(note) }.size == 2 }
        val page = editor.state.value.pages.first().id
        assertEquals(2, editor.inkController!!.cache.strokesInDrawOrder(page).size)
        runBlocking { history.restore(note, history.versions(note).last().id) }
        waitFor { editor.state.value.strokeCount == 1 }
        assertEquals(1, editor.inkController!!.cache.strokesInDrawOrder(page).size)
        assertTrue(editor.state.value.canUndo)
        editor.undo()
        waitFor { editor.state.value.strokeCount == 2 }
        assertEquals(2, editor.inkController!!.cache.strokesInDrawOrder(page).size)
    }

    @Test
    fun everyOpenNoteIsKeptAtOnce() = runBlocking {
        val notes = listOf(library.note(1, "One"), library.note(2, "Two"))
        val closed = library.note(3, "Three") { it.draw() }
        val sessions = library.koin.get<NoteSessions>()
        notes.forEach { sessions.acquire(it).draw() }
        history.keepOpenNotes()
        assertEquals(listOf(1, 1, 0), (notes + closed).map { history.versions(it).size })
        notes.forEach { sessions.release(it) }
    }

    @Test
    fun bothMenusOpenIt() {
        val note = library.note(1, "Lecture") { it.draw() }
        var inEditor by androidx.compose.runtime.mutableStateOf(false)
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalOpenHistory provides { opened += it }) {
                if (inEditor) com.example.noteapp.ui.note.NoteEditorScreen(library.editor(note), onBack = {})
                else com.example.noteapp.ui.library.LibraryScreen(library.viewModel, onOpenSettings = {})
            }
        }
        waitFor { compose.onAllNodesWithTag(com.example.noteapp.ui.library.noteMenuTag(note)).fetchSemanticsNodes().isNotEmpty() }
        tap(com.example.noteapp.ui.library.noteMenuTag(note))
        tapText("Version history")
        assertEquals(listOf(note), opened)
        inEditor = true
        waitFor { compose.onAllNodesWithContentDescription("Note menu").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Note menu").performClick()
        tapText("Version history")
        assertEquals(listOf(note, note), opened)
    }

    @Test
    fun theMenuOffersItForEveryKindOfNote() {
        assertTrue(NoteAction.HISTORY in noteMenuEntries(paged = true, pageCount = 1))
        assertTrue(NoteAction.HISTORY in noteMenuEntries(paged = false, pageCount = 1))
    }

    // ---- pieces ----

    @Test
    fun aVeryLongPageIsCutIntoPiecesThatTouch() {
        fun sheet(area: RectPt) = ExportSheet(ObjectId("p"), 0, 0, 1, area)
        val page = sheet(RectPt(0f, 0f, 595f, 842f))
        assertEquals(listOf(page), inParts(listOf(page)))
        val long = inParts(listOf(sheet(RectPt(0f, 0f, 600f, 9000f)))).map { it.source }
        assertEquals(10, long.size)
        assertEquals(0f, long.first().top)
        assertEquals(9000f, long.last().bottom)
        assertTrue(long.zipWithNext().all { (a, b) -> a.bottom == b.top })
        val wide = inParts(listOf(sheet(RectPt(0f, 0f, 9000f, 600f)))).map { it.source }
        assertTrue(wide.size == 10 && wide.zipWithNext().all { (a, b) -> a.right == b.left && a.height == 600f })
    }

    @Test
    fun daysAreNamedByTheClockHere() {
        val midnight = 1_700_438_400_000L
        assertEquals("Today", dayLabel(midnight, midnight + 1))
        assertEquals("Yesterday", dayLabel(midnight - 1, midnight))
        assertFalse(dayLabel(midnight - 86_400_001, midnight) in setOf("Today", "Yesterday"))
    }
}
