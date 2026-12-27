package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.boundsOf
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.brushOf
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOf
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Selections, against a real (in-memory) note rather than a mock: the operations have to land in
 * the journal, the cache has to notice them, and one gesture has to be one undo step. Those are
 * exactly the properties a mock would let through.
 */
class SelectionSessionTest {

    private class Fixture(val clipboard: StrokeClipboard = StrokeClipboard()) {
        val fileSystem = newFakeFileSystem()
        val clock = FakeClock()
        val store = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(11))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000002"), ACTOR_A, "Select")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val selection = SelectionSession(cache, committer, clipboard)
        val page: ObjectId get() = note.state.pages().single()

        /** A short horizontal stroke at [y], from [from] to [to]. */
        fun line(y: Float, from: Float = 0f, to: Float = 40f): StrokePoints {
            val count = ((to - from) / 2f).toInt() + 1
            return StrokePoints(
                x = FloatArray(count) { from + it * 2f },
                y = FloatArray(count) { y },
                pressure = FloatArray(count) { 0.5f },
                timeOffsetsMillis = IntArray(count) { it * 8 },
                startTimeMillis = clock.nowMillis(),
            )
        }

        fun draw(
            y: Float,
            from: Float = 0f,
            to: Float = 40f,
            brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT,
        ): ObjectId = assertNotNull(committer.commitStroke(page, line(y, from, to), brush))

        /** Two strokes 100 pt apart, so the selection has height as well as width. */
        fun drawBlock(): List<ObjectId> = listOf(draw(y = 20f), draw(y = 120f))

