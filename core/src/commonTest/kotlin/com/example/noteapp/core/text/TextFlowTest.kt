package com.example.noteapp.core.text

import com.example.noteapp.core.doc.RectPt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Text flowing through a chain of linked frames, as a paged note's body does. */
class TextFlowTest {

    private val engine = TextLayoutEngine(FixedGlyphMetrics())
    private val flow = TextFlow(engine)
    private val base = ResolvedCharacterStyle.DEFAULT.copy(sizePoints = 10f)

    /** 60 pt wide (ten glyphs), 25 pt tall (two lines). */
    private fun frame(height: Float? = 25f) = TextConstraints(
        widthPoints = 60f,
        maxHeightPoints = height,
        base = base,
    )

    private fun paragraphsOf(vararg texts: String) = texts.map {
        RichParagraph(
            text = it,
            style = ParagraphStyle(
                spaceBeforePoints = 0f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 1f,
            ),
        )
    }

    @Test
    fun textThatFitsUsesOneFrameAndOverflowsNothing() {
        val result = flow.flow(paragraphsOf("short"), listOf(frame()))
        assertEquals(1, result.frames.size)
        assertNull(result.remaining)
    }

    @Test
    fun textTooLongForOneFrameContinuesInTheNext() {
        val paragraphs = paragraphsOf("aaaaaaaaaa", "bbbbbbbbbb", "cccccccccc", "dddddddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        assertEquals(2, result.frames.size)
        assertNull(result.remaining)
        assertEquals(0, result.frames[0].firstParagraph)
        assertEquals(2, result.frames[1].firstParagraph)
    }

    @Test
    fun theWordsAreNotRepeatedAcrossTheBreak() {
        val paragraphs = paragraphsOf("aaaaaaaaaa", "bbbbbbbbbb", "cccccccccc", "dddddddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        // Each frame is handed the tail from where the last one stopped, so what matters is that
        // the second frame begins after the lines the first one placed.
        assertEquals("cccccccccc", result.frames[1].layout.paragraphs.first().text)
        val firstFramesLines = result.frames[0].layout.lines.map { it.paragraphIndex }
        assertEquals(listOf(0, 1), firstFramesLines)
    }

    @Test
    fun aFrameThatStartsMidParagraphShowsOnlyTheRest() {
        // The case that makes a continuation hard: the break falls inside a wrapped paragraph.
        val paragraphs = paragraphsOf("aaaaa bbbbb ccccc ddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        assertEquals(2, result.frames.size)
        val second = result.frames[1]
        assertTrue(second.firstOffset > 0)
        assertEquals(
            paragraphs[0].text.substring(second.firstOffset),
            second.layout.paragraphs.first().text,
        )
    }

    @Test
    fun aPositionInAContinuationTranslatesBackToTheDocument() {
        // The shift is applied in exactly one place, so that a caret on page three is not recorded
        // as a caret on page one.
        val paragraphs = paragraphsOf("aaaaa bbbbb ccccc ddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        val second = result.frames[1]
        val local = TextPosition(0, 2)
        val document = second.toDocument(local)
        assertEquals(second.firstOffset + 2, document.offset)
        assertEquals(local, second.fromDocument(document))
    }

    @Test
    fun aPositionOutsideAFrameIsReportedAsSuch() {
        val paragraphs = paragraphsOf("aaaaaaaaaa", "bbbbbbbbbb", "cccccccccc", "dddddddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        assertNull(result.frames[1].fromDocument(TextPosition(0, 0)))
        assertNotNull(result.frames[0].fromDocument(TextPosition(0, 0)))
    }

    @Test
    fun theFrameHoldingAPositionCanBeFound() {
        val paragraphs = paragraphsOf("aaaaaaaaaa", "bbbbbbbbbb", "cccccccccc", "dddddddddd")
        val result = flow.flow(paragraphs, listOf(frame(), frame()))
        assertEquals(result.frames[0], result.frameOf(TextPosition(0, 0)))
        assertEquals(result.frames[1], result.frameOf(TextPosition(3, 0)))
    }

    @Test
    fun textRunningPastTheLastFrameIsReportedSoAPageCanBeAdded() {
        val paragraphs = paragraphsOf(*Array(10) { "line number $it" })
        val result = flow.flow(paragraphs, listOf(frame()))
        val remaining = assertNotNull(result.remaining)
        assertTrue(remaining.paragraph > 0)
    }

    @Test
    fun aFrameWithNothingLeftToShowIsStillAFrame() {
        // A blank second page is a real page; omitting it would make the page count wrong.
        val result = flow.flow(paragraphsOf("short"), listOf(frame(), frame()))
        assertEquals(2, result.frames.size)
        assertTrue(result.frames[1].isEmpty)
    }

    @Test
    fun aContinuedParagraphDoesNotRepeatItsSpaceBeforeOrItsBullet() {
        // Both already appeared on the page the paragraph started on.
        val item = RichParagraph(
            text = "aaaaa bbbbb ccccc ddddd",
            style = ParagraphStyle(
                listKind = ListKind.BULLET,
                spaceBeforePoints = 20f,
                spaceAfterPoints = 0f,
                lineHeightMultiple = 1f,
            ),
        )
        val result = flow.flow(listOf(item), listOf(frame(height = 45f), frame()))
        assertEquals(2, result.frames.size)
        val continued = result.frames[1].layout
        assertNull(continued.lines.first().marker)
        assertEquals(0f, continued.lines.first().topPoints)
    }

    @Test
    fun theNumberOfFramesNeededIsReported() {
        val paragraphs = paragraphsOf(*Array(10) { "aaaaaaaaaa" })
        // Two lines per frame, ten lines of text.
        assertEquals(5, flow.frameCountFor(paragraphs, frame()))
    }

    @Test
    fun anUnboundedFrameNeverOverflows() {
        val paragraphs = paragraphsOf(*Array(50) { "line $it" })
        val result = flow.flow(paragraphs, listOf(frame(height = null)))
        assertNull(result.remaining)
        assertEquals(1, result.frames.size)
    }

    @Test
    fun aFrameShorterThanOneLineStillAdvancesTheChain() {
        // The progress guarantee. Without it this loops until the frame limit.
        val paragraphs = paragraphsOf("aaaaaaaaaa", "bbbbbbbbbb")
        val result = flow.flow(paragraphs, listOf(frame(height = 1f), frame(height = 1f)))
        assertEquals(2, result.frames.size)
        assertEquals(1, result.frames[1].firstParagraph)
    }

    @Test
    fun noFramesAtAllReportsEverythingAsRemaining() {
        val result = flow.flow(paragraphsOf("text"), emptyList())
        assertTrue(result.frames.isEmpty())
        assertEquals(TextPosition.START, result.remaining)
    }
}

class TextFrameSpecTest {

    @Test
    fun insetsShrinkTheTextAreaWithoutMovingTheFrame() {
        val spec = TextFrameSpec(
            insetLeftPoints = 10f,
            insetTopPoints = 5f,
            insetRightPoints = 10f,
            insetBottomPoints = 5f,
        )
        val area = spec.textAreaIn(RectPt(100f, 100f, 300f, 200f))
        assertEquals(110f, area.left)
        assertEquals(105f, area.top)
        assertEquals(290f, area.right)
        assertEquals(195f, area.bottom)
    }

    @Test
    fun aFrameNarrowerThanItsOwnInsetsDoesNotInvert() {
        // Reachable by dragging a box smaller than its padding.
        val spec = TextFrameSpec(insetLeftPoints = 50f, insetRightPoints = 50f)
        val area = spec.textAreaIn(RectPt(0f, 0f, 20f, 20f))
        assertTrue(area.right >= area.left)
        assertTrue(area.bottom >= area.top)
    }

    @Test
    fun onlyAFixedFrameConstrainsItsHeight() {
        val outer = RectPt(0f, 0f, 200f, 100f)
        assertNotNull(TextFrameSpec.PAGE_BODY.constraintsIn(outer).maxHeightPoints)
        assertNull(TextFrameSpec.BOX.constraintsIn(outer).maxHeightPoints)
        assertNull(TextFrameSpec.SCROLL_BODY.constraintsIn(outer).maxHeightPoints)
    }

    @Test
    fun constraintsCarryTheFramesOriginSoLayoutIsInPageCoordinates() {
        val spec = TextFrameSpec(insetLeftPoints = 8f, insetTopPoints = 4f)
        val constraints = spec.constraintsIn(RectPt(50f, 60f, 250f, 160f))
        assertEquals(58f, constraints.originXPoints)
        assertEquals(64f, constraints.originYPoints)
    }

    @Test
    fun verticalAlignmentCentresAndBottomsText() {
        val outer = RectPt(0f, 0f, 200f, 100f)
        val top = TextFrameSpec(insetTopPoints = 0f, insetBottomPoints = 0f)
        assertEquals(0f, top.verticalOffsetIn(outer, 40f))
        assertEquals(
            30f,
            top.copy(verticalAlign = VerticalAlign.MIDDLE).verticalOffsetIn(outer, 40f),
        )
        assertEquals(
            60f,
            top.copy(verticalAlign = VerticalAlign.BOTTOM).verticalOffsetIn(outer, 40f),
        )
    }

    @Test
    fun textTallerThanItsFrameIsNotPushedUpwards() {
        val outer = RectPt(0f, 0f, 200f, 100f)
        val spec = TextFrameSpec(
            insetTopPoints = 0f,
            insetBottomPoints = 0f,
            verticalAlign = VerticalAlign.MIDDLE,
        )
        assertEquals(0f, spec.verticalOffsetIn(outer, 500f))
    }

    @Test
    fun theOuterHeightNeededIncludesThePadding() {
        val spec = TextFrameSpec(insetTopPoints = 6f, insetBottomPoints = 9f)
        assertEquals(115f, spec.outerHeightFor(100f))
    }
}

class TableLayoutTest {

    private val spec = TableSpec.of(rows = 3, columns = 3)

    private fun spans() = buildList {
        for (row in 0 until 3) {
            for (column in 0 until 3) add(CellSpan(CellPosition(row, column)))
        }
    }

    @Test
    fun aRowIsAsTallAsItsTallestCell() {
        val layout = TableLayout.of(
            spec = spec,
            cells = spans(),
            contentHeights = mapOf(
                CellPosition(0, 0) to 20f,
                CellPosition(0, 1) to 60f,
                CellPosition(0, 2) to 30f,
            ),
        )
        assertEquals(60f, layout.rowHeight(0))
    }

    @Test
    fun aRowNeverFallsBelowItsMinimum() {
        val layout = TableLayout.of(spec, spans(), emptyMap())
        assertEquals(TableSpec.DEFAULT_ROW_MIN_POINTS, layout.rowHeight(0))
    }

    @Test
    fun theUsersFloorOnARowIsRespected() {
        val tall = spec.withRowMinHeight(1, 100f)
        val layout = TableLayout.of(tall, spans(), mapOf(CellPosition(1, 0) to 20f))
        assertEquals(100f, layout.rowHeight(1))
    }

    @Test
    fun cellsAreLaidOutSideBySide() {
        val layout = TableLayout.of(spec, spans(), emptyMap())
        val first = assertNotNull(layout.cellAt(CellPosition(0, 0)))
        val second = assertNotNull(layout.cellAt(CellPosition(0, 1)))
        assertEquals(first.bounds.right, second.bounds.left)
        assertEquals(first.bounds.top, second.bounds.top)
    }

    @Test
    fun aColumnSpanWidensTheCellAcrossTheColumnsItCovers() {
        val cells = listOf(
            CellSpan(CellPosition(0, 0), columnSpan = 2),
            CellSpan(CellPosition(0, 2)),
        )
        val layout = TableLayout.of(spec, cells, emptyMap())
        val merged = assertNotNull(layout.cellAt(CellPosition(0, 0)))
        assertEquals(spec.columnWidth(0) + spec.columnWidth(1), merged.bounds.width)
        assertEquals(merged, layout.cellAt(CellPosition(0, 1)))
    }

    @Test
    fun aRowSpanOnlyForcesGrowthThatTheRowsDoNotAlreadyHold() {
        // Two 24 pt rows already hold 48 pt, so a merged cell needing 40 pt changes nothing.
        val cells = listOf(CellSpan(CellPosition(0, 0), rowSpan = 2))
        val layout = TableLayout.of(spec, cells, mapOf(CellPosition(0, 0) to 40f))
        assertEquals(TableSpec.DEFAULT_ROW_MIN_POINTS, layout.rowHeight(0))
        assertEquals(TableSpec.DEFAULT_ROW_MIN_POINTS, layout.rowHeight(1))
    }

    @Test
    fun aRowSpanTallerThanItsRowsGrowsTheLastOne() {
        // Growing the first instead would make the merge's top row taller than the content beside
        // it in neighbouring columns.
        val cells = listOf(CellSpan(CellPosition(0, 0), rowSpan = 2))
        val layout = TableLayout.of(spec, cells, mapOf(CellPosition(0, 0) to 100f))
        assertEquals(TableSpec.DEFAULT_ROW_MIN_POINTS, layout.rowHeight(0))
        assertEquals(100f - TableSpec.DEFAULT_ROW_MIN_POINTS, layout.rowHeight(1))
    }

    @Test
    fun aCellCanBeFoundUnderAPoint() {
        val layout = TableLayout.of(spec, spans(), emptyMap())
        val cell = assertNotNull(layout.cellAt(x = 150f, y = 30f))
        assertEquals(CellPosition(1, 1), cell.position)
        assertNull(layout.cellAt(x = 5_000f, y = 5_000f))
    }

    @Test
    fun aColumnBorderIsFoundForAResizeDrag() {
        val layout = TableLayout.of(spec, spans(), emptyMap())
        assertEquals(0, layout.columnBorderNear(spec.columnWidth(0) + 2f, 4f))
        assertNull(layout.columnBorderNear(60f, 4f))
    }

    @Test
    fun theTablesLeftEdgeIsNotOfferedAsAResizeTarget() {
        // Dragging it moves the table; that is a different gesture.
        val layout = TableLayout.of(spec, spans(), emptyMap())
        assertNull(layout.columnBorderNear(0f, 4f))
    }

    @Test
    fun aRowBorderIsFoundForAResizeDrag() {
        val layout = TableLayout.of(spec, spans(), emptyMap())
        assertEquals(0, layout.rowBorderNear(TableSpec.DEFAULT_ROW_MIN_POINTS, 3f))
    }

    @Test
    fun theTableIsAsWideAsItsColumnsAndAsTallAsItsRows() {
        val layout = TableLayout.of(spec, spans(), mapOf(CellPosition(0, 0) to 50f))
        assertEquals(spec.totalWidthPoints, layout.widthPoints)
        assertEquals(50f + 24f + 24f, layout.heightPoints)
    }
}

class TableSpecTest {

    @Test
    fun aTableIsSpreadEvenlyWhenFittedToAWidth() {
        val spec = TableSpec.of(rows = 2, columns = 4, widthPoints = 400f)
        assertEquals(4, spec.columnCount)
        for (column in 0 until 4) assertEquals(100f, spec.columnWidth(column))
        assertEquals(400f, spec.totalWidthPoints)
    }

    @Test
    fun aColumnCannotBeDraggedToNothing() {
        val spec = TableSpec.of(2, 2).withColumnWidth(0, -100f)
        assertEquals(TableSpec.MIN_COLUMN_POINTS, spec.columnWidth(0))
    }

    @Test
    fun anInsertedColumnMatchesTheOneBesideIt() {
        // Splitting the neighbour's width would make the table narrower by surprise.
        val spec = TableSpec(columnWidthsPoints = listOf(80f, 200f), rowCount = 1)
        val widened = spec.withColumnInserted(1)
        assertEquals(listOf(80f, 200f, 200f), widened.columnWidthsPoints)
    }

    @Test
    fun aColumnAppendedAtTheEndTakesTheLastWidth() {
        val spec = TableSpec(columnWidthsPoints = listOf(80f, 200f), rowCount = 1)
        assertEquals(listOf(80f, 200f, 200f), spec.withColumnInserted(2).columnWidthsPoints)
    }

    @Test
    fun theLastColumnCannotBeRemoved() {
        val spec = TableSpec(columnWidthsPoints = listOf(80f), rowCount = 1)
        assertEquals(1, spec.withColumnRemoved(0).columnCount)
    }

    @Test
    fun aColumnsLeftEdgeIsTheSumOfThoseBeforeIt() {
        val spec = TableSpec(columnWidthsPoints = listOf(10f, 20f, 30f), rowCount = 1)
        assertEquals(0f, spec.columnLeft(0))
        assertEquals(30f, spec.columnLeft(2))
        assertEquals(60f, spec.columnLeft(3))
    }

    @Test
    fun aTableCannotBeCreatedBiggerThanTheCap() {
        // Every cell is an object with a paragraph child, so this is the one gesture that can
        // create thousands of objects.
        val spec = TableSpec.of(rows = 99_999, columns = 999)
        assertEquals(TableSpec.MAX_ROWS, spec.rowCount)
        assertEquals(TableSpec.MAX_COLUMNS, spec.columnCount)
    }
}

class TableNavigationTest {

    private val spec = TableSpec.of(rows = 2, columns = 3)

    @Test
    fun tabMovesAcrossThenDown() {
        assertEquals(
            CellPosition(0, 1),
            TableNavigation.tab(spec, CellPosition(0, 0)).position,
        )
        assertEquals(
            CellPosition(1, 0),
            TableNavigation.tab(spec, CellPosition(0, 2)).position,
        )
    }

    @Test
    fun tabInTheLastCellAsksForANewRow() {
        // Without this a table is a fixed grid you need a menu to extend, which is not how anyone
        // fills one in.
        val move = TableNavigation.tab(spec, CellPosition(1, 2))
        assertTrue(move.needsNewRow)
        assertEquals(CellPosition(2, 0), move.position)
    }

    @Test
    fun shiftTabMovesBackAndThenUp() {
        assertEquals(
            CellPosition(0, 1),
            TableNavigation.shiftTab(spec, CellPosition(0, 2)).position,
        )
        assertEquals(
            CellPosition(0, 2),
            TableNavigation.shiftTab(spec, CellPosition(1, 0)).position,
        )
    }

    @Test
    fun shiftTabOutOfTheFirstCellLeavesTheTable() {
        val move = TableNavigation.shiftTab(spec, CellPosition(0, 0))
        assertNull(move.position)
        assertTrue(!move.needsNewRow)
    }

    @Test
    fun arrowsStopAtTheEdgesOfTheTable() {
        assertNull(TableNavigation.step(spec, CellPosition(0, 0), rows = -1, columns = 0))
        assertNull(TableNavigation.step(spec, CellPosition(1, 2), rows = 0, columns = 1))
        assertEquals(
            CellPosition(1, 1),
            TableNavigation.step(spec, CellPosition(0, 1), rows = 1, columns = 0),
        )
    }
}
