package com.example.noteapp.ui.note.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.groupOf
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.tools.Tool
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Selecting several things with the lasso and moving them as one, through real pointer events. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GroupTest {
    private val f = CanvasInputFixture(withText = true).apply {
        selection.objectBounds = { page, id -> textController!!.boundsOf(page, id) }
    }
    private val page = f.pageIds.first()
    private val pen = MotionEvent.TOOL_TYPE_STYLUS

    private fun sticky(x: Float, y: Float): ObjectId = f.note.document.addStickyNote(page, x, y).also { f.textController!!.invalidate(); f.syncText() }
    private fun at(id: ObjectId) = f.note.state.transformOfObject(id).let { it.x to it.y }

    private fun lasso(left: Float, top: Float, right: Float, bottom: Float) {
        f.controller.tool = Tool.Lasso
        f.drag(pen, listOf(left to top, right to top, right to bottom, left to bottom, left to top + 4f))
    }

    @Test
    fun aLoopRoundInkAndTwoNotesMakesAGroupThatIsDraggedAsOne() {
        val (one, two) = sticky(100f, 100f) to sticky(300f, 100f)
        f.controller.tool = Tool.Pen(BrushSpec.DEFAULT_BALLPOINT)
        f.straightDrag(pen, 120f, 400f, 180f, 400f)
        lasso(60f, 60f, 560f, 450f)
        assertEquals(1 to 2, f.selection.count to f.selection.objectCount)
        assertNull(f.textController!!.selectedObjectId, "one of three was given handles")
        assertTrue(f.selection.group())

        // From inside the ink's own part of the box, and as one step.
        val before = listOf(one, two).map(::at)
        f.straightDrag(pen, 150f, 400f, 160f, 430f)
        assertEquals(before.map { it.first + 10f to it.second + 30f }, listOf(one, two).map(::at))
        f.note.document.undo()
        assertEquals(before, listOf(one, two).map(::at))
        assertNotNull(f.note.state.groupOf(one))

        // The whole of it is selected again by any part.
        f.selection.clear()
        lasso(100f, 380f, 200f, 420f)
        assertEquals(1 to 2, f.selection.count to f.selection.objectCount)
    }

    @Test
    fun movingANoteByItsHandleMovesItsGroup() {
        val (one, two) = sticky(100f, 100f) to sticky(300f, 100f)
        lasso(60f, 60f, 560f, 350f)
        assertEquals(0 to 2, f.selection.count to f.selection.objectCount)
        f.selection.group()
        val from = f.note.state.transformOfObject(one)
        f.textController!!.moveObject(one, from.copy(x = from.x + 20f, y = from.y + 5f), f.layout, "drag")
        assertEquals(320f to 105f, at(two))
    }

    @Test
    fun whatIsDraggedIsDrawnWhereItIsByNowOnBothSurfaces() {
        val (one, two) = sticky(100f, 100f) to sticky(100f, 500f)
        f.selection.beginRectangle(page, 0f, 0f)
        f.selection.commitLasso()
        f.selection.circle(page, listOf(one, two))
        f.selection.group()
        val yellow = pixels(120f to 120f)
        val bare = pixels(400f to 120f)
        assertTrue(yellow != bare)
        f.selection.beginDrag(com.example.noteapp.core.ink.SelectionHandle.MOVE, 0f, 0f)
        f.selection.dragTo(280f, 0f)
        assertEquals(bare to yellow, pixels(120f to 120f) to pixels(400f to 120f))
        f.selection.endDrag()
        f.textController!!.invalidate()
        assertEquals(bare to yellow, pixels(120f to 120f) to pixels(400f to 120f))
    }

    /** What both surfaces have at a place, which has to be the same. */
    private fun pixels(at: Pair<Float, Float>): Int {
        f.syncText()
        val text = f.textBinding!!.layerState(false, ArgbColor.BLACK)
        fun blank() = Bitmap.createBitmap(1000, 1400, Bitmap.Config.ARGB_8888)
        val compose = blank().also { bitmap ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(1000f, 1400f)) {
                drawCanvas(
                    f.layout, f.viewport, f.controller, f.selection, null,
                    colorsOf = { it.background.resolveColors(darkTheme = false) }, canvasBackground = Color.Gray, simplifyDistantInk = true, text = text,
                )
            }
        }
        val quick = blank().also { bitmap ->
            LowLatencyCanvasRenderer(f.controller, f.selection).apply {
                viewportOf = { f.viewport }
                update(f.layout, f.ruler, Color.Blue, Color.Gray, true, { it.background.resolveColors(darkTheme = false) }, text)
            }.drawPage(Canvas(bitmap), 1000, 1400)
        }
        val (x, y) = f.screenOf(at.first, at.second)
        assertEquals(compose.getPixel(x.toInt(), y.toInt()), quick.getPixel(x.toInt(), y.toInt()), "the two surfaces differ at $at")
        return compose.getPixel(x.toInt(), y.toInt())
    }
}
