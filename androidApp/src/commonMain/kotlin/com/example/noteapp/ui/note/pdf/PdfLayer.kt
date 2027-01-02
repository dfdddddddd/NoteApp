package com.example.noteapp.ui.note.pdf

import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawPicture
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.platform.SharedMap
import com.example.noteapp.platform.SharedSet
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.ui.note.canvas.ScreenPictures
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import com.example.noteapp.ui.note.image.drawOnItsWay
import kotlin.math.roundToInt

/**
 * The imported PDF pages of a note, drawn beneath everything the person added.
 *
 * ## Rendered in the background, at the resolution the zoom needs
 *
 * Rendering a PDF page is slow, so it never happens on the draw path: a page not rendered yet draws
 * nothing - the page's white paper shows - and [onReady] repaints when it lands. The small render
 * comes first and covers ordinary reading; the large one is made only when the zoom would leave the
 * small one visibly soft, and replaces it when it arrives. [ScreenPictures] keeps them within a
 * fixed amount of memory: a hundred-page document costs what a few pages do, and when many pages
 * are on screen together they are all rendered a little smaller rather than taking turns.
 *
 * The renderer opens one page at a time, so rendering is serialised by a mutex: scrolling quickly
 * queues pages rather than racing.
 */
class PdfLayer(
    private val pdfOf: (ObjectId) -> PdfPageRef?,
    /** The PDF pages placed as objects on a page - an endless note's or a canvas's. */
    private val placedOf: (ObjectId) -> List<com.example.noteapp.core.doc.PlacedPdf> = { emptyList() },
    private val openSource: (String) -> PdfPageSource?,
    scope: CoroutineScope,
    onReady: () -> Unit,
    rendering: CoroutineDispatcher = ioDispatcher,
    cacheBytes: Int = ScreenPictures.pdfMemoryBytes,
    /** True for a file that is not here yet: the note came from another device and it has not. */
    private val isMissing: (String) -> Boolean = { false },
) {
    /** Pages that were wanted while their file was missing. */
    private val missing = SharedSet<PdfPageRef>()

    /** Files have arrived: what was missing is looked for again. */
    fun retryMissing(): Boolean {
        val there = missing.takeIf { !isMissing(it.asset) }
        pictures.retry(there.mapTo(mutableSetOf(), ::idOf))
        return there.isNotEmpty()
    }

    private val pictures = ScreenPictures(cacheBytes, EDGES, scope, rendering, onReady, oneAtATime = true)
    private val sources = SharedMap<String, PdfPageSource>()

    @Volatile private var closed = false

    /** Draws the whole canvas once: see [ScreenPictures.frame]. */
    internal inline fun frame(draw: () -> Unit) {
        beginFrame()
        try {
            draw()
        } finally {
            endFrame()
        }
    }

    internal fun beginFrame() = pictures.beginFrame()
    internal fun endFrame() = pictures.endFrame()

    /** True when [page] shows a PDF at all: as its background, or placed on it. */
    fun hasPdfOn(page: ObjectId): Boolean = pdfOf(page) != null || placedOf(page).isNotEmpty()

    /** The PDF page that [page] is, or null. */
    fun pageRef(page: ObjectId): PdfPageRef? = pdfOf(page)

    fun isPdfPage(page: ObjectId): Boolean = pdfOf(page) != null

    /** The size of each page that is a PDF page, in points, as it was last drawn. */
    private val sizes = SharedMap<ObjectId, Pair<Float, Float>>()
    fun sizeOf(page: ObjectId): Pair<Float, Float>? = sizes[page]

    /** The picture of a page that is there already, big enough to find letters in. Asks for none. */
    fun bitmapHeld(ref: PdfPageRef): Bitmap? = pictures.held(idOf(ref), SMALL_EDGE)

    fun placedOn(page: ObjectId): List<com.example.noteapp.core.doc.PlacedPdf> = placedOf(page)

    /**
     * Draws one placed PDF page at its own place and size, in page points. Drawn by the text layer
     * where its turn in the stacking order comes, like a picture.
     */
    fun drawPlaced(canvas: Canvas, placed: com.example.noteapp.core.doc.PlacedPdf, pxPerPoint: Float, visible: RectPt) {
        val bounds = placed.transform.bounds
        if (!bounds.intersects(visible)) return
        val bitmap = bitmapFor(placed.ref, bounds.width, bounds.height, pxPerPoint)
        if (bitmap != null) {
            canvas.drawPicture(bitmap, bounds.left, bounds.top, bounds.right, bounds.bottom)
        } else {
            // Paper while it renders, so the page is visibly there; a cross if it cannot be.
            canvas.drawRect(bounds.left, bounds.top, bounds.right, bounds.bottom, paperPaint)
            if (placed.ref in missing) {
                drawOnItsWay(canvas, bounds)
            } else if (isBroken(placed.ref)) {
                canvas.drawLine(bounds.left, bounds.top, bounds.right, bounds.bottom, brokenMark)
                canvas.drawLine(bounds.right, bounds.top, bounds.left, bounds.bottom, brokenMark)
            }
        }
    }

    private val paperPaint = paintOf(0xFFFFFFFF.toInt())

    /** True when the page could not be rendered - a damaged or unreadable PDF. */
    fun isBroken(ref: PdfPageRef): Boolean = pictures.isFailed(idOf(ref))

    /**
     * The best picture of the page held so far, or null. Asks for the resolution the current zoom
     * wants if it is not held, and for the small one first when nothing is.
     */
    fun bitmapFor(ref: PdfPageRef, widthPoints: Float, heightPoints: Float, pxPerPoint: Float): Bitmap? {
        val longest = maxOf(widthPoints, heightPoints)
        return pictures.picture(
            ScreenPictures.Request(
                id = idOf(ref),
                edge = wantedEdge(longest * pxPerPoint),
                standIn = SMALL_EDGE,
                bytesAt = { edge ->
                    val scale = edge / longest
                    (widthPoints * scale * heightPoints * scale).toLong() * BYTES_PER_PIXEL
                },
                load = { edge -> render(ref, widthPoints, heightPoints, edge / longest) },
            ),
        )
    }

    /** On the canvas a page is at least the small render, ready to be zoomed into. */
    private fun wantedEdge(shownEdgePx: Float): Int =
        if (pictures.inFrame) edgeFor(shownEdgePx) else thumbnailEdgeFor(shownEdgePx)

    private fun idOf(ref: PdfPageRef) = "${ref.asset}#${ref.index}"

    private fun render(ref: PdfPageRef, widthPoints: Float, heightPoints: Float, scale: Float): Bitmap? {
        if (isMissing(ref.asset)) { missing += ref; return null }
        val source = sources.getOrPut(ref.asset) { openSource(ref.asset) ?: error("no such PDF") }
        if (closed) {
            // Closed while this waited: nobody will close what has just been opened.
            sources.remove(ref.asset)
            source.close()
            error("closed")
        }
        return source.render(
            ref.index,
            (widthPoints * scale).roundToInt().coerceAtLeast(1),
            (heightPoints * scale).roundToInt().coerceAtLeast(1),
        )
    }

    private val brokenMark = paintOf(0x55B00020, stroke = true, smooth = false).apply { strokeWidth = 3f }

    /**
     * Draws the page's PDF into (0,0)..(width,height) in page points. The canvas is already under
     * the page's transform, and [pxPerPoint] is that transform's scale, used only to choose a
     * resolution.
     */
    fun draw(canvas: Canvas, page: ObjectId, widthPoints: Float, heightPoints: Float, pxPerPoint: Float, visible: RectPt) {
        val ref = pdfOf(page) ?: return
        if (sizes[page] != widthPoints to heightPoints) sizes[page] = widthPoints to heightPoints
        if (!RectPt(0f, 0f, widthPoints, heightPoints).intersects(visible)) return
        val bitmap = bitmapFor(ref, widthPoints, heightPoints, pxPerPoint)
        if (bitmap != null) {
            canvas.drawPicture(bitmap, 0f, 0f, widthPoints, heightPoints)
        } else if (ref in missing) {
            drawOnItsWay(canvas, RectPt(0f, 0f, widthPoints, heightPoints))
        } else if (isBroken(ref)) {
            canvas.drawLine(0f, 0f, widthPoints, heightPoints, brokenMark)
            canvas.drawLine(widthPoints, 0f, 0f, heightPoints, brokenMark)
        }
    }

    /**
     * True once the render [bitmapFor] would show at [pxPerPoint] is held - the sharp one when the
     * zoom wants it, or as sharp as fits when a frame shows many pages - or the page is known to be
     * unreadable. For an export, which must not draw a soft stand-in for a page that is a moment
     * from arriving.
     */
    fun isReadyAt(ref: PdfPageRef, widthPoints: Float, heightPoints: Float, pxPerPoint: Float): Boolean =
        pictures.isReady(idOf(ref), wantedEdge(maxOf(widthPoints, heightPoints) * pxPerPoint))

    fun cachedBytes(): Int = pictures.bytes()

    /** Releases the open files. The note is closing, or the editor is going away. */
    fun close() {
        closed = true
        sources.values.forEach { runCatching { it.close() } }
        sources.clear()
        pictures.close()
    }

    companion object {
        const val SMALL_EDGE: Int = 1536
        const val LARGE_EDGE: Int = 3072
        private const val BYTES_PER_PIXEL = 4

        /** 2304 is never asked for; it is there to fall back to when the large renders do not fit. */
        private val EDGES = listOf(192, 384, 768, SMALL_EDGE, 2304, LARGE_EDGE)

        /** Which resolution a page shown [shownEdgePx] pixels long wants. */
        fun edgeFor(shownEdgePx: Float): Int = if (shownEdgePx > SMALL_EDGE * SHARPEN_AT) LARGE_EDGE else SMALL_EDGE

        /** The same for a page drawn away from the canvas, which nobody is about to zoom into. */
        fun thumbnailEdgeFor(shownEdgePx: Float): Int =
            listOf(384, 768).firstOrNull { shownEdgePx <= it * SHARPEN_AT } ?: edgeFor(shownEdgePx)

        /** Past this fraction of the small render's size on screen, it starts to look soft. */
        private const val SHARPEN_AT = 0.9f
    }
}

/** The Compose canvas's route to [PdfLayer.draw]. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPdfLayer(
    pdf: PdfLayer,
    page: ObjectId,
    widthPoints: Float,
    heightPoints: Float,
    pageViewport: com.example.noteapp.core.ink.Viewport,
    visiblePage: RectPt,
) {
    if (!pdf.hasPdfOn(page)) return
    withTransform({
        translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
        scale(pageViewport.scale, pageViewport.scale, pivot = androidx.compose.ui.geometry.Offset.Zero)
    }) {
        drawIntoCanvas {
            pdf.draw(it.nativeCanvas, page, widthPoints, heightPoints, pageViewport.scale, visiblePage)
        }
    }
}
