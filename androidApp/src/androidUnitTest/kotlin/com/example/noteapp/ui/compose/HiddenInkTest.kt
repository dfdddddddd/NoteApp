package com.example.noteapp.ui.compose

import android.view.MotionEvent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.drawCanvas
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Replay hides writing on screen without touching the note. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HiddenInkTest {

    private fun paint(f: CanvasInputFixture, viewport: Viewport = Viewport(scale = 1f), selection: SelectionSession? = null): ImageBitmap {
        val bitmap = ImageBitmap(800, 1_200)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(800f, 1_200f)) {
            drawCanvas(
                layout = f.layout, viewport = viewport, controller = f.controller,
                selection = selection, activePageId = null,
                colorsOf = { page -> page.background.resolveColors(darkTheme = false) },
                canvasBackground = Color(0xFF808080), simplifyDistantInk = true, text = null,
            )
        }
        return bitmap
    }

    private fun inkPixels(bitmap: ImageBitmap, top: Int, bottom: Int): Int {
        val map = bitmap.toPixelMap()
        var n = 0
        for (y in top until bottom) for (x in 0 until 800) if (map[x, y].red < 0.4f) n++
        return n
    }

    @Test
    fun aSelectionPulledOntoTheNextPageStaysInSight() {
        val f = CanvasInputFixture()
        f.controller.stylusSeen = true
        f.viewport = Viewport(scale = 1f, offsetXPx = 0f, offsetYPx = 400f - f.layout.pages[1].rect.top)
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, 100f, 200f, 300f, 240f)
        f.selection.selectAll(f.pageIds.first())
        f.selection.beginDrag(com.example.noteapp.core.ink.SelectionHandle.MOVE, 0f, 0f)
        f.selection.dragTo(0f, 400f)
        val moved = paint(f, f.viewport, f.selection)
        assertEquals(0, inkPixels(moved, 180, 260))
        assertTrue(inkPixels(moved, 580, 660) > 50, "gone under the next page")
    }

    @Test
    fun aHiddenStrokeIsNotDrawnAndTheNoteStillHasIt() {
        val f = CanvasInputFixture(pageCount = 1)
        f.controller.stylusSeen = true
        for (y in listOf(100f, 400f)) {
            val from = f.screenOf(100f, y)
            val to = f.screenOf(300f, y + 40f)
            f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
        }
        val strokes = f.note.state.strokesOn(f.note.state.pages().single())
        assertEquals(2, strokes.size)

        val both = paint(f)
        assertTrue(inkPixels(both, 80, 160) > 50 && inkPixels(both, 380, 460) > 50, "both strokes should be on screen")

        f.controller.hiddenStrokes = setOf(strokes[1])
        val hidden = paint(f)
        assertTrue(inkPixels(hidden, 80, 160) > 50, "the first is still drawn")
        assertEquals(0, inkPixels(hidden, 380, 460), "the hidden one must not be drawn")
        assertEquals(2, f.note.state.strokesOn(f.note.state.pages().single()).size, "hiding is on screen only")

        f.controller.hiddenStrokes = emptySet()
        assertTrue(inkPixels(paint(f), 380, 460) > 50, "and it comes back")
    }
}
