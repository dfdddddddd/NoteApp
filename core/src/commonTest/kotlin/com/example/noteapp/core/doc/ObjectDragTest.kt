package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.text.TableSpec
import kotlin.test.assertFalse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Dragging a text box or a table around its page, and the two ways that goes wrong. */
class ObjectDragTest {

    private val page = RectPt(0f, 0f, 595f, 842f)
    private val box = Transform(x = 100f, y = 100f, width = 200f, height = 80f)

    @Test
    fun aMoveIsTheTotalSinceTheDragBegan() {
        val moved = ObjectDrag.moved(box, dxPoints = 40f, dyPoints = -25f, within = page)

        assertEquals(140f, moved.x)
        assertEquals(75f, moved.y)
        assertEquals(200f, moved.width, "moving must not resize")
        assertEquals(80f, moved.height)
    }

    /**
     * Out to the edge and back is a round trip.
     *
     * This is why the drag is measured from an anchor rather than accumulated per event: an
     * accumulating drag clamps at the edge and then starts back from the clamped position, so the
     * object returns short of where it started by however far it was pushed past the edge.
     */
    @Test
    fun draggingPastTheEdgeAndBackReturnsToWhereItStarted() {
        val pushed = ObjectDrag.moved(box, dxPoints = 2_000f, dyPoints = 0f, within = page)
        assertTrue(pushed.x < 2_100f, "it should have been held at the edge")

        val returned = ObjectDrag.moved(box, dxPoints = 0f, dyPoints = 0f, within = page)
        assertEquals(box, returned)
    }

    @Test
    fun anObjectCannotBeDraggedCompletelyOffThePage() {
        val far = ObjectDrag.moved(box, dxPoints = 5_000f, dyPoints = 5_000f, within = page)

        assertTrue(far.x < page.right, "the left edge should still be on the paper")
        assertTrue(far.y < page.bottom)
        assertEquals(page.right - ObjectDrag.KEEP_ON_PAGE_POINTS, far.x)
        assertEquals(page.bottom - ObjectDrag.KEEP_ON_PAGE_POINTS, far.y)
    }

    @Test
    fun anObjectMayHangOffTheLeftButNotDisappear() {
        val far = ObjectDrag.moved(box, dxPoints = -5_000f, dyPoints = 0f, within = page)

        assertEquals(page.left - (box.width - ObjectDrag.KEEP_ON_PAGE_POINTS), far.x)
    }

    @Test
    fun anUnboundedCanvasHasNoEdgeToHoldOntoLeft() {
        val far = ObjectDrag.moved(box, dxPoints = -5_000f, dyPoints = 0f, within = null)

        assertEquals(-4_900f, far.x)
    }

    // ------------------------------------------------------------------ resizing

    @Test
    fun aResizeKeepsTheTopLeftCornerWhereItIs() {
        val resized = ObjectDrag.resized(box, dWidthPoints = 50f, dHeightPoints = 30f, within = page)

        assertEquals(100f, resized.x)
        assertEquals(100f, resized.y)
        assertEquals(250f, resized.width)
        assertEquals(110f, resized.height)
    }

    @Test
    fun anObjectCannotBeShrunkToNothing() {
        val resized = ObjectDrag.resized(box, -5_000f, -5_000f, within = page)

        assertEquals(ObjectDrag.MIN_SIZE_POINTS, resized.width)
        assertEquals(ObjectDrag.MIN_SIZE_POINTS, resized.height)
    }

    @Test
    fun aResizeStopsAtTheEdgeOfThePage() {
        val resized = ObjectDrag.resized(box, 5_000f, 5_000f, within = page)

        assertEquals(page.right, resized.x + resized.width)
        assertEquals(page.bottom, resized.y + resized.height)
    }

    /**
     * A box with no stored height is as tall as its text; a sideways drag must not pin it.
     *
     * Storing a height here would stop the box growing as it is typed into, which is the whole
     * point of a text box.
     */
    @Test
    fun aGrowingBoxKeepsItsUnsetHeightWhenOnlyTheWidthIsDragged() {
        val growing = Transform(x = 10f, y = 10f, width = 120f, height = 0f)

        val resized = ObjectDrag.resized(growing, dWidthPoints = 40f, dHeightPoints = 0f, within = page)

        assertEquals(160f, resized.width)
        assertEquals(0f, resized.height, "the height should still be the text's business")
    }
}

/** Locking a placed object, which the edits themselves honour rather than only the handles. */
class ObjectLockTest {

    private fun lockedTableNote(): Triple<NoteDocument, ObjectId, Transform> {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val table = document.addTable(
            page = document.state.firstPage()!!,
            bounds = RectPt(0f, 0f, 360f, 72f),
            spec = TableSpec.of(rows = 2, columns = 2),
        )
        return Triple(document, table, document.state.transformOfObject(table))
    }

    @Test
    fun anUnlockedObjectMovesAsUsual() {
        val (document, table, before) = lockedTableNote()

        document.setObjectTransform(table, before.copy(x = 50f, y = 60f))

        assertEquals(50f, document.state.transformOfObject(table).x)
    }

    @Test
    fun aLockedObjectCannotBeMovedOrResized() {
        val (document, table, before) = lockedTableNote()
        document.setObjectLocked(table, true)

        document.setObjectTransform(table, before.copy(x = 999f, y = 999f))

        assertEquals(before, document.state.transformOfObject(table), "a lock was ignored")
    }

    @Test
    fun aLockedTableCannotBeReshaped() {
        val (document, table, _) = lockedTableNote()
        val before = document.state.tableSpecOf(table)
        document.setObjectLocked(table, true)

        document.setTableSpec(table, before.withColumnWidth(0, 300f))
        document.insertTableRow(table, 1)
        document.deleteTableColumn(table, 0)

        assertEquals(before, document.state.tableSpecOf(table))
        assertEquals(4, document.state.cellIdsOf(table).size, "cells were added or removed")
    }

    /** A one-way door would be a way of losing work, so unlocking always works. */
    @Test
    fun unlockingGivesItBack() {
        val (document, table, before) = lockedTableNote()
        document.setObjectLocked(table, true)
        document.setObjectLocked(table, false)

        document.setObjectTransform(table, before.copy(x = 50f))

        assertEquals(50f, document.state.transformOfObject(table).x)
    }

    /** Locking is an edit like any other, so it undoes. */
    @Test
    fun aLockCanBeUndone() {
        val (document, table, before) = lockedTableNote()
        document.setObjectLocked(table, true)

        document.undoManager.canUndo.let { assertTrue(it) }
        document.undo()

        assertFalse(document.state.isLocked(table))
        document.setObjectTransform(table, before.copy(x = 50f))
        assertEquals(50f, document.state.transformOfObject(table).x)
    }
}
