package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.office.FilledTable
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.RichParagraph

/** One thing that an imported file puts into a note. */
sealed interface ImportPiece {
    /** A table on a page of its own. */
    class TablePage(val size: PageSize, val table: FilledTable, val x: Float, val y: Float) : ImportPiece

    /** A table on a page that is there. */
    class PlacedTable(val page: ObjectId, val table: FilledTable, val x: Float, val y: Float) : ImportPiece

    /** Pages of a stored PDF as pages of the note, from [first] on. */
    class PdfPages(val asset: String, val first: Int, val sizes: List<PageSize>) : ImportPiece

    /** Pages of a stored PDF as things on new pages of [size], as many of those as [places] has lists. */
    class PdfOnPaper(val size: PageSize, val asset: String, val first: Int, val places: List<List<Transform>>) : ImportPiece

    /** Pages of a stored PDF as things on a page that is there, from [first] on. */
    class PlacedPdf(val page: ObjectId, val asset: String, val first: Int, val places: List<Transform>) : ImportPiece
}

/** Puts [pieces] into the note, in their order and as a single undo step. */
fun NoteDocument.importPieces(label: String, pieces: List<ImportPiece>) {
    if (pieces.isEmpty()) return
    edit(label) {
        for (piece in pieces) when (piece) {
            is ImportPiece.TablePage -> {
                val page = create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT)
                setSpec(page, Fields.PAGE_SIZE, piece.size)
                fill(page, piece.table, piece.x, piece.y)
            }
            is ImportPiece.PlacedTable -> fill(piece.page, piece.table, piece.x, piece.y)
            is ImportPiece.PdfPages -> piece.sizes.forEachIndexed { index, size -> pdfPage(piece.asset, piece.first + index, size) }
            is ImportPiece.PdfOnPaper -> {
                var index = piece.first
                for (onOne in piece.places) {
                    val page = create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT)
                    setSpec(page, Fields.PAGE_SIZE, piece.size)
                    for (place in onOne) placedPdfPage(page, piece.asset, index++, place)
                }
            }
            is ImportPiece.PlacedPdf -> piece.places.forEachIndexed { index, place -> placedPdfPage(piece.page, piece.asset, piece.first + index, place) }
        }
    }
}

private fun NoteDocument.Editor.fill(page: ObjectId, filled: FilledTable, x: Float, y: Float): ObjectId {
    val spec = filled.spec
    val table = create(type = ObjectTypes.TABLE, parent = page)
    setSpec(table, Fields.TRANSFORM, Transform(x, y, spec.totalWidthPoints, filled.heightPoints))
    setSpec(table, Fields.TABLE_SPEC, spec)
    val cells = filled.cells.associateBy { it.span.position }
    val covered = HashSet<CellPosition>()
    for (cell in filled.cells) {
        val (at, down, across) = cell.span
        if (down * across > 1) for (row in at.row until at.row + down) for (column in at.column until at.column + across) covered += CellPosition(row, column)
    }
    // An empty cell writes in the letters of the sheet too, once somebody types into it.
    val empty = filled.cells.firstOrNull { it.paragraphs.isNotEmpty() }?.paragraphs?.first()?.style?.let { style ->
        RichParagraph(style = style.copy(align = null, character = style.character.copy(bold = null, italic = null, underline = null, strikethrough = null, color = null)))
    } ?: RichParagraph.EMPTY
    for (row in 0 until spec.rowCount) for (column in 0 until spec.columnCount) {
        val at = CellPosition(row, column)
        val content = cells[at]
        if (content == null && at in covered) continue
        val cell = create(type = ObjectTypes.TABLE_CELL, parent = table)
        setLong(cell, Fields.CELL_ROW, row.toLong())
        setLong(cell, Fields.CELL_COLUMN, column.toLong())
        if (content != null) {
            if (content.span.rowSpan > 1) setLong(cell, Fields.CELL_ROW_SPAN, content.span.rowSpan.toLong())
            if (content.span.columnSpan > 1) setLong(cell, Fields.CELL_COLUMN_SPAN, content.span.columnSpan.toLong())
            if (content.style != CellStyle()) setSpec(cell, Fields.CELL_STYLE, content.style)
        }
        for (paragraph in content?.paragraphs.orEmpty().ifEmpty { listOf(empty) }) createParagraph(cell, paragraph)
    }
    return table
}
