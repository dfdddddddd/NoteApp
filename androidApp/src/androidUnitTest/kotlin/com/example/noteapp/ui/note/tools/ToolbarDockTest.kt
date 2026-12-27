package com.example.noteapp.ui.note.tools

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.tools.ToolbarPosition
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.canvas.NOTE_CANVAS_TAG
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w390dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolbarDockTest {
    @get:Rule
    val compose = createComposeRule()

    private val library = LibraryFixture()
    private lateinit var editor: NoteEditorViewModel

    @Before
    fun open() {
        editor = library.editor(library.note(1, "Kinematics"))
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { NoteEditorScreen(editor, onBack = {}, movableToolbar = true, openNotes = {}) } }
        waitFor { editor.state.value.pages.isNotEmpty() }
    }

    @After
    fun close() = library.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { library.idle(); condition() }

    private fun boundsOf(tag: String): DpRect = compose.onNodeWithTag(tag).getBoundsInRoot()
    private val room: DpRect by lazy { boundsOf(NOTE_CANVAS_TAG).let { DpRect(it.left, it.top, it.right, boundsOf(TOOLBAR_TAG).bottom) } }

    /** By its handle to a place in the window, in steps as a finger does it. */
    private fun drag(x: Float, y: Float) {
        val from = boundsOf(TOOLBAR_HANDLE_TAG)
        val by = Offset(x - (from.left + from.width / 2).value, y - (from.top + from.height / 2).value)
        compose.onNodeWithTag(TOOLBAR_HANDLE_TAG).performTouchInput {
            down(center)
            // The handle goes with the finger, and a place is told from where the handle is.
            moveBy(by * 0.5f); moveBy(by * 0.5f); up()
        }
        compose.waitForIdle()
    }

    private val place get() = editor.state.value.settings.toolbar

    @Test
    fun itGoesToTheEdgeItIsDraggedToAndThePageGetsTheRest() {
        room
        assertEquals(ToolbarPosition.BOTTOM, place.position)
        for ((x, y, position) in listOf(Triple(8f, 400f, ToolbarPosition.LEFT), Triple(382f, 380f, ToolbarPosition.RIGHT), Triple(200f, room.top.value + 10f, ToolbarPosition.TOP), Triple(200f, 795f, ToolbarPosition.BOTTOM))) {
            drag(x, y)
            assertEquals(position, place.position)
            val bar = boundsOf(TOOLBAR_TAG); val page = boundsOf(NOTE_CANVAS_TAG)
            when (position) {
                ToolbarPosition.LEFT -> { assertEquals(room.left, bar.left); assertEquals(bar.right, page.left); assertEquals(room.right, page.right) }
                ToolbarPosition.RIGHT -> { assertEquals(room.right, bar.right); assertEquals(page.right, bar.left); assertEquals(room.left, page.left) }
                ToolbarPosition.TOP -> { assertEquals(room.top, bar.top); assertEquals(bar.bottom, page.top); assertEquals(room.bottom, page.bottom) }
                else -> { assertEquals(room.bottom, bar.bottom); assertEquals(page.bottom, bar.top); assertEquals(room.top, page.top) }
            }
            assertEquals(TOOLBAR_THICKNESS, if (place.isUpright) bar.width else bar.height)
        }
        waitFor { library.settings.current.toolbar.position == ToolbarPosition.BOTTOM }
    }

    @Test
    fun letGoOverThePageItStaysThereAndAllToolsAreStillReached() {
        drag(150f, 400f)
        assertEquals(ToolbarPosition.FLOATING, place.position)
        val bar = boundsOf(TOOLBAR_TAG); val page = boundsOf(NOTE_CANVAS_TAG)
        assertTrue(bar.width <= 268.dp && bar.width > 150.dp, "it is ${bar.width} wide")
        assertTrue(abs((bar.top + 24.dp - 400.dp).value) < 2, "it is at ${bar.top}")
        assertEquals(390.dp, page.width)
        assertTrue(page.bottom > bar.bottom + 100.dp)
        waitFor { library.settings.current.toolbar.position == ToolbarPosition.FLOATING }

        compose.onNodeWithContentDescription("Ruler").performScrollTo().performClick()
        waitFor { editor.state.value.ruler.visible }
    }

    @Test
    fun itKeepsTheViewOfThePage() {
        val before = editor.inkController
        drag(8f, 400f)
        assertTrue(before === editor.inkController)
        compose.onNodeWithTag(NOTE_CANVAS_TAG).assertIsDisplayed()
        // From the side it stands, also over the page.
        drag(200f, 300f)
        assertTrue(place.stands)
        assertEquals(TOOLBAR_THICKNESS, boundsOf(TOOLBAR_TAG).width)
    }

    @Test
    fun itsPlacesAreInAMenuToo() {
        compose.onNodeWithTag(TOOLBAR_HANDLE_TAG).performClick()
        compose.onNodeWithText("On the right").performClick()
        waitFor { place.position == ToolbarPosition.RIGHT }
        compose.onNodeWithContentDescription("Ruler").performScrollTo().performClick()
        waitFor { editor.state.value.ruler.visible }
    }

    @Test
    fun whileTextIsTypedItsBarIsAboveTheKeyboard() {
        drag(8f, 400f)
        editor.addTextBoxAt(editor.state.value.pages.first().id, 60f, 60f)
        waitFor { editor.state.value.editingText }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Bold").assertIsDisplayed()
        compose.onNodeWithTag(TOOLBAR_HANDLE_TAG).assertDoesNotExist()
        assertEquals(390.dp, boundsOf(NOTE_CANVAS_TAG).width)
    }
}
