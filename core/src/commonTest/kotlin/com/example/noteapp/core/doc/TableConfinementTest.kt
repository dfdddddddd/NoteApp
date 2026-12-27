package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.text.TableSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeping a table on its page.
 *
 * The report behind it: *make the table confined to the page, so I can't expand the last or first
 * column outside of the page.* Each test is one route by which a table could leave, and the page
 * is deliberately small and round so the arithmetic reads off the page.
 */
class TableConfinementTest {

    private val page = RectPt(0f, 0f, 600f, 800f)

    /** Three 100-point columns: 300 wide, with 300 points of page to its right. */
    private val spec = TableSpec(columnWidthsPoints = listOf(100f, 100f, 100f), rowCount = 2)

    // ------------------------------------------------------------------ moving

    @Test
    fun aTableCannotBeMovedPastTheRightEdge() {
        val moved = TableConfinement.confined(Transform(x = 900f, y = 50f), 300f, 80f, page)

        assertEquals(300f, moved.x, "its right edge should rest on the page's: 600")
        assertEquals(50f, moved.y)
    }

    @Test
    fun aTableCannotBeMovedPastTheLeftEdge() {
        val moved = TableConfinement.confined(Transform(x = -200f, y = 50f), 300f, 80f, page)

        assertEquals(0f, moved.x, "the whole of the first column should stay on the page")
    }

    @Test
    fun aTableCannotBeMovedOffTheTopOrBottom() {
        val above = TableConfinement.confined(Transform(x = 0f, y = -90f), 300f, 80f, page)
        val below = TableConfinement.confined(Transform(x = 0f, y = 9_000f), 300f, 80f, page)

        assertEquals(0f, above.y)
        assertEquals(720f, below.y)
    }

    @Test
    fun aTableInsideThePageIsLeftWhereItIs() {
        val here = Transform(x = 120f, y = 140f, width = 300f, height = 80f)

        assertEquals(here, TableConfinement.confined(here, 300f, 80f, page))
    }

    /** There is no position that fits it, so its first column and row stay visible. */
    @Test
    fun aTableLargerThanThePageIsPinnedToTheNearEdge() {
        val moved = TableConfinement.confined(Transform(x = 250f, y = 250f), 900f, 1_200f, page)

        assertEquals(0f, moved.x)
        assertEquals(0f, moved.y)
    }

    @Test
    fun anUnboundedCanvasHasNoEdge() {
        val far = Transform(x = 9_000f, y = -4_000f)

        assertEquals(far, TableConfinement.confined(far, 300f, 80f, null))
    }

    // ------------------------------------------------------------------ column borders

    /** The last column: this is the one that ran off the page on the right. */
    @Test
    fun theLastColumnCannotBeWidenedPastTheRightEdge() {
        // Table at x=100, 300 wide: right edge at 400, so 200 points of page to spare. The last
        // column is 100 now and may take all of it.
        val width = TableConfinement.columnWidth(
            spec,
            column = 2,
            requested = 900f,
            tableLeft = 100f,
            within = page,
        )

        assertEquals(300f, width)
        assertEquals(600f, 100f + spec.withColumnWidth(2, width).totalWidthPoints, "right edge")
    }

    /**
     * Widening *any* column pushes the ones after it right, so the first column is limited by the
     * same edge. The columns beside it keep their widths: the dragged border is what moves.
     */
    @Test
    fun theFirstColumnCannotBeWidenedPastTheRightEdgeEither() {
        val width = TableConfinement.columnWidth(
            spec,
            column = 0,
            requested = 900f,
            tableLeft = 100f,
            within = page,
        )

        // The other two columns are 200 wide and the table starts at 100: 600 - 100 - 200.
        assertEquals(300f, width)
        val resulting = spec.withColumnWidth(0, width)
        assertEquals(600f, 100f + resulting.totalWidthPoints, "the edge rests on the page's")
    }

    @Test
    fun aColumnMayStillBeNarrowed() {
        assertEquals(40f, TableConfinement.columnWidth(spec, 1, 40f, 100f, page))
    }

    @Test
    fun aColumnCannotBeNarrowedBelowItsMinimum() {
        assertEquals(
            TableSpec.MIN_COLUMN_POINTS,
            TableConfinement.columnWidth(spec, 1, 1f, 100f, page),
        )
    }

    @Test
    fun aColumnOnAnUnboundedCanvasIsOnlyLimitedByTheModel() {
        assertEquals(2_000f, TableConfinement.columnWidth(spec, 0, 2_000f, 100f, null))
    }

    /**
     * A table already wider than its page can shrink but not grow.
     *
     * A note written before this rule can hold one, and snapping it shut the moment it is touched
     * would be a surprise. It is held where it is instead: narrowing works, widening does not.
     */
    @Test
    fun anOversizedTableMayShrinkButNotGrow() {
        val wide = TableSpec(columnWidthsPoints = listOf(400f, 400f), rowCount = 1)

        assertEquals(400f, TableConfinement.columnWidth(wide, 0, 600f, 0f, page), "it grew")
        val narrowed = TableConfinement.columnWidth(wide, 0, 250f, 0f, page)
        assertEquals(250f, narrowed, "it could not shrink")
    }

    // ------------------------------------------------------------------ row borders

    @Test
    fun aRowCannotBeStretchedPastTheBottomOfThePage() {
        val heights = listOf(30f, 30f)
        // Table at y=700: 60 tall, so 40 points of room below it, and the row is already 30.
        val height = TableConfinement.rowMinHeight(1, 500f, heights, tableTop = 700f, within = page)

        assertEquals(70f, height, "30 for the other row + 70 = the 100 points left below y=700")
    }

