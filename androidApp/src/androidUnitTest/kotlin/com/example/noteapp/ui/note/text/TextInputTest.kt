package com.example.noteapp.ui.note.text

import android.view.MotionEvent
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.bodyOf
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The pointer's share of typed text, driven by real [MotionEvent]s.
 *
 * ## Why these exist
 *
 * The rules about when a tap belongs to text and when it belongs to the pen are the ones that will
 * be felt first and complained about first, and they are the same shape as the palm-rejection
 * rules: a handful of decisions over a pointer type, a tool and what is under the point. So they
 * get the same treatment - real events, a real note, real frames, on the JVM.
 *
 * What is still untested here is the soft keyboard's actual *sequence* of calls. Robolectric gives
 * a real `InputConnection`, which is why the bridge's accounting is tested below, but every
 * vendor's keyboard differs and gesture typing is undocumented. That needs a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
// Robolectric's default Paint reports every glyph as zero wide and every font metric as zero, so
// nothing measures and every caret lands at offset zero. Native graphics gives real Skia text
// measurement, which is what makes the layout, the hit-testing and FontGlyphMetrics itself
// testable here rather than only on a device.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextPointerTest {

    private fun fixture() = CanvasInputFixture(withText = true)

    /** Taps at a canvas point with a finger. */
    private fun CanvasInputFixture.tap(
        x: Float,
        y: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_FINGER,
    ) {
        val (screenX, screenY) = screenOf(x, y)
        send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, screenX, screenY, toolType)),
        )
        send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, screenX, screenY, toolType)),
        )
    }

    @Test
    fun theTextToolTurnsATapOnBarePaperIntoABody() {
        // Bodies are created on demand rather than given to every page up front, so a sketchbook
        // carries no empty text objects.
        val f = fixture()
        val page = f.pageIds.first()
        assertNull(f.note.state.bodyOf(page))

        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)

        val body = assertNotNull(f.note.state.bodyOf(page))
        assertTrue(f.textController!!.isEditing)
        assertEquals(1, f.note.state.paragraphIdsOf(body).size)
    }

    @Test
    fun aNewTableTakesTheSelectionFromTheBoxThatHadIt() {
        val f = fixture()
        f.syncText()
        val page = f.pageIds.first()
        val text = f.textController!!
        text.addBoxAt(page, 50f, 50f, f.layout)
        val box = text.frames.framesOn(page).first { it.kind == TextFrameKind.BOX }.id
        text.exit()
        assertTrue(text.selectObject(box))

        text.addTableAt(page, 50f, 300f, 2, 2, 300f, f.layout)
        assertNull(text.selectedObjectId, "Delete would take the box away")
        assertTrue(text.isEditing)
    }

    @Test
    fun typingAfterThatTapGoesIntoTheNote() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)

        f.textController!!.type("hello")
        val body = f.note.state.bodyOf(f.pageIds.first())!!
        assertEquals(
            listOf("hello"),
            f.note.state.richParagraphsOf(body).map { it.text },
        )
    }

    /**
     * Every keystroke has to be announced, because nothing else notices one.
     *
     * The text controller is deliberately not observable: a letter must not travel through
     * recomposition to reach the document. The price is that the only thing which tells the canvas
     * to repaint is this callback, and the canvas turns it into a counter it can depend on. When
     * that chain was broken, typing worked perfectly and was invisible - the letters appeared the
     * instant any toolbar button was toggled, in either direction, because that forced a
     * recomposition for unrelated reasons.
     *
     * This pins the near end of the chain. The far end - that the canvas really does repaint - is
     * a Compose question, and nothing here can ask it; KNOWN_ISSUES says so.
     */
    @Test
    fun everyKeystrokeIsAnnouncedToWhateverHasToRepaint() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)

        val before = f.textChanges
        f.textController!!.type("a")
        val afterOne = f.textChanges
        assertTrue(afterOne > before, "typing a letter should have announced itself")

        f.textController!!.type("b")
        assertTrue(afterOne < f.textChanges, "and so should the next one")
    }

    @Test
    fun thePenStillDrawsOverTypedText() {
        // Writing on top of your own typing is a real thing to want, and milestone 8 is where
        // handwriting becomes text. A stylus tap inside a text frame must not move the caret.
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        f.textController!!.type("typed")
        f.syncText()

        f.controller.tool = Tool.Pen(f.controller.palette.activePen)
        val before = f.totalStrokes
        val (fromX, fromY) = f.screenOf(100f, 100f)
        val (toX, toY) = f.screenOf(200f, 140f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, fromX, fromY, toX, toY)
        assertEquals(before + 1, f.totalStrokes)
    }

    @Test
    fun aFingerTapInsideTheEditedFrameMovesTheCaret() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        f.textController!!.type("hello world")
        f.syncText()

        // Still in the text tool, so a tap elsewhere in the frame is a caret move.
        val before = f.textController!!.editor!!.caret
        f.tap(140f, 100f)
        assertTrue(f.textController!!.isEditing)
        assertEquals(before.paragraph, f.textController!!.editor!!.caret.paragraph)
    }

    @Test
    fun aTapOutsideTheFrameWithAPenLeavesTextEditingInOneTap() {
        // Two taps to get back to drawing would be a mode trap.
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        assertTrue(f.textController!!.isEditing)

        f.controller.tool = Tool.Pen(f.controller.palette.activePen)
        f.syncText()
        // Well outside the body's margin, on the second page.
        val secondPage = f.layout.pages[1]
        f.tap(secondPage.originX + 5f, secondPage.originY + 5f)
        assertFalse(f.textController!!.isEditing)
    }

    /** Typing in the first page, with the caret at the start and room to move the page both ways. */
    private fun typing(): CanvasInputFixture {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        f.textController!!.type("hello world")
        f.syncText()
        f.textController!!.editor!!.moveTo(TextPosition(0, 0))
        f.viewHeight = 600f
        f.viewport = com.example.noteapp.core.ink.Viewport(scale = 1f, offsetYPx = -50f)
        return f
    }

    private fun CanvasInputFixture.finger(action: Int, x: Float, y: Float, afterMillis: Long = 8L) =
        send(action, listOf(CanvasInputFixture.Pointer(0, x, y, MotionEvent.TOOL_TYPE_FINGER)), afterMillis = afterMillis)

    @Test
    fun aPenDraggedOverTextSelectsRatherThanDrawing() {
        val f = typing()
        val strokesBefore = f.totalStrokes
        val (fromX, fromY) = f.screenOf(100f, 100f)
        val (toX, toY) = f.screenOf(200f, 100f)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, fromX, fromY, toX, toY)
        assertEquals(strokesBefore, f.totalStrokes)
        assertTrue(f.textController!!.editor!!.hasSelection)
        assertEquals(-50f, f.viewport.offsetYPx)
    }

    /** Reported from a phone: while typing, nothing a finger did moved the page. */
    @Test
    fun aFingerMovesThePageWhileTyping() {
        val f = typing()
        val caret = f.textController!!.editor!!.caret
        val (x, y) = f.screenOf(140f, 100f)
        f.straightDrag(MotionEvent.TOOL_TYPE_FINGER, x, y + 200f, x, y)
        // All of the way but the last step, which is the finger lifting.
        assertEquals(-233f, f.viewport.offsetYPx, 1f)
        assertTrue(f.textController!!.isEditing, "and goes on typing where it was")
        assertEquals(caret, f.textController!!.editor!!.caret)
        assertFalse(f.textController!!.editor!!.hasSelection)
        assertEquals(false, f.gestureActiveEvents.last())
    }

    @Test
    fun aFingerThatMovesThePageBeginsNoText() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.viewHeight = 600f
        f.straightDrag(MotionEvent.TOOL_TYPE_FINGER, 300f, 400f, 300f, 100f)
        assertTrue(f.viewport.offsetYPx < -200f)
        assertFalse(f.textController!!.isEditing)
        assertNull(f.note.state.bodyOf(f.pageIds.first()))
    }

    @Test
    fun aFingerHeldStillFirstSelects() {
        val f = typing()
        val (fromX, fromY) = f.screenOf(100f, 100f)
        val (toX, toY) = f.screenOf(200f, 100f)
        f.finger(MotionEvent.ACTION_DOWN, fromX, fromY)
        f.finger(MotionEvent.ACTION_MOVE, fromX + 2f, fromY, afterMillis = 450L)
        f.finger(MotionEvent.ACTION_MOVE, toX, toY)
        f.finger(MotionEvent.ACTION_UP, toX, toY)
        assertTrue(f.textController!!.editor!!.hasSelection)
        assertEquals(-50f, f.viewport.offsetYPx)
    }

    /** With a pen chosen, a box that is typed into is left by a tap beside it, not by moving the page there. */
    @Test
    fun movingThePageBesideTheTextIsNotLeavingIt() {
        val f = typing()
        f.controller.tool = Tool.Pen(f.controller.palette.activePen)
        f.controller.stylusSeen = true
        f.syncText()
        f.straightDrag(MotionEvent.TOOL_TYPE_FINGER, 5f, 500f, 5f, 300f)
        // All of the way but the last step, which is the finger lifting.
        assertEquals(-233f, f.viewport.offsetYPx, 1f)
        assertTrue(f.textController!!.isEditing)

        val second = f.layout.pages[1]
        f.tap(second.originX + 5f, second.originY + 5f)
        assertFalse(f.textController!!.isEditing)
    }

    @Test
    fun aSecondFingerWhileTypingPansRatherThanAddingACaret() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        f.textController!!.type("hello")
        f.syncText()

        val (x1, y1) = f.screenOf(100f, 100f)
        val finger = MotionEvent.TOOL_TYPE_FINGER
        f.send(MotionEvent.ACTION_DOWN, listOf(CanvasInputFixture.Pointer(0, x1, y1, finger)))
        f.send(
            MotionEvent.ACTION_POINTER_DOWN,
            listOf(
                CanvasInputFixture.Pointer(0, x1, y1, finger),
                CanvasInputFixture.Pointer(1, x1 + 200f, y1, finger),
            ),
            actionIndex = 1,
        )
        val before = f.viewport.offsetYPx
        f.send(
            MotionEvent.ACTION_MOVE,
            listOf(
                CanvasInputFixture.Pointer(0, x1, y1 - 100f, finger),
                CanvasInputFixture.Pointer(1, x1 + 200f, y1 - 100f, finger),
            ),
        )
        assertTrue(f.viewport.offsetYPx != before)
        // The text is untouched; only the view moved.
        assertEquals(
            listOf("hello"),
            f.note.state.richParagraphsOf(
                f.note.state.bodyOf(f.pageIds.first())!!,
            ).map { it.text },
        )
    }

    @Test
    fun aPalmIsNotATapOnText() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        val (x, y) = f.screenOf(100f, 100f)
        f.send(
            MotionEvent.ACTION_DOWN,
            listOf(CanvasInputFixture.Pointer(0, x, y, PALM_TOOL_TYPE)),
        )
        f.send(
            MotionEvent.ACTION_UP,
            listOf(CanvasInputFixture.Pointer(0, x, y, PALM_TOOL_TYPE)),
        )
        assertFalse(f.textController!!.isEditing)
        assertNull(f.note.state.bodyOf(f.pageIds.first()))
    }

    @Test
    fun aTapOnAnExistingFrameEntersItWithoutMakingAnother() {
        val f = fixture()
        f.controller.tool = Tool.Text
        f.syncText()
        f.tap(100f, 100f)
        f.textController!!.type("first")
        f.syncText()
        val body = f.note.state.bodyOf(f.pageIds.first())
        f.textController!!.exit()

        f.tap(120f, 110f)
        assertEquals(body, f.note.state.bodyOf(f.pageIds.first()))
        assertTrue(f.textController!!.isEditing)
    }

    /** `MotionEvent.TOOL_TYPE_PALM`, which the test runtime does not expose as a constant. */
    private companion object {
        const val PALM_TOOL_TYPE = 5
    }
}

