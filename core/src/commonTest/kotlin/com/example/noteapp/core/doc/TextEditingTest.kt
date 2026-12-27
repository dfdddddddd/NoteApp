package com.example.noteapp.core.doc

import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.FrameSizing
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextFrameSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Typed text as the document stores it: paragraphs, frames, chains and tables. */
class TextEditingTest {

    private fun noteWithPage(): Triple<NoteDocument, com.example.noteapp.core.RecordingSink, Any> {
        val (document, sink, clock) = testDocument()
        document.initialiseNewNote("Note")
        return Triple(document, sink, clock)
    }

    @Test
    fun aNewTextBlockHasOneEmptyParagraphToPutTheCaretIn() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraphs = document.state.paragraphIdsOf(block)
        assertEquals(1, paragraphs.size)
        assertEquals("", document.state.richParagraph(paragraphs[0]).text)
    }

    @Test
    fun aParagraphRoundTripsThroughTheDocument() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        val content = RichParagraph(
            text = "hello world",
            runs = listOf(StyleRun(0, 5, CharacterStyle(bold = true))),
            style = ParagraphStyle(role = StyleRole.HEADING_2),
        )
        document.setParagraph(paragraph, content)
        assertEquals(content, document.state.richParagraph(paragraph))
    }

    @Test
    fun unstyledTextStoresNoRunsField() {
        // The common case has to be the cheap one: most paragraphs carry no character formatting
        // at all and must not pay for an empty list on disk.
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("plain"))
        assertNull(document.state.field(paragraph, Fields.STYLE_RUNS))
        assertNull(document.state.field(paragraph, Fields.PARAGRAPH_STYLE))
    }

    @Test
    fun typingRewritesOneObjectAndNothingElse() {
        // The reason paragraphs are the unit of storage. A body in one field would put the whole
        // document in the journal per keystroke.
        val (document, sink, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        for (index in 0 until 20) {
            document.addParagraph(block, RichParagraph("paragraph number $index"))
        }
        val target = document.state.paragraphIdsOf(block).last()
        val before = sink.operations.size
        document.setParagraph(target, RichParagraph("paragraph number 19!"))
        val written = sink.operations.drop(before)
        assertEquals(1, written.size)
        val operation = written.single() as com.example.noteapp.core.oplog.Operation.SetField
        assertEquals(target, operation.target)
    }

    @Test
    fun movingTheCaretDoesNotRewriteTheText() {
        // setParagraph writes only what changed, so a restyle must not rewrite the characters.
        val (document, sink, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("some text"))
        val before = sink.operations.size
        document.setParagraph(
            paragraph,
            RichParagraph("some text", listOf(StyleRun(0, 4, CharacterStyle(bold = true)))),
        )
        val written = sink.operations.drop(before)
        assertEquals(1, written.size)
        assertEquals(Fields.STYLE_RUNS, (written.single() as com.example.noteapp.core.oplog.Operation.SetField).field)
    }

    @Test
    fun aTypingBurstIsOneUndoStep() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        val depthBefore = document.undoManager.undoDepth

        for (text in listOf("h", "he", "hel", "hell", "hello")) {
            document.setParagraph(paragraph, RichParagraph(text), coalesceKey = "type:$paragraph:0")
        }
        assertEquals(depthBefore + 1, document.undoManager.undoDepth)

        document.undo()
        assertEquals("", document.state.richParagraph(paragraph).text)
    }

    @Test
    fun everyKeystrokeIsStillCommittedSeparately() {
        // Coalescing is an undo decision, not a durability one. A crash must lose at most the
        // letter in flight.
        val (document, sink, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        val before = sink.transactions.size
        for (text in listOf("h", "he", "hel")) {
            document.setParagraph(paragraph, RichParagraph(text), coalesceKey = "type:$paragraph:0")
        }
        assertEquals(3, sink.transactions.size - before)
    }

    @Test
    fun aNewBurstIsANewUndoStep() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("one"), coalesceKey = "type:$paragraph:0")
        val depth = document.undoManager.undoDepth
        document.setParagraph(paragraph, RichParagraph("one two"), coalesceKey = "type:$paragraph:1")
        assertEquals(depth + 1, document.undoManager.undoDepth)
    }

    @Test
    fun splittingAParagraphIsOneUndoStep() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("hello world"))
        val depth = document.undoManager.undoDepth

        document.splitParagraph(block, paragraph, 5)
        assertEquals(depth + 1, document.undoManager.undoDepth)
        assertEquals(
            listOf("hello", " world"),
            document.state.richParagraphsOf(block).map { it.text },
        )

        document.undo()
        assertEquals(listOf("hello world"), document.state.richParagraphsOf(block).map { it.text })
    }

    @Test
    fun splittingKeepsEachHalfsFormatting() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(
            paragraph,
            RichParagraph("hello world", listOf(StyleRun(0, 5, CharacterStyle(bold = true)))),
        )
        document.splitParagraph(block, paragraph, 8)
        val halves = document.state.richParagraphsOf(block)
        assertEquals(listOf(StyleRun(0, 5, CharacterStyle(bold = true))), halves[0].runs)
        assertTrue(halves[1].runs.isEmpty())
    }

    @Test
    fun mergingParagraphsReportsWhereTheCaretGoes() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val first = document.state.paragraphIdsOf(block).first()
        document.setParagraph(first, RichParagraph("hello"))
        val second = document.addParagraph(block, RichParagraph(" world"), after = first)

        val caret = document.mergeParagraphs(first, second)
        assertEquals(5, caret)
        assertEquals(listOf("hello world"), document.state.richParagraphsOf(block).map { it.text })
    }

    @Test
    fun paragraphsKeepTheirOrderAsTheyAreInserted() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val first = document.state.paragraphIdsOf(block).first()
        document.setParagraph(first, RichParagraph("one"))
        val third = document.addParagraph(block, RichParagraph("three"))
        document.addParagraph(block, RichParagraph("two"), after = first)
        assertEquals(
            listOf("one", "two", "three"),
            document.state.richParagraphsOf(block).map { it.text },
        )
        assertEquals(third, document.state.paragraphIdsOf(block).last())
    }

    @Test
    fun replacingTheParagraphListReusesTheObjectsItCan() {
        // Pasting over a selection must not churn through object ids, or another device's view of
        // those paragraphs - and the caret - end up pointing at things that no longer exist.
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val first = document.state.paragraphIdsOf(block).first()
        document.addParagraph(block, RichParagraph("b"))
        document.addParagraph(block, RichParagraph("c"))
        val before = document.state.paragraphIdsOf(block)

        val ids = document.setParagraphs(
            block,
            listOf(RichParagraph("x"), RichParagraph("y")),
        )
        assertEquals(before.take(2), ids)
        assertEquals(first, ids.first())
        assertEquals(listOf("x", "y"), document.state.richParagraphsOf(block).map { it.text })
    }

    @Test
    fun aContainerIsNeverLeftWithNoParagraph() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        document.setParagraphs(block, emptyList())
        assertEquals(1, document.state.paragraphIdsOf(block).size)
    }

    @Test
    fun aParagraphStyleTheBuildCannotParseDegradesToBodyText() {
        // A note written by a newer build must still open, and the words matter more than the
        // formatting.
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("words"))
        document.edit("corrupt") {
            set(
                paragraph,
                Fields.PARAGRAPH_STYLE,
                com.example.noteapp.core.oplog.FieldValue.Text("not json at all"),
            )
        }
        val read = document.state.richParagraph(paragraph)
        assertEquals("words", read.text)
        assertEquals(StyleRole.BODY, read.style.role)
    }

    @Test
    fun malformedRunsLoseTheFormattingAndKeepTheWords() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        val paragraph = document.state.paragraphIdsOf(block).first()
        document.setParagraph(paragraph, RichParagraph("words"))
        document.edit("corrupt") {
            set(
                paragraph,
                Fields.STYLE_RUNS,
                com.example.noteapp.core.oplog.FieldValue.Text("nonsense"),
            )
        }
        val read = document.state.richParagraph(paragraph)
        assertEquals("words", read.text)
        assertTrue(read.runs.isEmpty())
    }

    @Test
    fun aTextBoxCarriesItsOwnPlacement() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val box = document.addTextBox(page, RectPt(10f, 20f, 210f, 120f))
        val transform = document.state.transformOfObject(box)
        assertEquals(10f, transform.x)
        assertEquals(200f, transform.width)
        assertEquals(FrameSizing.GROW_HEIGHT, document.state.textFrameOf(box).sizing)
        assertEquals(listOf(box), document.state.textBoxesOn(page))
    }

    @Test
    fun aContinuationShowsItsHeadsParagraphsAndOwnsNone() {
        val (document, _, _) = noteWithPage()
        val first = document.state.firstPage()!!
        val second = document.addPage()
        val head = document.addTextBlock(first)
        document.setParagraph(
            document.state.paragraphIdsOf(head).first(),
            RichParagraph("long text"),
        )
        val continuation = document.addTextBlock(second, continuesFrom = head)

        assertTrue(document.state.paragraphIdsOf(continuation).isEmpty())
        assertEquals(
            listOf("long text"),
            document.state.displayedParagraphsOf(continuation).map { it.text },
        )
        assertEquals(head, document.state.chainHeadOf(continuation))
        assertFalse(document.state.isChainHead(continuation))
        assertEquals(listOf(head, continuation), document.state.chainOf(head))
    }

    @Test
    fun plainTextDoesNotRepeatAContinuationsWords() {
        val (document, _, _) = noteWithPage()
        val first = document.state.firstPage()!!
        val second = document.addPage()
        val head = document.addTextBlock(first)
        document.setParagraph(
            document.state.paragraphIdsOf(head).first(),
            RichParagraph("once only"),
        )
        document.addTextBlock(second, continuesFrom = head)
        assertEquals("once only", document.state.plainText())
    }

    @Test
    fun aPageHasAtMostOneFlowingBody() {
        val (document, _, _) = noteWithPage()
        val page = document.state.firstPage()!!
        val block = document.addTextBlock(page)
        assertEquals(block, document.state.bodyOf(page))
    }
}

