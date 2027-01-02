package com.example.noteapp.ui.note.office

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ImportPiece
import com.example.noteapp.core.doc.MAX_PDF_IMPORT_PAGES
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PdfPlacement
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.importPieces
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.office.FilledTable
import com.example.noteapp.core.office.NoTable
import com.example.noteapp.core.office.NumberLook
import com.example.noteapp.core.office.OfficeException
import com.example.noteapp.core.office.OfficeProblem
import com.example.noteapp.core.office.PptxReader
import com.example.noteapp.core.office.SheetPages
import com.example.noteapp.core.office.SheetPlacement
import com.example.noteapp.core.office.XlsxReader
import com.example.noteapp.export.PdfPagesWriter
import com.example.noteapp.export.pdfPagesWriter
import com.example.noteapp.ui.note.pdf.PdfImportResult
import com.example.noteapp.ui.note.pdf.PdfImporter
import com.example.noteapp.ui.note.text.FontGlyphMetrics
import kotlin.math.ceil

/** What there is room for in the note that something is brought into. */
sealed interface ImportRoom {
    /** Every new thing gets a page; a table that fits goes on one of [paper]. */
    data class Pages(val paper: PageSize) : ImportRoom

    /** One endless page, [across] wide - or tall, when it runs [sideways]. */
    data class Scroll(val across: Float, val sideways: Boolean) : ImportRoom

    data object Canvas : ImportRoom
}

sealed interface OfficeImportResult {
    /** Read, drawn and stored, and not in the note yet; see [OfficeImporter.commit]. */
    class Ready(internal val parts: List<Part>, internal val asset: String?, val done: Done, /** Where slides go as pictures. */ internal val paper: PageSize? = null) : OfficeImportResult

    data class Done(
        val tables: Int,
        val pages: Int,
        /** Sheets that came as pages, and why. */
        val noTables: List<Pair<String, NoTable>> = emptyList(),
        /** Slides, of which [pages] are pictures on ordinary pages or pages themselves. */
        val slides: Boolean = false,
        /** Some charts and pictures are not in the note. */
        val leftOut: Boolean = false,
    ) : OfficeImportResult

    data class Refused(val problem: OfficeProblem) : OfficeImportResult
    data class TooManyPages(val count: Int) : OfficeImportResult

    /** A good file with nothing in it. */
    data object Empty : OfficeImportResult

    sealed interface Part {
        class Table(val table: FilledTable, /** Null where there are no pages. */ val page: PageSize?) : Part
        class Pages(val first: Int, val sizes: List<Pair<Float, Float>>) : Part
    }
}

/**
 * Brings files of Excel and PowerPoint into a note, by the same rules as [PdfImporter]: everything slow happens in
 * [prepareSheets] and [prepareSlides], which do not touch the document, and [commit] is one quick edit and one undo step. A
 * file that cannot be read leaves the note exactly as it was.
 *
 * A sheet becomes a table. One that cannot be a table is drawn on the pages of a PDF, and that is
 * imported as any PDF is, and so are slides: it lies fixed under what is written on it, and exports as itself.
 */
