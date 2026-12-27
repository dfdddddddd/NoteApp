package com.example.noteapp.core.undo

import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.testDocument
import kotlin.test.Test
import kotlinx.coroutines.launch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UndoRedoTest {

    /**
     * Redoing a creation has to lift the tombstone that undo set. Without that, redrawing an
     * undone stroke would appear to do nothing at all - the stroke object would be recreated but
     * stay invisible.
     */
    @Test
    fun redoOfAStrokeBringsItBack() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        val stroke = document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

        assertTrue(document.undo())
        assertEquals(emptyList(), document.state.strokesOn(page))

        assertTrue(document.redo())
        assertEquals(listOf(stroke), document.state.strokesOn(page))
        assertFalse(document.state.isDeleted(stroke))
        assertEquals("d1", document.state.field(stroke, Fields.STROKE_DATA).let {
            (it as FieldValue.Text).value
        })
    }

    /**
     * Undo appends inverse operations rather than removing anything. That is what lets undo work
     * on a note another device is also editing: an undone edit is simply a later edit.
     */
    @Test
    fun undoAppendsOperationsInsteadOfRewritingHistory() {
        val (document, sink, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val operationsBefore = sink.operations.size

        document.setTitle("Changed")
        val afterEdit = sink.operations.size
        assertTrue(afterEdit > operationsBefore)

        document.undo()
        assertTrue(
            sink.operations.size > afterEdit,
            "undo should have committed new operations, not discarded old ones",
        )
    }

    /** A transaction that writes one field twice must unwind to the value before the first write. */
    @Test
    fun undoRestoresTheValueFromBeforeTheTransaction() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "original")

        document.edit("Rename twice") {
            setText(com.example.noteapp.core.oplog.DocumentState.ROOT, Fields.TITLE, "middle")
            setText(com.example.noteapp.core.oplog.DocumentState.ROOT, Fields.TITLE, "final")
        }
        assertEquals("final", document.state.noteTitle)

        assertTrue(document.undo())
        assertEquals("original", document.state.noteTitle)
    }

    @Test
    fun undoStackUnwindsManyTransactionsInOrder() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "v0")
        document.setTitle("v1")
        document.setTitle("v2")
        document.setTitle("v3")

        assertTrue(document.undo())
        assertEquals("v2", document.state.noteTitle)
        assertTrue(document.undo())
        assertEquals("v1", document.state.noteTitle)
        assertTrue(document.undo())
        assertEquals("v0", document.state.noteTitle)
    }

    @Test
    fun redoStackIsDroppedByANewEdit() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "v0")
        document.setTitle("v1")
        document.undo()
        assertTrue(document.undoManager.canRedo)

        document.setTitle("different")
        assertFalse(
            document.undoManager.canRedo,
            "a new edit must drop the redo stack - its intents were computed against other state",
        )
    }

    @Test
    fun undoOnAnEmptyStackIsHarmless() {
        val (document, _, _) = testDocument()
        assertFalse(document.undo())
        assertFalse(document.redo())
    }

    @Test
    fun labelsDescribeWhatWouldBeUndone() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

        assertEquals("Draw", document.undoManager.undoLabel)
        document.undo()
        assertEquals("Draw", document.undoManager.redoLabel)
    }

    @Test
    fun unlimitedHistoryKeepsEveryStep() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        repeat(500) { document.addStroke(page, "d$it", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY) }

        assertEquals(500, document.state.strokesOn(page).size)
        repeat(500) { assertTrue(document.undo(), "undo failed at step $it") }
        assertEquals(emptyList(), document.state.strokesOn(page))
    }

    @Test
    fun boundedHistoryDropsTheOldestEntries() {
        val manager = UndoManager(limit = 3)
        repeat(5) { index ->
            manager.record(
                RecordedTransaction(
                    label = "edit $index",
                    forward = listOf(
                        OpIntent.Set(
                            com.example.noteapp.core.oplog.DocumentState.ROOT,
                            "f",
                            FieldValue.Integer(index.toLong()),
                        ),
                    ),
                    inverse = listOf(
                        OpIntent.Set(
                            com.example.noteapp.core.oplog.DocumentState.ROOT,
                            "f",
                            FieldValue.Absent,
                        ),
                    ),
                ),
            )
        }
        assertEquals(3, manager.undoDepth)
        assertEquals("edit 4", manager.undoLabel)
    }

    /** Another view of the note looks again the moment it is told, before the edit has returned. */
    @Test
    fun whoeverIsToldOfAChangeAlreadySeesWhatCanBeUndone() {
        val (document, _, _) = com.example.noteapp.core.testDocument()
        val seen = mutableListOf<Pair<Boolean, Boolean>>()
        val watching = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined).launch {
            document.revision.collect { seen += document.undoManager.canUndo to document.undoManager.canRedo }
        }
        document.edit("One") { create("thing") }
        document.undo()
        document.redo()
        watching.cancel()
        assertEquals(listOf(false to false, true to false, false to true, true to false), seen)
    }
}
