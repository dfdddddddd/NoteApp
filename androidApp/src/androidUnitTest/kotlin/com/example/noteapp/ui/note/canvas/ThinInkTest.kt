package com.example.noteapp.ui.note.canvas

import android.view.MotionEvent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.ink.LiveInkBands
import com.example.noteapp.ui.note.ink.drawInkLayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Zoomed out until a pen's line is thinner than a pixel. Finished ink is held to a pixel there, and
 * ink that is still being worked on has to be too, or it only appears when the pen is lifted.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThinInkTest {

    private val f = CanvasInputFixture().apply { viewport = Viewport(scale = 0.05f, limits = ZoomLimits.CANVAS) }
    private val bands = LiveInkBands()

    /** How much ink each of the first 30 columns has, in pixels. */
    private fun ink(draw: DrawScope.() -> Unit): List<Float> {
        val bitmap = ImageBitmap(30, 42)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(30f, 42f)) {
            drawRect(Color.White)
            draw()
        }
        val pixels = bitmap.toPixelMap()
        return List(30) { x -> (0 until 42).map { 1f - pixels[x, it].red }.sum() }
    }

    private fun live() = ink { drawLiveInk(f.layout, f.viewport, f.controller.session, f.handler.activePageId, bands, 0f) }

    private fun page() = f.layout.pages[0].let { page ->
        ink {
            val on = page.viewportIn(f.viewport)
            drawInkLayer(f.cache.strokesInDrawOrder(page.id), f.controller.session, f.controller.pathCache, on, on.visiblePageRect(30f, 42f))
        }
    }

    private fun send(action: Int, x: Float, y: Float) =
        f.send(action, listOf(CanvasInputFixture.Pointer(0, x, y, MotionEvent.TOOL_TYPE_STYLUS)), 0, 8)

    private fun line(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        send(MotionEvent.ACTION_DOWN, fromX, fromY)
        for (step in 1..20) send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / 20, fromY + (toY - fromY) * step / 20)
    }

    @Test
    fun theStrokeUnderThePenLooksAsItWillWhenItIsFinished() {
        for (pen in PenKind.entries) {
            f.controller.tool = Tool.Pen(BrushSpec(pen, ArgbColor(0xFF000000.toInt()), sizePoints = 2.4f))
            val before = page()
            line(5f, 10.5f, 25f, 12.5f)
            val drawing = live()
            send(MotionEvent.ACTION_UP, 25f, 12.5f)
            val finished = page()
            assertTrue((7..22).all { drawing[it] > 0.25f }, "$pen: $drawing")
            if (before.all { it == 0f }) assertTrue((7..22).all { abs(drawing[it] - finished[it]) < 0.05f }, "$pen jumps: $drawing $finished")
            f.note.document.undo()
        }
    }

    @Test
    fun whatAnEraserLeavesOfAThinStrokeStaysInSight() {
        f.controller.tool = Tool.Pen(BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFF000000.toInt()), sizePoints = 2.4f))
        line(5f, 10.5f, 25f, 10.5f)
        send(MotionEvent.ACTION_UP, 25f, 10.5f)
        val whole = page()
        f.controller.tool = Tool.Eraser(EraserSettings(mode = EraserMode.PARTIAL, sizePoints = 40f))
        line(20.5f, 6f, 20.5f, 14f)
        val left = page()
        assertEquals(0f, left[20], "still there under the eraser")
        assertTrue(whole[8] > 0.9f && abs(left[8] - whole[8]) < 0.05f, "${whole[8]} became ${left[8]}")
    }
}
