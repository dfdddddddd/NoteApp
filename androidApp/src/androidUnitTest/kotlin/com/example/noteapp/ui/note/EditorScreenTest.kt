package com.example.noteapp.ui.note

import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.swipeLeft
import com.example.noteapp.core.doc.richParagraph
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.keepOverwrittenTexts
import com.example.noteapp.core.doc.OverwrittenText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.SnapShape
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.core.tools.StylusSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.note.canvas.NOTE_CANVAS_TAG
import com.example.noteapp.ui.note.canvas.thumbnailTag
import com.example.noteapp.ui.note.ink.PenFeel
import com.example.noteapp.ui.note.tools.EditorToolbar
import com.example.noteapp.ui.note.tools.NOTE_MENU_EXPORT_TAG
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.PASTE_INK_TAG
import com.example.noteapp.ui.note.tools.SELECTION_MENU_TAG
import com.example.noteapp.ui.note.tools.TOOLS_TAG
import com.example.noteapp.ui.note.tools.noteActionTag
import com.example.noteapp.ui.note.tools.noteMenuEntries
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

/** The bars and menus round a real note, on a tablet and on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val library = LibraryFixture()
    private lateinit var editor: NoteEditorViewModel
    private var view: com.example.noteapp.core.ink.Viewport? = null

    @After
    fun close() = library.close()

    private fun open(pages: Int, openNotes: (@Composable () -> Unit)? = null) {
        val id = library.note(1, "Kinematics") { note -> repeat(pages - 1) { note.document.addPage() } }
        editor = library.editor(id)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                Column {
                    Box(Modifier.weight(1f)) { NoteEditorScreen(editor, onBack = {}, showToolbar = false, openNotes = openNotes, onViewChanged = { now, _, _ -> view = now }) }
                    EditorToolbar(editor, showUndo = openNotes == null)
                }
            }
        }
        waitFor { editor.state.value.pages.size == pages }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) { library.idle(); condition() }

    private fun choose(action: NoteAction) {
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(action)).performClick()
    }

    @Test
    fun theOpenNoteIsChosenForTheWatchInItsMenu() {
        open(pages = 1)
        val id = editor.state.value.noteId!!
        choose(NoteAction.WATCH)
        waitFor { library.repository.note(id)!!.onWatch }
        choose(NoteAction.WATCH)
        waitFor { !library.repository.note(id)!!.onWatch }
    }

    @Test
    fun aLockedNoteCannotBeChosenForTheWatch() {
        fun offered(locked: Boolean?) = NoteAction.WATCH in noteMenuEntries(paged = true, pageCount = 1, locked = locked)
        assertTrue(offered(null) && offered(false))
        assertTrue(!offered(true))
    }

    /** The keyboard takes the lower half of a phone: what is typed stays above it, and a finger still moves the page. */
    @Test
    @Config(qualifiers = "w400dp-h800dp-mdpi")
    fun whatIsTypedStaysAboveTheKeyboardAndThePageCanBeMoved() {
        var room by androidx.compose.runtime.mutableStateOf(700)
        val id = library.note(1, "Kinematics") { it.document.addPage() }
        editor = library.editor(id)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                Box(Modifier.height(room.dp)) { NoteEditorScreen(editor, onBack = {}, showToolbar = false, onViewChanged = { now, _, _ -> view = now }) }
            }
        }
        waitFor { editor.state.value.pages.size == 2 }
        editor.selectTextTool()
        library.idle(); compose.waitForIdle()
        val canvas = compose.onNodeWithTag(NOTE_CANVAS_TAG)
        // Lines enough to reach well below where the keyboard will be.
        canvas.performTouchInput { down(center); up() }
        waitFor { editor.state.value.editingText }
        val text = editor.textController!!
        repeat(27) { text.type("line\n") }
        waitFor { view != null }
        fun caretOnScreen(): Float {
            val (page, caret) = text.caretOnPage()!!
            return view!!.toScreenRect(editor.state.value.layout.page(page)!!.toCanvasRect(caret)).bottom
        }
        fun settle() { compose.mainClock.advanceTimeBy(1_000); library.idle(); compose.waitForIdle() }
        settle()
        assertTrue(caretOnScreen() > 290f, "it would be behind the keyboard: ${caretOnScreen()}")

        room = 300
        settle()
        val height = canvas.getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }
        assertTrue(caretOnScreen() in 0f..height, "${caretOnScreen()} of $height")

        val before = view!!.offsetYPx
        canvas.performTouchInput { down(center); repeat(8) { moveBy(androidx.compose.ui.geometry.Offset(0f, 15f)) }; up() }
        settle()
        assertTrue(view!!.offsetYPx > before + 60f, "$before to ${view!!.offsetYPx}")
        assertTrue(editor.state.value.editingText)

        // Going on typing goes back to it.
        text.type("more")
        settle()
        assertTrue(caretOnScreen() in 0f..height, "${caretOnScreen()} of $height")

        // A page that is full shows no caret, and the view does not go looking for one at its top.
        repeat(20) { text.type("line\n") }
        settle()
        assertNull(text.caretOnPage())
        assertTrue(view!!.offsetYPx < -50f, "${view!!.offsetYPx}")
    }

    @Test
    fun thePagesCanBePutAwayAndStayAway() {
        open(pages = 3)
        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertIsDisplayed()

        compose.onNodeWithTag(PAGES_BUTTON_TAG).performClick()

        waitFor { !library.settings.current.previews.sidebarShown }
        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertDoesNotExist()
    }

    /** Setting the paper's text colour lays the text out afresh, which once came after the laying out. */
    @Test
    fun typedTextIsThereAsSoonAsANoteIsOpened() {
        for (lowLatency in listOf(true, false)) {
            library.settings.update { it.copy(lowLatencyInk = lowLatency) }
            val id = library.note(if (lowLatency) 2 else 3, "Typed") { note ->
                val box = note.document.addTextBox(note.state.firstPage()!!, RectPt(50f, 50f, 540f, 400f))
                note.document.setParagraph(note.state.paragraphIdsOf(box).single(), RichParagraph.of("Constant acceleration"))
            }
            shown.value = library.editor(id)
            if (lowLatency) compose.setContent {
                NoteAppTheme(ThemeMode.DARK, dynamicColor = false) {
                    shown.value?.let { androidx.compose.runtime.key(it) { NoteEditorScreen(it, onBack = {}) } }
                }
            }
            waitFor { shown.value!!.state.value.pages.isNotEmpty() }
            compose.waitForIdle()
            val page = shown.value!!.state.value.pages.first().id
            assertEquals(1, shown.value!!.textController!!.frames.framesOn(page).size, "low latency: $lowLatency")
        }
    }

    private val shown = androidx.compose.runtime.mutableStateOf<NoteEditorViewModel?>(null)

    private fun draw(page: com.example.noteapp.core.common.ObjectId, at: Float, brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT) =
        editor.inkController!!.committer.commitStroke(page, StrokePoints(FloatArray(20) { at + it * 3f }, FloatArray(20) { at }), brush)!!

    @Test
    fun whatAPencilDoesIsAsItIsSetNowAlsoInAnOpenNote() {
        open(pages = 1)
        var felt = 0
        PenFeel.shapeSnapped = { felt++ }
        try {
            fun snap() = editor.inkController!!.session.onSnapped(SnapShape.RECTANGLE)
            snap()
            assertEquals(1, felt)
            library.settings.update { it.copy(stylus = StylusSettings(squeezeAction = StylusButtonAction.ERASER, vibrates = false)) }
            waitFor { editor.inkController!!.stylusSettings.squeezeAction == StylusButtonAction.ERASER }
            snap()
            assertEquals(1, felt, "it is switched off")
        } finally {
            PenFeel.shapeSnapped = {}
        }
        // The same tap goes to the lasso and back.
        editor.applyStylusAction(StylusButtonAction.LASSO)
        assertEquals(Tool.Lasso, editor.state.value.tool)
        editor.applyStylusAction(StylusButtonAction.LASSO)
        assertTrue(editor.state.value.tool is Tool.Pen)
    }

    @Test
    fun paperStaysLightAsSoonAsThatIsSetAlsoInAnOpenNote() {
        open(pages = 1)
        assertTrue(editor.state.value.invertPaperInDarkTheme)
        library.settings.update { it.copy(invertPaperInDarkTheme = false) }
        waitFor { !editor.state.value.invertPaperInDarkTheme }
        // The paper goes by these, the pages at the side by the one above.
        assertFalse(editor.state.value.settings.invertPaperInDarkTheme)
    }

    @Test
    fun theSelectionsMenuGoesWithADrawingThatIsErased() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        val stroke = draw(page, 100f)
        editor.selectLasso()
        editor.selection!!.selectStrokes(page, listOf(stroke))
        waitFor { editor.state.value.hasSelection }
        compose.onNodeWithContentDescription("Copy selection").assertIsDisplayed()

        editor.inkController!!.committer.eraseWholeStrokes(page, listOf(stroke))
        editor.inkController!!.onCommitted()

        waitFor { !editor.state.value.hasSelection }
        compose.onNodeWithContentDescription("Copy selection").assertDoesNotExist()
    }

    private fun menu() = compose.onNodeWithTag(SELECTION_MENU_TAG).getUnclippedBoundsInRoot()

    /** The page's points on the screen of this test, where a pixel is a dp. */
    private fun onScreen(page: com.example.noteapp.core.common.ObjectId, y: Float): Float {
        // It is told where the note is being looked at a while after that has come to rest.
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        val canvas = compose.onNodeWithTag(NOTE_CANVAS_TAG).getUnclippedBoundsInRoot()
        return canvas.top.value + view!!.toScreenY(editor.state.value.layout.page(page)!!.toCanvasY(y))
    }

    @Test
    fun theSelectionsMenuIsBesideItAndGoesWhereItGoes() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        val stroke = draw(page, 250f)
        editor.selectLasso()
        val selection = editor.selection!!
        selection.selectStrokes(page, listOf(stroke))
        waitFor { editor.state.value.selectionAt != null }
        compose.waitForIdle()

        val before = menu()
        val gap = onScreen(page, selection.bounds()!!.top) - before.bottom.value
        assertTrue(gap in 32f..110f, "the menu is $gap above the drawing")

        // Out of the way while it is dragged, and then beside where it was put down.
        assertTrue(selection.beginDrag(com.example.noteapp.core.ink.SelectionHandle.MOVE, 260f, 250f))
        selection.dragTo(260f, 330f)
        waitFor { editor.state.value.selectionBusy }
        compose.onNodeWithTag(SELECTION_MENU_TAG).assertDoesNotExist()
        selection.endDrag()
        waitFor { !editor.state.value.selectionBusy }
        compose.waitForIdle()
        val moved = 80f * view!!.scale
        assertEquals(before.top.value + moved, menu().top.value, 1.5f)

        // Undone, it is back where it was and so is the menu.
        editor.undo()
        waitFor { editor.state.value.selectionAt!!.bounds.top < 260f }
        compose.waitForIdle()
        assertEquals(before.top.value, menu().top.value, 1.5f)

        // Another loop is begun.
        selection.beginLasso(page, 10f, 10f)
        waitFor { editor.state.value.selectionBusy }
        compose.onNodeWithTag(SELECTION_MENU_TAG).assertDoesNotExist()
        selection.cancelLasso()
        waitFor { !editor.state.value.selectionBusy }
        compose.onNodeWithTag(SELECTION_MENU_TAG).assertIsDisplayed()
    }

    @Test
    fun theSelectionsMenuFollowsWhenThePageIsScrolled() {
        library.settings.update { it.copy(lowLatencyInk = false) }
        open(pages = 2)
        val page = editor.state.value.pages.first().id
        editor.selectLasso()
        editor.selection!!.selectStrokes(page, listOf(draw(page, 400f)))
        waitFor { editor.state.value.selectionAt != null }
        compose.waitForIdle()
        val (menuBefore, inkBefore) = menu().top.value to onScreen(page, 400f)
        compose.onNodeWithTag(NOTE_CANVAS_TAG).performTouchInput {
            down(0, center); down(1, center.copy(x = centerX + 200f))
            repeat(10) { updatePointerBy(0, androidx.compose.ui.geometry.Offset(0f, -10f)); updatePointerBy(1, androidx.compose.ui.geometry.Offset(0f, -10f)); move() }
            up(0); up(1)
        }
        compose.waitForIdle()
        val scrolled = onScreen(page, 400f) - inkBefore
        assertTrue(scrolled < -50f, "scrolled by $scrolled")
        assertEquals(scrolled, menu().top.value - menuBefore, 1.5f)
    }

    @Test
    fun aCopiedDrawingIsPastedWithAButtonAndCanBeMovedAtOnce() {
        open(pages = 2)
        val (first, second) = editor.state.value.pages.map { it.id }
        val stroke = draw(first, 100f)
        editor.selectLasso()
        compose.onNodeWithTag(PASTE_INK_TAG).assertDoesNotExist()
        editor.selection!!.selectStrokes(first, listOf(stroke))
        editor.copySelection()
        editor.clearSelection()
        waitFor { !editor.state.value.hasSelection }

        compose.onNodeWithTag(PASTE_INK_TAG).performClick()
        waitFor { editor.state.value.strokeCount == 2 && editor.state.value.hasSelection }
        assertEquals(first, editor.selection!!.pageId)

        // On the second page, in the second page's own points.
        editor.pasteInk(second, RectPt(200f, 300f, 400f, 500f))
        waitFor { editor.selection!!.pageId == second }
        val bounds = editor.selection!!.bounds()!!
        assertEquals(300f, (bounds.left + bounds.right) / 2f, 0.5f)
        assertEquals(400f, (bounds.top + bounds.bottom) / 2f, 0.5f)
    }

    @Test
    fun theShapesButtonTurnsSnappingOnAndThenOpensItsSettings() {
        library.settings.update { it.copy(shapeSnapEnabled = false) }
        open(pages = 1)
        compose.onNodeWithContentDescription("Snap shapes").performClick()
        waitFor { library.settings.current.shapeSnapEnabled }
        compose.onNodeWithText("Resize and turn before lifting the pen").assertDoesNotExist()

        compose.onNodeWithContentDescription("Snap shapes").performClick()
        assertTrue(library.settings.current.shapeAdjust)
        compose.onNodeWithText("Resize and turn before lifting the pen").performClick()
        waitFor { !library.settings.current.shapeAdjust && !editor.state.value.settings.shapeAdjust }
    }

    @Test
    fun theTapeIsTakenUpFromTheBarAndSetUpWithASecondTap() {
        open(pages = 2)
        val pages = editor.state.value.pages.map { it.id }
        val tapes = pages.map { draw(it, 100f, com.example.noteapp.core.tools.TapeSettings().brush) }
        compose.onNodeWithContentDescription("Cover tape").performClick()
        waitFor { editor.state.value.isTaping }
        compose.onNodeWithContentDescription("Cover tape").performClick()
        compose.onNodeWithText("Freehand").performClick()
        waitFor { library.settings.current.tools.tape.shape == com.example.noteapp.core.tools.TapeShape.FREEHAND }
        assertEquals(editor.state.value.palette.tape, (editor.state.value.tool as com.example.noteapp.core.tools.Tool.Tape).settings)

        // What a closed shape does is asked only of a freehand tape.
        compose.onNodeWithText("Only the outline").performScrollTo().performClick()
        waitFor { !library.settings.current.tools.tape.filled }
        compose.onNodeWithText("Filled").performScrollTo().performClick()
        waitFor { library.settings.current.tools.tape.filled }
        compose.onNodeWithText("Show everything under tapes").performScrollTo().performClick()
        waitFor { editor.inkController!!.session.tapes.lifted == tapes.toSet() }
        compose.onNodeWithContentDescription("Cover tape").performClick()
        compose.onNodeWithText("Cover everything again").performClick()
        waitFor { editor.inkController!!.session.tapes.lifted.isEmpty() }
    }

    @Test
    fun thePageIsWidenedInPageSetupAndThenEveryPage() {
        open(pages = 2)
        choose(NoteAction.PAGE_SETUP)
        val right = compose.onNodeWithContentDescription("Right")
        right.performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(101f) }
        waitFor { editor.state.value.pages.count { it.size.hasSideSpace } == 1 }
        assertEquals(100f, com.example.noteapp.core.doc.Units.pointsToMm(editor.state.value.pages.first { it.size.hasSideSpace }.size.spaceRightPoints), 0.1f)
        compose.onNodeWithText("Same space on every page").performScrollTo().performClick()
        waitFor { editor.state.value.pages.all { it.size.hasSideSpace } }
        // Another paper keeps it.
        compose.onNodeWithText("A5").performScrollTo().performClick()
        waitFor { editor.state.value.pages.any { it.size.format == com.example.noteapp.core.doc.PaperFormat.A5 && it.size.hasSideSpace } }
    }

    @Test
    fun theEraserIsSetToTapeOrToHighlighterButNotToBoth() {
        var settings by androidx.compose.runtime.mutableStateOf(com.example.noteapp.core.tools.EraserSettings())
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                com.example.noteapp.ui.note.tools.EraserSettingsSheet(settings, { settings = it }, {}, {})
            }
        }
        compose.onNodeWithText("Erase highlighter only").performScrollTo().performClick()
        assertEquals(com.example.noteapp.core.tools.EraserTarget.HIGHLIGHTER, settings.target)
        compose.onNodeWithText("Erase cover tape only").performScrollTo().performClick()
        assertEquals(com.example.noteapp.core.tools.EraserTarget.TAPE, settings.target)
        assertEquals(false, settings.highlighterOnly)
        compose.onNodeWithText("Erase highlighter only").performClick()
        assertEquals(false, settings.tapeOnly)
        compose.onNodeWithText("Erase highlighter only").performClick()
        assertEquals(com.example.noteapp.core.tools.EraserTarget.EVERYTHING, settings.target)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun wordsAreLookedForInTheNoteAndTheKeysAreTheSearchs() {
        open(pages = 2)
        val pages = editor.state.value.pages.map { it.id }
        val stroke = draw(pages[0], 100f)
        editor.addTextBoxAt(pages[1], 60f, 60f)
        waitFor { editor.state.value.editingText }
        editor.typeText("The second law")
        choose(NoteAction.FIND)
        waitFor { editor.finder.state.value.open && !editor.state.value.editingText }
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).performTextInput("LAW")
        // The search waits for a pause in the typing, and the clock here stands still unless it is moved.
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        waitFor { looper.idleFor(java.time.Duration.ofMillis(50)); editor.finder.state.value.places.size == 1 }
        compose.onNodeWithText("1 of 1").assertIsDisplayed()
        compose.onNodeWithText("The handwriting in this note has not been read yet.").assertIsDisplayed()

        // A key that would delete what the lasso holds is the search's while it is typed in.
        editor.selectLasso()
        editor.selection!!.selectStrokes(pages[0], listOf(stroke))
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).performClick()
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Backspace) }
        waitFor { editor.finder.state.value.query.length == 2 }
        assertEquals(1, editor.state.value.selectionCount)

        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Escape) }
        waitFor { !editor.finder.state.value.open }
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).assertDoesNotExist()
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    @Config(qualifiers = "w390dp-h800dp-mdpi")
    fun wordsAreReplacedOnAPhoneAndUndoBringsThemBack() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        editor.addTextBoxAt(page, 60f, 60f)
        waitFor { editor.state.value.editingText }
        editor.typeText("law and law and law")
        fun text() = editor.textController!!.frames.framesOn(page).single().layout.paragraphs.single().text
        editor.find()
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun settled(condition: () -> Boolean) = waitFor { looper.idleFor(java.time.Duration.ofMillis(50)); condition() }
        val finder = editor.finder
        settled { finder.state.value.open }
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.FIND_FIELD_TAG).performTextInput("law")
        settled { finder.state.value.places.size == 3 }
        compose.onNodeWithContentDescription("Replace").performClick()
        val field = compose.onNodeWithTag(com.example.noteapp.ui.note.find.REPLACE_FIELD_TAG)
        field.performClick()
        field.performTextInput("rule")
        // Enter replaces the place the search stands on, and is not a new line on the page.
        field.performKeyInput { pressKey(androidx.compose.ui.input.key.Key.Enter) }
        settled { !finder.state.value.stale && finder.state.value.places.size == 2 }
        assertEquals("rule and law and law", text())
        compose.onNodeWithTag(com.example.noteapp.ui.note.find.REPLACE_ALL_TAG).assertIsDisplayed().performClick()
        settled { !finder.state.value.stale && finder.state.value.places.isEmpty() }
        assertEquals("rule and rule and rule", text())
        assertEquals("Replaced 2 times.", editor.state.value.message)
        editor.undo()
        settled { text() == "rule and law and law" }
    }

    @Test
    fun aNoteOfOnePageHasNoListOfPages() {
        open(pages = 1)
        compose.onNodeWithTag(PAGES_BUTTON_TAG).assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w390dp-h800dp-mdpi")
    fun onAPhoneThePagesAreBehindTheNameAndTheTabletsChoiceIsLeftAlone() {
        open(pages = 3, openNotes = {})
        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()

        compose.onNodeWithTag(PAGES_BUTTON_TAG).performClick()

        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertIsDisplayed()
        assertTrue(library.settings.current.previews.sidebarShown)
    }

    @Test
    @Config(qualifiers = "w390dp-h800dp-mdpi")
    fun aPhonesBarIsPushedAlongToTheToolsThatDoNotFitAndThereIsOneUndo() {
        open(pages = 1, openNotes = {})
        compose.onNodeWithContentDescription("Undo").assertIsDisplayed()
        compose.onNodeWithContentDescription("Redo").assertIsNotDisplayed()
        compose.onNodeWithContentDescription("Ruler").performScrollTo().performClick()
        waitFor { editor.state.value.ruler.visible }
        // Pushed by a finger. (performScrollTo never ends with something that is turned round, as this arrow is.)
        compose.onNodeWithTag(TOOLS_TAG).performTouchInput { swipeLeft() }
        compose.onNodeWithContentDescription("Redo").assertIsDisplayed()
    }

    @Test
    fun aPageCanBeChosenForTheLibraryAndLetGoAgain() {
        open(pages = 2)
        choose(NoteAction.COVER_PAGE)
        waitFor { editor.state.value.coverPageId != null }
        assertEquals(editor.state.value.pages.first().id, editor.state.value.coverPageId)
        // Asking for a page is asking the library to show chosen pages.
        waitFor { library.settings.current.previews.page == PreviewPage.CHOSEN }

        choose(NoteAction.COVER_PAGE)
        waitFor { editor.state.value.coverPageId == null }
    }

    @Test
    fun choosingAPageDoesNotChangeALibraryThatShowsLastViewedPages() {
        open(pages = 2)
        library.settings.update { it.copy(previews = it.previews.copy(page = PreviewPage.LAST_VIEWED)) }
        choose(NoteAction.COVER_PAGE)
        waitFor { editor.state.value.coverPageId != null }
        repeat(20) { library.idle(); Thread.sleep(10) }
        assertEquals(PreviewPage.LAST_VIEWED, library.settings.current.previews.page)
    }

    @Test
    fun exportingIsOneStepInAndBackOut() {
        open(pages = 1)
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.SHARE)).assertDoesNotExist()
        compose.onNodeWithTag(NOTE_MENU_EXPORT_TAG).performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.SHARE)).assertIsDisplayed()
        compose.onNodeWithText("Export and share").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.RENAME)).assertIsDisplayed()
    }

    @Test
    fun aNoteWithOnePageOffersNoDeletingOrChoosingOfPages() {
        open(pages = 1)
        compose.onNodeWithContentDescription("Note menu").performClick()
        compose.onNodeWithTag(noteActionTag(NoteAction.ADD_PAGE)).assertIsDisplayed()
        compose.onNodeWithTag(noteActionTag(NoteAction.DELETE_PAGE)).assertDoesNotExist()
        compose.onNodeWithTag(noteActionTag(NoteAction.COVER_PAGE)).assertDoesNotExist()
    }

    @Test
    fun theLibraryIsToldWhichPageANoteWasLeftOnOnceItSettles() {
        open(pages = 3)
        val note = editor.state.value.noteId!!
        val pages = editor.state.value.pages.map { it.id }
        val looks = library.koin.get<LibraryLookStore>()

        editor.setCurrentPage(pages[1])
        editor.setCurrentPage(pages[2])
        assertNull(looks.look.value.lastPages[note.value])

        waitFor { looks.look.value.lastPages[note.value] == pages[2].value }
    }

    @Test
    fun aParagraphWrittenOnTwoDevicesIsSettledByThePerson() {
        var kept: com.example.noteapp.core.common.ObjectId? = null
        val id = library.note(1, "Kinematics") { note ->
            val box = note.document.addTextBox(note.state.firstPage()!!, RectPt(50f, 50f, 250f, 150f))
            val paragraph = note.state.paragraphIdsOf(box).firstOrNull() ?: note.document.addParagraph(box, RichParagraph(""))
            kept = paragraph
            note.document.setParagraph(paragraph, RichParagraph("written here"))
            note.document.keepOverwrittenTexts(listOf(OverwrittenText(paragraph, com.example.noteapp.core.common.ActorId("otherAAAAAAA"), "written there")))
        }
        editor = library.editor(id)
        compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { NoteEditorScreen(editor, onBack = {}, showToolbar = false) } }
        compose.waitUntil(20_000) { library.idle(); editor.state.value.textConflicts.isNotEmpty() }
        compose.onNodeWithText("written here").assertIsDisplayed()
        compose.onNodeWithText("written there").assertIsDisplayed()

        compose.onNodeWithText("Use the other").performClick()
        compose.waitUntil(20_000) { library.idle(); editor.state.value.textConflicts.isEmpty() }
        compose.onNodeWithTag(TEXT_CONFLICT_TAG).assertDoesNotExist()
        fun text() = library.koin.get<com.example.noteapp.core.format.NoteSessions>().let { sessions ->
            kotlinx.coroutines.runBlocking { sessions.acquire(id).let { note -> note.state.richParagraph(kept!!).text.also { sessions.release(id) } } }
        }
        assertEquals("written there", text())
        editor.undo()
        compose.waitUntil(20_000) { library.idle(); editor.state.value.textConflicts.isNotEmpty() }
        assertEquals("written here", text(), "undo brings the first one back, and the question")
    }

    @Test
    fun aPictureIsTurnedCutAndDescribedFromItsMenu() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        val png = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(200, 100, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(-0x10000) }.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
        }.toByteArray()
        assertTrue(editor.insertImage(page, png))
        val id = editor.textController!!.selectedObjectId!!
        compose.waitForIdle()
        fun more(tag: String) {
            if (compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()) compose.onNodeWithTag(com.example.noteapp.ui.note.text.MENU_MORE_TAG).performClick()
            compose.onNodeWithTag(tag).performClick()
        }
        val before = editor.pictureOf(id)!!.transform
        more(com.example.noteapp.ui.note.text.MENU_TURN_TAG)
        waitFor { editor.pictureOf(id)!!.transform.rotationDegrees == 90f }

        more(com.example.noteapp.ui.note.text.MENU_CROP_TAG)
        val area = com.example.noteapp.ui.note.image.CROP_PICTURE_TAG
        waitFor { compose.onAllNodesWithTag(area).fetchSemanticsNodes().isNotEmpty() }
        // It is 100 wide and 200 high as it is seen. Its lower edge, taken hold of in the middle, goes up by half.
        compose.onNodeWithTag(area).performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width / 2f, height - 2f))
            moveBy(androidx.compose.ui.geometry.Offset(0f, -height / 2f))
            up()
        }
        compose.onNodeWithTag(com.example.noteapp.ui.note.image.CROP_DONE_TAG).performClick()
        waitFor { !editor.pictureOf(id)!!.crop.isWhole }
        val cut = editor.pictureOf(id)!!
        // What is at the bottom now was at the right before the turn.
        assertEquals(listOf(0f, 0f, 1f), listOf(cut.crop.left, cut.crop.top, cut.crop.bottom))
        assertEquals(0.5f, cut.crop.right, 0.02f)
        assertEquals(before.width / 2f, cut.transform.width, before.width * 0.02f)

        more(com.example.noteapp.ui.note.text.MENU_DESCRIBE_TAG)
        compose.onNodeWithTag(com.example.noteapp.ui.note.image.DESCRIBE_FIELD_TAG).performTextInput(" a red card ")
        compose.onNodeWithTag(com.example.noteapp.ui.note.image.DESCRIBE_DONE_TAG).performClick()
        waitFor { editor.pictureOf(id)!!.altText == "a red card" }
        repeat(3) { editor.undo() }
        waitFor { editor.pictureOf(id)!!.transform == before }
    }

    @Test
    @Config(qualifiers = "w390dp-h800dp-mdpi")
    fun aPictureAndADrawingAreGroupedAndLetGoFromTheSelectionsMenu() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        val png = java.io.ByteArrayOutputStream().also {
            android.graphics.Bitmap.createBitmap(20, 10, android.graphics.Bitmap.Config.ARGB_8888).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
        }.toByteArray()
        assertTrue(editor.insertImage(page, png))
        val picture = editor.textController!!.selectedObjectId!!
        val stroke = draw(page, 100f)
        editor.selectLasso()
        editor.selection!!.selectStrokes(page, listOf(stroke))
        editor.selection!!.circle(page, listOf(picture))
        waitFor { editor.state.value.canGroup }
        compose.onNodeWithText("1 stroke + 1 object").assertExists()
        compose.onNodeWithTag(com.example.noteapp.ui.note.tools.GROUP_TAG).performClick()
        waitFor { editor.state.value.canUngroup && !editor.state.value.canGroup }
        compose.onNodeWithTag(com.example.noteapp.ui.note.tools.GROUP_TAG).assertDoesNotExist()
        compose.onNodeWithTag(com.example.noteapp.ui.note.tools.UNGROUP_TAG).performClick()
        waitFor { editor.state.value.canGroup }
    }

    @Test
    @Config(qualifiers = "w390dp-h800dp-mdpi")
    fun selectedWritingCanBeTurnedIntoTypedTextFromTheMenu() {
        open(pages = 1)
        val page = editor.state.value.pages.single().id
        val stroke = draw(page, 100f)
        editor.selectLasso()
        editor.selection!!.selectStrokes(page, listOf(stroke))
        waitFor { editor.state.value.selectionAt != null }
        compose.onNode(androidx.compose.ui.test.hasContentDescription("More for the selection") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag(com.example.noteapp.ui.note.tools.SELECTION_MENU_TAG))).performClick()
        compose.onNodeWithTag(com.example.noteapp.ui.note.tools.TYPE_WRITING_TAG).assertExists()
    }

    /**
     * There is no low-latency surface here, and after a second and a half the app notices and goes back to the
     * ordinary canvas. What that canvas does with the fingers can be seen until then.
     */
    @Test
    fun theLowLatencyCanvasKeepsALockedZoomToo() {
        open(pages = 3)
        editor.updateSettings { it.copy(lowLatencyInk = true, fingerAction = com.example.noteapp.core.tools.fingerActionFor(false)) }
        library.idle(); compose.waitForIdle()
        assertTrue(editor.state.value.lowLatencyInk)
        fun size() = compose.onNodeWithText("%", substring = true).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text
        val padlock = compose.onNodeWithContentDescription("Lock zoom")
        val canvas = compose.onNodeWithTag(NOTE_CANVAS_TAG)
        padlock.performClick(); compose.waitForIdle()
        padlock.assertIsSelected()
        val locked = size()
        canvas.performTouchInput { spread() }; compose.waitForIdle()
        assertEquals(locked, size())
        padlock.performClick(); compose.waitForIdle()
        canvas.performTouchInput { spread() }; compose.waitForIdle()
        assertTrue(size() != locked, "a pinch does nothing here anyway")
        assertTrue(editor.state.value.lowLatencyInk, "it was the ordinary canvas")
    }

    /** Two fingers going apart, and up. */
    private fun androidx.compose.ui.test.TouchInjectionScope.spread() {
        down(0, center); down(1, center + androidx.compose.ui.geometry.Offset(200f, 0f))
        repeat(5) { moveBy(0, androidx.compose.ui.geometry.Offset(-4f, -10f)); moveBy(1, androidx.compose.ui.geometry.Offset(4f, -10f)) }
        up(0); up(1)
    }

    /** Through the real screen: free, locked, and free again. */
    @Test
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    fun aLockedZoomKeepsItsSizeAndThePageStillMoves() {
        open(pages = 3)
        val canvas = compose.onNodeWithTag(NOTE_CANVAS_TAG)
        fun settle() { compose.waitForIdle(); compose.mainClock.advanceTimeBy(1_500); library.idle(); compose.waitForIdle() }
        fun pinch() = canvas.performTouchInput { spread() }
        fun tap() = canvas.performTouchInput { doubleClick() }
        editor.updateSettings { it.copy(fingerAction = com.example.noteapp.core.tools.fingerActionFor(false)) }
        settle()
        pinch(); settle()
        val free = view!!
        assertFalse(free.zoomLocked)
        pinch(); settle()
        assertTrue(view!!.scale > free.scale, "a pinch does nothing here anyway")

        compose.onNodeWithContentDescription("Lock zoom").performClick(); settle()
        val locked = view!!
        assertTrue(locked.zoomLocked)
        pinch(); settle()
        assertEquals(locked.scale, view!!.scale)
        assertTrue(view!!.offsetYPx < locked.offsetYPx, "the page is held still too")
        tap(); settle()
        assertEquals(locked.scale, view!!.scale)
        for (name in listOf("Zoom in", "Zoom out")) compose.onNodeWithContentDescription(name).assertIsNotEnabled()
        compose.onNodeWithText("Fit").assertIsNotEnabled()
        for (key in listOf(androidx.compose.ui.input.key.Key.Equals, androidx.compose.ui.input.key.Key.Minus, androidx.compose.ui.input.key.Key.Zero)) {
            canvas.performKeyInput { keyDown(androidx.compose.ui.input.key.Key.CtrlLeft); pressKey(key); keyUp(androidx.compose.ui.input.key.Key.CtrlLeft) }
            settle()
            assertEquals(locked.scale, view!!.scale, "$key")
        }

        compose.onNodeWithContentDescription("Lock zoom").performClick(); settle()
        assertFalse(view!!.zoomLocked)
        compose.onNodeWithContentDescription("Zoom out").performClick(); settle()
        assertTrue(view!!.scale < locked.scale)
    }
}
