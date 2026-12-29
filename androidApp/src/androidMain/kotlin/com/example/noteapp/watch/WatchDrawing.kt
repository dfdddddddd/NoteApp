package com.example.noteapp.watch

import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.pageFingerprint
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.export.ExportLayers
import com.example.noteapp.export.ExportSource
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.recycle
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Draws the pages of a note for the watch, with the painters the canvas and the exports use. */
class WatchDrawing(private val runner: NoteExportRunner, private val service: NoteExportService) {

    /** Opens [id] and hands [block] its pages, to draw those it wants. */
    suspend fun <T> open(id: NoteId, block: suspend (List<Page>) -> T): T = runner.withSource(id) { source ->
        block(source.layout.pages.map { Page(source, it) })
    }

    inner class Page internal constructor(private val source: ExportSource, private val page: PlacedPage) {
        private val frame = frameOf(source, page)
        private val scale = min(PX_PER_POINT, min(sqrt(MOST_PIXELS / (frame.width * frame.height)), LONGEST_PX / maxOf(frame.width, frame.height)))

        /** The page as it would look if it were drawn now. */
        val about: WatchPage = run {
            // Down, so that it never comes to more than there may be.
            val width = (frame.width * scale).toInt().coerceAtLeast(1)
            val height = (frame.height * scale).toInt().coerceAtLeast(1)
            // Where the edge of an endless note is follows from what is on it, so the fingerprint says that too.
            WatchPage(page.id.value, "${source.state.pageFingerprint(page.id).toString(36)}-$width-$height", width, height, scale)
        }

        /** Whether a picture or a PDF on it has yet to come from another device. Its coming changes nothing in the note. */
        val lacksSomething: Boolean = filesOn().any { source.assetFile(it)?.exists() != true }

        private fun filesOn(): List<String> {
            val controller = source.controller ?: return emptyList()
            return controller.images.imagesOn(page.id).map { it.asset } + controller.pdf.placedOn(page.id).map { it.ref.asset } +
                listOfNotNull(source.state.pdfPageOf(page.id)?.asset)
        }

        suspend fun draw(): ByteArray {
            service.settle(source, page.id, ExportLayers.EVERYTHING, scale, frame)
            return withContext(Dispatchers.Default) {
                val bitmap = source.renderer.bitmap(source.layout, ExportSheet(page.id, page.index, 0, 1, frame), about.widthPx, about.heightPx, ExportLayers.EVERYTHING)
                try { bitmap.encoded(PictureFormat.WEBP, QUALITY) } finally { bitmap.recycle() }
            }
        }
    }

    /** A page as it is. What has no edges is cut to what is on it. */
    private fun frameOf(source: ExportSource, page: PlacedPage): RectPt {
        val paper = page.size?.paper
        if (source.state.canvasMode == CanvasMode.PAGED && paper != null) return paper
        val content = source.contentBounds(page.id) ?: return SHEET
        // A single word is not to fill the watch.
        val across = maxOf(content.width + 2 * MARGIN_POINTS, LEAST_POINTS)
        val down = maxOf(content.height + 2 * MARGIN_POINTS, LEAST_POINTS)
        val left = content.left + content.width / 2 - across / 2
        val top = content.top + content.height / 2 - down / 2
        return RectPt(left, top, left + across, top + down)
    }

    companion object {
        /** An A4 page comes to 1428 pixels across: three times the width of a watch, which is as far as it zooms in. */
        const val PX_PER_POINT: Float = 2.4f

        /** So that a very long note can still be drawn in the memory a phone gives an app: 32 MB. */
        const val MOST_PIXELS: Long = 8_000_000

        /** More than this a WebP picture cannot have on a side: 16383. */
        private const val LONGEST_PX = 16_000f
        const val MARGIN_POINTS: Float = 24f
        private const val LEAST_POINTS = 240f
        private const val QUALITY = 80
        private val SHEET = RectPt(0f, 0f, 595f, 842f)
    }
}
