package com.example.noteapp.ui.note.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.compose.ui.graphics.Color
import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.TapeSettings
import com.example.noteapp.core.tools.TapeShape
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.ink.Viewport
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * What the low-latency surface puts on the screen.
 *
 * The surface itself needs a device. What is drawn does not: the renderer is handed two bitmaps, and
 * they keep to the rules of the real thing. The page is drawn again only when the renderer asks for
 * that, and the front buffer keeps everything drawn into it until it is cleared.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LowLatencyRendererTest {

    private class Screen(val f: CanvasInputFixture, private val simplify: Boolean = false) : CanvasLayers {
        private val page: Bitmap = Bitmap.createBitmap(1_000, 1_800, Bitmap.Config.ARGB_8888)
        val ink: Bitmap = Bitmap.createBitmap(1_000, 1_800, Bitmap.Config.ARGB_8888)
        private var pageIsStale = false
        private var inkIsFinished = false
        val renderer = LowLatencyCanvasRenderer(f.controller, f.selection).apply {
            activePageOf = { f.handler.activePageId }
            viewportOf = { f.viewport }
        }

        init {
            f.controller.tool = Tool.Pen(
                BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFF000000.toInt()), sizePoints = 6f, smoothing = 0f),
            )
            renderer.attach(this)
            compose()
            renderer.onRedrawRequested(Canvas(ink), ink.width, ink.height)
            frame()
        }

        override fun redrawPage() { pageIsStale = true }
        override fun drawLiveInk() {
            if (inkIsFinished) clearLiveInk()
            renderer.onDrawFrontBufferedLayer(Canvas(ink), ink.width, ink.height)
        }
        override fun finishLiveInk() { inkIsFinished = true }
        override fun clearLiveInk() { ink.eraseColor(0); inkIsFinished = false }

        /** What a composition hands over. Putting a pen down does not cause one. */
        fun compose() = renderer.update(
            layout = f.layout,
            ruler = f.ruler,
            accentColor = Color.Blue,
            backgroundColor = Color.Gray,
            simplifyDistantInk = simplify,
            colorsOf = { it.background.resolveColors(darkTheme = false) },
            text = null,
        )

        /** The display's next frame: the page, if it was asked for, and then the finished ink goes. */
        fun frame() {
            if (pageIsStale) renderer.drawPage(Canvas(page), page.width, page.height)
            pageIsStale = false
            if (inkIsFinished) clearLiveInk()
        }

        fun touch(action: Int, vararg at: Pair<Float, Float>, index: Int = 0, finger: Boolean = false, afterMillis: Long = 8) {
            val tool = if (finger) MotionEvent.TOOL_TYPE_FINGER else MotionEvent.TOOL_TYPE_STYLUS
            val before = f.viewport
            val asked = f.invalidations
            f.send(action, at.mapIndexed { i, p -> CanvasInputFixture.Pointer(i, p.first, p.second, tool) }, index, afterMillis)
            // The surface hands these two calls of the input handler's straight on.
            if (f.viewport != before) renderer.onSceneChanged()
            if (f.invalidations != asked) renderer.onInkChanged()
        }

        fun pen(action: Int, x: Float, y: Float) = touch(action, x to y)

        fun line(fromX: Float, fromY: Float, toX: Float, toY: Float, lift: Boolean = true) {
            pen(MotionEvent.ACTION_DOWN, fromX, fromY)
            for (step in 1..20) pen(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / 20, fromY + (toY - fromY) * step / 20)
            if (lift) pen(MotionEvent.ACTION_UP, toX, toY)
        }

        private fun Bitmap.dark(x: Int, y: Int) =
            getPixel(x, y).let { android.graphics.Color.alpha(it) > 200 && android.graphics.Color.red(it) < 60 }

        fun isInk(x: Int, y: Int): Boolean {
            frame()
            return ink.dark(x, y) || page.dark(x, y)
        }
    }

    @Test
    fun theFirstStrokeOnAPageShowsWhileItIsDrawn() {
        val screen = Screen(CanvasInputFixture())
        screen.line(100f, 200f, 300f, 200f, lift = false)

        assertTrue(screen.isInk(200, 200), "the pen is still down and there is no ink behind it")
    }

    /** The front buffer takes the stroke a few samples at a time, and the page draws it whole. */
    @Test
    fun aDashedStrokeHasTheSameDashesWhileItIsDrawnAndAfter() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        f.controller.tool = Tool.Pen((f.controller.tool as Tool.Pen).brush.copy(line = LinePattern(LineKind.DASHES, 30f, 20f)))
        screen.compose()
        fun inked() = (100..480).filter { screen.isInk(it, 200) }.toSet()

        screen.line(100f, 200f, 500f, 200f, lift = false)
        val drawing = inked()
        assertTrue(drawing.size in 180..300, "${drawing.size} of 381 pixels are inked")
        screen.pen(MotionEvent.ACTION_UP, 500f, 200f)
        val finished = inked()
        assertTrue((drawing - finished).size + (finished - drawing).size <= 10, "it jumped on lift")
    }

    /** Reported from the tablet: zoomed all the way out, the ink came only when the pen was lifted. */
    @Test
    fun aStrokeThinnerThanAPixelShowsWhileItIsDrawn() {
        val f = CanvasInputFixture()
        f.viewport = Viewport(scale = 0.05f, limits = ZoomLimits.CANVAS)
        val screen = Screen(f)
        f.controller.tool = Tool.Pen((f.controller.tool as Tool.Pen).brush.copy(sizePoints = 2.4f))
        screen.compose()
        screen.line(5f, 10.5f, 25f, 10.5f, lift = false)

        assertTrue((7..22).all { screen.isInk(it, 10) }, "the pen is still down and there is no ink behind it")
    }

    /** A box is drawn by the page and not by the front buffer. */
    @Test
    fun aBoxThinnerThanAPixelShowsWhileItIsDrawn() {
        val f = CanvasInputFixture()
        f.viewport = Viewport(scale = 0.05f, limits = ZoomLimits.CANVAS)
        val screen = Screen(f)
        f.controller.tool = Tool.Tape(TapeSettings(color = ArgbColor(0xFF000000.toInt())))
        screen.compose()
        screen.pen(MotionEvent.ACTION_DOWN, 5f, 10.4f)
        screen.pen(MotionEvent.ACTION_MOVE, 25f, 10.6f)

        assertTrue((7..22).all { screen.isInk(it, 10) })
    }

    @Test
    fun whatAnEraserLeavesOfAThinStrokeStaysInSight() {
        val f = CanvasInputFixture()
        f.viewport = Viewport(scale = 0.05f, limits = ZoomLimits.CANVAS)
        val screen = Screen(f, simplify = true)
        f.controller.tool = Tool.Pen((f.controller.tool as Tool.Pen).brush.copy(sizePoints = 2.4f))
        screen.line(5f, 10.5f, 25f, 10.5f)
        assertTrue(screen.isInk(8, 10))
        f.controller.tool = Tool.Eraser(EraserSettings(mode = EraserMode.PARTIAL, sizePoints = 40f))
        screen.line(20.5f, 6f, 20.5f, 14f, lift = false)

        assertFalse(screen.isInk(20, 10), "still there under the eraser")
        assertTrue(screen.isInk(8, 10), "gone as well, though the eraser is nowhere near")
    }

    @Test
    fun aStrokeOnTheNextPageShowsWhereThePenIs() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        val y = f.layout.pages[1].rect.top + 100f
        screen.line(100f, 200f, 160f, 200f)
        screen.line(100f, y, 300f, y, lift = false)

        assertTrue(screen.isInk(200, y.toInt()), "the ink of the second page is not under the pen")
    }

    @Test
    fun aRedrawInTheMiddleOfAStrokeDoesNotLoseItsBeginning() {
        val screen = Screen(CanvasInputFixture())
        screen.line(100f, 200f, 200f, 200f, lift = false)
        screen.renderer.onSceneChanged()
        // The app went to the back and returned: the buffer starts empty.
        screen.renderer.onRedrawRequested(Canvas(screen.ink), 1_000, 1_800)
        for (step in 1..10) screen.pen(MotionEvent.ACTION_MOVE, 200f + step * 10, 200f)

        assertTrue(screen.isInk(150, 200), "the beginning of the stroke is gone")
        assertTrue(screen.isInk(250, 200))
    }

    @Test
    fun aFinishedStrokeMovesToThePage() {
        val screen = Screen(CanvasInputFixture())
        screen.line(100f, 200f, 300f, 200f)
        assertTrue(screen.isInk(200, 200))
        screen.frame()
        assertEquals(0, screen.ink.getPixel(200, 200), "ink left in the front buffer cannot be erased or moved")
        assertTrue(screen.isInk(200, 200))
    }

    /** Reported from the tablet: erased ink stayed until the note was opened again. */
    @Test
    fun erasedInkGoes() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(100f, 200f, 300f, 200f)
        assertTrue(screen.isInk(200, 200))

        f.controller.tool = Tool.Eraser(EraserSettings())
        screen.line(200f, 150f, 200f, 250f, lift = false)
        assertFalse(screen.isInk(150, 200), "still there under the eraser")
        screen.pen(MotionEvent.ACTION_UP, 200f, 250f)
        assertFalse(screen.isInk(150, 200))
        assertEquals(0, f.totalStrokes)
    }

    @Test
    fun aSelectionMovesUnderThePen() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(200f, 200f, 300f, 200f)
        f.controller.tool = Tool.Lasso
        screen.pen(MotionEvent.ACTION_DOWN, 150f, 150f)
        for ((x, y) in listOf(350f to 150f, 350f to 250f, 150f to 250f)) screen.pen(MotionEvent.ACTION_MOVE, x, y)
        screen.pen(MotionEvent.ACTION_UP, 150f, 155f)
        assertEquals(1, f.selection.count)

        screen.line(250f, 200f, 250f, 500f, lift = false)
        assertFalse(screen.isInk(230, 200), "it is still drawn where it was")
        assertTrue(screen.isInk(230, 500), "it is not where the pen has taken it")
        screen.pen(MotionEvent.ACTION_UP, 250f, 500f)
        assertTrue(screen.isInk(230, 500))
    }

    /** It went under the next page, which was painted after it, and only the box round it was to be seen. */
    @Test
    fun aSelectionPulledOntoTheNextPageStaysInSight() {
        val f = CanvasInputFixture()
        val next = f.layout.pages[1].rect.top
        f.viewport = Viewport(scale = 1f, offsetXPx = 0f, offsetYPx = 400f - next)
        val screen = Screen(f)
        screen.line(200f, 200f, 300f, 200f)
        f.controller.tool = Tool.Lasso
        screen.pen(MotionEvent.ACTION_DOWN, 150f, 150f)
        for ((x, y) in listOf(350f to 150f, 350f to 250f, 150f to 250f)) screen.pen(MotionEvent.ACTION_MOVE, x, y)
        screen.pen(MotionEvent.ACTION_UP, 150f, 155f)
        assertEquals(1, f.selection.count)

        screen.line(250f, 200f, 250f, 388f, lift = false)
        assertTrue(screen.isInk(230, 388), "gone between the pages")
        screen.pen(MotionEvent.ACTION_MOVE, 250f, 700f)
        assertTrue(screen.isInk(230, 700), "gone under the next page")
        screen.pen(MotionEvent.ACTION_UP, 250f, 700f)
        assertTrue(screen.isInk(230, 700), "gone once it was let go of")
        assertFalse(screen.isInk(230, 200))
    }

    @Test
    fun thePageFollowsTwoFingers() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(100f, 600f, 300f, 600f)
        assertTrue(screen.isInk(200, 600))
        val start = f.viewport.toScreenY(600f)

        screen.touch(MotionEvent.ACTION_DOWN, 400f to 800f, finger = true)
        screen.touch(MotionEvent.ACTION_POINTER_DOWN, 400f to 800f, 600f to 800f, index = 1, finger = true)
        for (step in 1..20) screen.touch(MotionEvent.ACTION_MOVE, 400f to 800f - step * 15, 600f to 800f - step * 15, finger = true)

        val now = f.viewport.toScreenY(600f)
        assertTrue(now < start - 100f, "the fixture did not pan: $start to $now")
        assertFalse(screen.isInk(200, 600))
        assertTrue(screen.isInk(f.viewport.toScreenX(200f).toInt(), now.toInt()))
    }

    /** From the toolbar or the keyboard; the canvas hears of it by being composed again. */
    @Test
    fun undoneInkGoes() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(100f, 200f, 300f, 200f)
        assertTrue(screen.isInk(200, 200))
        f.note.document.undo()
        f.cache.invalidateAll()
        screen.compose()
        assertFalse(screen.isInk(200, 200))
    }

    @Test
    fun aHeldStrokeThatBecomesAShapeIsReplacedByIt() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        // A line with a sag in the middle, held at its end until it snaps straight.
        screen.pen(MotionEvent.ACTION_DOWN, 100f, 200f)
        for (step in 1..40) {
            screen.pen(MotionEvent.ACTION_MOVE, 100f + step * 10, 200f + 9f * kotlin.math.sin(step / 40f * Math.PI).toFloat())
        }
        assertTrue(screen.isInk(300, 209))
        repeat(20) { screen.touch(MotionEvent.ACTION_MOVE, 500f to 200f, afterMillis = 100) }
        assertNotNull(f.controller.session.snappedShape, "the fixture did not snap")

        assertTrue(screen.isInk(300, 200), "the straight line is not shown")
        assertFalse(screen.isInk(300, 210), "the stroke it was made from is still there")
        assertTrue(screen.isInk(495, 200), "a shape is whole when it appears")
    }

    @Test
    fun aShapeBeingResizedFollowsThePenAndLeavesNothingBehind() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(100f, 200f, 500f, 200f, lift = false)
        repeat(20) { screen.touch(MotionEvent.ACTION_MOVE, 500f to 200f, afterMillis = 100) }
        assertNotNull(f.controller.session.snappedShape, "the fixture did not snap")

        // The start of the line stays, and its end goes with the pen.
        screen.pen(MotionEvent.ACTION_MOVE, 400f, 320f)
        screen.pen(MotionEvent.ACTION_MOVE, 300f, 400f)
        assertTrue(screen.isInk(200, 300), "the line is not at the pen")
        assertFalse(screen.isInk(300, 200), "the line is still where it was")
        assertFalse(screen.isInk(250, 260), "it left a line on its way")

        screen.pen(MotionEvent.ACTION_UP, 300f, 400f)
        assertTrue(screen.isInk(200, 300))
        assertFalse(screen.isInk(300, 200))
    }

    @Test
    fun aTapeIsDrawnAsABoxAndLeavesABorderWhenItIsLifted() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        val black = ArgbColor(0xFF000000.toInt())
        f.controller.tool = Tool.Tape(TapeSettings(color = black))
        screen.compose()
        screen.pen(MotionEvent.ACTION_DOWN, 100f, 200f)
        screen.pen(MotionEvent.ACTION_MOVE, 400f, 500f)
        assertTrue(screen.isInk(380, 480))
        screen.pen(MotionEvent.ACTION_MOVE, 300f, 260f)
        assertTrue(screen.isInk(103, 203) && screen.isInk(297, 257), "the box does not reach its corners")
        assertFalse(screen.isInk(380, 480), "the box is still as big as it was")
        screen.pen(MotionEvent.ACTION_UP, 300f, 260f)
        assertTrue(screen.isInk(103, 203) && screen.isInk(200, 230))

        // A tap with the pen, whatever the pen is, shows what is under it.
        f.controller.tool = Tool.Pen(BrushSpec(PenKind.BALLPOINT, black, sizePoints = 6f))
        screen.compose()
        screen.pen(MotionEvent.ACTION_DOWN, 200f, 230f)
        screen.pen(MotionEvent.ACTION_UP, 200f, 230f)
        assertFalse(screen.isInk(200, 230), "it is still covered, or the tap left a dot")
        assertTrue(screen.isInk(100, 230) && screen.isInk(200, 200), "there is no border")
    }

    @Test
    fun aHeldCircleOfTapeIsFilledAndLeavesABorderWhenItIsLifted() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        val black = ArgbColor(0xFF000000.toInt())
        f.controller.tool = Tool.Tape(TapeSettings(color = black, widthPoints = 12f, shape = TapeShape.FREEHAND))
        screen.compose()
        fun at(step: Int) = 300f + 100f * kotlin.math.cos(step / 60f * 2 * Math.PI).toFloat() to 300f + 100f * kotlin.math.sin(step / 60f * 2 * Math.PI).toFloat()
        screen.pen(MotionEvent.ACTION_DOWN, 400f, 300f)
        for (step in 1..60) at(step).let { (x, y) -> screen.pen(MotionEvent.ACTION_MOVE, x, y) }
        assertFalse(screen.isInk(300, 300))
        repeat(20) { screen.touch(MotionEvent.ACTION_MOVE, 400f to 300f, afterMillis = 100) }
        assertNotNull(f.controller.session.snappedShape, "the fixture did not snap")
        assertTrue(screen.isInk(300, 300), "it is not filled while the pen is down")
        screen.touch(MotionEvent.ACTION_UP, 400f to 300f, afterMillis = 8)
        assertTrue(screen.isInk(300, 300) && screen.isInk(300, 230) && screen.isInk(400, 300))

        // Tapped in its middle, where there is none of its line.
        f.controller.tool = Tool.Pen(BrushSpec(PenKind.BALLPOINT, black, sizePoints = 6f))
        screen.compose()
        screen.pen(MotionEvent.ACTION_DOWN, 300f, 300f)
        screen.pen(MotionEvent.ACTION_UP, 300f, 300f)
        assertFalse(screen.isInk(300, 300), "it is still covered, or the tap left a dot")
        assertFalse(screen.isInk(398, 300), "the border is as thick as the tape")
        assertTrue((400..410).any { screen.isInk(it, 300) }, "there is no border")
    }

    @Test
    fun strokesHiddenByAReplayAreNotDrawn() {
        val f = CanvasInputFixture()
        val screen = Screen(f)
        screen.line(100f, 200f, 300f, 200f)
        assertTrue(screen.isInk(200, 200))

        f.controller.hiddenStrokes = f.cache.strokesInDrawOrder(f.pageIds.first()).map { it.id }.toSet()
        screen.compose()
        assertFalse(screen.isInk(200, 200))
    }
}
