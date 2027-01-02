package com.example.noteapp.ui.workspace

import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.tools.KeyCommand
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.WorkspacePolicy
import com.example.noteapp.core.workspace.WorkspaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The workspace view model, against a real library index and a real session file.
 *
 * The structural rules are tested in the core's own suite; what is left here is the wiring that
 * only exists on this side, and that is where every fault reported from a device so far has been:
 * where tab labels come from, what a window too narrow to split does, which pane a note opens in,
 * what happens to a tab when its note is trashed, and whether a key command reaches the workspace
 * rather than the document.
 *
 * Built by hand rather than through Koin - an in-memory SQLite database and Okio's fake filesystem
 * are all it needs - which is the piece of test infrastructure milestone 4 said was missing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class WorkspaceViewModelTest {

    private class TestClock(var millis: Long = 1_700_000_000_000) : Clock {
        override fun nowMillis(): Long = millis
    }

    private val dispatcher = StandardTestDispatcher()
    private lateinit var driver: AndroidSqliteDriver
    private lateinit var repository: LibraryRepository
    private lateinit var fileSystem: FakeFileSystem
    private lateinit var store: WorkspaceStore

    private val root = "/library".toPath()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        driver = AndroidSqliteDriver(
            schema = LibraryDatabase.Schema,
            context = RuntimeEnvironment.getApplication(),
            name = null,
        )
        repository = LibraryRepository(LibraryDatabase(driver), TestClock())
        fileSystem = FakeFileSystem().apply { allowDeletingOpenFiles = true }
        store = WorkspaceStore(fileSystem, root / WorkspaceStore.FILE_NAME)
    }

    @After
    fun tearDown() {
        driver.close()
        Dispatchers.resetMain()
    }

    private fun note(n: Int, title: String): NoteId {
        val id = NoteId("note00000000000$n")
        repository.upsertNote(
            NoteEntry(id = id, title = title, canvasMode = CanvasMode.PAGED),
        )
        return id
    }

    private fun viewModel(policy: WorkspacePolicy = WorkspacePolicy()) =
        WorkspaceViewModel(store, repository, policy, ioContext = dispatcher).apply {
            // A tablet in landscape, so splits are allowed unless a test says otherwise.
            windowWidthDp = 1_280f
            windowHeightDp = 800f
        }

    @Test
    fun aTabIsLabelledFromTheLibraryIndex() {
        val model = viewModel()
        model.openNote(note(1, "Lecture notes"))

        assertEquals("Lecture notes", model.workspace.value.activeTab?.title)
    }

    @Test
    fun aTabOpensBeforeTheSessionIsWritten() {
        val storage = kotlinx.coroutines.test.StandardTestDispatcher()
        val model = WorkspaceViewModel(store, repository, ioContext = storage)
        model.openNote(note(1, "Lecture notes"))

        assertEquals(1, model.workspace.value.tabCount)
        assertFalse(fileSystem.exists(root / WorkspaceStore.FILE_NAME), "the tap waited for the file")
        storage.scheduler.advanceUntilIdle()
        assertTrue(fileSystem.exists(root / WorkspaceStore.FILE_NAME))
    }

    @Test
    fun openingANoteWritesTheSessionStraightAway() {
        val model = viewModel()
        model.openNote(note(1, "Lecture notes"))

        dispatcher.scheduler.advanceUntilIdle()

        // A structural edit is flushed rather than waiting for the app to stop: the user would
        // notice losing a tab, and there is one of these per gesture rather than per frame.
        assertFalse(store.isDirty)
        val reread = WorkspaceStore(fileSystem, root / WorkspaceStore.FILE_NAME).load { true }
        assertEquals(1, reread.tabCount)
    }

    /** A pane too narrow to halve has no sideways split to offer, only a lengthways one. */
    @Test
    fun aPaneTooNarrowRefusesToSplitAcross() {
        val model = viewModel()
        // The narrowest phone Android ships, which cannot hold two 180 dp columns.
        model.windowWidthDp = 320f
        model.windowHeightDp = 820f
        model.openNote(note(1, "Lecture notes"))
        val pane = model.workspace.value.focusedPaneId

        assertFalse(model.splitFits(pane, SplitAxis.ROW), "320 dp cannot hold two columns")
        model.split(SplitAxis.ROW)
        assertEquals(1, model.workspace.value.leafCount)

        // Lengthways it fits, which is what makes a split usable on a phone at all.
        assertTrue(model.splitFits(pane, SplitAxis.COLUMN))
        model.split(SplitAxis.COLUMN)
        assertEquals(2, model.workspace.value.leafCount)
    }

    /**
     * A pane's own size decides its split, not the window's.
     *
     * The bug a device found: split the window into a top and a bottom half, then try to split the
     * bottom half into two side by side and the app said there was not enough room - on a 1 280 dp
     * tablet, for two columns of 640 dp. The old rule asked whether the *window* could hold
     * `panes + 1` minimum widths, which is the right question only while every pane is a column of
     * the window. The bottom half of a horizontal split is as wide as the whole window, so the
     * question is about that pane, and a measured pane has every ancestor split already in it.
     */
    @Test
    fun aFullWidthHalfCanBeSplitIntoTwoColumns() {
        val model = viewModel()
        model.openNote(note(1, "Lecture notes"))
        model.split(SplitAxis.COLUMN)
        // What the layout reports: each half is the full width of the window and half its height.
        for (leaf in model.workspace.value.leaves) {
            model.setPaneExtent(leaf.id, widthDp = 1_280f, heightDp = 397f)
        }

        val half = model.workspace.value.focusedPaneId
        assertTrue(model.splitFits(half, SplitAxis.ROW), "a full-width half holds two columns")
        model.split(SplitAxis.ROW)

        assertEquals(3, model.workspace.value.leafCount, "the quarters a device asked for")
    }

    /**
     * And the same rule in the other direction: a measured pane can refuse what the window would
     * have allowed.
     */
    @Test
    fun aQuarterTooNarrowToHalveAgainRefuses() {
        val model = viewModel()
        model.openNote(note(1, "Lecture notes"))
        val pane = model.workspace.value.focusedPaneId
        // A quarter of the tablet: 320 dp wide, which the window on its own would have allowed.
        model.setPaneExtent(pane, widthDp = 320f, heightDp = 397f)

        assertFalse(model.splitFits(pane, SplitAxis.ROW), "the pane is asked, not the window")
        assertTrue(model.splitFits(pane, SplitAxis.COLUMN))
    }

    /** A pane that has left the tree takes its size with it, so a reused id cannot inherit it. */
    @Test
    fun forgettingAPaneFallsBackToTheWindow() {
        val model = viewModel()
        model.openNote(note(1, "Lecture notes"))
        val pane = model.workspace.value.focusedPaneId
        model.setPaneExtent(pane, widthDp = 100f, heightDp = 100f)
        assertFalse(model.splitFits(pane, SplitAxis.ROW))

        model.forgetPaneExtent(pane)

        assertTrue(model.splitFits(pane, SplitAxis.ROW), "back to the measured window")
    }

    /**
     * An empty pane has no tab to split, but a note can still be opened beside it.
     *
     * Reachable in two taps: close the only tab, then pick a note from the library's menu.
     */
    @Test
    fun anEmptyPaneHasNothingToSplitButStillHasRoomBesideIt() {
        val model = viewModel()
        val pane = model.workspace.value.focusedPaneId
        assertFalse(model.splitFits(pane, SplitAxis.ROW), "there is no tab to split")
        assertTrue(model.hasRoomForAnotherPane(pane, SplitAxis.ROW))

        model.openNoteInSplit(note(1, "First"))
        assertEquals(1, model.workspace.value.tabCount)
        assertEquals("First", model.workspace.value.activeTab?.title)
    }

    @Test
    fun aWindowThatHasNotBeenMeasuredRefusesToSplit() {
        val model = WorkspaceViewModel(store, repository, ioContext = dispatcher)
        model.openNote(note(1, "Lecture notes"))
        val pane = model.workspace.value.focusedPaneId

        assertFalse(
            model.splitFits(pane, SplitAxis.ROW),
            "nothing is assumed before the first layout",
        )
    }

    @Test
    fun openingInSplitPutsTheNoteInASecondPane() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNoteInSplit(note(2, "Second"))

        val tree = model.workspace.value
        assertEquals(2, tree.leafCount)
        assertEquals("Second", tree.activeTab?.title, "the new pane takes the keyboard")
        assertEquals(listOf("First", "Second"), tree.visibleTabs.map { it.title })
    }

    @Test
    fun aNoteOpensInThePaneItWasAskedFor() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNoteInSplit(note(2, "Second"))
        val first = model.workspace.value.leaves.first().id

        model.openNote(note(3, "Third"), inPane = first)

        assertEquals(
            listOf("First", "Third"),
            model.workspace.value.leaf(first)!!.tabs.map { it.title },
        )
    }

    /** Trashing a note from the library must not leave a tab pointing at it. */
    @Test
    fun trashingANoteClosesItsTabs() {
        val model = viewModel()
        val keep = note(1, "Keep")
        val bin = note(2, "Bin")
        model.openNote(keep)
        model.openNote(bin)

        model.forgetNote(bin)

        assertEquals(setOf(keep), model.workspace.value.openNoteIds)
    }

    @Test
    fun forgettingANoteThatIsNotOpenChangesNothing() {
        val model = viewModel()
        model.openNote(note(1, "Keep"))
        val before = model.workspace.value

        model.forgetNote(NoteId("note000000000099"))

        assertEquals(before, model.workspace.value)
    }

    @Test
    fun aRestoredSessionDropsTabsForNotesTheLibraryNoLongerHas() = runTest(dispatcher) {
        val saving = viewModel()
        val kept = note(1, "Kept")
        val gone = note(2, "Gone")
        saving.openNote(kept)
        saving.openNote(gone)
        repository.trashNote(gone)

        val restored = viewModel()
        restored.restore()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(setOf(kept), restored.workspace.value.openNoteIds)
    }

    @Test
    fun aRestoredSessionTakesItsLabelsFromTheIndexAgain() = runTest(dispatcher) {
        val saving = viewModel()
        val noteId = note(1, "Before")
        saving.openNote(noteId)
        repository.renameNote(noteId, "After")

        val restored = viewModel()
        restored.restore()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals("After", restored.workspace.value.activeTab?.title)
    }

    // ---------------------------------------------------------------- dragging and flipping

    @Test
    fun aTabDroppedOnAnEdgeBecomesAPaneOfItsOwn() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNote(note(2, "Second"))
        val pane = model.workspace.value.focusedPaneId
        val tab = model.workspace.value.focusedLeaf.holds(NoteId("note000000000001"))!!.id

        model.dropTabOnEdge(tab, pane, SplitAxis.ROW, placeFirst = true)

        val tree = model.workspace.value
        assertEquals(2, tree.leafCount)
        assertEquals(2, tree.tabCount, "the tab moved rather than being copied")
        assertEquals(listOf("First", "Second"), tree.visibleTabs.map { it.title })
    }

    @Test
    fun aDropOnAnEdgeIsRefusedWhereThereIsNoRoomAndSaysSo() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNote(note(2, "Second"))
        val pane = model.workspace.value.focusedPaneId
        val tab = model.workspace.value.focusedLeaf.tabs.first().id
        model.setPaneExtent(pane, widthDp = 320f, heightDp = 300f)

        model.dropTabOnEdge(tab, pane, SplitAxis.ROW, placeFirst = false)

        assertEquals(1, model.workspace.value.leafCount)
        // Named, because "not enough room" left the user to guess which thing was too small.
        assertEquals("This pane is too narrow to split", model.message.value)
    }

    /** The limit on panes says so as itself, rather than blaming the pane's size. */
    @Test
    fun theLimitOnPanesSaysWhatItIs() {
        val model = viewModel(WorkspacePolicy(maxLeaves = 2))
        model.openNote(note(1, "First"))
        model.openNoteInSplit(note(2, "Second"))

        model.split(SplitAxis.ROW)

        assertEquals(2, model.workspace.value.leafCount)
        assertEquals("2 panes is the limit", model.message.value)
    }

    @Test
    fun flippingASplitExchangesThePanes() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNoteInSplit(note(2, "Second"))
        assertEquals(listOf("First", "Second"), model.workspace.value.visibleTabs.map { it.title })

        model.flip(model.workspace.value.root.id)

        assertEquals(listOf("Second", "First"), model.workspace.value.visibleTabs.map { it.title })
    }

    /** Splitting moves the tab now; a device asked for that, having had to close a duplicate. */
    @Test
    fun splittingMovesTheTabAndLeavesTheLibraryWhenItWasTheLastOne() {
        val model = viewModel()
        model.openNote(note(1, "Only"))

        model.split(SplitAxis.ROW)

        val tree = model.workspace.value
        assertEquals(2, tree.leafCount)
        assertEquals(1, tree.tabCount)
        assertEquals("Only", tree.activeTab?.title)
        assertTrue(tree.leaves.first().showsLibrary, "the pane it came from is on the library")
    }

    // ---------------------------------------------------------------- key commands

    @Test
    fun theWorkspaceCommandsReachTheWorkspace() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        model.openNote(note(2, "Second"))

        assertTrue(model.command(KeyCommand.PREVIOUS_TAB))
        assertEquals("First", model.workspace.value.activeTab?.title)
        assertTrue(model.command(KeyCommand.NEXT_TAB))
        assertEquals("Second", model.workspace.value.activeTab?.title)

        assertTrue(model.command(KeyCommand.CLOSE_TAB))
        assertEquals(setOf(NoteId("note000000000001")), model.workspace.value.openNoteIds)

        assertTrue(model.command(KeyCommand.REOPEN_CLOSED_TAB))
        assertEquals(2, model.workspace.value.tabCount)

        assertTrue(model.command(KeyCommand.SPLIT_BESIDE))
        assertEquals(2, model.workspace.value.leafCount)
        assertTrue(model.command(KeyCommand.FOCUS_NEXT_PANE))
        assertTrue(model.command(KeyCommand.CLOSE_PANE))
        assertEquals(1, model.workspace.value.leafCount)
    }

    @Test
    fun aNewTabCommandAsksWhichNoteRatherThanOpeningABlankOne() {
        val model = viewModel()
        model.openNote(note(1, "First"))

        assertNull(model.picker.value)
        assertTrue(model.command(KeyCommand.NEW_TAB))
        assertEquals(model.workspace.value.focusedPaneId, model.picker.value)

        model.dismissPicker()
        assertNull(model.picker.value)
    }

    @Test
    fun aCommandThatIsNotTheWorkspacesIsRefusedSoTheEditorCanHaveIt() {
        val model = viewModel()
        assertFalse(model.command(KeyCommand.UNDO))
        assertFalse(model.command(KeyCommand.INSERT_TABLE))
        assertFalse(model.command(KeyCommand.BOLD))
    }

    @Test
    fun openingPastTheTabLimitSaysSoRatherThanDoingNothing() {
        val model = viewModel(WorkspacePolicy(maxTabsPerPane = 2))
        model.openNote(note(1, "First"))
        model.openNote(note(2, "Second"))
        model.openNote(note(3, "Third"))

        assertEquals(2, model.workspace.value.tabCount)
        assertEquals("This pane already holds 2 tabs", model.message.value)
    }

    /** A pan records where the note is, but must not write a file per frame. */
    @Test
    fun recordingAViewDoesNotWriteUntilSomethingFlushes() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        val tab = model.workspace.value.activeTab!!.id

        model.recordView(
            tab,
            com.example.noteapp.core.ink.Viewport(scale = 2f, offsetXPx = -100f, offsetYPx = -200f),
            widthPx = 1_000f,
            heightPx = 800f,
        )

        assertTrue(store.isDirty, "the view should be held in memory")
        val onDisk = WorkspaceStore(fileSystem, root / WorkspaceStore.FILE_NAME).load { true }
        assertNull(onDisk.activeTab?.view, "and not written yet")

        // The centre of the window in canvas points, which is what survives a different pane size.
        val anchor = model.workspace.value.activeTab?.view
        assertEquals(2f, anchor?.scale)
        assertEquals(300f, anchor?.centreX)
        assertEquals(300f, anchor?.centreY)
    }

    @Test
    fun closingTheOthersKeepsTheOneAndCanBeTakenBack() {
        val model = viewModel()
        for (n in 1..3) model.openNote(note(n, "Note $n"))
        val kept = model.workspace.value.leaves.flatMap { it.tabs }.single { it.title == "Note 2" }

        model.closeOthers(kept.id)

        assertEquals(listOf("Note 2"), model.workspace.value.leaves.flatMap { it.tabs }.map { it.title })
        assertEquals(kept.id, model.workspace.value.activeTab?.id)
        model.reopenClosedTab()
        assertEquals(2, model.workspace.value.tabCount)
    }

    @Test
    fun aLockedZoomIsKeptWithItsTabAndIsOffInAnother() {
        val model = viewModel()
        model.openNote(note(1, "First"))
        val tab = model.workspace.value.activeTab!!.id
        model.recordView(tab, com.example.noteapp.core.ink.Viewport(scale = 2f, zoomLocked = true), widthPx = 1_000f, heightPx = 800f)
        model.openNote(note(2, "Second"))
        store.flush()
        val again = WorkspaceStore(fileSystem, root / WorkspaceStore.FILE_NAME).load { true }
        val tabs = again.leaves.flatMap { it.tabs }
        assertEquals(true, tabs.single { it.id == tab }.view?.zoomLocked)
        assertNull(tabs.single { it.id != tab }.view)

        val state = com.example.noteapp.ui.note.canvas.CanvasViewportState()
        val layout = com.example.noteapp.core.canvas.CanvasLayout.of(com.example.noteapp.core.doc.CanvasMode.PAGED, List(3) { com.example.noteapp.core.canvas.PageDescriptor(com.example.noteapp.core.common.ObjectId("p$it"), com.example.noteapp.core.doc.PageSize.DEFAULT, com.example.noteapp.core.doc.BackgroundSpec.BLANK) })
        state.onSized(androidx.compose.ui.unit.IntSize(1_000, 800), layout)
        assertEquals(false, state.isZoomLocked)
        state.restore(tabs.single { it.id == tab }.view!!, layout)
        assertTrue(state.isZoomLocked)
        // Fitting makes a view of its own, and is refused. Another note begins without the lock.
        state.apply(layout) { com.example.noteapp.core.canvas.CanvasNavigation.fitWidth(layout, 1_000f, 800f) }
        assertEquals(2f, state.viewport!!.scale)
        state.onSized(androidx.compose.ui.unit.IntSize(700, 900), layout)
        assertEquals(2f, state.viewport!!.scale)
        state.reset()
        state.reconcile(layout)
        assertEquals(false, state.isZoomLocked)
    }
}
