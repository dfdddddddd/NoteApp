package com.example.noteapp.previews

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.coverPage
import com.example.noteapp.core.doc.scrollWidthPoints
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.export.ExportLayers
import com.example.noteapp.export.ExportSource
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.toBitmap
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Draws the page that stands for a note, with the painters the canvas and the exports use. */
class NotePreviewDrawing(private val runner: NoteExportRunner, private val service: NoteExportService) {

    suspend fun draw(id: NoteId, spec: PreviewSpec): Bitmap? = runner.withSource(id) { source ->
        val page = pageFor(source, spec) ?: return@withSource null
        val frame = frameOf(source, page)
        val scale = WIDTH_PX / frame.width
        if (spec.darkPaper) source.controller?.let { text ->
            text.setDarkPaper(true)
            text.sync(source.layout)
        }
        service.settle(source, page.id, ExportLayers.EVERYTHING, scale, frame)
        withContext(Dispatchers.Default) {
            val height = (frame.height * scale).roundToInt().coerceAtLeast(1)
            val image = ImageBitmap(WIDTH_PX, height)
            source.renderer.draw(
                Canvas(image), source.layout,
                ExportSheet(page.id, pageIndex = 0, part = 0, partCount = 1, source = frame),
                WIDTH_PX.toFloat(), height.toFloat(), ExportLayers.EVERYTHING,
                darkPaper = spec.darkPaper, simplifyDistantInk = true,
            )
            image.toBitmap()
        }
    }

    private fun pageFor(source: ExportSource, spec: PreviewSpec): PlacedPage? {
        val pages = source.layout.pages
        val wanted = when (spec.page) {
            PreviewPage.FIRST -> null
            PreviewPage.LAST_VIEWED -> spec.lastPageId
            PreviewPage.CHOSEN -> source.state.coverPage?.value
        }
        return pages.firstOrNull { it.id.value == wanted } ?: pages.firstOrNull()
    }

    /** The part of the page shown. A page without edges is shown where something has been written. */
    private fun frameOf(source: ExportSource, page: PlacedPage): RectPt {
        val size = page.size
        return when (source.state.canvasMode) {
            CanvasMode.PAGED -> {
                val paper = size?.paper ?: SHEET
                RectPt(paper.left, 0f, paper.right, paper.height.coerceIn(paper.width * 0.5f, paper.width * 1.6f))
            }
            CanvasMode.INFINITE_SCROLL -> source.state.scrollWidthPoints.let { RectPt(0f, 0f, it, it * SHEET.height / SHEET.width) }
            CanvasMode.INFINITE_CANVAS -> source.contentBounds(page.id)?.let { content ->
                val width = (content.width + 2 * MARGIN).coerceIn(SHEET.width / 2, SHEET.width * 2)
                RectPt(content.left - MARGIN, content.top - MARGIN, content.left - MARGIN + width, content.top - MARGIN + width * SHEET.height / SHEET.width)
            } ?: SHEET
        }
    }

    companion object {
        const val WIDTH_PX: Int = 360
        private const val MARGIN = 24f
        private val SHEET = RectPt(0f, 0f, 595f, 793f)
    }
}
