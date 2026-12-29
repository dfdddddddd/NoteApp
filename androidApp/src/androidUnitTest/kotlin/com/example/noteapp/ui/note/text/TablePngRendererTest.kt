package com.example.noteapp.ui.note.text

import android.view.MotionEvent
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.tools.Tool
import kotlin.test.assertNull
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Exporting a table as a picture, by decoding the PNG that comes out and looking at it.
 *
 * The export is only worth having if the file is a real image with the table in it, and both
 * halves of that are checkable here: `android.graphics.BitmapFactory` decodes the bytes, and with
 * native graphics the pixels are real Skia output rather than a stub's zeros.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TablePngRendererTest {

    private fun fixtureWithTable(
        rows: Int = 2,
        columns: Int = 2,
        text: String = "Hello",
    ): Pair<CanvasInputFixture, ObjectId> {
        val f = CanvasInputFixture(withText = true)
        val table = f.note.document.addTable(
            page = f.pageIds.first(),
            bounds = RectPt(40f, 40f, 40f + 100f * columns, 40f + 30f * rows),
            spec = TableSpec.of(rows, columns).copy(
                columnWidthsPoints = List(columns) { 100f },
            ),
        )
        val cell = f.note.state.cellAt(table, 0, 0)!!
        f.note.document.setParagraph(
            f.note.state.paragraphIdsOf(cell).first(),
            RichParagraph(text),
        )
        f.syncText()
        return f to table
    }

    private fun decode(bytes: ByteArray): android.graphics.Bitmap =
        assertNotNull(
            android.graphics.BitmapFactory.decodeStream(ByteArrayInputStream(bytes)),
            "the bytes did not decode as an image",
        )

    private fun png(
        rows: Int = 2,
        columns: Int = 2,
        text: String = "Hello",
        scale: Float = TablePngRenderer.DEFAULT_SCALE,
    ): android.graphics.Bitmap {
        val (f, table) = fixtureWithTable(rows, columns, text)
        val placed = assertNotNull(f.textController!!.placedTable(table))
        return decode(
            TablePngRenderer.encode(placed, f.textController!!.metrics, scale = scale),
        )
    }

    @Test
    fun theBytesAreAPngOfTheTablePlusItsMargins() {
        val bitmap = png()

        // Two 100-point columns and two 30-point rows, at three pixels to the point, with an
        // eight-point margin on each side.
        val expectedWidth = ((200f + TablePngRenderer.MARGIN_POINTS * 2f) * 3f).toInt()
        assertEquals(expectedWidth, bitmap.width)
        assertTrue(bitmap.height > 0)
    }

    @Test
    fun thePictureHasTheTableDrawnInIt() {
        val bitmap = png()

        // The border lines and the text are dark; the paper is white. A picture with no dark
        // pixels at all is an empty rectangle, which is what a broken export produces.
        var dark = 0
        for (x in 0 until bitmap.width step 3) {
            for (y in 0 until bitmap.height step 3) {
                val pixel = bitmap.getPixel(x, y)
                val luminance = ((pixel shr 16 and 0xFF) + (pixel shr 8 and 0xFF) + (pixel and 0xFF)) / 3
                if (luminance < 160) dark += 1
            }
        }

        assertTrue(dark > 20, "the picture looks empty: only $dark dark samples")
    }

    /** The paper is painted: a transparent PNG of black text is invisible wherever it is pasted. */
    @Test
    fun theBackgroundIsOpaque() {
        val bitmap = png()

        assertEquals(255, bitmap.getPixel(1, 1) ushr 24, "the corner pixel is transparent")
    }

    @Test
    fun aBiggerTableMakesABiggerPicture() {
        val small = png(rows = 2, columns = 2)
        val large = png(rows = 6, columns = 4)

        assertTrue(large.width > small.width)
        assertTrue(large.height > small.height)
    }

    /**
     * A table far larger than any screen is exported softer rather than refused.
     *
     * A thousand-row table at three pixels to the point is an allocation big enough to take the
     * app down, and "could not export" is a worse answer than a slightly soft picture.
     */
    @Test
    fun anEnormousTableIsScaledDownRatherThanRefused() {
        val (f, table) = fixtureWithTable(rows = 60, columns = 12)
        val placed = assertNotNull(f.textController!!.placedTable(table))

        val bitmap = decode(TablePngRenderer.encode(placed, f.textController!!.metrics))

        assertTrue(bitmap.width <= TablePngRenderer.MAX_PIXELS, "too wide: ${bitmap.width}")
        assertTrue(bitmap.height <= TablePngRenderer.MAX_PIXELS, "too tall: ${bitmap.height}")
    }

    @Test
    fun aSingleCellTableStillExports() {
        val bitmap = png(rows = 1, columns = 1, text = "x")

        assertTrue(bitmap.width > 0 && bitmap.height > 0)
    }

    // ------------------------------------------------------------------ typed text

    private fun darkPixels(bitmap: android.graphics.Bitmap): Int {
        var dark = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val p = bitmap.getPixel(x, y)
                if (((p shr 16 and 0xFF) + (p shr 8 and 0xFF) + (p and 0xFF)) / 3 < 110) dark += 1
            }
        }
        return dark
    }

    /**
     * The keyboard text is in the picture - measured, not assumed.
     *
     * The first version of this suite only checked that *something* dark was there, which a
     * mid-grey border can fail to be and a border alone can satisfy. This compares the same table
     * with and without text in a cell, so it is the text that is being counted.
     */
    @Test
    fun theTypedTextIsDrawnInThePicture() {
        val withText = darkPixels(png(text = "Hello world"))
        val without = darkPixels(png(text = ""))

        val added = withText - without
        assertTrue(added > 200, "the text added only $added dark pixels")
    }

    // ------------------------------------------------------------------ the drawings

    /** Opaque, near-black pixels. [darkPixels] counts transparent ones, whose RGB is 0. */
    private fun blackPixels(bitmap: android.graphics.Bitmap): Int {
        var count = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val p = bitmap.getPixel(x, y)
                if (p ushr 24 > 200 &&
                    (p shr 16 and 0xFF) < 90 && (p shr 8 and 0xFF) < 90 && (p and 0xFF) < 90
                ) {
                    count += 1
                }
            }
        }
        return count
    }

    private val red = ArgbColor.of(0xFF, 0xFF, 0x00, 0x00)

    private fun redPixels(bitmap: android.graphics.Bitmap): Int {
        var count = 0
        for (x in 0 until bitmap.width) {
            for (y in 0 until bitmap.height) {
                val p = bitmap.getPixel(x, y)
                val a = p ushr 24
                val r = p shr 16 and 0xFF
                val g = p shr 8 and 0xFF
                val b = p and 0xFF
                if (a > 200 && r > 200 && g < 80 && b < 80) {
                    count += 1
                }
            }
        }
        return count
    }

    /** Draws one red stroke between two page points, with the pen, through the real handler. */
    private fun CanvasInputFixture.drawRed(fromX: Float, fromY: Float, toX: Float, toY: Float) {
        controller.tool = Tool.Pen(BrushSpec.of(PenKind.BALLPOINT, red))
        controller.stylusSeen = true
        val from = screenOf(fromX, fromY)
        val to = screenOf(toX, toY)
        straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
    }

    private fun CanvasInputFixture.strokes() =
        controller.cache.strokesInDrawOrder(pageIds.first())

    private fun render(
        f: CanvasInputFixture,
        table: ObjectId,
        withInk: Boolean = true,
    ): android.graphics.Bitmap {
        val placed = assertNotNull(f.textController!!.placedTable(table))
        val bytes = TablePngRenderer.encode(
            placed,
            f.textController!!.metrics,
            strokes = if (withInk) f.strokes() else emptyList(),
        )
        return decode(bytes)
    }

    /**
     * The report: an exported table should hold the typed text and the handwriting on it.
     *
     * Handwriting drawn across the table is in the picture, in its own colour, alongside the text.
     */
    @Test
    fun aPenStrokeAcrossTheTableIsInThePicture() {
        val (f, table) = fixtureWithTable()
        f.drawRed(50f, 50f, 230f, 90f)

        assertEquals(1, f.totalStrokes)
        assertTrue(redPixels(render(f, table)) > 100, "the drawing is missing from the picture")
    }

    @Test
    fun theTypedTextAndTheDrawingAreBothThere() {
        val (f, table) = fixtureWithTable(text = "Hello world")
        f.drawRed(50f, 90f, 230f, 90f)

        val bitmap = render(f, table)

        assertTrue(redPixels(bitmap) > 100, "the drawing is missing")
        assertTrue(darkPixels(bitmap) > 200, "the typed text is missing")
    }

    @Test
    fun withoutAnyDrawingThereIsNoInk() {
        val (f, table) = fixtureWithTable()

        assertEquals(0, redPixels(render(f, table)))
    }

    /** Ink is only pulled in when it touches the table; the rest of the page is not the table. */
    @Test
    fun aStrokeFarFromTheTableIsNotPulledIn() {
        val (f, table) = fixtureWithTable()
        f.drawRed(400f, 500f, 520f, 560f)

        assertEquals(1, f.totalStrokes)
        assertEquals(0, redPixels(render(f, table)), "a stroke nowhere near the table was drawn")
    }

    /** A stroke that crosses the table's edge is cut at the picture's edge, not drawn beyond it. */
    @Test
    fun aStrokeThatLeavesTheTableIsClippedToThePicture() {
        val (f, table) = fixtureWithTable()
        f.drawRed(100f, 60f, 520f, 60f)

        val bitmap = render(f, table)

        assertTrue(redPixels(bitmap) > 50, "the part over the table is missing")
        // Never wider than the picture: it is a bitmap, so this is its width and not the stroke's.
        assertTrue(bitmap.width < 700, "the picture grew to hold the stroke: ${bitmap.width}")
    }

    /**
     * Handwriting is over the typed text, as it is on screen.
     *
     * Ink beneath the glyphs would be hidden by them, and annotating your own typing is the point
     * of having both. The stroke is drawn straight through the first cell's text, so where they
     * overlap the pixel is red, not black.
     */
    @Test
    fun theInkIsDrawnOverTheText() {
        val (f, table) = fixtureWithTable(text = "HHHHHHHH")
        f.drawRed(40f, 55f, 140f, 55f)
        val bitmap = render(f, table)

        // A black pixel under a red stroke would mean the glyphs were painted last.
        var blackInsideTheStroke = 0
        var red = 0
        val scale = TablePngRenderer.DEFAULT_SCALE
        val y = ((55f - 40f + TablePngRenderer.MARGIN_POINTS) * scale).toInt()
        for (x in ((TablePngRenderer.MARGIN_POINTS + 8f) * scale).toInt()
            until ((TablePngRenderer.MARGIN_POINTS + 90f) * scale).toInt()) {
            val p = bitmap.getPixel(x, y)
            val isRed = (p shr 16 and 0xFF) > 200 && (p shr 8 and 0xFF) < 80
            val isBlack = (p shr 16 and 0xFF) < 60 && (p shr 8 and 0xFF) < 60 && (p and 0xFF) < 60
            if (isRed) red += 1
            if (isBlack) blackInsideTheStroke += 1
        }
        assertTrue(red > 20, "the stroke is not on that row: $red red pixels")
        assertEquals(0, blackInsideTheStroke, "glyphs were drawn over the ink")
    }

    // ------------------------------------------------------------- ink only, for a sheet

    @Test
    fun inkOnlyIsNullWhenThereIsNoInkOverTheTable() {
        val (f, table) = fixtureWithTable()
        val placed = assertNotNull(f.textController!!.placedTable(table))

        assertNull(TablePngRenderer.inkOnly(placed, f.strokes()))

        f.drawRed(400f, 500f, 520f, 560f)
        assertNull(TablePngRenderer.inkOnly(placed, f.strokes()), "a far stroke counted")
    }

    @Test
    fun inkOnlyIsTransparentExactlyTheTablesSizeAndHasTheInk() {
        val (f, table) = fixtureWithTable(text = "Hello")
        f.drawRed(50f, 50f, 230f, 90f)
        val placed = assertNotNull(f.textController!!.placedTable(table))

        val bitmap = decode(assertNotNull(TablePngRenderer.inkOnly(placed, f.strokes())))

        val scale = TablePngRenderer.DEFAULT_SCALE
        assertEquals((placed.bounds.width * scale).toInt(), bitmap.width, "not the table's width")
        val corner = bitmap.getPixel(2, bitmap.height - 3)
        assertEquals(0, corner ushr 24, "the background is not clear")
        assertTrue(redPixels(bitmap) > 100, "the ink is missing")
        assertEquals(0, blackPixels(bitmap), "the table's own text or border was repeated")
    }
}

