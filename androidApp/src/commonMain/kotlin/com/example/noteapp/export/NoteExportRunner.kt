package com.example.noteapp.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pageNavigation
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.pdfPageOf
import com.example.noteapp.core.doc.scrollAxis
import com.example.noteapp.core.doc.scrollWidthPoints
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.text.TextClipboard
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.recycle
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.ui.note.pdf.openPdf
import com.example.noteapp.ui.note.text.NoteTextController
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext

/** What the export sheet needs to know about a note before it asks anything. */
class NoteFacts(
    val title: String,
    val pageCount: Int,
    val isPaged: Boolean,
)

/**
 * Exports a note by id, whether or not an editor has it open.
 *
 * ## Its own drawing stack
 *
 * It opens the note through [NoteSessions] - which joins an editor's session if there is one, so
 * the export sees every committed edit - and builds a private ink cache and text controller over
 * it, rather than borrowing the editor's. The editor's caches belong to the main thread and to
 * whatever pane is showing; an export draws on a worker thread and must not disturb either. It is
 * also what lets the library export a note nobody has opened, which is batch export.
 */
class NoteExportRunner(
    private val sessions: NoteSessions,
    private val clock: Clock,
    private val service: NoteExportService,
) {

    suspend fun facts(noteId: NoteId): NoteFacts = withNote(noteId) { opened ->
        val state = opened.state
        NoteFacts(
            title = state.noteTitle,
            pageCount = state.pages().size,
            isPaged = state.canvasMode == com.example.noteapp.core.doc.CanvasMode.PAGED,
        )
    }

    suspend fun run(
        noteId: NoteId,
        options: ExportOptions,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ExportOutcome = withSource(noteId) { service.export(it, options, onProgress) }

    /** Opens the note, hands [block] everything needed to draw it, and closes it again. */
    suspend fun <T> withSource(noteId: NoteId, block: suspend (ExportSource) -> T): T =
        drawing({ sessions.acquire(noteId) }, { sessions.release(noteId) }, block)

    /** What is in [region] of a page, or the whole page, as a PNG no larger than is good to read. Null when there is nothing there. */
    suspend fun picture(noteId: NoteId, page: ObjectId, region: RectPt?): ByteArray? = withSource(noteId) { source ->
        val placed = source.layout.page(page) ?: return@withSource null
        val content = source.contentBounds(page)
        val background = placed.size?.takeIf { source.state.pdfPageOf(page) != null }?.let { RectPt(0f, 0f, it.widthPoints, it.heightPoints) }
        val there = listOfNotNull(content, background).reduceOrNull { a, b -> a.union(b) } ?: return@withSource null
        val part = region ?: placed.size?.let { RectPt(0f, 0f, it.widthPoints, it.heightPoints) } ?: there
        if (!part.intersects(there) || part.width <= 0f || part.height <= 0f) return@withSource null
        val scale = min(PICTURE_SCALE, PICTURE_LONGEST / max(part.width, part.height))
        service.settle(source, page, ExportLayers(), scale, part)
        withContext(Dispatchers.Default) {
            val bitmap = source.renderer.bitmap(source.layout, ExportSheet(page, placed.index, 0, 1, part), max((part.width * scale).toInt(), 1), max((part.height * scale).toInt(), 1), ExportLayers())
            try { bitmap.encoded(PictureFormat.PNG) } finally { bitmap.recycle() }
        }
    }

    /** The same for an earlier version of a note, which [open] opens for this alone. */
    suspend fun <T> withVersion(open: suspend () -> NoteStore.OpenNote, block: suspend (ExportSource) -> T): T =
        drawing(open, { it.close() }, block)

    /** The same for a note that is in none of the library's folders, held by [others]. */
    suspend fun <T> withNoteOf(others: com.example.noteapp.core.format.NoteSessions, id: NoteId, block: suspend (ExportSource) -> T): T =
        drawing({ others.acquire(id) }, { others.release(id) }, block)

    private suspend fun <T> drawing(
        open: suspend () -> NoteStore.OpenNote,
        close: suspend (NoteStore.OpenNote) -> Unit,
        block: suspend (ExportSource) -> T,
    ): T {
        val opened = withContext(ioDispatcher) { open() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var controller: NoteTextController? = null
        try {
            val source = withContext(Dispatchers.Default) {
                val cache = PageInkCache(opened)
                val text = NoteTextController(
                    note = opened.document,
                    clock = clock,
                    clipboard = TextClipboard(),
                    onChanged = {},
                    readAsset = opened::readAsset,
                    imageScope = scope,
                    openPdf = { name ->
                        // A page whose PDF is gone or unreadable is simply not drawn.
                        runCatching { openPdf(opened.assetPath(name).asFile()) }.getOrNull()
                    },
                )
                controller = text
                val layout = opened.withDocumentLock { layoutOf(opened, cache) }
                text.sync(layout)
                ExportSource(
                    state = opened.state,
                    title = opened.state.noteTitle,
                    layout = layout,
                    renderer = PageSheetRenderer({ opened.state }, cache, { text }),
                    controller = text,
                    ink = cache,
                    assetFile = { name -> runCatching { opened.assetPath(name).asFile() }.getOrNull() },
                )
            }
            return block(source)
        } finally {
            controller?.pdf?.close()
            scope.cancel()
            withContext(NonCancellable + ioDispatcher) { close(opened) }
        }
    }

    private suspend fun <T> withNote(noteId: NoteId, block: (NoteStore.OpenNote) -> T): T {
        val opened = withContext(ioDispatcher) { sessions.acquire(noteId) }
        try {
            return withContext(Dispatchers.Default) { opened.withDocumentLock { block(opened) } }
        } finally {
            withContext(NonCancellable + ioDispatcher) { sessions.release(noteId) }
        }
    }

    /** Places the pages as the editor does: see the editor's own layout, which this mirrors. */
    private fun layoutOf(opened: NoteStore.OpenNote, cache: PageInkCache): CanvasLayout {
        val state = opened.state
        val pages = state.pages()
        var contentBounds: com.example.noteapp.core.doc.RectPt? = null
        for (page in pages) {
            val bounds = cache.contentBounds(page) ?: continue
            contentBounds = contentBounds?.union(bounds) ?: bounds
        }
        return CanvasLayout.of(
            mode = state.canvasMode,
            pages = pages.map { PageDescriptor(it, state.pageSize(it), state.background(it)) },
            navigation = state.pageNavigation,
            scrollAxis = state.scrollAxis,
            scrollWidthPoints = state.scrollWidthPoints,
            contentBounds = contentBounds,
        )
    }

    private companion object {
        const val PICTURE_SCALE = 2.5f
        const val PICTURE_LONGEST = 1_560f
    }
}
