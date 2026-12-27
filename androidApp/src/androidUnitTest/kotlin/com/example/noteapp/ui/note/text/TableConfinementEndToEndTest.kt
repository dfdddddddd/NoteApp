package com.example.noteapp.ui.note.text

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addTable
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.tablesOn
import com.example.noteapp.core.doc.textBoxesOn
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A table held on its page, through the real controller and the real document.
 *
 * The report: *make the table confined to the page, so I can't expand the last or first column
 * outside of the page.* The rule itself is `TableConfinement`, tested on its own; what these ask is
 * whether every route a table could leave by actually goes through it.
 *
 * The page is A4, 595 points wide, and the table sits in the middle of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TableConfinementEndToEndTest {

    private val pageWidth = 595f

    private fun fixture() = CanvasInputFixture(withText = true)

    /** Three 100-point columns at x=100: 300 wide, ending at 400, with 195 to spare. */
    private fun CanvasInputFixture.addTable(): ObjectId {
        val id = note.document.addTable(
            page = pageIds.first(),
            bounds = RectPt(100f, 100f, 400f, 160f),
            spec = TableSpec(columnWidthsPoints = listOf(100f, 100f, 100f), rowCount = 2),
        )
        syncText()
        return id
    }

    private fun CanvasInputFixture.rightEdge(table: ObjectId): Float =
        note.state.transformOfObject(table).x + note.state.tableSpecOf(table).totalWidthPoints

    // ------------------------------------------------------------------ the last column

    @Test
    fun theLastColumnStopsAtThePagesRightEdge() {
        val f = fixture()
        val table = f.addTable()

        f.textController!!.setColumnWidth(table, 2, requested = 5_000f, f.layout, "drag")

        assertTrue(f.rightEdge(table) <= pageWidth + 0.5f, "ran off to ${f.rightEdge(table)}")
        assertEquals(
            pageWidth,
            f.rightEdge(table),
            absoluteTolerance = 0.5f,
            message = "it should reach the edge",
        )
    }

    /** Widening the *first* column pushes every other one right, so it is held by the same edge. */
    @Test
    fun theFirstColumnStopsAtThePagesRightEdgeToo() {
        val f = fixture()
        val table = f.addTable()

        f.textController!!.setColumnWidth(table, 0, requested = 5_000f, f.layout, "drag")

        assertTrue(f.rightEdge(table) <= pageWidth + 0.5f, "ran off to ${f.rightEdge(table)}")
        // The other two columns are untouched: only the dragged border moved.
        val spec = f.note.state.tableSpecOf(table)
        assertEquals(100f, spec.columnWidth(1))
        assertEquals(100f, spec.columnWidth(2))
    }

    @Test
    fun aColumnCanStillBeNarrowed() {
        val f = fixture()
        val table = f.addTable()

        f.textController!!.setColumnWidth(table, 1, requested = 60f, f.layout, "drag")

        assertEquals(60f, f.note.state.tableSpecOf(table).columnWidth(1))
    }

    // ------------------------------------------------------------------ moving

    @Test
    fun aTableCannotBeDraggedOffTheRightOfThePage() {
        val f = fixture()
        val table = f.addTable()
        val from = f.note.state.transformOfObject(table)

        f.textController!!.moveObject(table, from.copy(x = 3_000f), f.layout, "drag")

        assertTrue(f.rightEdge(table) <= pageWidth + 0.5f, "ran off to ${f.rightEdge(table)}")
    }

    @Test
    fun aTableCannotBeDraggedOffTheLeftOfThePage() {
        val f = fixture()
        val table = f.addTable()
        val from = f.note.state.transformOfObject(table)

        f.textController!!.moveObject(table, from.copy(x = -500f), f.layout, "drag")

        assertEquals(0f, f.note.state.transformOfObject(table).x, "the first column left the page")
    }

    @Test
    fun aTableCannotBeDraggedOffTheBottomOfThePage() {
        val f = fixture()
        val table = f.addTable()
        val from = f.note.state.transformOfObject(table)

        f.textController!!.moveObject(table, from.copy(y = 9_000f), f.layout, "drag")

        val pageHeight = f.pageSize.heightPoints
        assertTrue(
            f.note.state.transformOfObject(table).y < pageHeight - 20f,
            "the table is off the bottom of the page",
        )
    }

    /**
     * A text box keeps its old, looser rule: a label half in the margin is a real thing to
     * want.
     */
    @Test
    fun aTextBoxMayStillHangIntoTheMargin() {
        val f = fixture()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(100f, 100f, 220f, 140f))
        f.syncText()
        val from = f.note.state.transformOfObject(box)

        f.textController!!.moveObject(box, from.copy(x = 560f), f.layout, "drag")

        assertEquals(560f, f.note.state.transformOfObject(box).x, "a box was pulled in too")
    }

    // ------------------------------------------------------------------ rows

    @Test
    fun aRowCannotBeStretchedPastTheBottomOfThePage() {
        val f = fixture()
        val table = f.addTable()

        f.textController!!.setRowMinHeight(table, 1, requested = 50_000f, f.layout, "drag")

        val info = assertNotNull(f.textController!!.describe(table, f.layout))
        val bottom = f.note.state.transformOfObject(table).y +
            info.rowHeightsPoints.sum() - info.rowHeightsPoints[1] +
            f.note.state.tableSpecOf(table).rowMinHeight(1)
        assertTrue(bottom <= f.pageSize.heightPoints + 1f, "the table ends at $bottom")
    }

    // ------------------------------------------------------------------ insert column

    @Test
    fun insertingColumnsNeverPushesTheTableOffThePage() {
        val f = fixture()
        val table = f.addTable()

        repeat(8) {
            f.textController!!.insertColumnKeepingOnPage(table, 3, f.layout)
            f.syncText()
        }

        assertEquals(11, f.note.state.tableSpecOf(table).columnCount)
        assertTrue(f.rightEdge(table) <= pageWidth + 0.5f, "ran off to ${f.rightEdge(table)}")
        assertTrue(f.note.state.transformOfObject(table).x >= 0f)
    }

    // ------------------------------------------------------------------ the lock holds too

    @Test
    fun aLockedTableDoesNotMoveOrWiden() {
        val f = fixture()
        val table = f.addTable()
        f.note.document.setObjectLocked(table, true)
        val before = f.note.state.tableSpecOf(table)

        f.textController!!.setColumnWidth(table, 0, 250f, f.layout, "drag")

        assertEquals(before, f.note.state.tableSpecOf(table))
    }

    // ------------------------------------------------------------------ the menu's Edit and Delete

    @Test
    fun editPutsTheCaretInTheTablesFirstCell() {
        val f = fixture()
        val table = f.addTable()
        f.textController!!.selectObject(table)
        assertFalse(f.textController!!.isEditing)

        assertTrue(f.textController!!.editSelected())

        assertTrue(f.textController!!.isEditing)
        assertEquals(table, f.textController!!.describe(table, f.layout)?.id)
        assertTrue(f.textController!!.describe(table, f.layout)!!.editing)
    }

    @Test
    fun editRefusesALockedTable() {
        val f = fixture()
        val table = f.addTable()
        f.textController!!.selectObject(table)
        f.note.document.setObjectLocked(table, true)

        assertFalse(f.textController!!.editSelected())
        assertFalse(f.textController!!.isEditing)
    }

    @Test
    fun editWithNothingSelectedDoesNothing() {
        val f = fixture()
        f.addTable()

        assertFalse(f.textController!!.editSelected())
    }

    @Test
    fun deleteRemovesTheTableAndItsSelection() {
        val f = fixture()
        val table = f.addTable()
        f.textController!!.selectObject(table)

        assertTrue(f.textController!!.deleteObject(table))

        assertFalse(table in f.note.state.tablesOn(f.pageIds.first()))
        assertEquals(null, f.textController!!.selectedObjectId, "the selection points at nothing")
    }

    @Test
    fun deletingATableTheCaretIsInLeavesEditing() {
        val f = fixture()
        val table = f.addTable()
        f.textController!!.selectObject(table)
        f.textController!!.editSelected()
        assertTrue(f.textController!!.isEditing)

        f.textController!!.deleteObject(table)

        assertFalse(f.textController!!.isEditing, "the caret is in a table that is gone")
    }

    @Test
    fun aDeletedTableComesBackOnUndo() {
        val f = fixture()
        val table = f.addTable()
        f.textController!!.deleteObject(table)

        f.note.document.undo()

        assertTrue(table in f.note.state.tablesOn(f.pageIds.first()))
    }

    @Test
    fun aLockedTableCannotBeDeleted() {
        val f = fixture()
        val table = f.addTable()
        f.note.document.setObjectLocked(table, true)

        assertFalse(f.textController!!.deleteObject(table))
        assertTrue(table in f.note.state.tablesOn(f.pageIds.first()))
    }

    @Test
    fun aTextBoxCanBeDeletedToo() {
        val f = fixture()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(100f, 100f, 220f, 140f))
        f.syncText()

        assertTrue(f.textController!!.deleteObject(box))

        assertFalse(box in f.note.state.textBoxesOn(f.pageIds.first()))
    }
}
