package com.example.noteapp.ui.note.pdf

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A PDF page, from the document model to pixels on the canvas the editor draws with. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfCanvasIntegrationTest {

    private class Flat(val colour: Int) : PdfPageSource {
        override val pageCount = 1
        override fun size(index: Int) = 595f to 842f
        override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap =
            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
        override fun close() {}
    }

    private val colourOfPdf = Color.rgb(200, 40, 40)

    private fun fixture() = CanvasInputFixture(pageCount = 1, withText = true, openPdf = { Flat(colourOfPdf) })

    private fun CanvasInputFixture.withPdfPage(): com.example.noteapp.core.common.ObjectId {
        val asset = note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
        val page = note.document.addPdfPages(asset, listOf(pdfPageSize(595f, 842f))).single()
        rebuildLayout()
        syncText()
        return page
    }

    private fun layerState(f: CanvasInputFixture) =
        f.textBinding!!.layerState(false, ArgbColor.BLACK)

    @Test
    fun aNoteWithNothingToDrawBeneathTheInkHasNoLayerAtAll() {
        assertNull(layerState(fixture()), "a plain sketchbook should not pay for any of this")
    }

    @Test
    fun aPdfPageMakesTheLayerStateCarryThePdfLayer() {
        val f = fixture()
        f.withPdfPage()

        val layer = assertNotNull(layerState(f))
        assertNotNull(layer.pdf)
    }

    @Test
    fun thePdfIsDrawnOnThePageAtItsSizeAndUnderTheText() {
        val f = fixture()
        val pdfPage = f.withPdfPage()
        f.note.document.addTextBox(pdfPage, RectPt(50f, 50f, 250f, 100f))
        f.syncText()
        val layer = layerState(f)!!

        fun paint(): Bitmap {
            val image = ImageBitmap(600, 850)
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(600f, 850f)) {
                drawPdfLayer(layer.pdf!!, pdfPage, 595f, 842f, Viewport(scale = 1f), RectPt(0f, 0f, 600f, 850f))
            }
            return image.asAndroidBitmap()
        }
        paint() // first draw requests the render
        val out = paint()

        assertEquals(colourOfPdf, out.getPixel(300, 600), "the PDF page was not drawn")
        assertEquals(colourOfPdf, out.getPixel(5, 5), "the PDF should reach the page's corner")
        assertEquals(0, out.getPixel(597, 845), "the PDF should stop at the page's edge")
        assertEquals(595f, f.note.state.pageSize(pdfPage).widthPoints, "the page should be the PDF's size")
    }

    @Test
    fun aPdfPageHoldsInkLikeAnyOther() {
        val f = fixture()
        val page = f.withPdfPage()
        assertTrue(f.note.state.pages().contains(page))
        assertEquals(0, f.strokeCountOn(page))
    }
}