/** Tables: creation, structure edits and merges. */
class TableEditingTest {

    private fun tableNote(): Triple<NoteDocument, com.example.noteapp.core.common.ObjectId, com.example.noteapp.core.common.ObjectId> {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        val table = document.addTable(
            page = page,
            bounds = RectPt(0f, 0f, 360f, 72f),
            spec = TableSpec.of(rows = 2, columns = 3),
        )
        return Triple(document, page, table)
    }

    @Test
    fun aNewTableHasEveryCellAndEachHasAParagraph() {
        // Cells exist up front so that two devices typing into "the empty cell" cannot create two
        // of them.
        val (document, _, table) = tableNote()
        val cells = document.state.cellIdsOf(table)
        assertEquals(6, cells.size)
        for (cell in cells) {
            assertEquals(1, document.state.paragraphIdsOf(cell).size)
        }
    }

    @Test
    fun cellsAreFoundByRowAndColumn()  {
        val (document, _, table) = tableNote()
        val cell = assertNotNull(document.state.cellAt(table, 1, 2))
        assertEquals(1, document.state.cellRowOf(cell))
        assertEquals(2, document.state.cellColumnOf(cell))
        assertNull(document.state.cellAt(table, 5, 5))
    }

    @Test
    fun insertingARowShiftsTheOnesBelowIt() {
        val (document, _, table) = tableNote()
        val bottomLeft = document.state.cellAt(table, 1, 0)!!
        document.insertTableRow(table, 1)
        assertEquals(3, document.state.tableSpecOf(table).rowCount)
        assertEquals(2, document.state.cellRowOf(bottomLeft))
        assertEquals(9, document.state.cellIdsOf(table).size)
    }

