package com.example.noteapp.ui.compose

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.resolveColors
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
 * The canvas, drawn into a bitmap and looked at.
 *
 * ## Why this exists
 *
 * Until now nothing in this project had ever looked at a pixel. Every rendering claim was an
 * argument - "the geometry is shared, so the two surfaces cannot disagree" - and two of the three
 * faults reported from a device were in the gap between a tested decision and what appeared on the
 * screen. Compose's own test rule does not help: under Robolectric it runs composition and layout
 * and never the draw phase.
 *
 * But the painter is a `DrawScope` extension, and a `DrawScope` can be pointed at an
 * `ImageBitmap` with no Compose and no window at all. With native graphics that is real Skia doing
 * real text rasterisation, on the JVM, offline. So the question "does typed text actually come out
 * of the painter" is answerable here, and it is now answered.
 *
 * ## What it still cannot say
 *
 * Whether the *app* draws - that needs the composition to invalidate the draw node, which is the
 * half `CanvasRepaintTest` covers and the half that broke. And nothing about the front-buffered
 * surface, which draws through `android.graphics` into a hardware buffer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
// Real Skia. In the default mode every glyph measures zero wide and nothing would be drawn - which
// would make this test pass vacuously in its negative form and fail inexplicably in its positive.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextLayerDrawTest {

    private val width = 400
    private val height = 400

    /** Paints the note's first page into a bitmap and returns it. */
    private fun render(f: CanvasInputFixture): ImageBitmap {
        f.syncText()
        val bitmap = ImageBitmap(width, height)
        val viewport = Viewport(scale = 1f)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(bitmap),
            size = Size(width.toFloat(), height.toFloat()),
        ) {
            drawCanvas(
                layout = f.layout,
                viewport = viewport,
                controller = f.controller,
                selection = null,
                activePageId = null,
                colorsOf = { page -> page.background.resolveColors(darkTheme = false) },
                canvasBackground = Color(0xFF808080),
                simplifyDistantInk = true,
                text = f.textBinding?.layerState(
                    caretVisible = false,
                    selectionColor = ArgbColor(0x4400FF00),
                ),
            )
        }
        return bitmap
    }

    /**
     * Marks inside the paper, away from its edges.
     *
     * The page's own border line runs along the top and left at this viewport, so the scan starts
     * a few pixels in - otherwise the border alone would answer "yes, something was drawn".
     */
    private fun inkPixels(bitmap: ImageBitmap): Int {
        val pixels = bitmap.toPixelMap()
        var count = 0
        for (y in 4 until height - 4) {
            for (x in 4 until width - 4) {
                val pixel = pixels[x, y]
                // The paper is white and the ruling on a blank background is nothing, so anything
                // that is not close to white is a mark.
                if (pixel.red < 0.9f || pixel.green < 0.9f || pixel.blue < 0.9f) count += 1
            }
        }
        return count
    }

    @Test
    fun blankPaperDrawsNoMarks() {
        val f = CanvasInputFixture(withText = true)
        assertEquals(0, inkPixels(render(f)), "an untouched page should be bare paper")
    }

    /**
     * Typed text comes out of the painter as marks on the paper.
     *
     * The first thing worth knowing about a text engine that nobody has seen, and the thing the
     * device report could not distinguish from "the text is there but never redrawn".
     */
    @Test
    fun typedTextIsDrawnOnThePaper() {
        val f = CanvasInputFixture(withText = true)
        f.textController!!.enterBody(f.pageIds.first(), 100f, 100f, f.layout)
        f.textController!!.type("Hello")

        val marks = inkPixels(render(f))

        assertTrue(marks > 0, "typed text should have put marks on the paper, found none")
    }

    /** And more text puts down more marks, so what is drawn follows what was typed. */
    @Test
    fun moreTextDrawsMoreMarks() {
        val short = CanvasInputFixture(withText = true)
        short.textController!!.enterBody(short.pageIds.first(), 100f, 100f, short.layout)
        short.textController!!.type("i")

        val long = CanvasInputFixture(withText = true)
        long.textController!!.enterBody(long.pageIds.first(), 100f, 100f, long.layout)
        long.textController!!.type("Hello, this is a whole line of typed text.")

        val few = inkPixels(render(short))
        val many = inkPixels(render(long))

        assertTrue(few > 0, "one letter should still draw something")
        assertTrue(many > few * 3, "a line of text drew $many marks against $few for one letter")
    }

    @Test
    fun inkIsDrawnOnThePaper() {
        val f = CanvasInputFixture(withText = true)
        val before = inkPixels(render(f))
        f.straightDrag(android.view.MotionEvent.TOOL_TYPE_STYLUS, 60f, 60f, 300f, 300f)

        assertTrue(inkPixels(render(f)) > before, "a committed stroke should be visible")
    }

    /**
     * Handwriting goes **over** typed text, not under it.
     *
     * Both renderers drew the text layer last, so a note handwritten across typed text had the
     * handwriting hidden by the glyphs - while the comment above the code said the opposite was
     * intended. That was changed with no way to look at the result; this is the look.
     *
     * Annotating your own typing is most of the reason for having both layers, so the direction
     * matters: the pen is the later thought and wins.
     */
    @Test
    fun handwritingCoversTypedTextRatherThanHidingUnderIt() {
        val f = CanvasInputFixture(withText = true)
        f.textController!!.enterBody(f.pageIds.first(), 100f, 100f, f.layout)
        f.textController!!.type("HHHHHHHHHHHHHHHH")

        val textOnly = render(f).toPixelMap()
        // Where the glyphs actually landed, so the stroke can be aimed through them.
        val glyphRows = (4 until height - 4).filter { y ->
            (4 until width - 4).any { x -> textOnly[x, y].red < 0.5f }
        }
        assertTrue(glyphRows.isNotEmpty(), "no glyphs to draw over")
        val row = glyphRows[glyphRows.size / 2]

        // A fat red pen straight along that row of glyphs.
        f.controller.tool = Tool.Pen(
            BrushSpec(color = ArgbColor(0xFFFF0000.toInt()), sizePoints = 8f, smoothing = 0f),
        )
        f.straightDrag(
            android.view.MotionEvent.TOOL_TYPE_STYLUS,
            fromX = 6f,
            fromY = row.toFloat(),
            toX = (width - 6).toFloat(),
            toY = row.toFloat(),
        )

        val both = render(f).toPixelMap()
        val overlap = (4 until width - 4).filter { x -> textOnly[x, row].red < 0.5f }
        assertTrue(overlap.isNotEmpty(), "the stroke was not aimed through any glyphs")

        val coveredByInk = overlap.count { x ->
            val pixel = both[x, row]
            pixel.red > pixel.green + 0.2f && pixel.red > pixel.blue + 0.2f
        }
        assertTrue(
            coveredByInk > overlap.size / 2,
            "the stroke should cover the glyphs it crosses: $coveredByInk of ${overlap.size}",
        )
    }
}