class OfficeImporter(
    private val note: NoteStore.OpenNote,
    private val deflate: Deflate,
    private val look: NumberLook = NumberLook.INTERNATIONAL,
    private val newPdf: () -> PdfPagesWriter = { pdfPagesWriter() },
    private val pdf: PdfImporter = PdfImporter(note),
) {
    /** Reads a workbook and stores what of it has to be drawn. Not on the main thread. */
    fun prepareSheets(bytes: ByteArray, room: ImportRoom): OfficeImportResult {
        if (bytes.size > PdfImporter.MAX_BYTES) return OfficeImportResult.Refused(OfficeProblem.TOO_LARGE)
        val book = try {
            XlsxReader.read(bytes, deflate, look)
        } catch (refused: OfficeException) {
            return OfficeImportResult.Refused(refused.problem)
        }
        if (book.sheets.isEmpty()) return OfficeImportResult.Empty

        val metrics = FontGlyphMetrics()
        val paper = (room as? ImportRoom.Pages)?.paper ?: PageSize.DEFAULT
        val drawing = Drawing()
        val whyNot = ArrayList<Pair<String, NoTable>>()
        val parts = book.sheets.map { sheet ->
            val table = FilledTable.of(sheet, metrics)
            when (val placed = placed(table, SheetPlacement.obstacle(sheet), room)) {
                is Placed.Here -> placed.part
                is Placed.Not -> {
                    whyNot += sheet.name to placed.why
                    val pieces = SheetPages.of(table, paper)
                    val painter = TablePainter(table, metrics)
                    drawing.add(pieces.map { piece -> Page(piece.widthPoints, piece.heightPoints) { painter.draw(it, piece) } })
                }
            }
        }
        val done = OfficeImportResult.Done(parts.count { it is OfficeImportResult.Part.Table }, drawing.pages.size, whyNot, book.hasDrawings)
        return drawing.finished(parts, done)
    }

    /**
     * Reads a presentation and draws every slide, to go in as pages or - [asPictures], in a note of pages - as things on
     * ordinary pages, several to one. An endless note takes them as things either way. Not on the main thread.
     */
    fun prepareSlides(bytes: ByteArray, room: ImportRoom, asPictures: Boolean = false): OfficeImportResult {
        if (bytes.size > PdfImporter.MAX_BYTES) return OfficeImportResult.Refused(OfficeProblem.TOO_LARGE)
        val deck = try {
            PptxReader.read(bytes, deflate, look)
        } catch (refused: OfficeException) {
            return OfficeImportResult.Refused(refused.problem)
        }
        if (deck.slides.isEmpty()) return OfficeImportResult.Empty

        val painter = SlidePainter(deck, FontGlyphMetrics())
        val drawing = Drawing()
        val part = drawing.add(deck.slides.map { slide -> Page(deck.widthPoints, deck.heightPoints) { painter.draw(it, slide) } })
        val finished = try {
            drawing.finished(listOf(part), OfficeImportResult.Done(0, deck.slides.size, slides = true))
        } catch (refused: OfficeException) {
            // A picture is only unpacked when it is drawn.
            return OfficeImportResult.Refused(refused.problem)
        }
        if (finished !is OfficeImportResult.Ready) return finished
        val paper = (room as? ImportRoom.Pages)?.paper?.takeIf { asPictures }
        return OfficeImportResult.Ready(finished.parts, finished.asset, finished.done.copy(leftOut = deck.hasGaps || painter.missedPictures), paper)
    }

    private sealed interface Placed {
        class Here(val part: OfficeImportResult.Part.Table) : Placed
        class Not(val why: NoTable) : Placed
    }

    private fun placed(table: FilledTable, obstacle: NoTable?, room: ImportRoom): Placed {
        if (obstacle != null) return Placed.Not(obstacle)
        return when (room) {
            is ImportRoom.Pages -> SheetPlacement.pageFor(table, room.paper)?.let { Placed.Here(OfficeImportResult.Part.Table(table, it)) } ?: Placed.Not(NoTable.TooLargeForAPage)
            ImportRoom.Canvas -> Placed.Here(OfficeImportResult.Part.Table(table, null))
            is ImportRoom.Scroll -> {
                val scale = minOf(1f, (room.across - SheetPlacement.MARGIN_POINTS * 2) / if (room.sideways) table.heightPoints else table.widthPoints)
                if (scale < SheetPlacement.SMALLEST_SCALE) Placed.Not(NoTable.TooSmallToRead) else Placed.Here(OfficeImportResult.Part.Table(table.scaled(scale), null))
            }
        }
    }

    private class Page(val width: Float, val height: Float, val draw: (androidx.compose.ui.graphics.Canvas) -> Unit)

    /** What is drawn of one file. All of it goes into one PDF, so that the note keeps one file. */
    private inner class Drawing {
        val pages = ArrayList<Page>()

        fun add(more: List<Page>): OfficeImportResult.Part.Pages {
            val first = pages.size
            pages += more
            return OfficeImportResult.Part.Pages(first, more.map { it.width to it.height })
        }

        fun finished(parts: List<OfficeImportResult.Part>, done: OfficeImportResult.Done): OfficeImportResult {
            if (pages.isEmpty()) return OfficeImportResult.Ready(parts, null, done)
            if (pages.size > MAX_PDF_IMPORT_PAGES) return OfficeImportResult.TooManyPages(pages.size)
            val writer = newPdf()
            for (page in pages) writer.page(ceil(page.width).toInt(), ceil(page.height).toInt(), page.draw)
            val stored = pdf.prepare(writer.finish()) as? PdfImportResult.Ready ?: return OfficeImportResult.Refused(OfficeProblem.TOO_LARGE)
            // The sizes as they are in the PDF, which has whole points only.
            val drawn = parts.map { if (it is OfficeImportResult.Part.Pages) OfficeImportResult.Part.Pages(it.first, stored.sizes.subList(it.first, it.first + it.sizes.size)) else it }
            return OfficeImportResult.Ready(drawn, stored.asset, done)
        }
    }

    /** Appends everything as pages. On the thread that owns the document, as are the others. */
    fun commit(ready: OfficeImportResult.Ready): OfficeImportResult.Done {
        note.document.importPieces(
            UNDO_LABEL,
            ready.parts.map { part ->
                when (part) {
                    is OfficeImportResult.Part.Table -> ImportPiece.TablePage(checkNotNull(part.page), part.table, SheetPlacement.MARGIN_POINTS, SheetPlacement.MARGIN_POINTS)
                    is OfficeImportResult.Part.Pages -> if (ready.paper != null) ImportPiece.PdfOnPaper(ready.paper, checkNotNull(ready.asset), part.first, PdfPlacement.forPaper(part.sizes, ready.paper)) else ImportPiece.PdfPages(checkNotNull(ready.asset), part.first, part.sizes.map { (w, h) -> pdfPageSize(w, h) })
                }
            },
        )
        return ready.done
    }

    /** Places everything on [page], the only one, one after the other; [content] is what is there already. */
    fun commitOnScroll(ready: OfficeImportResult.Ready, page: ObjectId, room: ImportRoom.Scroll, content: RectPt?): OfficeImportResult.Done {
        var end = if (room.sideways) content?.right else content?.bottom
        return commitPlaced(ready, page) { part ->
            val places = when (part) {
                is OfficeImportResult.Part.Table -> {
                    val from = end?.plus(PdfPlacement.GAP_POINTS) ?: SheetPlacement.MARGIN_POINTS
                    val size = part.table
                    listOf(if (room.sideways) Transform(from, SheetPlacement.MARGIN_POINTS, size.widthPoints, size.heightPoints) else Transform(SheetPlacement.MARGIN_POINTS, from, size.widthPoints, size.heightPoints))
                }
                is OfficeImportResult.Part.Pages ->
                    if (room.sideways) PdfPlacement.forSidewaysScroll(part.sizes, room.across, end) else PdfPlacement.forEndlessScroll(part.sizes, room.across, end)
            }
            places.also { all -> end = all.last().let { if (room.sideways) it.x + it.width else it.y + it.height } }
        }
    }

    /** Places everything on a canvas without edges, where [placementsFor] puts things of these sizes. */
    fun commitOnCanvas(ready: OfficeImportResult.Ready, page: ObjectId, placementsFor: (List<Pair<Float, Float>>) -> List<Transform>): OfficeImportResult.Done {
        val sizes = ready.parts.map { part ->
            when (part) {
                is OfficeImportResult.Part.Table -> listOf(part.table.widthPoints to part.table.heightPoints)
                is OfficeImportResult.Part.Pages -> part.sizes
            }
        }
        val places = placementsFor(sizes.flatten()).iterator()
        val next = sizes.iterator()
        return commitPlaced(ready, page) { next.next().map { places.next() } }
    }

    private fun commitPlaced(ready: OfficeImportResult.Ready, page: ObjectId, placesOf: (OfficeImportResult.Part) -> List<Transform>): OfficeImportResult.Done {
        note.document.importPieces(
            UNDO_LABEL,
            ready.parts.map { part ->
                val places = placesOf(part)
                when (part) {
                    is OfficeImportResult.Part.Table -> ImportPiece.PlacedTable(page, part.table, places.single().x, places.single().y)
                    is OfficeImportResult.Part.Pages -> ImportPiece.PlacedPdf(page, checkNotNull(ready.asset), part.first, places)
                }
            },
        )
        return ready.done
    }

    private companion object {
        const val UNDO_LABEL = "import-office"
    }
}
