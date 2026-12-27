package com.example.noteapp.core.export

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.mergeTableCells
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableSpec
import kotlin.test.Test
import kotlin.test.assertEquals

/** A table flattened to strings: which cell lands where, and what a merge leaves behind. */
class TableGridTest {

    private fun tableNote(rows: Int = 2, columns: Int = 3): Pair<NoteDocument, ObjectId> {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val table = document.addTable(
            page = document.state.firstPage()!!,
            bounds = RectPt(0f, 0f, 360f, 72f),
            spec = TableSpec.of(rows = rows, columns = columns),
        )
        return document to table
    }

    private fun NoteDocument.type(table: ObjectId, row: Int, column: Int, text: String) {
        val cell = state.cellAt(table, row, column)!!
        val paragraph = state.paragraphIdsOf(cell).first()
        setParagraph(paragraph, RichParagraph(text))
    }

    @Test
    fun everyCellLandsAtItsOwnRowAndColumn() {
        val (document, table) = tableNote()
        document.type(table, 0, 0, "Name")
        document.type(table, 0, 1, "Qty")
        document.type(table, 0, 2, "Each")
        document.type(table, 1, 0, "Pencils")
        document.type(table, 1, 1, "12")

        assertEquals(
            listOf(
                listOf("Name", "Qty", "Each"),
                listOf("Pencils", "12", ""),
            ),
            TableGrid.of(document.state, table),
        )
    }

    @Test
    fun anEmptyTableIsAGridOfEmptyStringsNotAnEmptyList() {
        val (document, table) = tableNote(rows = 2, columns = 2)

        // Shape matters: a reader lining up columns needs the rectangle, not a ragged nothing.
        assertEquals(listOf(listOf("", ""), listOf("", "")), TableGrid.of(document.state, table))
    }

    @Test
    fun severalParagraphsInOneCellBecomeLinesInOneCell() {
        val (document, table) = tableNote()
        val cell = document.state.cellAt(table, 0, 0)!!
        document.type(table, 0, 0, "first")
        document.addParagraph(cell, RichParagraph("second"))

        assertEquals("first\nsecond", TableGrid.of(document.state, table)[0][0])
    }

    /**
     * A merged region's text sits in its top-left cell and the rest comes back empty.
     *
     * A spreadsheet without merges is the honest flattening: every row stays the same length, so
     * the columns still line up, and no text is duplicated across the cells a merge covers.
     *
     * Where the text comes from is the model's business, not this file's: merging already moves
     * the covered cells' paragraphs into the surviving one rather than discarding them, which is
     * why the merged cell reads as both lines. That is what is on screen, so it is what exports.
     */
    @Test
    fun aMergeKeepsItsTextInOneCellAndLeavesTheRestEmpty() {
        val (document, table) = tableNote()
        document.type(table, 0, 0, "Spanning")
        document.type(table, 0, 1, "covered")
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(0, 1))

        val grid = TableGrid.of(document.state, table)

        assertEquals("Spanning\ncovered", grid[0][0], "the merge should have kept both lines")
        assertEquals("", grid[0][1], "the covered cell should not repeat the merged text")
        assertEquals(3, grid[0].size, "every row keeps the table's column count")
    }
}
