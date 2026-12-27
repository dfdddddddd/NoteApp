package com.example.noteapp.ui.note.text

import android.view.MotionEvent
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.bodyOf
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.GestureSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.hypot
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A scribble over text, and a double-tap on it, through the real input handler.
 *
 * Real `MotionEvent`s, a real laid-out paragraph and real font metrics, so a gesture lands on a
 * word because the word is where the layout put it. What the cases have in common is that the
 * *default is nothing*: every behaviour here is behind a setting that is off until chosen, and
 * every test that turns one on has its twin with it off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextGestureTest {

    private val sentence = "the quick brown fox"
    private val stylus = MotionEvent.TOOL_TYPE_STYLUS
    private val finger = MotionEvent.TOOL_TYPE_FINGER

    private fun fixture(
        text: String = sentence,
        gestures: GestureSettings = GestureSettings(),
    ): CanvasInputFixture {
        val f = CanvasInputFixture(withText = true)
        val block = f.note.document.addTextBlock(f.pageIds.first())
        val paragraph = f.note.state.paragraphIdsOf(block).first()
        f.note.document.setParagraph(paragraph, RichParagraph(text))
        f.controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
        f.controller.stylusSeen = true
        f.handler.gestures = gestures
        f.syncText()
        return f
    }

    private fun CanvasInputFixture.bodyText(): String {
        val body = note.state.bodyOf(pageIds.first())!!
        return note.state.richParagraphsOf(body).first().text
    }

    /** Where a word actually is, in page points, taken from the real layout. */
    private fun CanvasInputFixture.wordBox(word: String): RectPt {
        val frame = textController!!.frames.framesOn(pageIds.first()).first()
        val line = frame.layout.lines.first()
        val text = frame.layout.paragraphs.first().text
        val from = text.indexOf(word)
        require(from >= 0) { "'$word' is not in '$text'" }
        return RectPt(
            frame.textOriginX + line.xAt(from, text),
            frame.textOriginY + line.topPoints,
            frame.textOriginX + line.xAt(from + word.length, text),
            frame.textOriginY + line.bottomPoints,
        )
    }

    private fun RectPt.centre() = (left + right) / 2f to (top + bottom) / 2f

    /** A polyline of screen points, a sample every ~3 points. */
    private fun densified(vertices: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val out = ArrayList<Pair<Float, Float>>()
        for (index in 0 until vertices.size - 1) {
            val (x0, y0) = vertices[index]
            val (x1, y1) = vertices[index + 1]
            val steps = (hypot(x1 - x0, y1 - y0) / 3f).toInt().coerceAtLeast(1)
            for (step in 0 until steps) {
                val t = step.toFloat() / steps
                out += (x0 + (x1 - x0) * t) to (y0 + (y1 - y0) * t)
            }
        }
        out += vertices.last()
        return out
    }

    /** Scribbles back and forth over [box], six sweeps, working down it, with [toolType]. */
    private fun CanvasInputFixture.scribbleOver(box: RectPt, toolType: Int = stylus) {
        val vertices = (0..6).map { leg ->
            val x = if (leg % 2 == 0) box.left - 3f else box.right + 3f
            val y = box.top + (box.bottom - box.top) * (0.15f + 0.7f * leg / 6f)
            screenOf(x, y)
        }
        drag(toolType, densified(vertices))
    }

    /** [gapMillis] is the time since the previous event, so a second tap can be made a slow one. */
    private fun CanvasInputFixture.tap(x: Float, y: Float, toolType: Int, gapMillis: Long = 8L) {
        val (screenX, screenY) = screenOf(x, y)
        val pointer = CanvasInputFixture.Pointer(0, screenX, screenY, toolType)
        send(MotionEvent.ACTION_DOWN, listOf(pointer), afterMillis = gapMillis)
        send(MotionEvent.ACTION_UP, listOf(pointer))
    }

    private fun CanvasInputFixture.doubleTap(at: Pair<Float, Float>, toolType: Int) {
        tap(at.first, at.second, toolType)
        tap(at.first, at.second, toolType)
    }

    private fun CanvasInputFixture.selectedText(): String? {
        val editor = textController!!.editor ?: return null
        val selection = editor.selection
        if (selection.isEmpty) return null
        return editor.paragraphs[selection.start.paragraph].text
            .substring(selection.start.offset, selection.end.offset)
    }

    // ------------------------------------------------------------------ scribble over typed text

    /**
     * A scribble erases or does nothing. It used to be able to *select*, and a settings file
     * written then may still say so; that must read as off and not turn into erasing.
     */
    @Test
    fun aStoredSelectChoiceForScribbleDoesNothing() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.SELECT))

        f.scribbleOver(f.wordBox("quick"))

        assertEquals(sentence, f.bodyText())
        assertEquals(1, f.totalStrokes, "the scribble should be an ordinary stroke")
        assertEquals(null, f.selectedText())
    }

    @Test
    fun scribbleRemoveDeletesTheWordUnderItAndLeavesNoMark() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.REMOVE))

        f.scribbleOver(f.wordBox("quick"))

        assertEquals("the  brown fox", f.bodyText())
        assertEquals(0, f.totalStrokes, "the scribble that struck it out was kept")
        assertFalse(f.textController!!.isEditing, "a keyboard was left up after a scribble")
    }

    /** One scribble is one undo step, and it brings back the word - not a stroke. */
    @Test
    fun aRemovingScribbleIsOneUndoStep() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.REMOVE))
        f.scribbleOver(f.wordBox("quick"))

        f.note.document.undo()

        assertEquals(sentence, f.bodyText())
        assertEquals(0, f.totalStrokes)
    }

    @Test
    fun scribbleOffLeavesAScribbleAsAStrokeAndTheTextAlone() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.OFF))

        f.scribbleOver(f.wordBox("quick"))

        assertEquals(sentence, f.bodyText())
        assertEquals(1, f.totalStrokes, "the scribble should be an ordinary stroke")
    }

    @Test
    fun aScribbleOverEmptyPaperIsKeptAsAStroke() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.REMOVE))

        f.scribbleOver(RectPt(300f, 500f, 380f, 520f))

        assertEquals(1, f.totalStrokes, "a scribble with nothing under it must not vanish")
        assertEquals(sentence, f.bodyText())
    }

    @Test
    fun scribblingTwoWordsTakesBothWhole() {
        val f = fixture(gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val quick = f.wordBox("quick")
        val brown = f.wordBox("brown")

        f.scribbleOver(RectPt(quick.left + 6f, quick.top, brown.right - 6f, quick.bottom))

        assertEquals("the  fox", f.bodyText())
    }

    // ------------------------------------------------------------------ scribble over handwriting

    private fun CanvasInputFixture.writeWordWithPen(box: RectPt) {
        // A stroke well inside the box, which is not a scribble: one slow line across it.
        val y = (box.top + box.bottom) / 2f
        val from = screenOf(box.left + 2f, y)
        val to = screenOf(box.right - 2f, y + 2f)
        drag(stylus, densified(listOf(from, to)))
    }

    @Test
    fun scribbleRemoveDeletesHandwritingUnderIt() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val area = RectPt(100f, 400f, 180f, 424f)
        f.writeWordWithPen(area)
        assertEquals(1, f.totalStrokes)

        f.scribbleOver(area)

        assertEquals(0, f.totalStrokes, "the word, or the scribble, was left behind")
    }

    @Test
    fun aRemovedHandwritingStrokeComesBackOnUndo() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val area = RectPt(100f, 400f, 180f, 424f)
        f.writeWordWithPen(area)
        f.scribbleOver(area)

        f.note.document.undo()

        assertEquals(1, f.totalStrokes, "undo should bring back the word, and only the word")
    }

    /**
     * A small, quick scribble over a short handwritten word erases it.
     *
     * The case the strict reading missed: the sweeps are 14 points, under the 18 that stand between
     * writing and a deleted paragraph of typing. Over existing handwriting, where a zigzag is the
     * user doing something to what is there, it needs far less proof of its own.
     */
    @Test
    fun aSmallQuickScribbleOverAShortWordErasesIt() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val word = RectPt(100f, 400f, 114f, 412f)
        f.writeWordWithPen(word)

        f.scribbleOver(word)

        assertEquals(0, f.totalStrokes, "the short word, or the scribble, was left behind")
    }

    @Test
    fun theSameSmallScribbleOverEmptyPaperIsKept() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))

        f.scribbleOver(RectPt(100f, 400f, 114f, 412f))

        assertEquals(1, f.totalStrokes, "a scribble with nothing under it must not vanish")
    }

    /** A line running well past the scribble is not taken with the word on it. */
    @Test
    fun anUnderlineRunningPastTheScribbleIsLeftAlone() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val word = RectPt(100f, 400f, 180f, 424f)
        f.writeWordWithPen(word)
        f.writeWordWithPen(RectPt(20f, 440f, 500f, 460f)) // the underline, far wider

        f.scribbleOver(word)

        assertEquals(1, f.totalStrokes, "only the underline should remain")
    }

    // ------------------------------------------------------------------ locked text

    /** Scribbling cannot reach into a locked table, any more than typing can. */
    @Test
    fun aLockedTableIsNotScribbledOut() {
        val f = fixture(text = "", gestures = GestureSettings(scribble = GestureAction.REMOVE))
        val table = f.note.document.addTable(
            f.pageIds.first(),
            RectPt(40f, 60f, 340f, 120f),
            TableSpec(columnWidthsPoints = listOf(150f, 150f), rowCount = 2),
        )
        val cell = f.note.state.cellAt(table, 0, 0)!!
        val paragraph = f.note.state.paragraphIdsOf(cell).first()
        f.note.document.setParagraph(paragraph, RichParagraph("locked words"))
        f.note.document.setObjectLocked(table, true)
        f.syncText()
        val placed = f.textController!!.placedTable(table)!!
        val box = placed.cells.first { it.position.row == 0 && it.position.column == 0 }.frame.outer

        f.scribbleOver(box)

        val after = f.note.state.richParagraphsOf(cell).first().text
        assertEquals("locked words", after, "text was removed from a locked table")
        assertEquals(1, f.totalStrokes, "the unactioned scribble should stay as a stroke")
    }

    // ------------------------------------------------------------------ pen double-tap

    @Test
    fun aPenDoubleTapSelectsTheWordWhenAsked() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.SELECT))

        f.doubleTap(f.wordBox("brown").centre(), stylus)

        assertEquals("brown", f.selectedText())
        assertEquals(0, f.totalStrokes, "the taps left dots behind")
    }

    @Test
    fun aPenDoubleTapRemovesTheWordWhenAsked() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))

        f.doubleTap(f.wordBox("brown").centre(), stylus)

        assertEquals("the quick  fox", f.bodyText())
        assertEquals(0, f.totalStrokes)
    }

    /** One undo brings the word back and does not bring a dot back with it. */
    @Test
    fun aPenDoubleTapThatRemovedAWordIsOneCleanUndo() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))
        f.doubleTap(f.wordBox("brown").centre(), stylus)

        f.note.document.undo()

        assertEquals(sentence, f.bodyText())
        assertEquals(0, f.totalStrokes, "undo left a dot")
        assertFalse(f.note.document.undoManager.canUndo && f.totalStrokes > 0)
    }

    @Test
    fun aPenDoubleTapOnBarePaperIsTwoDots() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))

        f.doubleTap(400f to 600f, stylus)

        assertEquals(2, f.totalStrokes, "the dots were lost")
        assertEquals(sentence, f.bodyText())
    }

    @Test
    fun withDoubleTapOffAPenDoubleTapIsTwoDots() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.OFF))

        f.doubleTap(f.wordBox("brown").centre(), stylus)

        assertEquals(2, f.totalStrokes)
        assertEquals(sentence, f.bodyText())
    }

    /** Below the text is not on a word, and a gesture that deletes must not act on the nearest. */
    @Test
    fun aPenDoubleTapBelowTheTextDoesNotActOnTheLastWord() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))
        val fox = f.wordBox("fox")

        f.doubleTap(fox.centre().first to fox.bottom + 40f, stylus)

        assertEquals(sentence, f.bodyText(), "a word was removed by a tap below the text")
    }

    // ------------------------------------------------------------------ finger double-tap

    @Test
    fun aFingerDoubleTapSelectsTheWordWhenAsked() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.SELECT))

        f.doubleTap(f.wordBox("quick").centre(), finger)

        assertEquals("quick", f.selectedText())
        assertEquals(0, f.doubleTaps, "the zoom was reset as well")
    }

    @Test
    fun aFingerDoubleTapRemovesTheWordWhenAsked() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))

        f.doubleTap(f.wordBox("quick").centre(), finger)

        assertEquals("the  brown fox", f.bodyText())
        assertEquals(0, f.doubleTaps)
    }

    /** Unchanged: bare paper still resets the zoom, whatever the setting. */
    @Test
    fun aFingerDoubleTapOnBarePaperStillResetsTheZoom() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.REMOVE))

        f.doubleTap(400f to 700f, finger)

        assertEquals(1, f.doubleTaps)
        assertEquals(sentence, f.bodyText())
    }

    @Test
    fun withDoubleTapOffAFingerDoubleTapOnTextStillResetsTheZoom() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.OFF))

        f.doubleTap(f.wordBox("quick").centre(), finger)

        assertEquals(1, f.doubleTaps, "the old behaviour changed with the setting off")
        assertEquals(sentence, f.bodyText())
    }

    @Test
    fun aFingerDoubleTapOnHandwritingSelectsTheStroke() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.SELECT))
        val area = RectPt(100f, 400f, 180f, 424f)
        f.writeWordWithPen(area)

        f.doubleTap(area.centre(), finger)

        assertEquals(1, f.selection.count)
        assertEquals(0, f.doubleTaps)
    }

    @Test
    fun aFingerDoubleTapOnHandwritingRemovesTheStroke() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.REMOVE))
        val area = RectPt(100f, 400f, 180f, 424f)
        f.writeWordWithPen(area)

        f.doubleTap(area.centre(), finger)

        assertEquals(0, f.totalStrokes)
        f.note.document.undo()
        assertEquals(1, f.totalStrokes, "undo should bring the stroke back")
    }

    /**
     * A finger that is drawing has no double-tap of its own: its taps are dots.
     *
     * So the zoom is not reset on top of whatever the session does, and the page is not left with
     * a word selected and the view jumping to 100%.
     */
    @Test
    fun aDrawingFingerDoesNotResetTheZoomWhileTheGestureIsOn() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.SELECT))
        f.controller.stylusSeen = false // nothing but a finger has ever been used

        f.doubleTap(f.wordBox("quick").centre(), finger)

        assertEquals(0, f.doubleTaps, "the zoom was reset under a selection")
    }

    @Test
    fun aSelectionByDoubleTapIsNotAnEditUntilTheUserActs() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.SELECT))
        val before = f.note.document.undoManager.undoDepth

        f.doubleTap(f.wordBox("quick").centre(), finger)

        assertNotNull(f.selectedText())
        assertEquals(before, f.note.document.undoManager.undoDepth, "selecting wrote something")
        assertTrue(f.bodyText() == sentence)
    }

    // ----------------------------------------------------------- pen double-tap on handwriting

    private val word = RectPt(100f, 400f, 180f, 424f)

    @Test
    fun aPenDoubleTapSelectsAHandwrittenStroke() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.SELECT))
        f.writeWordWithPen(word)

        f.doubleTap(word.centre(), stylus)

        assertEquals(1, f.selection.count, "the word was not selected")
        assertEquals(1, f.totalStrokes, "the taps left dots, or selecting deleted it")
    }

    @Test
    fun aPenDoubleTapRemovesAHandwrittenStrokeAndIsOneCleanUndo() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.REMOVE))
        f.writeWordWithPen(word)

        f.doubleTap(word.centre(), stylus)
        assertEquals(0, f.totalStrokes, "the word, or a dot, was left behind")

        f.note.document.undo()
        assertEquals(1, f.totalStrokes, "undo should bring back the word and no dot")
    }

    /**
     * The pen has to land on the stroke, not near it.
     *
     * A full stop sits beside a letter all the time. At the finger's 3 mm reach two quick dots
     * after a word would be taken for a double-tap on its last letter, so the pen's reach is under
     * 1.5 mm.
     */
    @Test
    fun aPenDoubleTapBesideAStrokeIsTwoDotsNotAnAction() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.REMOVE))
        f.writeWordWithPen(word)
        val (x, y) = word.centre()

        f.doubleTap(x to y + 8f, stylus) // 8 points below the line: beside it, not on it

        assertEquals(3, f.totalStrokes, "the word was removed by a tap beside it")
    }

    // ------------------------------------------------------------------ toggling the eraser

    @Test
    fun aPenDoubleTapTogglesTheEraserWhenAsked() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))

        f.doubleTap(400f to 700f, stylus)

        assertEquals(
            listOf(com.example.noteapp.core.tools.StylusButtonAction.TOGGLE_PEN_ERASER),
            f.stylusCommands,
        )
        assertEquals(0, f.totalStrokes, "the taps that switched the tool left dots behind")
    }

    /** It needs nothing under the tip: on a word it toggles, it does not select. */
    @Test
    fun theEraserToggleWorksOnATypedWordWithoutSelectingIt() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))

        f.doubleTap(f.wordBox("quick").centre(), stylus)

        assertEquals(1, f.stylusCommands.size)
        assertEquals(null, f.selectedText())
        assertEquals(sentence, f.bodyText())
    }

    /** A finger is not where the eraser lives: its double-tap keeps resetting the zoom. */
    @Test
    fun aFingerDoubleTapDoesNotToggleTheEraser() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))

        f.doubleTap(400f to 700f, finger)

        assertTrue(f.stylusCommands.isEmpty(), "a finger toggled the eraser")
        assertEquals(1, f.doubleTaps, "the zoom reset was lost")
    }

    @Test
    fun twoPenTapsFarApartDoNotToggleTheEraser() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))

        f.tap(400f, 700f, stylus)
        f.tap(460f, 700f, stylus)

        assertTrue(f.stylusCommands.isEmpty())
        assertEquals(2, f.totalStrokes, "two separate dots should stay two dots")
    }

    @Test
    fun withDoubleTapOffThePenNeverTogglesTheEraser() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.OFF))

        f.doubleTap(400f to 700f, stylus)

        assertTrue(f.stylusCommands.isEmpty())
    }

    // ------------------------------------------------------------ switching back from the eraser

    /**
     * The reported bug, through the real handler: once the eraser was on, double-tap could not
     * switch back, because an erase never reached the tap logic.
     */
    @Test
    fun aPenDoubleTapWithTheEraserOnTogglesBack() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))
        f.controller.tool = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings())

        f.doubleTap(400f to 700f, stylus)

        assertEquals(
            listOf(com.example.noteapp.core.tools.StylusButtonAction.TOGGLE_PEN_ERASER),
            f.stylusCommands,
            "the eraser's double-tap did nothing",
        )
    }

    /** The whole round trip: pen to eraser, and back. */
    @Test
    fun theEraserCanBeToggledOnAndOffAgain() {
        val f = fixture(gestures = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER))
        val eraser = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings())
        val pen = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)

        f.doubleTap(400f to 700f, stylus)
        f.controller.tool = eraser // what the toggle does, which the fixture only records
        f.doubleTap(400f to 700f, stylus)
        f.controller.tool = pen
        f.doubleTap(400f to 700f, stylus)

        assertEquals(3, f.stylusCommands.size, "one of the double-taps was not recognised")
    }

    /** Switching back must not leave a stroke erased by the first of the two taps. */
    @Test
    fun switchingBackFromTheEraserKeepsTheStrokeUnderTheTaps() {
        val toggling = GestureSettings(doubleTap = GestureAction.TOGGLE_ERASER)
        val f = fixture(text = "", gestures = toggling)
        f.writeWordWithPen(word)
        f.controller.tool = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings())

        f.doubleTap(word.centre(), stylus)

        assertEquals(1, f.totalStrokes, "the double-tap erased the stroke it was on")
        assertEquals(1, f.stylusCommands.size)
    }

    /** With double-tap off, the eraser is just an eraser. */
    @Test
    fun withDoubleTapOffTheEraserJustErases() {
        val f = fixture(text = "", gestures = GestureSettings(doubleTap = GestureAction.OFF))
        f.writeWordWithPen(word)
        f.controller.tool = Tool.Eraser(com.example.noteapp.core.tools.EraserSettings())

        f.doubleTap(word.centre(), stylus)

        assertEquals(0, f.totalStrokes)
        assertTrue(f.stylusCommands.isEmpty())
    }

    // ------------------------------------------------------------------ the distance

    @Test
    fun theDistanceSettingReachesThePen() {
        val tapsAt = f(distance = 3f)
        val widened = f(distance = 12f)

        // The same two taps, 20 points apart (about 7 mm): outside 3 mm, inside 12 mm.
        assertEquals(0, tapsAt.stylusCommands.size, "7 mm apart counted at a 3 mm setting")
        assertEquals(1, widened.stylusCommands.size, "7 mm apart did not count at 12 mm")
    }

    private fun f(distance: Float): CanvasInputFixture {
        val fixture = fixture(
            gestures = GestureSettings(
                doubleTap = GestureAction.TOGGLE_ERASER,
                doubleTapSlopMm = distance,
            ),
        )
        fixture.tap(400f, 700f, stylus)
        fixture.tap(420f, 700f, stylus)
        return fixture
    }

    // ------------------------------------------------------------------ the time between taps

    private fun tappedWithGap(gapMillis: Long, windowMillis: Int): CanvasInputFixture {
        val fixture = fixture(
            gestures = GestureSettings(
                doubleTap = GestureAction.TOGGLE_ERASER,
                doubleTapWindowMillis = windowMillis,
            ),
        )
        fixture.tap(400f, 700f, stylus)
        fixture.tap(400f, 700f, stylus, gapMillis = gapMillis)
        return fixture
    }

    @Test
    fun theTimeSettingReachesThePen() {
        // The same two taps, 500 ms apart: too slow at 350, fine at 700.
        val quick = tappedWithGap(gapMillis = 500L, windowMillis = 350)
        val patient = tappedWithGap(gapMillis = 500L, windowMillis = 700)

        assertEquals(0, quick.stylusCommands.size, "500 ms apart counted at a 350 ms setting")
        assertEquals(1, patient.stylusCommands.size, "500 ms apart did not count at 700 ms")
    }

    @Test
    fun aNarrowTimeRefusesASlowerDoubleTap() {
        val tooSlow = tappedWithGap(gapMillis = 250L, windowMillis = 150)

        assertTrue(tooSlow.stylusCommands.isEmpty())
    }
}

