package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setPageBackground
import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.tools.ToolPalette
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.theme.NoteAppTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The pens on the bar, the presets behind their button, and the three sizes, in a real note. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1300dp-h900dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PenBarTest {
    @get:Rule
    val compose = createComposeRule()

    private val library = LibraryFixture()
    private lateinit var editor: NoteEditorViewModel

    @After
    fun close() = library.close()

    private val pens: ToolPalette get() = editor.state.value.palette
    private val inHand get() = editor.state.value.activeBrush

    private fun open(theme: ThemeMode = ThemeMode.LIGHT, paper: ArgbColor = ArgbColor.WHITE) {
        editor = library.editor(library.note(1, "Kinematics") { note -> note.document.setPageBackground(note.state.pages().first(), BackgroundSpec().withPaperColor(paper)) })
        compose.setContent {
            NoteAppTheme(theme, dynamicColor = false) {
                Column {
                    Box(Modifier.weight(1f)) { NoteEditorScreen(editor, onBack = {}, showToolbar = false) }
                    EditorToolbar(editor)
                }
            }
        }
        waitFor { editor.state.value.pages.isNotEmpty() }
        compose.waitForIdle()
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { library.idle(); condition() }
    private fun node(tag: String) = compose.onNodeWithTag(tag)
    private fun tap(tag: String) { node(tag).performClick(); compose.waitForIdle() }
    private fun slide(label: String, to: Float) {
        compose.onNodeWithContentDescription(label).performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
        compose.waitForIdle()
    }

    @Test
    fun aSizeIsPickedForTheNormalPenAndThePresetStays() {
        open()
        tap(penTag("default1"))
        val red = inHand
        node(sizeButtonTag(1)).assertIsSelected()
        tap(sizeButtonTag(2))
        assertTrue(pens.isNormalInHand)
        assertEquals(red.copy(sizePoints = 3.2f), inHand)
        assertEquals(Tool.Pen(inHand), editor.inkController!!.tool)
        node(sizeButtonTag(2)).assertIsSelected()
        node(penTag(ToolPalette.NORMAL_ID)).assertIsSelected()

        // A tap on the lit one opens its slider, and the pen in hand goes along.
        tap(sizeButtonTag(2))
        slide("Size", 5f)
        assertEquals(5f, pens.sizesOf(PenKind.BALLPOINT)[2], 0.1f)
        assertEquals(5f, inHand.sizePoints, 0.1f)
        assertEquals(red, pens.find("default1")!!.brush)
    }

    @Test
    fun holdingASizeThatIsNotInHandOnlySetsTheButton() {
        open()
        node(sizeButtonTag(0)).performTouchInput { longClick() }
        compose.waitForIdle()
        val before = inHand
        slide("Size", 0.5f)
        assertEquals(0.5f, pens.sizesOf(PenKind.BALLPOINT)[0], 0.1f)
        assertEquals(before, inHand)
        assertFalse(pens.isNormalInHand)
    }

    @Test
    fun theSizesAreGreyWithoutAPen() {
        open()
        node(sizeButtonTag(0)).assertIsEnabled()
        for (select in listOf(editor::selectEraserForTest, editor::selectLasso, editor::selectTape)) {
            select(); compose.waitForIdle()
            for (index in 0..2) node(sizeButtonTag(index)).assertIsNotEnabled()
        }
    }

    @Test
    fun aPresetIsSavedNamedAndChangedFromItsSheet() {
        open()
        tap(penTag("default0"))
        compose.onNodeWithText("Save as new preset").performScrollTo().performClick()
        waitFor { pens.favourites.size == 6 }
        node(PEN_NAME_TAG).performScrollTo().performTextInput("Headings")
        slide("Pressure", 0.8f)
        swipeUp()
        node(penPictureTag(4)).performScrollTo().performClick()
        compose.waitForIdle()
        val made = pens.favourites[1]
        assertEquals(made, pens.penInHand)
        assertEquals("Headings", made.name)
        assertEquals(4, made.picture)
        assertEquals(0.8f, made.brush.pressureResponse, 0.01f)
        assertEquals(ToolPalette.defaultFavourites()[0], pens.favourites[0])
        compose.onNodeWithContentDescription("Headings, Ballpoint pen, black").assertExists()
        node(penKindTag(PenKind.BRUSH)).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(PenKind.BRUSH, inHand.pen)
    }

    // ----------------------------------------------------------------- the sheet of a pen

    /** What swiping the sheet up does. */
    private fun swipeUp() {
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).performSemanticsAction(SemanticsActions.Expand)
        compose.waitForIdle()
    }

    @Test
    fun theSheetOpensSmallWithSavingAndNoColours() {
        open()
        tap(penTag("default0"))
        compose.onNodeWithText("Save as new preset").assertIsDisplayed()
        node(PEN_NAME_TAG).assertIsDisplayed()
        compose.onNodeWithContentDescription("Size").assertIsDisplayed()
        compose.onNodeWithText("Colour").assertIsNotDisplayed()
        swipeUp()
        compose.onNodeWithText("Colour").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1024dp-h1366dp-mdpi")
    fun theColoursAreNotShownAtFirstOnATallScreenEither() {
        open()
        tap(penTag("default0"))
        compose.onNodeWithText("Save as new preset").assertIsDisplayed()
        compose.onNodeWithText("Colour").assertIsNotDisplayed()
    }

    @Test
    fun aHighlighterIsSetToGoStraightAndToFitTheText() {
        open()
        tap(penTag("default0"))
        node(ALWAYS_STRAIGHT_TAG).assertDoesNotExist()
        node(FITS_TEXT_TAG).assertDoesNotExist()
        tap(penKindTag(PenKind.HIGHLIGHTER))
        node(ALWAYS_STRAIGHT_TAG).assertIsDisplayed().assertIsOff()
        node(FITS_TEXT_TAG).assertIsDisplayed().assertIsOff()
        tap(ALWAYS_STRAIGHT_TAG)
        assertTrue(inHand.straight)
        assertFalse(inHand.fitsText)
        tap(FITS_TEXT_TAG)
        node(ALWAYS_STRAIGHT_TAG).assertIsOn()
        node(FITS_TEXT_TAG).assertIsOn()
        assertEquals(Tool.Pen(inHand), editor.inkController!!.tool)
        // A new preset takes both along.
        compose.onNodeWithText("Save as new preset").performClick()
        waitFor { pens.favourites.size == 6 }
        assertTrue(pens.penInHand.brush.straight && pens.penInHand.brush.fitsText)
    }

    @Test
    fun aDeletedPresetIsBroughtBackFromTheNotice() {
        open()
        tap(penTag("default1")); tap(penTag("default1"))
        swipeUp()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        waitFor { pens.find("default1") == null }
        compose.onNodeWithText("Undo").performClick()
        waitFor { pens.find("default1") != null }
        assertEquals(ToolPalette.defaultFavourites().map { it.id }, pens.favourites.map { it.id })
        assertNull(editor.state.value.deletedPen)
    }

    @Test
    fun aPenOffTheBarIsTakenUpFromAllPresetsAndLightsTheButton() {
        open()
        compose.onNodeWithContentDescription("All presets").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("On the bar: 5 of 20").assertExists()
        tap(presetMarkTag("default2"))
        assertEquals(listOf("default2"), pens.offBar.map { it.id })
        compose.onNodeWithText("On the bar: 4 of 20").assertExists()
        node(penTag("default2")).assertDoesNotExist()
        tap(presetTag("default2"))
        assertEquals("default2", pens.penInHand.id)
        compose.onNodeWithContentDescription("All presets").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        // In hand already, it opens its settings there.
        compose.onNodeWithContentDescription("All presets").performClick()
        compose.waitForIdle()
        tap(presetTag("default2"))
        node(PEN_NAME_TAG).assertExists()
    }

    @Test
    fun presetsArePutInAnotherOrder() {
        open()
        compose.onNodeWithContentDescription("All presets").performClick()
        compose.onNodeWithText("Change order").performClick()
        compose.onNodeWithContentDescription("Move Fountain, dark blue back").performClick()
        compose.waitForIdle()
        assertEquals(listOf("default0", "default2", "default1"), pens.favourites.take(3).map { it.id })
    }

    // ----------------------------------------------------------------- dark paper

    @Test
    fun theFirstPenIsSeenOnWhitePaperInTheDarkTheme() {
        open(ThemeMode.DARK)
        waitFor { inHand.color == PaperColors.INK_ON_BOTH }
        // Nothing of that is kept as a choice: another setting of the pen leaves it black underneath.
        editor.updateActiveBrush(inHand.copy(sizePoints = 4f))
        assertEquals(PaperColors.INK_ON_BOTH, inHand.color)
        assertEquals(ArgbColor.BLACK, pens.penInHand.brush.color)
        // A black that is picked is black.
        editor.setPenColor(ArgbColor.BLACK)
        assertEquals(ArgbColor.BLACK, inHand.color)
    }

    @Test
    fun onDarkPaperTheFirstPenIsLightAndOnLightPaperBlack() {
        open(ThemeMode.LIGHT, paper = ArgbColor.parse("#1B2A41"))
        waitFor { inHand.color == PaperColors.TEXT_ON_DARK }
        editor.setPageBackground(editor.state.value.pages.first().id, BackgroundSpec())
        waitFor { inHand.color == ArgbColor.BLACK }
    }
}

private fun NoteEditorViewModel.selectEraserForTest() = selectEraser()