    @Test
    fun insertingAColumnWidensTheTable() {
        val (document, _, table) = tableNote()
        val widthBefore = document.state.transformOfObject(table).width
        document.insertTableColumn(table, 3)
        val spec = document.state.tableSpecOf(table)
        assertEquals(4, spec.columnCount)
        assertEquals(8, document.state.cellIdsOf(table).size)
        assertTrue(document.state.transformOfObject(table).width > widthBefore)
        assertEquals(spec.totalWidthPoints, document.state.transformOfObject(table).width)
    }

    @Test
    fun deletingARowRemovesItsCellsAndRenumbersTheRest() {
        val (document, _, table) = tableNote()
        val bottomLeft = document.state.cellAt(table, 1, 0)!!
        document.deleteTableRow(table, 0)
        assertEquals(1, document.state.tableSpecOf(table).rowCount)
        assertEquals(3, document.state.cellIdsOf(table).size)
        assertEquals(0, document.state.cellRowOf(bottomLeft))
    }

    @Test
    fun theLastRowAndColumnCannotBeDeleted() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        val table = document.addTable(page, RectPt(0f, 0f, 120f, 24f), TableSpec.of(1, 1))
        document.deleteTableRow(table, 0)
        document.deleteTableColumn(table, 0)
        assertEquals(1, document.state.tableSpecOf(table).rowCount)
        assertEquals(1, document.state.tableSpecOf(table).columnCount)
        assertEquals(1, document.state.cellIdsOf(table).size)
    }

    @Test
    fun mergingKeepsTheTextOfEveryCellItSwallows() {
        // A merge that silently discarded typing would be a data loss the user did not ask for.
        val (document, _, table) = tableNote()
        for (column in 0 until 3) {
            val cell = document.state.cellAt(table, 0, column)!!
            document.setParagraph(
                document.state.paragraphIdsOf(cell).first(),
                RichParagraph("cell $column"),
            )
        }
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(0, 2))

        val survivor = document.state.cellAt(table, 0, 0)!!
        assertEquals(3, document.state.cellColumnSpanOf(survivor))
        assertEquals(4, document.state.cellIdsOf(table).size)
        assertEquals(
            listOf("cell 0", "cell 1", "cell 2"),
            document.state.richParagraphsOf(survivor).map { it.text },
        )
    }

    @Test
    fun aPositionInsideAMergeFindsTheCellThatCoversIt() {
        val (document, _, table) = tableNote()
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(1, 1))
        val survivor = document.state.cellAt(table, 0, 0)!!
        assertEquals(survivor, document.state.cellAt(table, 1, 1))
        assertTrue(document.state.isCoveredByMerge(table, 1, 1))
        assertFalse(document.state.isCoveredByMerge(table, 0, 0))
    }

    @Test
    fun splittingAMergeRecreatesTheCellsItCovered() {
        val (document, _, table) = tableNote()
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(1, 1))
        assertEquals(3, document.state.cellIdsOf(table).size)

        document.splitTableCell(table, CellPosition(0, 0))
        assertEquals(6, document.state.cellIdsOf(table).size)
        assertEquals(1, document.state.cellRowSpanOf(document.state.cellAt(table, 0, 0)!!))
        for (row in 0 until 2) {
            for (column in 0 until 3) {
                assertNotNull(document.state.cellAt(table, row, column))
            }
        }
    }

    @Test
    fun aMergeIsOneUndoStep() {
        val (document, _, table) = tableNote()
        val depth = document.undoManager.undoDepth
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(0, 2))
        assertEquals(depth + 1, document.undoManager.undoDepth)
        document.undo()
        assertEquals(6, document.state.cellIdsOf(table).size)
    }

    @Test
    fun aTablesTextAppearsInTheNotesPlainText() {
        val (document, _, table) = tableNote()
        val cell = document.state.cellAt(table, 1, 1)!!
        document.setParagraph(
            document.state.paragraphIdsOf(cell).first(),
            RichParagraph("in a table"),
        )
        assertTrue(document.state.plainText().contains("in a table"))
    }

    @Test
    fun everyCellsSpanIsReportedForLayout() {
        val (document, _, table) = tableNote()
        document.mergeTableCells(table, CellPosition(0, 0), CellPosition(0, 1))
        val spans = document.state.cellSpansOf(table)
        assertEquals(5, spans.size)
        val merged = spans.first { it.position == CellPosition(0, 0) }
        assertEquals(2, merged.columnSpan)
        assertEquals(1, merged.rowSpan)
    }
}

