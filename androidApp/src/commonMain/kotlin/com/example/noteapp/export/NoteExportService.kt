package com.example.noteapp.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.export.DocxExporter
import com.example.noteapp.core.export.DocxPictureSource
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.ExportNaming
import com.example.noteapp.core.export.ExportPlanner
import com.example.noteapp.core.export.ExportResolution
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.export.PageSelection
import com.example.noteapp.core.export.PlainTextExporter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.bitmapOfRows
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.readRow
import com.example.noteapp.graphics.recycle
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.language.appText
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.isThere
import com.example.noteapp.platform.put
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.image.ImageLayer
import com.example.noteapp.ui.note.text.NoteTextController
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** Everything an export reads from an open note. */
class ExportSource(
    val state: DocumentState,
    val title: String,
    val layout: CanvasLayout,
    val renderer: PageSheetRenderer,
    val controller: NoteTextController?,
    val ink: PageInkCache,
    /** The file of a stored asset (an imported PDF), or null if it is not there. */
    val assetFile: (String) -> File?,
) {
    /**
     * The extent of everything on [page] - ink, text, boxes, tables, pictures, PDF pages - in page
     * coordinates, or null when it is empty.
     */
    fun contentBounds(pageId: com.example.noteapp.core.common.ObjectId): RectPt? {
        var union = ink.contentBounds(pageId)
        controller?.contentRectsOn(pageId)?.forEach { union = union?.union(it) ?: it }
        return union
    }

    /** The extent over every page: what an endless note or a canvas is cut to. */
    fun contentBounds(): RectPt? {
        var union: RectPt? = null
        for (page in layout.pages) contentBounds(page.id)?.let { union = union?.union(it) ?: it }
        return union
    }
}

/** Page [pageIndex] (zero-based) of the PDF at [file]: the original a note page was made from. */
class OriginalPage(
    val file: File,
    val pageIndex: Int,
    /** Paper added at the sides of it, as parts of the original's own width. */
    val spaceLeft: Float = 0f,
    val spaceRight: Float = 0f,
)

/** Joins a marks PDF to the original pages beneath it; [PdfOriginalMerger] in production. */
fun interface OriginalsMerger {
    fun merge(marks: ByteArray, originals: Map<Int, OriginalPage>, output: File)
}

/**
 * Turns an open note into files: a PDF, pictures, a Word document or plain text.
 *
 * ## One drawing path
 *
 * A picture and a PDF page are the same drawing at different scales and into different canvases,
 * done by [PageSheetRenderer] with the screen's own painters. Which rectangles to draw, at what
 * size, and how a long note is cut up is [ExportPlanner]'s, in shared code.
 *
 * ## Annotated PDFs keep their originals
 *
 * A page that is an imported PDF page is drawn *without* the PDF beneath it, and the result is laid
 * over the original page by [OriginalsMerger]. If that fails - the file is gone, or unreadable -
 * the whole export is done again with the PDF drawn as a picture, and the person is told, so an
 * export always produces something.
 *
 * ## Memory
 *
 * One page at a time: a picture is drawn, encoded, written to the staging folder and released
 * before the next, so exporting a hundred-page note does not hold a hundred pictures.
 */
