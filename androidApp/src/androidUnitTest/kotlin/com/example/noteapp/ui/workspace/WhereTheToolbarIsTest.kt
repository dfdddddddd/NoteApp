package com.example.noteapp.ui.workspace

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.example.noteapp.ui.note.canvas.NOTE_CANVAS_TAG
import com.example.noteapp.ui.note.tools.TOOLBAR_TAG
import com.example.noteapp.ui.note.tools.TOOLBAR_THICKNESS
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.note.tools.TOOLBAR_HANDLE_TAG
import com.example.noteapp.ui.note.tools.TOOLS_TAG
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.Test
import org.junit.After
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The bar can be moved on every device, and there is exactly one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w390dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WhereTheToolbarIsTest {
    @get:Rule
    val compose = createComposeRule()

    private val library = LibraryFixture()

    @After
    fun close() = library.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { library.idle(); condition() }

    private lateinit var editors: TabEditors<NoteEditorViewModel>

    private fun openANote(): WorkspaceViewModel {
        val id = library.note(1, "Kinematics")
        val workspace = WorkspaceViewModel(library.koin.get(), library.repository)
        editors = TabEditors(NoteEditorViewModel::class) { library.newEditor() }
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { WorkspaceScreen(workspace, library.viewModel, editors, onOpenSettings = {}) } }
        workspace.openNote(id)
        waitFor { bars() > 0 }
        return workspace
    }

    private fun bars() = compose.onAllNodesWithTag(TOOLS_TAG).fetchSemanticsNodes().size
    private fun handles(count: Int) = compose.onAllNodesWithTag(TOOLBAR_HANDLE_TAG).assertCountEquals(count)
    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getBoundsInRoot()
    private fun moveTo(place: String) {
        compose.onNodeWithTag(TOOLBAR_HANDLE_TAG).performClick()
        compose.onNodeWithText(place).performClick()
        compose.waitForIdle(); library.idle(); compose.waitForIdle()
    }
    private fun oneBar() = compose.onAllNodesWithTag(TOOLS_TAG).assertCountEquals(1)

    @Test
    fun upright() { openANote(); oneBar(); handles(1) }

    @Test
    @Config(qualifiers = "w800dp-h390dp-mdpi")
    fun onItsSide() { openANote(); oneBar(); handles(1) }

    @Test
    @Config(qualifiers = "w1000dp-h800dp-mdpi")
    fun onATabletItIsMovedAsWell() {
        openANote(); oneBar(); handles(1)
        val page = bounds(NOTE_CANVAS_TAG)
        assertEquals(1000.dp, page.right)
        moveTo("On the left")
        assertEquals(TOOLBAR_THICKNESS, bounds(NOTE_CANVAS_TAG).left)
        // Below the tabs, which stay at the top.
        moveTo("At the top")
        val bar = bounds(TOOLBAR_TAG)
        assertTrue(bar.top >= bounds(LIBRARY_TAB_TAG).bottom && bounds(NOTE_CANVAS_TAG).top == bar.bottom, "$bar")
        moveTo("Floating")
        assertTrue(bounds(TOOLBAR_TAG).width in 400.dp..520.dp, "${bounds(TOOLBAR_TAG).width}")
        oneBar()
    }

    @Test
    @Config(qualifiers = "w900dp-h540dp-mdpi")
    fun twoNotesShareOne() {
        val workspace = openANote()
        handles(1)
        workspace.split(SplitAxis.ROW)
        waitFor { workspace.workspace.value.leafCount == 2 }
        workspace.focus(workspace.workspace.value.leaves.first { it.showsLibrary }.id)
        workspace.openNote(library.note(2, "Forces"))
        waitFor { compose.onAllNodesWithTag(NOTE_CANVAS_TAG).fetchSemanticsNodes().size == 2 && bars() == 1 }
        handles(1)
        fun pages() = compose.onAllNodesWithTag(NOTE_CANVAS_TAG).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.left }
        assertEquals(900f, pages()[1].right)
        moveTo("On the right")
        // Beside both of them, and not between.
        assertEquals(900f - TOOLBAR_THICKNESS.value, pages()[1].right)
        assertEquals(0f, pages()[0].left)
        assertEquals(900.dp, bounds(TOOLBAR_TAG).right)
        // Where it was put holds for the other note too.
        workspace.focus(workspace.workspace.value.leaves.first { it.id != workspace.workspace.value.focusedPaneId }.id)
        compose.waitForIdle(); waitFor { bars() == 1 }
        assertEquals(900.dp, bounds(TOOLBAR_TAG).right)
        handles(1)

        // Typing in one of them, the bar for that is below both, and the pens are away.
        val editor = editors.editorFor(workspace.workspace.value.focusedLeaf.activeTab!!.id)
        editor.addTextBoxAt(editor.state.value.pages.first().id, 60f, 60f)
        waitFor { editor.state.value.editingText }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Bold").assertIsDisplayed()
        handles(0)
        assertEquals(900f, pages()[1].right)
    }

    /** Whole, and not only a part of it that is left at the edge, wherever the bar is. */
    private fun undoAndRedoAreSeen() {
        openANote()
        for (place in listOf("At the bottom", "On the left", "On the right", "At the top", "Floating")) {
            moveTo(place)
            for (name in listOf("Undo", "Redo")) {
                val button = compose.onNodeWithContentDescription(name)
                val seen = button.getBoundsInRoot(); val whole = button.getUnclippedBoundsInRoot()
                assertTrue(seen.width >= 40.dp && seen.width == whole.width && seen.height == whole.height, "$name, $place: $seen of $whole")
            }
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp-mdpi")
    fun undoAndRedoOnTheSmallestPhone() = undoAndRedoAreSeen()

    @Test
    @Config(qualifiers = "w640dp-h320dp-mdpi")
    fun undoAndRedoOnASmallPhoneOnItsSide() = undoAndRedoAreSeen()

    @Test
    @Config(qualifiers = "w480dp-h480dp-mdpi")
    fun undoAndRedoInTheSmallestWindowOnAComputer() = undoAndRedoAreSeen()

    @Test
    @Config(qualifiers = "w820dp-h1180dp-mdpi")
    fun undoAndRedoOnAnUprightIPad() = undoAndRedoAreSeen()

    @Test
    @Config(qualifiers = "w1400dp-h900dp-mdpi")
    fun undoAndRedoOnAWideScreen() = undoAndRedoAreSeen()
}