/**
 * The frame cache: where text frames land on the page, and when the layout is reused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextFrameCacheTest {

    private fun fixture() = CanvasInputFixture(withText = true)

    @Test
    fun aBodyIsInsetFromThePaperByAPrintingMargin() {
        // Text at the very edge of the paper reads as stuck to it rather than as a document.
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.enterBody(page, 100f, 100f, f.layout)
        f.syncText()

        val frame = f.textController!!.frames.framesOn(page).single()
        assertEquals(TextFrameCache.BODY_MARGIN_POINTS, frame.outer.left)
        assertEquals(
            f.pageSize.widthPoints - TextFrameCache.BODY_MARGIN_POINTS,
            frame.outer.right,
        )
    }

    @Test
    fun anUnchangedNoteReusesItsLayout() {
        // The early-out that makes asking for the layout on every frame affordable.
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.enterBody(page, 100f, 100f, f.layout)
        f.syncText()
        val first = f.textController!!.frames.framesOn(page).single()
        f.syncText()
        f.syncText()
        assertTrue(first === f.textController!!.frames.framesOn(page).single())
    }

    @Test
    fun typingInvalidatesTheLayout() {
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.enterBody(page, 100f, 100f, f.layout)
        f.syncText()
        val before = f.textController!!.frames.framesOn(page).single()

        f.textController!!.type("some words")
        f.syncText()
        val after = f.textController!!.frames.framesOn(page).single()
        assertFalse(before === after)
        assertEquals("some words", after.layout.paragraphs.single().text)
    }

    @Test
    fun aLongBodyContinuesOntoTheNextPage() {
        val f = fixture()
        val first = f.pageIds.first()
        val second = f.pageIds[1]
        f.textController!!.enterBody(first, 100f, 100f, f.layout)
        val head = f.note.state.bodyOf(first)!!
        f.note.document.addTextBlock(page = second, continuesFrom = head)
        // Enough paragraphs to overrun an A4 page at the default body size.
        repeat(80) {
            f.note.document.addParagraph(
                head,
                com.example.noteapp.core.text.RichParagraph("paragraph number $it"),
            )
        }
        f.textController!!.invalidate()
        f.syncText()

        val onFirst = f.textController!!.frames.framesOn(first).single()
        val onSecond = f.textController!!.frames.framesOn(second).single()
        assertEquals(0, onFirst.firstParagraph)
        assertTrue(onSecond.firstParagraph > 0)
        assertEquals(head, onSecond.container)
        assertTrue(onSecond.layout.lines.isNotEmpty())
    }

    @Test
    fun aCellBeatsTheBodyUnderTheSamePoint() {
        // The innermost thing the point is in is what the user is aiming at.
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.enterBody(page, 100f, 100f, f.layout)
        f.textController!!.addTableAt(
            page = page,
            x = 60f,
            y = 60f,
            rows = 2,
            columns = 2,
            widthPoints = 200f,
            canvas = f.layout,
        )
        f.syncText()

        val hit = assertNotNull(f.textController!!.frames.frameAt(page, 70f, 70f))
        assertEquals(TextFrameKind.TABLE_CELL, hit.kind)
    }

    @Test
    fun aTablesRowGrowsToHoldWhatIsTypedInIt() {
        val f = fixture()
        val page = f.pageIds.first()
        val table = f.textController!!.addTableAt(
            page = page,
            x = 40f,
            y = 40f,
            rows = 2,
            columns = 2,
            widthPoints = 120f,
            canvas = f.layout,
        )
        f.syncText()
        val before = f.textController!!.frames.tablesOn(page).single().layout.rowHeight(0)

        val cell = f.note.state.cellAt(table, 0, 0)!!
        f.note.document.setParagraph(
            f.note.state.paragraphIdsOf(cell).first(),
            com.example.noteapp.core.text.RichParagraph(
                "a good deal of text that has to wrap several times inside a narrow cell",
            ),
        )
        f.textController!!.invalidate()
        f.syncText()

        val after = f.textController!!.frames.tablesOn(page).single().layout.rowHeight(0)
        assertTrue(after > before, "row did not grow: $before then $after")
    }

    @Test
    fun aGrowingTextBoxIsAsTallAsItsText() {
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.addBoxAt(page, 50f, 50f, f.layout)
        f.syncText()
        val before = f.textController!!.frames.framesOn(page)
            .single { it.kind == TextFrameKind.BOX }.outer.height

        f.textController!!.type("one\ntwo\nthree\nfour\nfive")
        f.syncText()
        val after = f.textController!!.frames.framesOn(page)
            .single { it.kind == TextFrameKind.BOX }.outer.height
        assertTrue(after > before, "box did not grow: $before then $after")
    }

    @Test
    fun aPositionIsFoundOnThePageThatShowsIt() {
        val f = fixture()
        val page = f.pageIds.first()
        f.textController!!.enterBody(page, 100f, 100f, f.layout)
        f.textController!!.type("hello")
        f.syncText()
        val body = f.note.state.bodyOf(page)!!
        val frame = assertNotNull(
            f.textController!!.frames.frameShowing(body, TextPosition(0, 3)),
        )
        assertEquals(page, frame.pageId)
    }
}
