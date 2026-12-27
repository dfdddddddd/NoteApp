package com.example.noteapp.core.export

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.isCoveredByMerge
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.oplog.DocumentState

/**
 * A table in the document, as a rectangle of plain strings.
 *
 * The one shared step between exporting a table as a spreadsheet and exporting it as a picture,
 * and the only part of either that is worth testing without a screen or a reader: which cell's
 * text lands in which row and column, and what happens at a merge.
 *
 * Styling is dropped on purpose. A cell can hold several paragraphs with their own fonts, runs and
 * list markers; a spreadsheet cell holds text. Flattening here, once, is honest about that - the
 * alternative is two exporters each quietly deciding what bold means.
 */
object TableGrid {

    /**
     * [table]'s cells as rows of text.
     *
     * A merged region's text sits in its top-left cell and the positions it covers come back
     * empty, which is what a spreadsheet without merges shows and what keeps every row the same
     * length. Paragraphs within a cell are joined with newlines, which both Excel and a renderer
     * understand as a line break inside one cell.
     */
    fun of(state: DocumentState, table: ObjectId): List<List<String>> {
        val spec = state.tableSpecOf(table)
        return (0 until spec.rowCount).map { row ->
            (0 until spec.columnCount).map { column ->
                if (state.isCoveredByMerge(table, row, column)) {
                    ""
                } else {
                    state.cellAt(table, row, column)?.let { textOf(state, it) } ?: ""
                }
            }
        }
    }

    private fun textOf(state: DocumentState, cell: ObjectId): String =
        state.richParagraphsOf(cell).joinToString("\n") { it.text }.trimEnd('\n')
}