        fun lassoAround(left: Float, top: Float, right: Float, bottom: Float): Int {
            selection.beginRectangle(page, left, top)
            selection.extendLasso(right, bottom)
            return selection.commitLasso()
        }
    }

    @Test
    fun whatIsErasedIsNoLongerSelected() {
        val fixture = Fixture()
        val (first, second) = fixture.drawBlock()
        fixture.selection.selectStrokes(fixture.page, listOf(first, second))
        var told = 0
        fixture.selection.onChanged = { told++ }

        fixture.committer.eraseWholeStrokes(fixture.page, listOf(first))
        assertTrue(fixture.selection.forgetErased())
        assertEquals(setOf(second), fixture.selection.selectedIds)
        assertEquals(1, told)

        assertFalse(fixture.selection.forgetErased(), "nothing more was erased")
        assertEquals(1, told)

        fixture.committer.eraseWholeStrokes(fixture.page, listOf(second))
        assertTrue(fixture.selection.forgetErased())
        assertTrue(fixture.selection.isEmpty)
    }

    @Test
    fun aPasteGoesInTheMiddleOfWhatIsSeenAndStaysOnThePaper() {
        val fixture = Fixture()
        fixture.drawBlock()
        fixture.selection.selectAll(fixture.page)
        assertTrue(fixture.selection.copy())
        val size = fixture.clipboard.content!!.bounds
        val paper = RectPt(0f, 0f, 595f, 842f)

        val seen = RectPt(100f, 200f, 500f, 700f)
        val (x, y) = fixture.clipboard.placeFor(fixture.page, seen, paper)!!
        assertEquals(300f, x + size.width / 2f, 0.01f)
        assertEquals(450f, y + size.height / 2f, 0.01f)

        val again = fixture.clipboard.placeFor(fixture.page, seen, paper)!!
        assertTrue(again.first > x && again.second > y, "the second copy lies on the first")
        assertEquals(x, fixture.clipboard.placeFor(fixture.page, seen.movedBy(0f, 1f), paper)!!.first, 0.01f)

        val corner = fixture.clipboard.placeFor(fixture.page, RectPt(560f, 820f, 595f, 842f), paper)!!
        assertEquals(595f, corner.first + size.width, 0.01f)
        assertEquals(842f, corner.second + size.height, 0.01f)
        val outside = fixture.clipboard.placeFor(fixture.page, RectPt(-300f, -300f, -200f, -200f), paper)!!
        assertEquals(0f to 0f, outside)

        assertTrue(fixture.selection.paste(fixture.page, x, y))
        assertEquals(2, fixture.selection.count)
        assertEquals(x, fixture.selection.bounds()!!.left, 0.01f)
    }

    @Test
    fun aRectangleSelectionTakesWhatIsInsideIt() {
        val fixture = Fixture()
        val inside = fixture.draw(y = 20f)
        fixture.draw(y = 400f)

        val caught = fixture.lassoAround(-10f, -10f, 100f, 100f)

        assertEquals(1, caught)
        assertEquals(setOf(inside), fixture.selection.selectedIds)
    }

    @Test
    fun aLoopThatEnclosesNothingClearsTheSelection() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        assertEquals(1, fixture.selection.count)

        // A tap: begin and commit without travelling.
        fixture.selection.beginLasso(fixture.page, 500f, 500f)
        assertEquals(0, fixture.selection.commitLasso())
        assertTrue(fixture.selection.isEmpty)
    }

    @Test
    fun tappingAStrokeSelectsIt() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)

        assertTrue(fixture.selection.selectAt(fixture.page, 20f, 20f))
        assertEquals(setOf(stroke), fixture.selection.selectedIds)

        assertFalse(fixture.selection.selectAt(fixture.page, 20f, 600f))
        assertTrue(fixture.selection.isEmpty, "tapping empty paper clears the selection")
    }

    @Test
    fun selectAllTakesThePage() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.draw(y = 60f)
        assertEquals(2, fixture.selection.selectAll(fixture.page))
    }

    // ----------------------------------------------------------------- dragging

    /**
     * The arrangement that makes a drag feel right and still undo correctly: nothing is written
     * until the finger lifts, and the renderer is told what the result will be meanwhile.
     */
    @Test
    fun aDragIsNotWrittenUntilTheFingerLifts() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        val before = fixture.note.state.transformOf(stroke)

        val boundsBefore = assertNotNull(fixture.selection.bounds())
        fixture.selection.beginDrag(SelectionHandle.MOVE, 20f, 20f)
        fixture.selection.dragTo(120f, 70f)

        assertEquals(before, fixture.note.state.transformOf(stroke), "written too early")
        // But the preview already shows where it is going.
        val previewed = assertNotNull(fixture.selection.bounds())
        assertEquals(boundsBefore.left + 100f, previewed.left, absoluteTolerance = 0.5f)

        assertTrue(fixture.selection.endDrag())
        assertEquals(100f, fixture.note.state.transformOf(stroke).tx, absoluteTolerance = 0.01f)
        assertEquals(50f, fixture.note.state.transformOf(stroke).ty, absoluteTolerance = 0.01f)
    }

    @Test
    fun aMovedStrokeIsWhereItWasPutAsFarAsTheCacheIsConcerned() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        fixture.selection.beginDrag(SelectionHandle.MOVE, 20f, 20f)
        fixture.selection.dragTo(20f, 320f)
        fixture.selection.endDrag()

        // The cache has reloaded it with the transform baked in, so the eraser and the lasso find
        // it in its new place rather than its old one.
        val moved = fixture.cache.strokesInDrawOrder(fixture.page).single()
        assertEquals(320f, moved.points.y[0], absoluteTolerance = 0.01f)
        assertTrue(fixture.cache.candidatesNear(fixture.page, 20f, 320f, 10f).isNotEmpty())
        assertTrue(fixture.cache.candidatesNear(fixture.page, 20f, 20f, 10f).isEmpty())
    }

    @Test
    fun oneDragIsOneUndoStep() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        fixture.selection.beginDrag(SelectionHandle.MOVE, 20f, 20f)
        fixture.selection.dragTo(50f, 20f)
        fixture.selection.dragTo(80f, 20f)
        fixture.selection.dragTo(120f, 20f)
        fixture.selection.endDrag()

        fixture.note.document.undo()
        assertTrue(fixture.note.state.transformOf(stroke).isIdentity, "one undo should be enough")
    }

    @Test
    fun aDragThatWentNowhereIsNotAnUndoStep() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        fixture.selection.beginDrag(SelectionHandle.MOVE, 20f, 20f)

        assertFalse(fixture.selection.endDrag())
    }

    @Test
    fun aCornerDragResizesAndLeavesTheOppositeCornerAlone() {
        val fixture = Fixture()
        fixture.draw(y = 20f, from = 0f, to = 40f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        val before = assertNotNull(fixture.selection.bounds())

        fixture.selection.beginDrag(SelectionHandle.BOTTOM_RIGHT, before.right, before.bottom)
        fixture.selection.dragTo(before.right + before.width, before.bottom)
        val after = assertNotNull(fixture.selection.bounds())

        assertEquals(before.left, after.left, absoluteTolerance = 0.5f)
        assertEquals(before.top, after.top, absoluteTolerance = 0.5f)
        assertEquals(before.width * 2f, after.width, absoluteTolerance = 1f)
    }

    /** A mirrored block of handwriting is never what was meant, and a flat one cannot be grabbed. */
    @Test
    fun aSelectionDraggedThroughItselfDoesNotInvert() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        val before = assertNotNull(fixture.selection.bounds())

        fixture.selection.beginDrag(SelectionHandle.BOTTOM_RIGHT, before.right, before.bottom)
        fixture.selection.dragTo(before.left - 500f, before.top - 500f)
        val after = assertNotNull(fixture.selection.bounds())

        assertTrue(after.width >= SelectionSession.MIN_EXTENT_POINTS - 0.01f, "width ${after.width}")
        assertTrue(after.height >= SelectionSession.MIN_EXTENT_POINTS - 0.01f)
    }

    /** Resizing has to thicken the pen with it, or a scaled-up word looks like a different pen. */
    @Test
    fun resizingScalesTheLineWeightToo() {
        val fixture = Fixture()
        fixture.drawBlock()
        fixture.lassoAround(-10f, -10f, 200f, 200f)
        val drawnWidth = fixture.cache.strokesInDrawOrder(fixture.page).first().brush.sizePoints
        val before = assertNotNull(fixture.selection.bounds())

        fixture.selection.beginDrag(SelectionHandle.BOTTOM_RIGHT, before.right, before.bottom)
        fixture.selection.dragTo(
            before.left + before.width * 4f,
            before.top + before.height * 4f,
        )
        fixture.selection.endDrag()

        val after = fixture.cache.strokesInDrawOrder(fixture.page).first()
        assertEquals(drawnWidth * 4f, after.brush.sizePoints, absoluteTolerance = 0.2f)
        // The stored brush is untouched, so undo restores the original weight exactly.
        assertEquals(drawnWidth, after.storedBrush.sizePoints, absoluteTolerance = 0.001f)
    }

    @Test
    fun rotationTurnsTheSelectionAboutItsCentre() {
        val fixture = Fixture()
        fixture.draw(y = 20f, from = 0f, to = 40f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        val before = assertNotNull(fixture.selection.bounds())
        val centreX = (before.left + before.right) / 2f
        val centreY = (before.top + before.bottom) / 2f

        fixture.selection.beginDrag(SelectionHandle.ROTATE, centreX + 100f, centreY)
        fixture.selection.dragTo(centreX, centreY + 100f)
        fixture.selection.endDrag()

        // A horizontal line turned a quarter turn is a vertical one.
        val turned = fixture.cache.strokesInDrawOrder(fixture.page).single()
        assertTrue(
            turned.bounds.height > turned.bounds.width,
            "expected an upright stroke, got ${turned.bounds}",
        )
    }

    @Test
    fun aDragCanBeAbandonedWithoutWritingAnything() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        fixture.selection.beginDrag(SelectionHandle.MOVE, 20f, 20f)
        fixture.selection.dragTo(500f, 500f)
        fixture.selection.cancelDrag()

        assertTrue(fixture.note.state.transformOf(stroke).isIdentity)
        assertTrue(fixture.selection.pendingTransform.isIdentity)
    }

    // ----------------------------------------------------------------- acting on a selection

    @Test
    fun deletingASelectionRemovesItInOneStep() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        fixture.draw(y = 30f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)

        assertTrue(fixture.selection.delete())
        assertEquals(0, fixture.note.state.strokesOn(fixture.page).size)
        fixture.note.document.undo()
        assertEquals(2, fixture.note.state.strokesOn(fixture.page).size)
    }

    /**
     * A duplicate shares its geometry file with the original, which is what makes duplicating a
     * densely drawn selection cost a few hundred bytes rather than megabytes.
     */
    @Test
    fun duplicatingSharesGeometryAndOffsetsTheCopy() {
        val fixture = Fixture()
        val original = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)

        assertTrue(fixture.selection.duplicate())
        val strokes = fixture.note.state.strokesOn(fixture.page)
        assertEquals(2, strokes.size)
        val copy = strokes.single { it != original }

        assertEquals(
            fixture.note.state.strokeDataIdOf(original),
            fixture.note.state.strokeDataIdOf(copy),
            "the copy should reference the same geometry",
        )
        assertEquals(
            InkCommitter.DUPLICATE_OFFSET_POINTS,
            fixture.note.state.transformOf(copy).tx,
            absoluteTolerance = 0.01f,
        )
        // The copy is what is now selected, so the next drag moves it and not the original.
        assertEquals(setOf(copy), fixture.selection.selectedIds)
    }

    @Test
    fun copyAndPasteCarryInkBetweenNotes() {
        val clipboard = StrokeClipboard()
        val source = Fixture(clipboard)
        source.draw(y = 20f)
        source.lassoAround(-10f, -10f, 100f, 100f)
        assertTrue(source.selection.copy())
        assertEquals(1, clipboard.size)

        val destination = Fixture(clipboard)
        assertTrue(destination.selection.paste(destination.page, atX = 200f, atY = 300f))

        val pasted = destination.cache.strokesInDrawOrder(destination.page).single()
        assertEquals(200f, pasted.bounds.left, absoluteTolerance = 1f)
        assertEquals(300f, pasted.bounds.top, absoluteTolerance = 1f)
        // Written fresh: a pasted note cannot reference another note's files.
        assertNotNull(destination.note.state.strokeDataIdOf(pasted.id))
    }

    @Test
    fun cuttingCopiesThenDeletes() {
        val clipboard = StrokeClipboard()
        val fixture = Fixture(clipboard)
        fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)

        assertTrue(fixture.selection.cut())
        assertEquals(1, clipboard.size)
        assertEquals(0, fixture.note.state.strokesOn(fixture.page).size)
    }

    @Test
    fun pastingWithNothingOnTheClipboardDoesNothing() {
        val fixture = Fixture()
        assertFalse(fixture.selection.paste(fixture.page, 0f, 0f))
    }

    @Test
    fun recolouringASelectionChangesItsPens() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)
        val red = ArgbColor.of(0xFF, 0xD3, 0x2F, 0x2F)

        assertTrue(fixture.selection.recolour(red))
        assertEquals(red, fixture.note.state.brushOf(stroke).color)
        // The cache noticed, so the next frame draws it red.
        assertEquals(red, fixture.cache.strokesInDrawOrder(fixture.page).single().brush.color)
    }

    @Test
    fun changingThicknessIsBounded() {
        val fixture = Fixture()
        val stroke = fixture.draw(y = 20f)
        fixture.lassoAround(-10f, -10f, 100f, 100f)

        fixture.selection.setThickness(10_000f)
        assertEquals(
            SelectionSession.MAX_THICKNESS_POINTS,
            fixture.note.state.brushOf(stroke).sizePoints,
        )
    }

    @Test
    fun bringingToFrontPutsTheSelectionLast() {
        val fixture = Fixture()
        val first = fixture.draw(y = 20f)
        fixture.draw(y = 60f)
        fixture.draw(y = 100f)

        fixture.selection.selectAt(fixture.page, 20f, 20f)
        assertEquals(setOf(first), fixture.selection.selectedIds)
        assertTrue(fixture.selection.bringToFront())
        assertEquals(first, fixture.note.state.strokesOn(fixture.page).last())

        assertTrue(fixture.selection.sendToBack())
        assertEquals(first, fixture.note.state.strokesOn(fixture.page).first())
    }

    /**
     * Straighten keeps the stroke object and changes only its geometry, so a selection survives
     * the operation and undo puts the original samples back.
     */
    @Test
    fun straighteningReplacesGeometryButKeepsTheStroke() {
        val fixture = Fixture()
        // A deliberately wobbly long line.
        val wobbly = StrokePoints(
            x = FloatArray(60) { it * 5f },
            y = FloatArray(60) { 100f + (if (it % 2 == 0) 1.5f else -1.5f) },
            pressure = FloatArray(60) { 0.5f },
            timeOffsetsMillis = IntArray(60) { it * 8 },
        )
        val stroke = assertNotNull(
            fixture.committer.commitStroke(fixture.page, wobbly, BrushSpec.DEFAULT_BALLPOINT),
        )
        val originalData = fixture.note.state.strokeDataIdOf(stroke)
        fixture.selection.selectAll(fixture.page)

        assertTrue(fixture.selection.straighten())
        assertEquals(
            setOf(stroke),
            fixture.selection.selectedIds,
            "the selection should survive straightening",
        )
        assertTrue(fixture.note.state.strokeDataIdOf(stroke) != originalData)

        val straightened = fixture.cache.strokesInDrawOrder(fixture.page).single()
        assertTrue(
            straightened.bounds.height < 2f,
            "a straightened line should be flat, got ${straightened.bounds}",
        )
        assertTrue(straightened.bounds.width > 250f, "and should keep its length")

        fixture.note.document.undo()
        assertEquals(originalData, fixture.note.state.strokeDataIdOf(stroke))
    }

    @Test
    fun straighteningLeavesUnrecognisableStrokesAlone() {
        val fixture = Fixture()
        fixture.draw(y = 20f, from = 0f, to = 6f)
        fixture.selection.selectAll(fixture.page)
        assertFalse(fixture.selection.straighten(), "a tiny stroke is not a shape")
    }

    @Test
    fun actionsOnAnEmptySelectionDoNothingRatherThanFailing() {
        val fixture = Fixture()
        assertFalse(fixture.selection.delete())
        assertFalse(fixture.selection.duplicate())
        assertFalse(fixture.selection.copy())
        assertFalse(fixture.selection.recolour(ArgbColor.BLACK))
        assertFalse(fixture.selection.bringToFront())
        assertFalse(fixture.selection.straighten())
        assertNull(fixture.selection.bounds())
    }

    // ----------------------------------------------------------------- handles

    @Test
    fun handlesSitOnTheCornersAndTheBodyMoves() {
        val fixture = Fixture()
        fixture.drawBlock()
        fixture.lassoAround(-10f, -10f, 200f, 200f)
        val bounds = assertNotNull(fixture.selection.bounds())

        assertEquals(
            SelectionHandle.TOP_LEFT,
            fixture.selection.handleAt(bounds.left, bounds.top),
        )
        assertEquals(
            SelectionHandle.BOTTOM_RIGHT,
            fixture.selection.handleAt(bounds.right, bounds.bottom),
        )
        val rotate = assertNotNull(fixture.selection.rotateHandlePosition())
        assertEquals(
            SelectionHandle.ROTATE,
            fixture.selection.handleAt(rotate.first, rotate.second),
        )
        assertEquals(
            SelectionHandle.MOVE,
            fixture.selection.handleAt(
                (bounds.left + bounds.right) / 2f,
                (bounds.top + bounds.bottom) / 2f,
            ),
        )
        assertNull(fixture.selection.handleAt(bounds.right + 500f, bounds.bottom + 500f))
    }

    @Test
    fun thereAreNoHandlesWithoutASelection() {
        val fixture = Fixture()
        assertNull(fixture.selection.handleAt(0f, 0f))
        assertFalse(fixture.selection.beginDrag(SelectionHandle.MOVE, 0f, 0f))
    }

    @Test
    fun movingASelectionToAnotherPageTakesItWithIt() {
        val fixture = Fixture()
        fixture.draw(y = 20f)
        val first = fixture.page
        val second = fixture.note.document.addPage()
        fixture.selection.selectAll(first)

        assertTrue(fixture.selection.moveToPage(second, StrokeTransform.translate(0f, 500f)))
        assertEquals(0, fixture.note.state.strokesOn(first).size)
        assertEquals(1, fixture.note.state.strokesOn(second).size)
        assertEquals(second, fixture.selection.pageId)
        // What is stored of where it is has moved too.
        val stroke = fixture.note.state.strokesOn(second).single()
        val stored = assertNotNull(fixture.note.state.boundsOf(stroke))
        val drawn = assertNotNull(fixture.selection.committedBounds())
        assertEquals(drawn.top, stored.top, absoluteTolerance = 1f)
        assertTrue(stored.top > 400f)
    }

    // ----------------------------------------------------------------- when touching is enough

    @Test
    fun whenTouchingIsEnoughALineAcrossAStrokeSelectsIt() {
        val f = Fixture()
        val drawn = f.draw(y = 50f)
        f.draw(y = 300f)
        f.selection.coverage = SelectionCoverage.TOUCHES

        f.selection.beginLasso(f.page, 20f, 0f)
        (1..20).forEach { f.selection.extendLasso(20f, it * 5f) }

        assertEquals(1, f.selection.commitLasso())
        assertEquals(setOf(drawn), f.selection.selectedIds)
    }

    @Test
    fun whenTouchingIsEnoughATapSelectsTheStrokeUnderIt() {
        val f = Fixture()
        val drawn = f.draw(y = 50f)
        f.selection.coverage = SelectionCoverage.TOUCHES
        f.selection.beginLasso(f.page, 20f, 51f)
        assertEquals(1, f.selection.commitLasso())
        assertEquals(setOf(drawn), f.selection.selectedIds)

        f.selection.beginLasso(f.page, 20f, 400f)
        assertEquals(0, f.selection.commitLasso(), "a tap on bare paper should let go")
        assertTrue(f.selection.isEmpty)
    }

    /** At 400% a loop round one letter is a big movement on the glass and 7 points on the page. */
    @Test
    fun zoomedInALoopRoundSomethingSmallIsStillALoop() {
        val f = Fixture()
        f.draw(y = 50f, from = 0f, to = 4f)
        f.selection.beginLasso(f.page, -1f, 47f, pointsPerPixel = 0.125f)
        for ((x, y) in listOf(5f to 47f, 5f to 53f, -1f to 53f, -1f to 48f)) f.selection.extendLasso(x, y)
        assertEquals(1, f.selection.commitLasso())
    }

    @Test
    fun aLoopOnAnotherPageLetsGoOfWhatWasSelectedOnThisOne() {
        val f = Fixture()
        val first = f.page
        f.draw(y = 50f)
        f.lassoAround(-10f, 40f, 60f, 60f)
        assertEquals(1, f.selection.count)
        val second = f.note.document.addPage()
        f.selection.beginLasso(second, 0f, 0f)
        assertTrue(f.selection.isEmpty, "ids of page $first were kept as if they were on $second")
    }
}