    @Test
    fun aRowMayStillBeMadeShorter() {
        assertEquals(12f, TableConfinement.rowMinHeight(0, 12f, listOf(30f, 30f), 100f, page))
    }

    @Test
    fun aRowOnAnUnboundedCanvasIsOnlyLimitedByTheModel() {
        assertEquals(900f, TableConfinement.rowMinHeight(0, 900f, listOf(30f), 100f, null))
    }

    // ------------------------------------------------------------------ inserting a column

    @Test
    fun aTableThatFitsIsNotRescaled() {
        assertEquals(spec, TableConfinement.fittedWidth(spec, 600f))
    }

    @Test
    fun aTableThatDoesNotFitIsScaledDownTogether() {
        val four = spec.withColumnInserted(1).withColumnWidth(0, 200f) // 200,100,100,100 = 500

        val fitted = TableConfinement.fittedWidth(four, 250f)

        assertEquals(250f, fitted.totalWidthPoints, absoluteTolerance = 0.5f)
        // The ratios the user set are kept: the first column is still twice any other.
        assertEquals(
            fitted.columnWidth(1) * 2f,
            fitted.columnWidth(0),
            absoluteTolerance = 0.5f,
        )
    }

    @Test
    fun scalingNeverTakesAColumnBelowItsMinimum() {
        val many = TableSpec(columnWidthsPoints = List(40) { 100f }, rowCount = 1)

        val fitted = TableConfinement.fittedWidth(many, 300f)

        assertTrue(fitted.columnWidthsPoints.all { it >= TableSpec.MIN_COLUMN_POINTS })
    }
}

/** The two document edits that carry the rule: inserting a column, and deleting an object. */
class TableConfinementEditsTest {

    private val page = RectPt(0f, 0f, 600f, 800f)

    private fun tableAt(
        x: Float,
        columns: Int = 3,
        columnWidth: Float = 150f,
    ): Triple<NoteDocument, ObjectId, ObjectId> {
        val (document, _, _) = com.example.noteapp.core.testDocument()
        document.initialiseNewNote("Note")
        val pageId = document.state.firstPage()!!
        val spec = TableSpec(columnWidthsPoints = List(columns) { columnWidth }, rowCount = 2)
        val table = document.addTable(pageId, RectPt(x, 40f, x + spec.totalWidthPoints, 100f), spec)
        return Triple(document, pageId, table)
    }

    /** 3 x 100 = 300 wide at x=100 ends at 400; a fourth column ends at 500, inside 600. */
    @Test
    fun anInsertedColumnThatFitsLeavesTheTableWhereItWas() {
        val (document, _, table) = tableAt(x = 100f, columnWidth = 100f)

        document.insertTableColumn(table, 3, within = page)

        assertEquals(4, document.state.tableSpecOf(table).columnCount)
        assertEquals(100f, document.state.transformOfObject(table).x)
        assertEquals(400f, document.state.tableSpecOf(table).totalWidthPoints)
    }

    @Test
    fun anInsertedColumnThatWouldOverflowScalesTheTableToFit() {
        val (document, _, table) = tableAt(x = 0f, columns = 4, columnWidth = 150f) // 600 wide

        document.insertTableColumn(table, 4, within = page)

        val spec = document.state.tableSpecOf(table)
        assertEquals(5, spec.columnCount)
        assertTrue(spec.totalWidthPoints <= 600.5f, "still ${spec.totalWidthPoints} wide")
        assertTrue(document.state.transformOfObject(table).x + spec.totalWidthPoints <= 600.5f)
    }

    /** A table that is not at the left edge has to slide back as well as shrink. */
    @Test
    fun aTableNearTheRightEdgeIsSlidBackWhenItIsWidened() {
        val (document, _, table) = tableAt(x = 150f, columns = 3, columnWidth = 150f) // 150..600

        document.insertTableColumn(table, 3, within = page)

        val right = document.state.transformOfObject(table).x +
            document.state.tableSpecOf(table).totalWidthPoints
        assertTrue(right <= 600.5f, "the right edge is at $right")
    }

    @Test
    fun withoutAPageTheColumnIsJustInserted() {
        val (document, _, table) = tableAt(x = 500f)

        document.insertTableColumn(table, 0, within = null)

        assertEquals(600f, document.state.tableSpecOf(table).totalWidthPoints)
        assertEquals(500f, document.state.transformOfObject(table).x)
    }

    @Test
    fun insertingAColumnIsOneUndoStepEvenWhenItAlsoMovesTheTable() {
        val (document, _, table) = tableAt(x = 150f)
        val before = document.state.tableSpecOf(table)

        document.insertTableColumn(table, 3, within = page)
        document.undo()

        assertEquals(before, document.state.tableSpecOf(table))
        assertEquals(150f, document.state.transformOfObject(table).x)
    }

    // ------------------------------------------------------------------ delete

    @Test
    fun aTableCanBeDeletedAndTheDeleteUndone() {
        val (document, pageId, table) = tableAt(x = 40f)
        assertTrue(table in document.state.tablesOn(pageId))

        document.deleteTextObject(table, "Delete table")
        assertTrue(table !in document.state.tablesOn(pageId), "the table is still there")

        document.undo()
        assertTrue(table in document.state.tablesOn(pageId), "the delete did not undo")
    }

    /** A lock that stopped nudging but allowed removal would protect the wrong half. */
    @Test
    fun aLockedTableCannotBeDeleted() {
        val (document, pageId, table) = tableAt(x = 40f)
        document.setObjectLocked(table, true)

        document.deleteTextObject(table)

        assertTrue(table in document.state.tablesOn(pageId), "a locked table was deleted")
    }
}
