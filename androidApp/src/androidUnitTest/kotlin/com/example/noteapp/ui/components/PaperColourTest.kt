package com.example.noteapp.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.ColorMath
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.setPageBackground
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.library.NewNoteDialog
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.tools.noteActionTag
import com.example.noteapp.ui.note.tools.COLOUR_SQUARE_TAG
import com.example.noteapp.ui.note.tools.HUE_STRIP_TAG
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaperColourTest {
    @get:Rule
    val compose = createComposeRule()

    private var color by mutableStateOf(ArgbColor.WHITE)
    private var shown by mutableStateOf(true)
    private val picked = mutableListOf<ArgbColor>()
    private val yellow = PaperColors.PRESETS.single { it.name == "Yellow" }.color

    private fun show(settleMillis: Long = 0) = compose.setContent {
        if (shown) Column(Modifier.verticalScroll(rememberScrollState())) {
            PaperColourChoice(color, { picked += it; color = it }, settleMillis = settleMillis)
        }
    }

    private fun tap(tag: String, at: TouchInjectionScope.() -> Offset) {
        compose.onNodeWithTag(tag).performTouchInput { click(at()) }
        compose.waitForIdle()
    }

    private fun hex(text: String) = compose.onNode(hasSetTextAction() and hasText("Hex")).performTextReplacement(text)

    @Test
    fun aNamedColourIsPickedWithOneTap() {
        show(settleMillis = 300)
        compose.onNodeWithTag(paperColourTag("Yellow")).performClick()
        compose.onNodeWithTag(paperColourTag("Yellow")).assertIsSelected()
        assertEquals(listOf(yellow), picked)
    }

    @Test
    fun aColourOfYourOwnIsPickedFreely() {
        show()
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).performClick()
        hex("#A1B2C3")
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).assertIsSelected()
        assertEquals(ArgbColor.parse("#A1B2C3"), color)
    }

    /** The square is drawn in the picker's hue; one left on red makes the next touch red. */
    @Test
    fun aTypedColourMovesThePickerToItsHue() {
        show()
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).performClick()
        hex("#A1B2C3")
        tap(COLOUR_SQUARE_TAG) { centerRight + Offset(-2f, 0f) }
        val hue = ColorMath.toHsv(color).hue
        assertTrue(hue in 200f..220f, "hue $hue")
    }

    @Test
    fun theHueStripKeepsTheShadeChosenSinceThePickerOpened() {
        show()
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).performClick()
        tap(HUE_STRIP_TAG) { center }
        assertTrue(ColorMath.toHsv(color).saturation > 0.2f, "white paper should take a tint, got $color")
        tap(COLOUR_SQUARE_TAG) { center }
        val chosen = ColorMath.toHsv(color)
        tap(HUE_STRIP_TAG) { percentOffset(0.25f, 0.5f) }
        val after = ColorMath.toHsv(color)
        assertEquals(90f, after.hue, 5f)
        assertEquals(chosen.saturation, after.saturation, 0.03f)
        assertEquals(chosen.value, after.value, 0.03f)
    }

    @Test
    fun onlyTheColourItRestsOnReachesANote() {
        show(settleMillis = 300)
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        for (text in listOf("#A1B2C3", "#A1B2C4", "#A1B2C5")) {
            hex(text)
            compose.mainClock.advanceTimeBy(100)
        }
        assertEquals(emptyList(), picked.toList())
        compose.mainClock.advanceTimeBy(500)
        assertEquals(listOf(ArgbColor.parse("#A1B2C5")), picked.toList())
    }

    @Test
    fun closingStraightAwayKeepsTheColour() {
        show(settleMillis = 60_000)
        compose.onNodeWithTag(PAPER_COLOUR_OWN_TAG).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        hex("#A1B2C3")
        compose.mainClock.advanceTimeBy(100)
        shown = false
        compose.mainClock.advanceTimeBy(100)
        assertEquals(listOf(ArgbColor.parse("#A1B2C3")), picked.toList())
    }

    @Test
    fun aNewNoteIsMadeOnTheColourChosenForIt() {
        var made: BackgroundSpec? = null
        compose.setContent {
            NewNoteDialog(AppSettings(), onDismiss = {}, onCreate = { _, _, _, background, _ -> made = background })
        }
        compose.onNodeWithTag(paperColourTag("Yellow")).performScrollTo().performClick()
        compose.onNodeWithText("Lined").performScrollTo().performClick()
        compose.onNodeWithText("Create").performClick()
        assertEquals(yellow, made?.paperColor)
        assertEquals(BackgroundPattern.LINED, made?.pattern)
    }

    @Test
    fun insideANoteThePageOrTheWholeNoteTakesTheColour() {
        val library = LibraryFixture()
        val id = library.note(1, "Two pages") {
            // Paper of its own, which "the whole note" used to pass over.
            it.document.setPageBackground(it.document.addPage(), BackgroundSpec.GRID_5MM)
        }
        val editor = library.editor(id)
        compose.setContent { NoteEditorScreen(editor, {}) }
        fun settled(until: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); until() }
        fun papers() = editor.state.value.pages.map { it.background.paperColor }
        settled { !editor.state.value.loading && editor.state.value.pages.size == 2 }

        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.PAGE_SETUP)).performScrollTo().performClick()
        compose.onNodeWithTag(paperColourTag("Yellow")).performScrollTo().performClick()
        settled { papers() == listOf(yellow, ArgbColor.WHITE) }
        compose.onNodeWithText("Use for the whole note").performScrollTo().performClick()
        settled { papers() == listOf(yellow, yellow) }
        library.close()
    }
}
