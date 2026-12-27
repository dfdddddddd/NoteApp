package com.example.noteapp.ui.note.canvas

import android.view.MotionEvent
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.Tool
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a pen sample repaints: the stroke under the pen, and not the note it is written on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class CanvasRepaintSplitTest {

    private fun CanvasInputFixture.repaintAfterEach(): CanvasRepaint =
        CanvasRepaint { controller.session.liveBrush != null }

    private fun CanvasInputFixture.at(action: Int, x: Float) =
        send(action, listOf(CanvasInputFixture.Pointer(0, x, 120f)))

    @Test
    fun aPenSampleRepaintsOnlyTheStroke() {
        val f = CanvasInputFixture()
        val repaint = f.repaintAfterEach()

        f.at(MotionEvent.ACTION_DOWN, 100f)
        repaint.changed()
        assertEquals(1, repaint.note, "putting the pen down takes the hover ring off the note")

        for (step in 1..50) {
            f.at(MotionEvent.ACTION_MOVE, 100f + step * 4)
            repaint.changed()
        }
        assertEquals(1, repaint.note, "the note must not be drawn again for a pen sample")
        assertEquals(51, repaint.stroke)

        f.at(MotionEvent.ACTION_UP, 304f)
        repaint.changed()
        assertEquals(2, repaint.note, "the finished stroke is part of the note, which must show it")
        assertEquals(52, repaint.stroke, "and no longer the one under the pen")
    }

    /** What an eraser has taken is shown by the note's own layer. */
    @Test
    fun anEraserRepaintsTheNoteEveryTime() {
        val f = CanvasInputFixture()
        f.controller.tool = Tool.Eraser(EraserSettings())
        val repaint = f.repaintAfterEach()
        f.at(MotionEvent.ACTION_DOWN, 100f)
        repaint.changed()
        repeat(10) {
            f.at(MotionEvent.ACTION_MOVE, 110f + it * 5)
            repaint.changed()
        }
        assertTrue(f.controller.session.liveEraser != null, "the test is not erasing")
        assertEquals(11, repaint.note)
    }
}
