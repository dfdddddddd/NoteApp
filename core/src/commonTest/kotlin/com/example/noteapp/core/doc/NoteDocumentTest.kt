package com.example.noteapp.core.doc

import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.testDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class NoteDocumentTest {

    /**
     * The counter two views of one note watch.
     *
     * Milestone 5 can open a note in two panes, and each pane keeps its own derived state - the
     * page list, the stroke count, how far the canvas reaches. Nothing told the second one to look
     * again, so a stroke drawn in the first did not appear in it.
     */
    @Test
    fun aCommittedTransactionBumpsTheRevision() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Shared")

        val before = document.revision.value
        document.setTitle("Renamed")

        assertTrue(document.revision.value > before, "a change must be observable")
    }

    /** A transaction that changed nothing is not a change, and must not provoke a repaint. */
    @Test
    fun anEmptyTransactionDoesNotBumpTheRevision() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Shared")

        val before = document.revision.value
        document.edit("nothing") { }

        assertEquals(before, document.revision.value)
    }

    @Test
    fun undoAndRedoBumpTheRevisionToo() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Shared")
        document.setTitle("Renamed")

        val afterEdit = document.revision.value
        assertTrue(document.undo())
        assertTrue(document.revision.value > afterEdit, "an undo changes the document")

        val afterUndo = document.revision.value
        assertTrue(document.redo())
        assertTrue(document.revision.value > afterUndo, "so does a redo")
    }

    @Test
    fun newNoteHasADocumentObjectAndExactlyOnePage() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Lecture 1")

        val state = document.state
        assertEquals(ObjectTypes.NOTE, state.typeOf(DocumentState.ROOT))
        assertEquals("Lecture 1", state.noteTitle)
        assertEquals(CanvasMode.PAGED, state.canvasMode)
        assertEquals(1, state.pageCount())
        assertEquals(PageSize.DEFAULT, state.pageSize(state.pages().single()))
    }

    @Test
    fun infiniteCanvasNoteAlsoHasOnePage() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "Mind map", canvasMode = CanvasMode.INFINITE_CANVAS)

        assertEquals(CanvasMode.INFINITE_CANVAS, document.state.canvasMode)
        assertEquals(1, document.state.pageCount())
    }

    @Test
    fun infiniteScrollNoteStoresItsAxisAndWidth() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(
            title = "Journal",
            canvasMode = CanvasMode.INFINITE_SCROLL,
            scrollAxis = ScrollAxis.HORIZONTAL,
            scrollWidthPoints = 400f,
        )
        assertEquals(ScrollAxis.HORIZONTAL, document.state.scrollAxis)
    }

    @Test
    fun pagesAppendInOrder() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val first = document.state.pages().single()
        val second = document.addPage()
        val third = document.addPage()

        assertEquals(listOf(first, second, third), document.state.pages())
    }

    @Test
    fun insertingAfterAPagePutsItInTheRightPlace() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val first = document.state.pages().single()
        val last = document.addPage()
        val middle = document.addPage(after = first)

        assertEquals(listOf(first, middle, last), document.state.pages())
    }

    /** Reordering must touch only the moved page - that is the whole point of fractional keys. */
    @Test
    fun movingAPageWritesOnlyThatPage() {
        val (document, sink, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val first = document.state.pages().single()
        val second = document.addPage()
        val third = document.addPage()

        val before = sink.transactions.size
        document.movePage(third, 0)

        val moveTransaction = sink.transactions[before]
        assertEquals(1, moveTransaction.size, "moving a page wrote more than one operation")
        assertEquals(listOf(third, first, second), document.state.pages())
    }

    @Test
    fun deletedPageDisappearsFromThePageList() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val first = document.state.pages().single()
        val second = document.addPage()

        document.deletePage(first)
        assertEquals(listOf(second), document.state.pages())
    }

    @Test
    fun duplicatingAPageCopiesContentButSharesStrokeGeometry() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        document.setPageBackground(page, BackgroundSpec.LINED_7MM)
        document.addStroke(page, "strokedata0001", BrushSpec.DEFAULT_BALLPOINT, RectPt(0f, 0f, 10f, 10f))
        document.addStroke(page, "strokedata0002", BrushSpec.DEFAULT_HIGHLIGHTER, RectPt(5f, 5f, 20f, 20f))

        val copy = document.duplicatePage(page)

        assertEquals(listOf(page, copy), document.state.pages())
        assertEquals(BackgroundPattern.LINED, document.state.background(copy).pattern)

        val originalData = document.state.strokesOn(page).map { document.state.strokeDataIdOf(it) }
        val copiedData = document.state.strokesOn(copy).map { document.state.strokeDataIdOf(it) }
        assertEquals(originalData, copiedData, "the copy must reference the same point files")
        assertNotEquals(
            document.state.strokesOn(page),
            document.state.strokesOn(copy),
            "the copy must have its own stroke objects",
        )
    }

    @Test
    fun strokesAppearInDrawOrder() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        val one = document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        val two = document.addStroke(page, "d2", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        val three = document.addStroke(page, "d3", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

        assertEquals(listOf(one, two, three), document.state.strokesOn(page))
        assertEquals(3, document.state.totalStrokeCount())
    }

    @Test
    fun erasingHidesStrokesAndIsOneUndoStep() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        val one = document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        val two = document.addStroke(page, "d2", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

        document.eraseStrokes(listOf(one, two))
        assertEquals(emptyList(), document.state.strokesOn(page))

        assertTrue(document.undo())
        assertEquals(listOf(one, two), document.state.strokesOn(page))
    }

    @Test
    fun oneStrokeIsOneTransactionAndOneUndoStep() {
        val (document, sink, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        val transactionsBefore = sink.transactions.size
        val undoDepthBefore = document.undoManager.undoDepth

        document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt(0f, 0f, 1f, 1f))

        assertEquals(transactionsBefore + 1, sink.transactions.size)
        assertEquals(undoDepthBefore + 1, document.undoManager.undoDepth)
    }

    @Test
    fun anEditThatChangesNothingCommitsNothing() {
        val (document, sink, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val transactionsBefore = sink.transactions.size
        val undoDepthBefore = document.undoManager.undoDepth

        document.edit("Nothing at all") { /* deliberately empty */ }

        assertEquals(transactionsBefore, sink.transactions.size)
        assertEquals(undoDepthBefore, document.undoManager.undoDepth)
    }

    @Test
    fun structuredFieldEditsMergeRatherThanReplace() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()

        // Simulate a newer build having written a property this one knows nothing about.
        document.edit("Future write") {
            setMergedJson(
                page,
                Fields.BACKGROUND,
                kotlinx.serialization.json.buildJsonObject {
                    put("pattern", kotlinx.serialization.json.JsonPrimitive("LINED"))
                    put("hologramDensity", kotlinx.serialization.json.JsonPrimitive(7))
                },
            )
        }

        document.setPageBackground(page, BackgroundSpec.DOTTED_5MM)

        val stored = document.state.field(page, Fields.BACKGROUND)
        val json = (stored as FieldValue.Json).value as kotlinx.serialization.json.JsonObject
        assertEquals("DOTTED", json["pattern"]?.let { (it as kotlinx.serialization.json.JsonPrimitive).content })
        assertTrue(
            json.containsKey("hologramDensity"),
            "editing a background dropped a property written by a newer build: $json",
        )
    }

    @Test
    fun titleChangesAreUndoable() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "First")
        document.setTitle("Second")
        assertEquals("Second", document.state.noteTitle)

        assertTrue(document.undo())
        assertEquals("First", document.state.noteTitle)

        assertTrue(document.redo())
        assertEquals("Second", document.state.noteTitle)
    }

    @Test
    fun clearPageHidesEverythingAndUndoBringsItBack() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote(title = "n")
        val page = document.state.pages().single()
        repeat(5) { document.addStroke(page, "d$it", BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY) }

        document.clearPage(page)
        assertEquals(emptyList(), document.state.contentOf(page))
        assertFalse(document.state.strokesOn(page).isNotEmpty())

        assertTrue(document.undo())
        assertEquals(5, document.state.strokesOn(page).size)
    }
}
