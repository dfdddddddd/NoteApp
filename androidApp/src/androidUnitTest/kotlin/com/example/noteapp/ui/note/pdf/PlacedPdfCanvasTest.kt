package com.example.noteapp.ui.note.pdf

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addPlacedPdfPages
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.bringForward
import com.example.noteapp.core.doc.placedPdfsOn
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.LowLatencyCanvasRenderer
import com.example.noteapp.ui.note.canvas.drawCanvas
import com.example.noteapp.ui.note.text.drawTextLayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** PDF pages placed as objects - what an endless note or a canvas gets - through the editor's code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlacedPdfCanvasTest {
    private val pdfColour = Color.rgb(30, 160, 60)

    private class Flat(val colour: Int) : PdfPageSource {
        override val pageCount = 2
        override fun size(index: Int) = 595f to 842f
        override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap =
            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
        override fun close() {}
    }

    private fun fixture(): Pair<CanvasInputFixture, ObjectId> {
        val f = CanvasInputFixture(pageCount = 1, withText = true, openPdf = { Flat(pdfColour) })
        val page = f.pageIds.first()
        val asset = f.note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
        val id = f.note.document.addPlacedPdfPages(page, asset, listOf(Transform(50f, 50f, 200f, 280f))).single()
        f.syncText()
        return f to id
    }

    private fun render(f: CanvasInputFixture): Bitmap {
        f.syncText()
        val controller = f.textController!!
        val page = f.layout.pages.first()
        val image = ImageBitmap(400, 400)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(400f, 400f)) {
            drawTextLayer(
                page = page, pageViewport = Viewport(scale = 1f), visiblePage = RectPt(0f, 0f, 400f, 400f),
                cache = controller.frames, metrics = controller.metrics, activeFrame = null,
                selection = null, composing = null, caretVisible = false,
                selectionColor = ArgbColor.BLACK, boxOutlineColor = ArgbColor.BLACK,
                images = controller.images, floatingOrder = controller.floatingOrder(page.id), pdf = controller.pdf,
            )
        }
        return image.asAndroidBitmap()
    }

    /** More sharp pages in view than fit in memory: they used to push each other out for ever. */
    @Test
    fun manyPagesInViewSettleOnBothDrawingSurfaces() {
        for (lowLatency in listOf(false, true)) {
            var renders = 0
            val f = CanvasInputFixture(pageCount = 1, withText = true, openPdf = {
                object : PdfPageSource by Flat(pdfColour) {
                    override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap {
                        renders += 1
                        return Flat(pdfColour).render(index, widthPx, heightPx)
                    }
                }
            })
            val asset = f.note.writeAsset("%PDF-1.7 x".encodeToByteArray(), "pdf")
            f.note.document.addPlacedPdfPages(f.pageIds.first(), asset, List(8) { Transform(it * 5f, 0f, 200f, 280f) })
            f.syncText()
            val zoomedIn = Viewport(scale = 6f)
            val text = f.textBinding!!.layerState(false, ArgbColor.BLACK)
            val colours = { page: com.example.noteapp.core.canvas.PlacedPage -> page.background.resolveColors(darkTheme = false) }
            val renderer = LowLatencyCanvasRenderer(f.controller, f.selection).apply {
                viewportOf = { zoomedIn }
                update(f.layout, f.ruler, ComposeColor.Blue, ComposeColor.Gray, false, colours, text)
            }
            fun draw(): Bitmap {
                val image = ImageBitmap(300, 300)
                if (lowLatency) {
                    renderer.drawPage(android.graphics.Canvas(image.asAndroidBitmap()), 300, 300)
                } else {
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(300f, 300f)) {
                        drawCanvas(
                            layout = f.layout, viewport = zoomedIn, controller = f.controller, selection = null,
                            activePageId = null, colorsOf = colours,
                            canvasBackground = ComposeColor.Gray, simplifyDistantInk = true, text = text,
                        )
                    }
                }
                return image.asAndroidBitmap()
            }
            repeat(5) { draw() }
            val settled = renders
            assertTrue(settled > 0, "nothing was rendered")

            repeat(5) { assertEquals(pdfColour, draw().getPixel(290, 200)) }

            assertEquals(settled, renders, "low latency $lowLatency: pages in view are rendered over and over")
        }
    }

    @Test
    fun aPlacedPageIsDrawnAtItsPlaceAndSize() {
        val (f, _) = fixture()
        render(f) // requests the render
        val out = render(f)

        assertEquals(pdfColour, out.getPixel(150, 190))
        assertEquals(0, out.getPixel(260, 190), "drawn wider than placed")
        assertEquals(0, out.getPixel(150, 340), "drawn taller than placed")
    }

    @Test
    fun aNoteWhoseOnlyContentIsAPlacedPdfStillHasALayerToDraw() {
        val (f, _) = fixture()
        assertNotNull(f.textBinding!!.layerState(false, ArgbColor.BLACK)?.pdf)
    }

    @Test
    fun itSharesTheStackingOrderWithEverythingElse() {
        val (f, pdf) = fixture()
        f.note.document.addStickyNote(f.pageIds.first(), 150f, 150f, StickyColors.BLUE)
        render(f)
        assertEquals(StickyColors.BLUE.packed, render(f).getPixel(200, 200), "the later note should be on top")

        f.note.document.bringForward(pdf)

        assertEquals(pdfColour, render(f).getPixel(200, 200), "brought forward, the PDF page should cover the note")
    }

    @Test
    fun aTapSelectsItAndItHandlesLikeAPictureWithoutPictureOnlyItems() {
        val (f, pdf) = fixture()
        val controller = f.textController!!

        assertEquals(pdf, controller.objectAtPoint(f.pageIds.first(), 100f, 100f))
        assertTrue(controller.selectObject(pdf))
        val info = assertNotNull(controller.describe(pdf, f.layout))
        assertTrue(info.isImage && info.isPdfPage)
        assertEquals(RectPt(50f, 50f, 250f, 330f), info.outer)
    }

    @Test
    fun itMovesAndDeletesAndTheDeleteCanBeUndone() {
        val (f, pdf) = fixture()
        val controller = f.textController!!
        val page = f.pageIds.first()

        controller.moveObject(pdf, Transform(80f, 60f, 200f, 280f), f.layout, "drag")
        assertEquals(80f, f.note.state.placedPdfsOn(page).single().transform.x)

        assertTrue(controller.deleteObject(pdf))
        assertTrue(f.note.state.placedPdfsOn(page).isEmpty())
        f.note.document.undo()
        assertEquals(listOf(pdf), f.note.state.placedPdfsOn(page).map { it.id })
    }

    @Test
    fun itCountsAsContentForWhereTheNextImportGoes() {
        val (f, _) = fixture()
        val rects = f.textController!!.contentRectsOn(f.pageIds.first())
        assertTrue(rects.any { it == RectPt(50f, 50f, 250f, 330f) }, "the placed page was not counted: $rects")
    }
}