/**
 * Compound fields are written by merging over what is stored, which keeps a newer build's unknown
 * properties alive. These are the cases that got that wrong.
 */
class CompoundFieldWriteTest {

    @Test
    fun aPropertyCanBeSetBackToItsDefaultValue() {
        // Found while adding tables, but reachable since milestone 1: the JSON writer omitted
        // properties equal to their default, and an absent key means "leave it alone" to the
        // merge - so setting a background back to blank, or a page size back to A4, silently did
        // nothing.
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note", background = BackgroundSpec.LINED_7MM)
        val page = document.state.firstPage()!!

        document.setPageBackground(page, BackgroundSpec.LINED_7MM)
        assertEquals(BackgroundPattern.LINED, document.state.background(page).pattern)

        document.setPageBackground(page, BackgroundSpec.BLANK)
        assertEquals(BackgroundPattern.BLANK, document.state.background(page).pattern)
    }

    @Test
    fun aNumberCanBeSetBackToItsDefaultValue() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        document.setPageBackground(page, BackgroundSpec.GRID_5MM.copy(majorEvery = 4))
        assertEquals(4, document.state.background(page).majorEvery)
        document.setPageBackground(page, BackgroundSpec.GRID_5MM)
        assertEquals(5, document.state.background(page).majorEvery)
    }

    @Test
    fun aBooleanCanBeTurnedBackOn() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        document.setPageBackground(page, BackgroundSpec.BLANK.copy(invertInDarkTheme = false))
        assertFalse(document.state.background(page).invertInDarkTheme)
        document.setPageBackground(page, BackgroundSpec.BLANK)
        assertTrue(document.state.background(page).invertInDarkTheme)
    }

    @Test
    fun anUnknownPropertyWrittenByANewerBuildSurvivesAnEdit() {
        // The reason the write merges at all, and what must not regress while fixing the above.
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        document.setPageBackground(page, BackgroundSpec.GRID_5MM)
        document.edit("a newer build writes a property we do not know") {
            setMergedJson(
                page,
                Fields.BACKGROUND,
                kotlinx.serialization.json.buildJsonObject {
                    put(
                        "futurePattern",
                        kotlinx.serialization.json.JsonPrimitive("hexagons"),
                    )
                },
            )
        }

        document.setPageBackground(page, BackgroundSpec.GRID_5MM.copy(spacingMm = 10f))

        val stored = document.state.field(page, Fields.BACKGROUND)
        val json = (stored as com.example.noteapp.core.oplog.FieldValue.Json).value
        assertEquals(
            "hexagons",
            (json as kotlinx.serialization.json.JsonObject)["futurePattern"]
                ?.let { (it as kotlinx.serialization.json.JsonPrimitive).content },
        )
        assertEquals(10f, document.state.background(page).spacingMm)
    }
}
