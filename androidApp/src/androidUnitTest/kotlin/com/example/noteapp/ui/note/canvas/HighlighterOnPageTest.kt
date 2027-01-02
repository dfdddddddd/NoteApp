package com.example.noteapp.ui.note.canvas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.setSpec
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.addPlacedPdfPages
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.export.ExportLayers
import com.example.noteapp.export.PageSheetRenderer
import com.example.noteapp.core.ink.InkSample
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.tools.PointerIntent
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.ui.note.pdf.PdfPageSource
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A highlighter on what is not written by hand: it looks as if it lay under the letters of a PDF or a picture, on both of
 * the canvas's surfaces, and finds how high they are.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HighlighterOnPageTest {
    private val yellow = BrushSpec.DEFAULT_HIGHLIGHTER

    /** Three lines of text on a sheet of A4, in letters of [SMALL], [BIG] and [SMALL] points. */
    private fun sheet(width: Int, height: Int, paper: Int = Color.WHITE, letters: Int = Color.BLACK): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(paper) }
        val canvas = Canvas(bitmap).apply { scale(width / 595f, height / 842f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = letters }
        for ((base, size) in listOf(FIRST to SMALL, SECOND to BIG, THIRD to SMALL)) {
            paint.textSize = size
            canvas.drawText("The quick brown fox jumps over the lazy dog, and goes on and on".take((520 / size * 1.9f).toInt()), 50f, base, paint)
        }
        // A black bar, to look at the colour of.
        canvas.drawRect(100f, 300f, 200f, 320f, paint)
        return bitmap
    }

    private inner class Sheet : PdfPageSource {
        override val pageCount = 1
        override fun size(index: Int) = 595f to 842f
        override fun render(index: Int, widthPx: Int, heightPx: Int) = sheet(widthPx, heightPx)
        override fun close() {}
    }

    private fun CanvasInputFixture.draw(lowLatency: Boolean, dark: Boolean = false): Bitmap {
        viewWidth = 595f; viewHeight = 842f
        rebuildLayout()
        syncText()
        val state = assertNotNull(textBinding).layerState(caretVisible = false, selectionColor = ArgbColor.BLACK)
        val bitmap = Bitmap.createBitmap(595, 842, Bitmap.Config.ARGB_8888)
        val gray = androidx.compose.ui.graphics.Color.Gray
        if (lowLatency) {
            val renderer = LowLatencyCanvasRenderer(controller, selection).apply {
                activePageOf = { pageIds.last() }
                viewportOf = { viewport }
            }
            renderer.update(layout, ruler, gray, gray, true, { it.background.resolveColors(darkTheme = dark) }, state)
            renderer.drawPage(Canvas(bitmap), 595, 842)
        } else {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap()), Size(595f, 842f)) {
                drawCanvas(
                    layout, viewport, controller, selection, pageIds.last(), colorsOf = { it.background.resolveColors(darkTheme = dark) },
                    canvasBackground = gray, simplifyDistantInk = true, text = state,
                )
            }
        }
        return bitmap
    }

    private fun Bitmap.at(x: Int, y: Int): List<Int> = getPixel(x, y).let { listOf(Color.red(it), Color.green(it), Color.blue(it)) }

    private fun assertYellowish(colour: List<Int>, what: String) =
        assertTrue(colour[0] > 240 && colour[1] > 235 && colour[2] < 210, "$what is $colour")

    /** [f] with one page placed or as a picture at the top of the first page, as big as the screen. */
    private fun withPdf(): Pair<CanvasInputFixture, ObjectId> {
        val f = CanvasInputFixture(pageCount = 1, withText = true, openPdf = { Sheet() })
        val page = f.pageIds.first()
        val asset = f.note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
        f.note.document.addPlacedPdfPages(page, asset, listOf(Transform(0f, 0f, 595f, 842f)))
        return f to page
    }

    private fun withPicture(paper: Int, letters: Int, degrees: Float = 0f): Pair<CanvasInputFixture, ObjectId> {
        val f = CanvasInputFixture(pageCount = 1, withText = true)
        val page = f.pageIds.first()
        val png = ByteArrayOutputStream().also { sheet(1190, 1684, paper, letters).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val picture = f.note.document.addImage(page, f.note.writeAsset(png, "png"), RectPt(0f, 0f, 595f, 842f))
        if (degrees != 0f) f.note.document.edit("turn") { setSpec(picture, Fields.TRANSFORM, Transform(0f, 0f, 595f, 842f, degrees)) }
        return f to page
    }

    private fun CanvasInputFixture.mark(page: ObjectId, y: Float, brush: BrushSpec = yellow) =
        committer.commitStroke(page, StrokePoints(FloatArray(20) { 60f + it * 12f }, FloatArray(20) { y }), brush)

    private fun onBoth(test: (Boolean) -> Unit) = listOf(false, true).forEach(test)

    @Test
    fun theLettersOfAPdfStayBlackUnderTheHighlighter() = onBoth { lowLatency ->
        val (f, page) = withPdf()
        f.mark(page, 310f)
        f.draw(lowLatency)
        val drawn = f.draw(lowLatency)
        assertTrue(drawn.at(150, 310).all { it < 8 }, "low latency $lowLatency: black became ${drawn.at(150, 310)}")
        assertYellowish(drawn.at(80, 310), "low latency $lowLatency: the paper")
    }

    @Test
    fun soDoThoseOfAPicture() = onBoth { lowLatency ->
        val (f, page) = withPicture(Color.WHITE, Color.BLACK)
        f.mark(page, 310f)
        f.draw(lowLatency)
        val drawn = f.draw(lowLatency)
        assertTrue(drawn.at(150, 310).all { it < 8 }, "low latency $lowLatency: ${drawn.at(150, 310)}")
        assertYellowish(drawn.at(80, 310), "low latency $lowLatency: the paper")
    }

    @Test
    fun whiteLettersInADarkPictureStayWhite() = onBoth { lowLatency ->
        val (f, page) = withPicture(Color.rgb(20, 20, 20), Color.WHITE)
        f.mark(page, 310f)
        f.draw(lowLatency)
        val drawn = f.draw(lowLatency)
        assertTrue(drawn.at(150, 310).all { it > 247 }, "low latency $lowLatency: ${drawn.at(150, 310)}")
        val (red, _, blue) = drawn.at(80, 310)
        assertTrue(red > 80 && red > blue + 30, "low latency $lowLatency: it is not seen on the dark: $red, $blue")
    }

    @Test
    fun aWhitePdfOnDarkPaperIsHighlightedToo() = onBoth { lowLatency ->
        val (f, page) = withPdf()
        f.mark(page, 310f)
        f.draw(lowLatency, dark = true)
        val drawn = f.draw(lowLatency, dark = true)
        assertTrue(drawn.at(150, 310).all { it < 8 }, "low latency $lowLatency: ${drawn.at(150, 310)}")
        assertYellowish(drawn.at(80, 310), "low latency $lowLatency: the paper")
    }

    @Test
    fun inkStaysOverTheHighlighter() = onBoth { lowLatency ->
        val (f, page) = withPdf()
        f.mark(page, 400f, BrushSpec.of(PenKind.BALLPOINT, ArgbColor.of(0xFF, 0xFF, 0, 0)).copy(sizePoints = 6f))
        f.mark(page, 400f)
        f.draw(lowLatency)
        assertEquals(listOf(255, 0, 0), f.draw(lowLatency).at(150, 400))
    }

    /** Draws with the highlighter that is as thick as the text, along [y]. */
    private fun CanvasInputFixture.sweep(page: ObjectId, y: Float, x0: Float = 60f, x1: Float = 280f, y1: Float = y): LoadedStroke {
        val brush = yellow.copy(fitsText = true, straight = true)
        controller.tool = Tool.Pen(brush)
        // Seen once, as it is before a pen comes down.
        draw(false); draw(false)
        controller.session.begin(page, PointerIntent.Draw(brush), InkSample(x0, y, timeMillis = 1))
        for (i in 1..20) controller.session.extend(InkSample(x0 + (x1 - x0) * i / 20, y + (y1 - y) * i / 20, timeMillis = 1L + 8 * i))
        return cache.get(page, assertNotNull(controller.session.end()))!!
    }

    private fun assertFits(stroke: LoadedStroke, base: Float, size: Float, what: String) {
        val thick = stroke.storedBrush.sizePoints
        assertTrue(thick in size * 0.8f..size * 1.35f, "$what: $thick thick for letters of $size")
        val y = stroke.points.y.average().toFloat()
        assertTrue(y - thick / 2 <= base - size * 0.66f && y + thick / 2 >= base + size * 0.1f, "$what: from ${y - thick / 2} to ${y + thick / 2} for letters on $base")
    }

    @Test
    fun itIsAsThickAsTheTextOfAPdf() {
        for ((base, size) in listOf(FIRST to SMALL, SECOND to BIG, THIRD to SMALL)) {
            val (f, page) = withPdf()
            assertFits(f.sweep(page, base - 2f), base, size, "a PDF")
        }
    }

    @Test
    fun aPageThatIsAPdfPageIsReadToo() {
        val f = CanvasInputFixture(pageCount = 1, withText = true, openPdf = { Sheet() })
        val asset = f.note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
        val page = f.note.document.addPdfPages(asset, listOf(pdfPageSize(595f, 842f))).first()
        f.rebuildLayout()
        f.viewport = f.viewport.copy(offsetYPx = -f.layout.page(page)!!.originY)
        assertFits(f.sweep(page, SECOND - 4f), SECOND, BIG, "a PDF page")
    }

    @Test
    fun itIsAsThickAsTheTextInAPicture() {
        for ((paper, letters) in listOf(Color.WHITE to Color.BLACK, Color.rgb(20, 20, 20) to Color.WHITE)) {
            val (f, page) = withPicture(paper, letters)
            assertFits(f.sweep(page, SECOND - 4f), SECOND, BIG, "a picture")
            assertFits(f.sweep(page, THIRD - 2f), THIRD, SMALL, "a picture")
        }
    }

    @Test
    fun aPhotographOfAPageThatIsAskewIsFollowed() {
        val (f, page) = withPicture(Color.WHITE, Color.BLACK, degrees = 4f)
        // The same turn about the middle of the page.
        val turn = Math.toRadians(4.0)
        fun at(x: Float, y: Float): Pair<Float, Float> {
            val dx = x - 297.5; val dy = y - 421.0
            return (297.5 + dx * Math.cos(turn) - dy * Math.sin(turn)).toFloat() to (421.0 + dx * Math.sin(turn) + dy * Math.cos(turn)).toFloat()
        }
        val (x0, y0) = at(60f, SECOND - 4f)
        val (x1, _) = at(280f, SECOND - 4f)
        // Drawn level; the line is not.
        val stroke = f.sweep(page, (y0 + at(280f, SECOND - 4f).second) / 2, x0, x1)
        val slope = (stroke.points.y[1] - stroke.points.y[0]) / (stroke.points.x[1] - stroke.points.x[0])
        assertEquals(Math.tan(turn).toFloat(), slope, 0.005f)
        assertTrue(stroke.storedBrush.sizePoints in BIG * 0.8f..BIG * 1.35f)
    }

    @Test
    fun itIsAsThickAsHandwriting() {
        val (f, page) = withPdf()
        for (i in 0 until 20) f.committer.commitStroke(
            page, StrokePoints(floatArrayOf(60f + i * 12, 64f + i * 12, 68f + i * 12), floatArrayOf(500f, 530f, 500f)), BrushSpec.DEFAULT_BALLPOINT,
        )
        val stroke = f.sweep(page, 512f)
        // The letters reach from 500 to 530, and it leaves the usual room below them and around.
        assertEquals(516.5f, stroke.points.y[0], 2.5f)
        assertEquals(38f, stroke.storedBrush.sizePoints, 5f)
    }

    @Test
    fun itIsAsThickAsTypedText() {
        for ((size, bold) in listOf(11f to false, 30f to true)) {
            val f = CanvasInputFixture(pageCount = 1, withText = true)
            val page = f.pageIds.first()
            val words = RichParagraph("Constant acceleration", listOf(StyleRun(0, 21, CharacterStyle(sizePoints = size, bold = bold))))
            f.note.document.addTextBox(page, RectPt(50f, 200f, 500f, 300f), initial = words)
            f.syncText()
            val frame = f.textController!!.frames.framesOn(page).first { it.layout.lines.any { line -> !line.isEmpty } }
            val base = frame.textOriginY + frame.layout.lines.first().baselinePoints
            assertFits(f.sweep(page, base - size / 3, x1 = 120f), base, size, "typed text")
        }
    }

    @Test
    fun anExportAndAPreviewShowTheLettersBlackToo() {
        val (f, page) = withPicture(Color.WHITE, Color.BLACK)
        f.mark(page, 310f)
        f.draw(false)
        val exporter = PageSheetRenderer({ f.note.state }, f.cache) { f.textController }
        fun exported() = exporter.bitmap(f.layout, ExportSheet(page, 0, 0, 1, RectPt(0f, 0f, 595f, 842f)), 595, 842, ExportLayers.EVERYTHING)
        val placed = f.layout.pages.first()
        fun small() = PageThumbnailRenderer({ f.note.state }, f.cache) { f.textController }
            .thumbnail(placed, 595, placed.background.resolveColors(darkTheme = false))!!.bitmap.asAndroidBitmap()
        for ((name, picture) in listOf("export" to exported(), "preview" to small())) {
            assertTrue(picture.at(150, 310).all { it < 8 }, "$name: ${picture.at(150, 310)}")
            assertYellowish(picture.at(80, 310), name)
        }
    }

    @Test
    fun onEmptyPaperItIsAsThickAsItWasSet() {
        val (f, page) = withPdf()
        assertEquals(yellow.sizePoints, f.sweep(page, 700f).storedBrush.sizePoints)
    }

    private companion object {
        const val FIRST = 100f
        const val SECOND = 150f
        const val THIRD = 200f
        const val SMALL = 11f
        const val BIG = 28f
    }
}
