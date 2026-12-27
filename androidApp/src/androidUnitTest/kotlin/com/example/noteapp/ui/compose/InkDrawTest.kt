package com.example.noteapp.ui.compose

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import android.view.MotionEvent
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.drawCanvas
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ink, drawn with a pen and then looked at.
 *
 * ## Why this exists
 *
 * "With ballpoint pen if i hold the pen in one place or quickly change direction there are white
 * spots" - reported from a device. The fault was in the silhouette's winding, so it is pinned
 * where it lives, in [com.example.noteapp.core.ink.StrokeOutlineTest]. This is the other end of
 * the same question: a real stylus gesture, through the real input handler, the real smoother and
 * the real path builder, rasterised by real Skia - and then counted, pixel by pixel. A white spot
 * is a thing you can see, so it should be a thing a test can see.
 *
 * What it still cannot see is the front-buffered surface, which draws through `android.graphics`
 * into a hardware buffer that does not exist on the JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
// Real Skia, so a fill is actually rasterised rather than measured as empty.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkDrawTest {

    private val width = 400
    private val height = 400

    /** A fat opaque ballpoint with no stabilisation, so the ink lands where the gesture went. */
    private fun fixture(): CanvasInputFixture = CanvasInputFixture().apply {
        controller.tool = Tool.Pen(
            BrushSpec(
                pen = PenKind.BALLPOINT,
                color = ArgbColor(0xFF000000.toInt()),
                sizePoints = 10f,
                smoothing = 0f,
            ),
        )
    }

    private fun render(f: CanvasInputFixture): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(bitmap),
            size = Size(width.toFloat(), height.toFloat()),
        ) {
            drawCanvas(
                layout = f.layout,
                viewport = Viewport(scale = 1f),
                controller = f.controller,
                selection = null,
                activePageId = null,
                colorsOf = { page -> page.background.resolveColors(darkTheme = false) },
                canvasBackground = Color(0xFF808080),
                simplifyDistantInk = true,
                text = null,
            )
        }
        return bitmap
    }

    private fun isInk(bitmap: ImageBitmap, x: Int, y: Int): Boolean {
        val pixel = bitmap.toPixelMap()[x, y]
        return pixel.red < 0.5f && pixel.green < 0.5f && pixel.blue < 0.5f
    }

    /**
     * Paper pixels with ink on every side of them: a hole in a stroke.
     *
     * Enclosure is the whole test. A rendering is allowed to leave paper showing anywhere outside
     * the mark - that is what paper is - but a pixel with ink above, below, left and right of it
     * within a few pixels is inside the mark, and inside the mark there is no paper.
     */
    private fun holes(bitmap: ImageBitmap, reach: Int = 3): List<Pair<Int, Int>> {
        val pixels = bitmap.toPixelMap()
        fun ink(x: Int, y: Int): Boolean {
            val pixel = pixels[x, y]
            return pixel.red < 0.5f && pixel.green < 0.5f && pixel.blue < 0.5f
        }
        val found = mutableListOf<Pair<Int, Int>>()
        for (y in reach until height - reach) {
            for (x in reach until width - reach) {
                if (ink(x, y)) continue
                val above = (1..reach).any { ink(x, y - it) }
                val below = (1..reach).any { ink(x, y + it) }
                val left = (1..reach).any { ink(x - it, y) }
                val right = (1..reach).any { ink(x + it, y) }
                if (above && below && left && right) found += x to y
            }
        }
        return found
    }

    /**
     * How many pixels tall the ink is in one column: the drawn width, measured rather than
     * calculated.
     */
    private fun thicknessAt(bitmap: ImageBitmap, x: Int): Int =
        (0 until height).count { y -> isInk(bitmap, x, y) }

    /**
     * Asserts there is ink everywhere the nib passed, across the width of the mark as well as
     * along it.
     *
     * The probe stays [offset] pixels either side of the gesture's own path, which is a little
     * under half of the drawn width that [aStraightStrokeIsSolidAndAboutAsWideAsTheNib] measures -
     * so a stroke that narrows sharply at a fold, as this one did at every fold, has paper where
     * the probe looks.
     */
    private fun assertInkAlong(
        bitmap: ImageBitmap,
        path: List<Pair<Float, Float>>,
        offset: Float = 2f,
    ) {
        for (index in 0 until path.size - 1) {
            val (fromX, fromY) = path[index]
            val (toX, toY) = path[index + 1]
            val length = kotlin.math.hypot(toX - fromX, toY - fromY)
            if (length < 1e-3f) continue
            val acrossX = -(toY - fromY) / length
            val acrossY = (toX - fromX) / length
            for (step in 0..4) {
                val t = step / 4f
                val x = fromX + (toX - fromX) * t
                val y = fromY + (toY - fromY) * t
                for (side in listOf(0f, -offset, offset)) {
                    val px = (x + acrossX * side).toInt()
                    val py = (y + acrossY * side).toInt()
                    assertTrue(
                        isInk(bitmap, px, py),
                        "paper at ($px, $py): $side px across the path at sample $index",
                    )
                }
            }
        }
    }

    @Test
    fun aStraightStrokeIsSolidAndAboutAsWideAsTheNib() {
        val f = fixture()
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, 60f, 120f, 320f, 120f)
        val bitmap = render(f)

        // A ten point nib at this pressure draws about nine points wide, and a point is a pixel at
        // this viewport. Measured so that the probes the other tests make - two pixels either side
        // of the path - are known to be well inside the mark rather than assumed to be.
        assertTrue(thicknessAt(bitmap, 190) >= 7, "the mark is ${thicknessAt(bitmap, 190)} px tall")
        assertEquals(emptyList(), holes(bitmap))
    }

    /**
     * A hairpin: out along one line and straight back along another two points below it.
     *
     * The quad at the turn used to be built from an averaged direction that collapses there, so it
     * self-intersected and its second lobe subtracted the first - a white notch at the fold, which
     * is the "quickly change direction" half of the report.
     */
    @Test
    fun aHairpinIsSolidAtTheFold() {
        val f = fixture()
        // The fold is one sample: the next position after the far end is already on the way back,
        // so the pen turns about a hundred and fifty degrees between two samples - which is what a
        // hand does when it changes direction quickly, and what no averaged direction can carry.
        val out = (0..24).map { (60f + it * 10f) to 120f }
        val back = (1..24).map { (300f - it * 10f) to 126f }
        val path = out + back
        f.drag(MotionEvent.TOOL_TYPE_STYLUS, path)
        val bitmap = render(f)

        assertInkAlong(bitmap, path)
        assertEquals(emptyList(), holes(bitmap), "paper shows inside the hairpin")
    }

    /**
     * A pen held in one place, jittering as a real one does: the other half of the report.
     *
     * The capture layer keeps sampling a stationary pen so a change in pressure is recorded, so
     * what arrives is a cluster of samples a fraction of a point apart in no particular direction.
     */
    @Test
    fun aPenHeldStillDrawsASolidDot() {
        val f = fixture()
        val jitter = listOf(
            0f to 0f, 0.08f to -0.05f, -0.06f to 0.07f, 0.11f to 0.02f,
            -0.03f to -0.09f, 0.05f to 0.1f, -0.1f to -0.02f, 0.02f to 0.06f,
        )
        f.drag(MotionEvent.TOOL_TYPE_STYLUS, jitter.map { (200f + it.first) to (200f + it.second) })
        val bitmap = render(f)

        // The nib is about nine points across at this pressure, so the middle of the dot is ink
        // in every direction from its centre.
        for (offset in listOf(-3, 0, 3)) {
            assertTrue(isInk(bitmap, 200 + offset, 200), "the dot is hollow at x offset $offset")
            assertTrue(isInk(bitmap, 200, 200 + offset), "the dot is hollow at y offset $offset")
        }
        assertEquals(emptyList(), holes(bitmap), "paper shows inside the dot")
    }

    /**
     * Zigzag writing: the shape a reported "white spots" gesture actually has.
     *
     * Every one of these folds is a turn the averaged offset could not represent, and this is the
     * cheapest way to ask the whole stack about all of them at once.
     */
    @Test
    fun aZigzagHasNoHolesAtAnyOfItsFolds() {
        val f = fixture()
        val path = mutableListOf<Pair<Float, Float>>()
        for (fold in 0 until 6) {
            val x = 80f + fold * 40f
            val top = if (fold % 2 == 0) 100f else 260f
            val bottom = if (fold % 2 == 0) 260f else 100f
            for (step in 0..16) {
                val t = step / 16f
                path += (x + t * 40f) to (top + (bottom - top) * t)
            }
        }
        f.drag(MotionEvent.TOOL_TYPE_STYLUS, path)
        val bitmap = render(f)

        assertInkAlong(bitmap, path)
        assertEquals(emptyList(), holes(bitmap), "paper shows inside the zigzag")
    }

    /**
     * Reported from the tablet: what was done to a selection was not seen until the note was opened
     * again. The built outline of a stroke was kept for as long as its samples were the same ones,
     * and neither a move nor a thicker pen changes those.
     */
    @Test
    fun inkThatWasMovedResizedOrThickenedIsDrawnAsItIsNow() {
        val f = fixture()
        f.straightDrag(MotionEvent.TOOL_TYPE_STYLUS, 100f, 100f, 200f, 100f)
        val page = f.pageIds.first()
        val stroke = f.note.state.strokesOn(page).single()
        assertTrue(isInk(render(f), 150, 100))

        f.committer.transformStrokes(page, listOf(stroke), StrokeTransform.translate(0f, 80f))
        assertTrue(isInk(render(f), 150, 180), "moved ink is not where it was put")
        assertTrue(!isInk(render(f), 150, 100), "moved ink is still where it was")

        assertTrue(!isInk(render(f), 150, 192))
        f.committer.restyleStrokes(page, listOf(stroke), "Thicker") { it.copy(sizePoints = 40f) }
        assertTrue(isInk(render(f), 150, 192), "a thicker pen changed nothing")

        f.note.document.undo()
        f.note.document.undo()
        assertTrue(isInk(render(f), 150, 100), "undo did not put it back")
    }
}