class NoteExportService(
    private val exporter: NoteExporter,
    private val newPdf: () -> PdfPagesWriter = { pdfPagesWriter() },
    private val merger: OriginalsMerger,
    private val deflate: Deflate = StoredOnlyDeflate,
    private val settleTimeoutMs: Long = SETTLE_TIMEOUT_MS,
) {

    suspend fun export(
        source: ExportSource,
        options: ExportOptions,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ExportOutcome = when (options.format) {
        ExportFormat.TXT -> text(source, options)
        ExportFormat.DOCX -> word(source, options)
        ExportFormat.PDF -> pdf(source, options, onProgress)
        ExportFormat.PNG, ExportFormat.JPEG -> pictures(source, options, onProgress)
    }

    // ---- text ----------------------------------------------------------------------------

    private suspend fun text(source: ExportSource, options: ExportOptions): ExportOutcome {
        val result = PlainTextExporter.export(source.state, source.title, options.selection, options.includeTitle)
        if (result.isEmpty) {
            return ExportOutcome(
                emptyList(),
                nothingToExport = appText(Res.string.export_no_text),
            )
        }
        val name = exporter.fileName(source.title, ExportFormat.TXT.extension)
        val file = withContext(ioDispatcher) { stage(name, options.stagingGroup, result.text.encodeToByteArray()) }
        val warnings = if (PageContentHasDrawing.of(source)) {
            listOf(appText(Res.string.export_no_ink_in_text))
        } else {
            emptyList()
        }
        return ExportOutcome(listOf(StagedExport(name, ExportFormat.TXT.mimeType, file)), warnings)
    }

    // ---- word ----------------------------------------------------------------------------

    private suspend fun word(source: ExportSource, options: ExportOptions): ExportOutcome {
        var missing = false
        val bytes = withContext(Dispatchers.Default) {
            DocxExporter.export(
                state = source.state,
                title = source.title,
                layout = source.layout,
                selection = options.selection,
                contentBounds = source.contentBounds(),
                pictures = DocxPictureSource { pageId, region, widthPx, heightPx ->
                    val page = source.layout.page(pageId) ?: return@DocxPictureSource null
                    val sheet = ExportSheet(pageId, page.index, 0, 1, region)
                    // The writer asks for one drawing at a time and is not a coroutine; the
                    // loading runs on other threads.
                    if (!runBlocking { settle(source, pageId, ExportLayers.DRAWING_ONLY, SETTLE_PX_PER_POINT, region) }) {
                        missing = true
                    }
                    val bitmap = source.renderer.bitmap(source.layout, sheet, widthPx, heightPx, ExportLayers.DRAWING_ONLY)
                    try {
                        bitmap.encoded(PictureFormat.PNG, 100)
                    } finally {
                        bitmap.recycle()
                    }
                },
                deflate = deflate,
            )
        }
        val name = exporter.fileName(source.title, ExportFormat.DOCX.extension)
        val file = withContext(ioDispatcher) { stage(name, options.stagingGroup, bytes) }
        return ExportOutcome(listOf(StagedExport(name, ExportFormat.DOCX.mimeType, file)), if (missing) listOf(SETTLE_WARNING) else emptyList())
    }

    // ---- pictures ------------------------------------------------------------------------

    private suspend fun pictures(
        source: ExportSource,
        options: ExportOptions,
        onProgress: (Int, Int) -> Unit,
    ): ExportOutcome {
        val sheets = plan(source, options)
        if (sheets.isEmpty()) return ExportOutcome(emptyList(), nothingToExport = NO_PAGES)
        val jpeg = options.format == ExportFormat.JPEG
        // A JPEG cannot hold transparency, so it always has its paper.
        val layers = ExportLayers(paper = options.includePaper || jpeg)
        val warnings = mutableListOf<String>()

        val names = if (sheets.size == 1) {
            listOf(exporter.fileName(source.title, options.format.extension))
        } else {
            ExportNaming.perPage(
                source.title.ifBlank { appText(Res.string.untitled_note) }, options.format.extension,
                sheets.map { (it.pageIndex + 1) to if (it.partCount > 1) it.part + 1 else null },
            )
        }
        var reduced = false
        var missing = false
        val files = mutableListOf<StagedExport>()
        for ((index, sheet) in sheets.withIndex()) {
            val size = ExportResolution.pixelSize(sheet, options.dpi)
            reduced = reduced || size.reduced
            if (!settle(source, sheet.pageId, layers, options.dpi / 72f, sheet.source)) missing = true
            val bytes = withContext(Dispatchers.Default) {
                val bitmap = source.renderer.bitmap(source.layout, sheet, size.width, size.height, layers)
                try {
                    if (jpeg) {
                        bitmap.encoded(PictureFormat.JPEG, options.jpegQuality.coerceIn(10, 100))
                    } else if (!options.includePaper) {
                        val straight = withWhiteWhereTransparent(bitmap)
                        try {
                            straight.encoded(PictureFormat.PNG, 100)
                        } finally {
                            straight.recycle()
                        }
                    } else {
                        bitmap.encoded(PictureFormat.PNG, 100)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            val file = withContext(ioDispatcher) { stage(names[index], options.stagingGroup, bytes) }
            files += StagedExport(names[index], options.format.mimeType, file)
            onProgress(index + 1, sheets.size)
        }
        if (missing) warnings += SETTLE_WARNING
        if (reduced) warnings += appText(Res.string.export_page_reduced, options.dpi)
        return ExportOutcome(files, warnings)
    }

    // ---- pdf -----------------------------------------------------------------------------

    private suspend fun pdf(
        source: ExportSource,
        options: ExportOptions,
        onProgress: (Int, Int) -> Unit,
    ): ExportOutcome {
        val sheets = plan(source, options)
        if (sheets.isEmpty()) return ExportOutcome(emptyList(), nothingToExport = NO_PAGES)
        val warnings = mutableListOf<String>()
        val name = exporter.fileName(source.title, ExportFormat.PDF.extension)
        val target = withContext(ioDispatcher) { exporter.stagingPath(name, options.stagingGroup).asFile() }

        // Pages that are an imported PDF page, and where that PDF is stored.
        val originals = HashMap<Int, OriginalPage>()
        for ((index, sheet) in sheets.withIndex()) {
            val ref = source.state.pdfPageOf(sheet.pageId) ?: continue
            val file = source.assetFile(ref.asset)?.takeIf { it.isThere() } ?: continue
            val size = source.layout.page(sheet.pageId)?.size
            originals[index] = OriginalPage(
                file, ref.index,
                spaceLeft = size?.let { it.spaceLeftPoints / it.widthPoints } ?: 0f,
                spaceRight = size?.let { it.spaceRightPoints / it.widthPoints } ?: 0f,
            )
        }

        var missing = false
        suspend fun draw(withOriginals: Map<Int, OriginalPage>): ByteArray {
            val writer = newPdf()
            for ((index, sheet) in sheets.withIndex()) {
                val layers = if (index in withOriginals) {
                    ExportLayers.MARKS_OVER_ORIGINAL.copy(paperAtSides = options.includePaper)
                } else {
                    ExportLayers(paper = options.includePaper)
                }
                // What is drawn as a picture even over an original: pictures and placed PDF pages.
                if (!settle(source, sheet.pageId, layers, PDF_PX_PER_POINT, sheet.source)) missing = true
                val width = sheet.widthPoints.roundToInt().coerceAtLeast(1)
                val height = sheet.heightPoints.roundToInt().coerceAtLeast(1)
                withContext(Dispatchers.Default) {
                    writer.page(width, height) { canvas ->
                        source.renderer.draw(canvas, source.layout, sheet, width.toFloat(), height.toFloat(), layers)
                    }
                }
                onProgress(index + 1, sheets.size)
            }
            return writer.finish()
        }

        if (originals.isNotEmpty()) {
            val merged = runCatching {
                val marks = draw(originals)
                withContext(ioDispatcher) { merger.merge(marks, originals, target) }
            }
            if (merged.isSuccess) {
                if (missing) warnings += SETTLE_WARNING
                return ExportOutcome(listOf(StagedExport(name, ExportFormat.PDF.mimeType, target)), warnings)
            }
            warnings += appText(Res.string.export_pdf_not_reused)
        }
        missing = false
        val bytes = draw(emptyMap())
        if (missing) warnings += SETTLE_WARNING
        withContext(ioDispatcher) { target.put(bytes) }
        return ExportOutcome(listOf(StagedExport(name, ExportFormat.PDF.mimeType, target)), warnings)
    }

    // ---- shared --------------------------------------------------------------------------

    private fun plan(source: ExportSource, options: ExportOptions): List<ExportSheet> =
        ExportPlanner.plan(source.layout, options.selection, source.contentBounds())

    private fun stage(name: String, group: String, bytes: ByteArray): File {
        val path = exporter.stagingPath(name, group)
        val file = path.asFile()
        file.put(bytes)
        return file
    }

    /**
     * [bitmap] with every fully transparent pixel stored as white rather than black.
     *
     * A drawing surface keeps colour premultiplied by alpha, so where nothing was drawn it holds
     * transparent *black* - and that is what a PNG written from it contains. A viewer or an
     * importer that drops the alpha channel (Samsung Notes did) shows those pixels as black, a
     * black sheet the pen's black ink vanishes into. Transparent white costs nothing where
     * transparency works and shows as paper where it does not. The ink's own pixels are untouched.
     *
     * Straight (not premultiplied) storage is what keeps the colour of an invisible pixel, so the
     * copy is made that way, a row at a time to keep the extra memory to one row.
     */
    private fun withWhiteWhereTransparent(bitmap: Bitmap): Bitmap = bitmapOfRows(bitmap.widthPx, bitmap.heightPx, toBeDrawn = false) { y, row ->
        bitmap.readRow(y, row)
        for (x in row.indices) if (row[x] ushr 24 == 0) row[x] = TRANSPARENT_WHITE
    }

    /**
     * Waits for the pictures and PDF pages in [region] of [page] to have loaded, so none is drawn
     * as a placeholder. They load in the background and are asked for here, at the resolution the
     * export needs. True when everything arrived; false when the wait timed out and something is
     * missing, which the person is told.
     *
     * One page at a time, right before it is drawn: a long PDF does not fit in memory all at once.
     */
    internal suspend fun settle(
        source: ExportSource,
        page: com.example.noteapp.core.common.ObjectId,
        layers: ExportLayers,
        pxPerPoint: Float,
        region: RectPt? = null,
    ): Boolean {
        val controller = source.controller ?: return true
        if (!layers.drawing && !layers.pdfBackground) return true
        val images = if (layers.drawing) {
            controller.images.imagesOn(page).filter { image ->
                val t = image.transform
                region == null || ImageLayer.rotatedBoundsOf(t.bounds, t.rotationDegrees).intersects(region)
            }
        } else emptyList()
        val pdfs = buildList {
            if (layers.drawing) {
                controller.pdf.placedOn(page).filter { region == null || it.transform.bounds.intersects(region) }
                    .forEach { add(Triple(it.ref, it.transform.bounds.width, it.transform.bounds.height)) }
            }
            val size = source.layout.page(page)?.size
            if (layers.pdfBackground && size != null) {
                source.state.pdfPageOf(page)?.let { add(Triple(it, size.widthPoints, size.heightPoints)) }
            }
        }
        if (images.isEmpty() && pdfs.isEmpty()) return true
        var waited = 0L
        while (true) {
            controller.images.frame { images.forEach { controller.images.bitmapFor(it.asset) } }
            controller.pdf.frame { pdfs.forEach { (ref, w, h) -> controller.pdf.bitmapFor(ref, w, h, pxPerPoint) } }
            val ready = images.all { controller.images.isSettled(it.asset) } &&
                pdfs.all { (ref, w, h) -> controller.pdf.isReadyAt(ref, w, h, pxPerPoint) }
            if (ready) return true
            if (waited >= settleTimeoutMs) return false
            delay(SETTLE_POLL_MS)
            waited += SETTLE_POLL_MS
        }
    }

    private object PageContentHasDrawing {
        fun of(source: ExportSource): Boolean = source.layout.pages.any {
            com.example.noteapp.core.export.PageContent.hasDrawing(source.state, it.id)
        }
    }

    companion object {
        const val SETTLE_TIMEOUT_MS: Long = 20_000
        private const val SETTLE_POLL_MS: Long = 50
        /** What the Word picture is drawn at: 150 dpi. */
        private const val SETTLE_PX_PER_POINT: Float = 150f / 72f
        private const val PDF_PX_PER_POINT: Float = 2f
        private const val TRANSPARENT_WHITE: Int = 0x00FFFFFF
        private val NO_PAGES: String get() = appText(Res.string.export_no_pages)
        private val SETTLE_WARNING: String get() = appText(Res.string.export_pictures_loading)
    }
}
