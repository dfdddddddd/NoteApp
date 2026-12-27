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
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.ink.SelectionHandle
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.InkTiles
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.EraserMode
import com.example.noteapp.core.tools.EraserSettings
import com.example.noteapp.core.tools.TapeSettings
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.ink.InkPictures
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * A crowded page drawn from pictures looks like the same page drawn stroke by stroke, on both of the
 * canvas's surfaces: both are drawn here, and compared pixel by pixel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkPicturesTest {

    /** Paints when it is told to. */
    private class ByHand : CoroutineDispatcher() {
        private val waiting = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
        fun run() { while (true) (waiting.removeFirstOrNull() ?: return).run() }
    }

    private inner class Screen(private val lowLatency: Boolean) {
        val background = ByHand()
        val pictures = InkPictures(
            painting = background,
            limits = InkTiles.Limits(dense = 60, smooth = 59, few = 10, tilePixels = 128, settleMillis = 0, restMillis = 0),
            tellOn = { it() },
        )
        val f = CanvasInputFixture(pictures = pictures).apply { viewWidth = WIDE.toFloat(); viewHeight = HIGH.toFloat() }
        private val renderer = LowLatencyCanvasRenderer(f.controller, f.selection).apply {
            activePageOf = { f.handler.activePageId }
            viewportOf = { f.viewport }
        }

        fun draw(simplify: Boolean = true): Bitmap {
            val bitmap = Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888)
            if (lowLatency) {
                renderer.update(f.layout, f.ruler, Color.Blue, Color.Gray, simplify, { it.background.resolveColors(darkTheme = false) }, null)
                renderer.drawPage(Canvas(bitmap), WIDE, HIGH)
            } else {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(WIDE.toFloat(), HIGH.toFloat())) {
                    drawCanvas(
                        f.layout, f.viewport, f.controller, f.selection, f.handler.activePageId,
                        colorsOf = { it.background.resolveColors(darkTheme = false) },
                        canvasBackground = Color.Gray, simplifyDistantInk = simplify,
                    )
                }
            }
            return bitmap
        }

        /** Drawn until every picture is there. */
        fun rest(): Bitmap {
            repeat(6) { draw(); background.run() }
            assertTrue(pictures.bytes > 0, "it is not drawn from pictures at all")
            return draw()
        }

        fun direct(): Bitmap {
            pictures.isEnabled = false
            return draw().also { pictures.isEnabled = true }
        }

        fun fill(page: ObjectId, seed: Int = 1) {
            val random = Random(seed)
            fun line(brush: BrushSpec) {
                val x = random.nextFloat() * 500; val y = random.nextFloat() * 500
                val points = StrokePoints(
                    x = FloatArray(30) { x + it * 3f }, y = FloatArray(30) { y + 12 * kotlin.math.sin(it / 3f) },
                    pressure = FloatArray(30) { 0.3f + it / 60f },
                )
                f.committer.commitStroke(page, points, brush)
            }
            val black = ArgbColor(0xFF000000.toInt())
            val brushes = listOf(
                BrushSpec(PenKind.BALLPOINT, black, 3f),
                BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFFC62828.toInt()), 0.8f),
                BrushSpec(PenKind.FOUNTAIN, ArgbColor(0xFF1565C0.toInt()), 5f),
                BrushSpec(PenKind.PENCIL, black, 6f),
                BrushSpec(PenKind.BALLPOINT, black, 3f).copy(line = LinePattern(LineKind.DASHES, 8f, 6f)),
                BrushSpec.DEFAULT_HIGHLIGHTER,
            )
            repeat(90) { line(brushes[it % brushes.size]) }
        }
    }

    private fun both(test: Screen.() -> Unit) {
        for (lowLatency in listOf(false, true)) {
            val screen = Screen(lowLatency)
            try {
                screen.test()
            } catch (e: AssertionError) {
                throw AssertionError("low latency $lowLatency: ${e.message}", e)
            }
        }
    }

    private fun assertSame(expected: Bitmap, actual: Bitmap, what: String) {
        val a = IntArray(WIDE * HIGH); val b = IntArray(WIDE * HIGH)
        expected.getPixels(a, 0, WIDE, 0, 0, WIDE, HIGH)
        actual.getPixels(b, 0, WIDE, 0, 0, WIDE, HIGH)
        var worst = 0; var at = 0; var many = 0
        for (i in a.indices) {
            val off = (0..24 step 8).maxOf { abs((a[i] ushr it and 0xFF) - (b[i] ushr it and 0xFF)) }
            if (off > worst) { worst = off; at = i }
            if (off > ALIKE) many += 1
        }
        // Where a line ends right at the edge of a picture, Skia rounds a pixel or two of it differently.
        assertTrue(worst < 60 && many < 60, "$what: $many pixels differ, by up to $worst at ${at % WIDE}, ${at / WIDE}")
    }

    @Test
    fun aPageFromPicturesLooksAsItDoesFromItsStrokes() = both {
        fill(f.pageIds[0])
        for ((scale, x, y) in listOf(Triple(1f, 0f, 0f), Triple(0.8f, 37f, -20f), Triple(0.45f, 12f, 9f))) {
            f.viewport = Viewport(scale, x, y)
            assertSame(direct(), rest(), "at $scale")
        }
    }

    /** Each frame on the way there, too: made of strokes and pictures together. */
    @Test
    fun aNewStrokeAndAnErasedOneAreRightInEveryFrame() = both {
        fill(f.pageIds[0])
        rest()
        fill(f.pageIds[0], seed = 2)
        assertSame(direct(), draw(), "written")
        assertSame(direct(), rest(), "written, at rest")
        val some = f.cache.strokesInDrawOrder(f.pageIds[0]).filterIndexed { i, _ -> i % 9 == 0 }.map { it.id }
        f.committer.eraseWholeStrokes(f.pageIds[0], some)
        assertSame(direct(), draw(), "erased")
        assertSame(direct(), rest(), "erased, at rest")
    }

    @Test
    fun strokesUnderAnEraserAreShownAsTheyWillBe() = both {
        fill(f.pageIds[0])
        f.viewport = Viewport(1f)
        rest()
        for ((mode, y) in listOf(EraserMode.WHOLE_STROKE to 200f, EraserMode.PARTIAL to 320f)) {
            f.controller.tool = Tool.Eraser(EraserSettings(mode = mode))
            f.send(MotionEvent.ACTION_DOWN, listOf(CanvasInputFixture.Pointer(0, 20f, y)))
            for (x in 40..400 step 20) f.send(MotionEvent.ACTION_MOVE, listOf(CanvasInputFixture.Pointer(0, x.toFloat(), y)))
            assertTrue(f.controller.session.touchedByEraser.isNotEmpty(), "$mode took nothing")
            assertSame(direct(), draw(), "$mode, under way")
            f.send(MotionEvent.ACTION_UP, listOf(CanvasInputFixture.Pointer(0, 400f, y)))
            assertSame(direct(), rest(), "$mode, done")
        }
    }

    @Test
    fun aDraggedSelectionIsNotLeftBehind() = both {
        fill(f.pageIds[0])
        rest()
        f.selection.selectStrokes(f.pageIds[0], f.cache.strokesInDrawOrder(f.pageIds[0]).filterIndexed { i, _ -> i % 5 == 0 }.map { it.id })
        f.selection.beginDrag(SelectionHandle.MOVE, 100f, 100f); f.selection.dragTo(130f, 140f)
        assertSame(direct(), draw(), "dragged")
        assertSame(direct(), rest(), "dragged, at rest")
    }

    @Test
    fun hiddenStrokesAndLiftedTapesAreNotInThePictures() = both {
        val page = f.pageIds[0]
        fill(page)
        val tape = StrokePoints(FloatArray(2) { 60f + it * 200 }, FloatArray(2) { 150f })
        val id = f.committer.commitStroke(page, tape, TapeSettings().brush)!!
        assertSame(direct(), rest(), "covered")
        f.controller.session.tapes.toggle(id)
        assertSame(direct(), rest(), "lifted")
        f.controller.hiddenStrokes = f.cache.strokesInDrawOrder(page).filterIndexed { i, _ -> i % 7 == 0 }.map { it.id }.toSet() + id
        val hidden = rest()
        assertSame(direct(), hidden, "hidden")
        f.controller.session.tapes.toggle(id)
        assertSame(hidden, rest(), "hidden, and lifted or not")
    }

    /** On whichever page: not only on the one that is being written on. */
    @Test
    fun aLiftedTapeIsLiftedOnEveryPage() = both {
        val other = f.pageIds[1]
        val id = f.committer.commitStroke(other, StrokePoints(FloatArray(2) { 60f + it * 200 }, FloatArray(2) { 150f }), TapeSettings().brush)!!
        val at = f.layout.page(other)!!
        f.viewport = Viewport(1f, 0f, -at.toCanvasY(0f))
        assertNotEquals(other, f.handler.activePageId)
        fun middle() = draw().getPixel(at.toCanvasX(160f).toInt(), 150)
        val covered = middle()
        f.controller.session.tapes.toggle(id)
        assertEquals(0xFFFFFFFF.toInt(), middle())
        assertNotEquals(covered, middle())
    }

    @Test
    fun picturesPaintedForAnotherSettingAreNotKept() = both {
        fill(f.pageIds[0])
        rest()
        draw(simplify = false)
        assertEquals(0, pictures.bytes)
    }

    /** Between zooms the pictures are resized, and nothing of the page is missing for it. */
    @Test
    fun aPinchShowsTheWholePageAtEveryStep() = both {
        fill(f.pageIds[0])
        f.viewport = Viewport(0.8f)
        rest()
        fun ink(of: Bitmap) = (0 until HIGH step 2).sumOf { y -> (0 until WIDE step 2).count { x -> of.getPixel(x, y) and 0xFF < 0xA0 } }
        for (scale in listOf(0.7f, 0.5f, 0.3f, 0.9f, 1.1f)) {
            f.viewport = Viewport(scale)
            val expected = ink(direct())
            val shown = ink(draw())
            assertTrue(abs(shown - expected) < expected * 0.35, "$shown dark pixels at $scale, and it should be about $expected")
        }
    }

    /** Off by less than a pixel, and by the same everywhere: no page is drawn between two pixels. */
    @Test
    fun aPagePannedByPartOfAPixelStaysSharp() = both {
        fill(f.pageIds[0])
        f.viewport = Viewport(1f, 10f, 20f)
        val sharp = rest()
        f.viewport = Viewport(1f, 10.3f, 19.8f)
        val panned = draw()
        val page = f.layout.page(f.pageIds[0])!!
        assertEquals(f.pageIds[0], page.id)
        val x = 200; val y = 200
        for (dy in 0 until 100) for (dx in 0 until 100) {
            val a = sharp.getPixel(x + dx, y + dy); val b = panned.getPixel(x + dx, y + dy)
            assertTrue((0..16 step 8).all { abs((a ushr it and 0xFF) - (b ushr it and 0xFF)) <= ALIKE }, "blurred at ${x + dx}, ${y + dy}")
        }
    }

    private companion object {
        const val WIDE = 480
        const val HIGH = 520

        /** Laying one see-through picture on the paper rounds once more than laying on each stroke. */
        const val ALIKE = 3
    }
}
