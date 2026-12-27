package com.example.noteapp.ui.note.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.doc.PlacedPdf
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A PDF engine that paints each page one flat colour and remembers how it was asked. */
private class FakePdf(val colours: List<Int>, val failOn: Set<Int> = emptySet()) : PdfPageSource {
    val renders = mutableListOf<Triple<Int, Int, Int>>()
    var closed = false
    override val pageCount: Int get() = colours.size
    override fun size(index: Int) = 600f to 800f
    override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap? {
        renders += Triple(index, widthPx, heightPx)
        if (index in failOn) error("this page is damaged")
        return Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply { eraseColor(colours[index]) }
    }
    override fun close() { closed = true }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfLayerTest {
    private val asset = "a".repeat(64) + ".pdf"
    private val page0 = ObjectId("pageAAAAAAAAAAAA")
    private val page1 = ObjectId("pageBBBBBBBBBBBB")
    private val plain = ObjectId("pageCCCCCCCCCCCC")

    private var ready = 0
    private var opened = 0
    private fun layer(
        pdf: FakePdf?,
        cacheBytes: Int = 96 * 1024 * 1024,
    ) = PdfLayer(
        pdfOf = { page -> when (page) { page0 -> PdfPageRef(asset, 0); page1 -> PdfPageRef(asset, 1); else -> null } },
        openSource = { opened += 1; pdf },
        scope = CoroutineScope(Dispatchers.Unconfined),
        onReady = { ready += 1 },
        rendering = Dispatchers.Unconfined,
        cacheBytes = cacheBytes,
    )

    private fun render(layer: PdfLayer, page: ObjectId, pxPerPoint: Float = 1f): Bitmap {
        val out = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        layer.draw(Canvas(out), page, 600f, 800f, pxPerPoint, RectPt(0f, 0f, 600f, 800f))
        return out
    }

    @Test
    fun aPageIsNotAskedForOnTheDrawPathButIsDrawnOnceRendered() {
        val fake = FakePdf(listOf(Color.RED, Color.GREEN))
        val layer = layer(fake)

        val first = render(layer, page0)
        assertEquals(0, first.getPixel(300, 400), "the first draw waited for the renderer")
        assertEquals(1, ready, "the canvas was never told the page was ready")

        val second = render(layer, page0)
        assertEquals(Color.RED, second.getPixel(300, 400))
    }

    @Test
    fun eachPageShowsItsOwnPictureAndOnePdfIsOpenedOnce() {
        val fake = FakePdf(listOf(Color.RED, Color.GREEN))
        val layer = layer(fake)

        render(layer, page0); render(layer, page1)

        assertEquals(Color.RED, render(layer, page0).getPixel(10, 10))
        assertEquals(Color.GREEN, render(layer, page1).getPixel(10, 10))
        assertEquals(1, opened, "the PDF was opened more than once")
    }

    @Test
    fun aPageAlreadyBeingRenderedIsNotRequestedAgain() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)

        repeat(10) { render(layer, page0) }

