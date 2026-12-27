package com.example.noteapp.ui.note.text

import android.view.MotionEvent
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.attachedNoteOf
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ink drawn with the pen on a sticky note goes where the note goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickyInkEndToEndTest {

    private fun fixture(): Pair<CanvasInputFixture, ObjectId> {
        val f = CanvasInputFixture(pageCount = 1, withText = true)
        f.controller.stylusSeen = true
        f.controller.tool = Tool.Pen(com.example.noteapp.core.doc.BrushSpec.DEFAULT_BALLPOINT)
        val sticky = f.note.document.addStickyNote(f.pageIds.first(), 100f, 100f)
        f.syncText()
        return f to sticky
    }

    private fun CanvasInputFixture.penStroke(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val from = screenOf(fromX, fromY)
        val to = screenOf(toX, toY)
        straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
    }

    private fun CanvasInputFixture.inkLeft(): Float =
        cache.get(pageIds.first(), note.state.strokesOn(pageIds.first()).single())!!.bounds.left

    @Test
    fun aPenStrokeOnANoteIsAttachedToItAndOneOutsideIsNot() {
        val (f, sticky) = fixture()

        f.penStroke(120f, 150f, 220f, 160f)
        f.penStroke(120f, 600f, 220f, 610f)

        val strokes = f.note.state.strokesOn(f.pageIds.first())
        assertEquals(2, strokes.size)
        assertEquals(sticky, f.note.state.attachedNoteOf(strokes[0]))
        assertNull(f.note.state.attachedNoteOf(strokes[1]))
    }

    @Test
    fun draggingTheNoteThroughTheControllerCarriesTheInk() {
        val (f, sticky) = fixture()
        f.penStroke(120f, 150f, 220f, 160f)
        val before = f.inkLeft()
        val now = f.note.state.transformOfObject(sticky)

        f.textController!!.moveObject(sticky, now.copy(x = now.x + 75f, y = now.y + 20f), f.layout, "drag")

        assertEquals(before + 75f, f.inkLeft(), 0.5f, "the ink stayed where the note was")
    }

    /** A note grows as it is typed into; ink on the part that grew belongs to it too. */
    @Test
    fun inkOnTheGrownPartOfANoteIsOnTheNote() {
        val (f, sticky) = fixture()
        val paragraph = f.note.state.paragraphIdsOf(sticky).single()
        f.note.document.setParagraph(paragraph, RichParagraph.of("A long note. ".repeat(60)))
        f.textController!!.frames.invalidate()
        f.syncText()
        val body = f.textController!!.stickyBodiesOn(f.pageIds.first()).single().second
        assertTrue(body.bottom > 100f + 160f + 40f, "the note did not grow (bottom ${body.bottom})")

        val belowTheOriginalSquare = (160f + 100f + body.bottom) / 2f
        f.penStroke(130f, belowTheOriginalSquare, 220f, belowTheOriginalSquare + 4f)

        assertEquals(sticky, f.note.state.attachedNoteOf(f.note.state.strokesOn(f.pageIds.first()).single()))
    }

    @Test
    fun theNotesBodyIsWhereItIsDrawnAndInStackingOrder() {
        val (f, sticky) = fixture()
        val upper = f.note.document.addStickyNote(f.pageIds.first(), 300f, 300f)
        f.syncText()

        val bodies = f.textController!!.stickyBodiesOn(f.pageIds.first())

        assertEquals(listOf(sticky, upper), bodies.map { it.first })
        assertEquals(RectPt(100f, 100f, 260f, 260f), bodies[0].second)
    }

    @Test
    fun aTransformOnAnotherKindOfObjectDoesNotMoveInk() {
        val (f, _) = fixture()
        f.penStroke(120f, 600f, 220f, 610f)
        val before = f.inkLeft()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(100f, 560f, 300f, 640f))
        f.syncText()

        f.textController!!.moveObject(box, Transform(150f, 560f, 200f, 80f), f.layout, "drag")

        assertEquals(before, f.inkLeft(), 0.01f)
    }
}