        assertEquals(1, fake.renders.size, "the same page was rendered ${fake.renders.size} times")
    }

    @Test
    fun anOrdinaryPageNeverTouchesThePdfEngine() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)

        render(layer, plain)

        assertEquals(0, opened)
        assertFalse(layer.hasPdfOn(plain))
        assertTrue(layer.hasPdfOn(page0))
    }

    @Test
    fun aPageOffScreenIsNotRendered() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)
        val out = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888)

        layer.draw(Canvas(out), page0, 600f, 800f, 1f, RectPt(2000f, 2000f, 2100f, 2100f))

        assertEquals(0, fake.renders.size)
    }

    // ------------------------------------------------------------------ resolution

    @Test
    fun theSmallResolutionIsRenderedFirstAndKeepsThePagesShape() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)

        render(layer, page0, pxPerPoint = 1f)

        val (_, w, h) = fake.renders.single()
        assertEquals(PdfLayer.SMALL_EDGE, h, "the long side should be the small edge")
        assertEquals(1152, w, "600 x 800 scaled to a 1536 long edge")
    }

    @Test
    fun zoomingInAsksForTheSharperRenderAndShowsTheSoftOneMeanwhile() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)
        render(layer, page0, pxPerPoint = 1f) // small
        render(layer, page0, pxPerPoint = 1f)

        // 800 pt at 3 px per point is 2400 px on screen: more than the small render holds.
        val zoomed = render(layer, page0, pxPerPoint = 3f)

        assertTrue(fake.renders.any { it.third == PdfLayer.LARGE_EDGE }, "the sharp render was never requested")
        assertEquals(Color.RED, zoomed.getPixel(300, 400), "something should be drawn while it loads")
    }

    @Test
    fun theResolutionFollowsTheOnScreenSize() {
        assertEquals(PdfLayer.SMALL_EDGE, PdfLayer.edgeFor(800f))
        assertEquals(PdfLayer.SMALL_EDGE, PdfLayer.edgeFor(1300f))
        // Past 90% of the small render's size it starts to look soft, so the sharp one is wanted.
        assertEquals(PdfLayer.LARGE_EDGE, PdfLayer.edgeFor(1500f))
        assertEquals(PdfLayer.LARGE_EDGE, PdfLayer.edgeFor(2400f))
    }

    // ------------------------------------------------------------------ failure and memory

    @Test
    fun aPageThatCannotBeRenderedIsBrokenAndNotRetried() {
        val fake = FakePdf(listOf(Color.RED, Color.GREEN), failOn = setOf(1))
        val layer = layer(fake)

        repeat(5) { render(layer, page1) }

        assertTrue(layer.isBroken(PdfPageRef(asset, 1)))
        assertEquals(1, fake.renders.count { it.first == 1 }, "a damaged page was retried every frame")
        // The page next to it is unaffected.
        render(layer, page0)
        assertEquals(Color.RED, render(layer, page0).getPixel(10, 10))
    }

    @Test
    fun aPdfThatCannotBeOpenedLeavesItsPagesBroken() {
        val layer = layer(pdf = null)
        render(layer, page0)
        assertTrue(layer.isBroken(PdfPageRef(asset, 0)))
    }

    @Test
    fun theCacheIsBoundedByBytes() {
        val fake = FakePdf(List(6) { Color.RED })
        val onePage = 1152 * 1536 * 4
        val pages = List(6) { ObjectId("page${it}XXXXXXXXXXXX") }
        val byPage = pages.mapIndexed { i, p -> p to PdfPageRef(asset, i) }.toMap()
        val bounded = PdfLayer(
            pdfOf = { byPage[it] },
            openSource = { fake },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = {},
            rendering = Dispatchers.Unconfined,
            cacheBytes = onePage * 2,
        )

        for (p in pages) render(bounded, p)

        assertTrue(bounded.cachedBytes() <= onePage * 2, "held ${bounded.cachedBytes()} bytes")
    }

    // ------------------------------------------------------------------ several pages at once

    private val onCanvas = ObjectId("canvasXXXXXXXXXX")

    /** [count] pages in a row on one canvas, 600 x 800 pt each. */
    private fun canvasOf(count: Int, fake: FakePdf, cacheBytes: Int = 96 * 1024 * 1024): PdfLayer {
        val placed = List(count) {
            PlacedPdf(
                ObjectId("placed${it.toString().padStart(10, '0')}"), PdfPageRef(asset, it),
                Transform(it * 600f, 0f, 600f, 800f), false,
            )
        }
        return PdfLayer(
            pdfOf = { null },
            placedOf = { placed },
            openSource = { fake },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = { ready += 1 },
            rendering = Dispatchers.Unconfined,
            cacheBytes = cacheBytes,
        )
    }

    /** Draws the canvas once and returns which pages showed their own picture. */
    private fun frame(layer: PdfLayer, count: Int, pxPerPoint: Float): List<Boolean> {
        val out = Bitmap.createBitmap(count * 10, 10, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out).apply { scale(10f / 600f, 10f / 800f) }
        layer.frame {
            for (placed in layer.placedOn(onCanvas)) {
                layer.drawPlaced(canvas, placed, pxPerPoint, RectPt(0f, 0f, count * 600f, 800f))
            }
        }
        return List(count) { out.getPixel(it * 10 + 5, 5) == Color.RED }
    }

    /** Two PDFs side by side, zoomed in: four sharp pages are more than the cache was made for. */
    @Test
    fun pagesOnScreenTogetherDoNotPushEachOtherOut() {
        val fake = FakePdf(List(4) { Color.RED })
        val layer = canvasOf(4, fake)
        repeat(6) { frame(layer, 4, pxPerPoint = 4f) }
        val settled = fake.renders.size

        repeat(10) { assertEquals(List(4) { true }, frame(layer, 4, pxPerPoint = 4f), "a page went blank") }

        assertEquals(settled, fake.renders.size, "pages on screen are rendered over and over")
    }

    /** However many there are: a whole canvas zoomed out shows dozens. */
    @Test
    fun manyPagesZoomedOutAllShowAndStayWithinTheMemory() {
        val fake = FakePdf(List(30) { Color.RED })
        val memory = 96 * 1024 * 1024
        val layer = canvasOf(30, fake, memory)
        repeat(4) { frame(layer, 30, pxPerPoint = 0.3f) }
        val settled = fake.renders.size

        repeat(5) { assertEquals(List(30) { true }, frame(layer, 30, pxPerPoint = 0.3f)) }

        assertEquals(settled, fake.renders.size)
        assertTrue(layer.cachedBytes() <= memory, "held ${layer.cachedBytes()} bytes")
    }

    @Test
    fun aPageLeftAloneOnTheScreenBecomesSharpAgain() {
        val fake = FakePdf(List(4) { Color.RED })
        val layer = canvasOf(4, fake, 96 * 1024 * 1024)
        repeat(4) { frame(layer, 4, pxPerPoint = 4f) }
        assertFalse(fake.renders.any { it.third == PdfLayer.LARGE_EDGE }, "four large renders cannot fit in this memory")

        repeat(3) { frame(layer, 1, pxPerPoint = 4f) }

        assertEquals(1, fake.renders.count { it.third == PdfLayer.LARGE_EDGE })
    }

    /** The sidebar's thumbnails load beside a full screen, and neither pushes the other out. */
    @Test
    fun thumbnailsLoadBesideAFullScreen() {
        val fake = FakePdf(List(12) { Color.RED })
        val layer = canvasOf(12, fake, 96 * 1024 * 1024)
        fun thumbnails() = (4 until 12).forEach { layer.bitmapFor(PdfPageRef(asset, it), 600f, 800f, 0.3f) }
        repeat(4) { frame(layer, 4, pxPerPoint = 4f); thumbnails() }
        val settled = fake.renders.size

        repeat(5) { frame(layer, 4, pxPerPoint = 4f); thumbnails() }

        assertEquals(settled, fake.renders.size, "the thumbnails and the canvas push each other out")
        assertTrue((4 until 12).all { layer.isReadyAt(PdfPageRef(asset, it), 600f, 800f, 0.3f) })
        assertTrue(fake.renders.filter { it.first >= 4 }.all { it.third <= 768 }, "a thumbnail needs no full render")
    }

    /** The canvas is not redrawn while the sidebar is scrolled, so its pages are the oldest held. */
    @Test
    fun scrollingThroughThumbnailsDoesNotTakeThePagesOffTheScreen() {
        val fake = FakePdf(List(60) { Color.RED })
        val layer = canvasOf(60, fake, 96 * 1024 * 1024)
        repeat(3) { frame(layer, 2, pxPerPoint = 4f) }
        val before = fake.renders.count { it.first < 2 }

        (2 until 60).forEach { layer.bitmapFor(PdfPageRef(asset, it), 600f, 800f, 0.8f) }

        assertEquals(List(2) { true }, frame(layer, 2, pxPerPoint = 4f), "a page on screen was dropped")
        assertEquals(before, fake.renders.count { it.first < 2 }, "a page on screen had to be rendered again")
    }

    /** An export waits for its pages; ones that can never all be sharp must not keep it waiting. */
    @Test
    fun pagesAsSharpAsFitTogetherAreReady() {
        val layer = canvasOf(8, FakePdf(List(8) { Color.RED }), 96 * 1024 * 1024)
        repeat(3) { frame(layer, 8, pxPerPoint = 4f) }

        assertTrue((0 until 8).all { layer.isReadyAt(PdfPageRef(asset, it), 600f, 800f, 4f) })
    }

    @Test
    fun closingReleasesTheOpenFile() {
        val fake = FakePdf(listOf(Color.RED))
        val layer = layer(fake)
        render(layer, page0)

        layer.close()

        assertTrue(fake.closed, "the PDF was left open")
        assertEquals(0, layer.cachedBytes())
    }

    @Test
    fun aPdfStillOnItsWayIsDrawnWhenItArrives() {
        var here = false
        val layer = PdfLayer(
            pdfOf = { PdfPageRef(asset, 0) }, openSource = { if (here) FakePdf(listOf(Color.RED)) else null },
            scope = CoroutineScope(Dispatchers.Unconfined), onReady = {}, rendering = Dispatchers.Unconfined, isMissing = { !here },
        )
        render(layer, page0)
        val waiting = render(layer, page0).getPixel(300, 400)
        assertEquals(Color.red(waiting), Color.blue(waiting), "grey, not a red cross")
        assertTrue(waiting != 0)
        assertFalse(layer.retryMissing())
        here = true
        assertTrue(layer.retryMissing())
        render(layer, page0)
        assertEquals(Color.RED, render(layer, page0).getPixel(300, 400))
    }
}
