package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.stickyColorOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.doc.attachedNoteOf
import com.example.noteapp.core.doc.boundsOf
import com.example.noteapp.core.doc.deleteTextObject
import com.example.noteapp.core.doc.duplicatePage
import com.example.noteapp.core.doc.inkAttachedTo
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setObjectTransform
import com.example.noteapp.core.doc.STICKY_SIZE_POINTS
import com.example.noteapp.core.doc.contentOf
import com.example.noteapp.core.doc.lockedOn
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.doc.transformOf
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Ink drawn on a sticky note belongs to it: it moves with the note, is deleted with it, and one
 * undo brings either back.
 */
class StickyInkTest {

    private class Fixture {
        val clock = FakeClock()
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(21))
        val note: NoteStore.OpenNote = store.create(NoteId("note000000000001"), ACTOR_A, "n")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val page: ObjectId = note.state.pages().single()

        /** A sticky note whose body is exactly its transform, as for a note nothing has grown. */
        val sticky: ObjectId = note.document.addStickyNote(page, 100f, 100f)
        val body = RectPt(100f, 100f, 100f + STICKY_SIZE_POINTS, 100f + STICKY_SIZE_POINTS)

        init {
            committer.attachmentCandidates = { p ->
                note.state.children(p)
                    .filter { note.state.stickyColorOf(it) != null }
                    .map { it to note.state.transformOfObject(it).bounds.let { b -> RectPt(b.left, b.top, b.right, b.top + STICKY_SIZE_POINTS) } }
            }
        }

        fun line(y: Float, from: Float, to: Float): StrokePoints {
            val count = ((to - from) / 2f).toInt() + 1
            return StrokePoints(
                x = FloatArray(count) { from + it * 2f },
                y = FloatArray(count) { y },
                pressure = FloatArray(count) { 0.5f },
                timeOffsetsMillis = IntArray(count) { it * 8 },
                startTimeMillis = clock.nowMillis(),
            )
        }

        fun draw(y: Float, from: Float, to: Float): ObjectId =
            committer.commitStroke(page, line(y, from, to), BrushSpec.DEFAULT_BALLPOINT)!!

        fun strokeBounds(id: ObjectId): RectPt = cache.get(page, id)!!.bounds
    }

    private fun bounds(f: Fixture, id: ObjectId) = f.strokeBounds(id)

    // ------------------------------------------------------------------ what counts as "on"

    @Test
    fun aStrokeDrawnOnTheNoteIsAttachedToIt() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        assertEquals(f.sticky, f.note.state.attachedNoteOf(ink))
        assertEquals(listOf(ink), f.note.state.inkAttachedTo(f.sticky))
    }

    @Test
    fun aStrokeOnTheBarePageIsNot() {
        val f = Fixture()
        val ink = f.draw(y = 500f, from = 120f, to = 200f)
        assertNull(f.note.state.attachedNoteOf(ink))
    }

    /** A word written on the note whose tail runs over the edge still belongs to it. */
    @Test
    fun itIsTheCentreOfTheStrokeThatDecides() {
        val f = Fixture()
        val mostlyOn = f.draw(y = 150f, from = 150f, to = 290f) // 150..290, edge at 260
        val mostlyOff = f.draw(y = 150f, from = 250f, to = 400f) // centre 325
        assertEquals(f.sticky, f.note.state.attachedNoteOf(mostlyOn))
        assertNull(f.note.state.attachedNoteOf(mostlyOff))
    }

    @Test
    fun whereNotesOverlapTheHigherOneGetsTheInk() {
        val f = Fixture()
        val above = f.note.document.addStickyNote(f.page, 150f, 150f)
        val ink = f.draw(y = 200f, from = 170f, to = 230f) // on both
        assertEquals(above, f.note.state.attachedNoteOf(ink))
    }

    @Test
    fun withNoCandidatesProviderNothingIsEverAttached() {
        val f = Fixture()
        f.committer.attachmentCandidates = null
        assertNull(f.note.state.attachedNoteOf(f.draw(y = 150f, from = 120f, to = 200f)))
    }

    @Test
    fun aPlainTextBoxIsNotANote() {
        val f = Fixture()
        val box = f.note.document.addTextBox(f.page, RectPt(400f, 100f, 560f, 200f))
        val ink = f.draw(y = 150f, from = 420f, to = 500f)
        assertNull(f.note.state.attachedNoteOf(ink))
        assertTrue(f.note.state.inkAttachedTo(box).isEmpty())
    }

    // ------------------------------------------------------------------ moving the note

    @Test
    fun movingTheNoteCarriesItsInkAndLeavesTheRest() {
        val f = Fixture()
        val on = f.draw(y = 150f, from = 120f, to = 200f)
        val off = f.draw(y = 500f, from = 120f, to = 200f)
        val onBefore = bounds(f, on)

        f.note.document.setObjectTransform(f.sticky, Transform(160f, 130f, STICKY_SIZE_POINTS, STICKY_SIZE_POINTS))
        f.cache.refresh(f.page)

        val moved = bounds(f, on)
        assertEquals(onBefore.left + 60f, moved.left, 0.01f)
        assertEquals(onBefore.top + 30f, moved.top, 0.01f)
        assertEquals(StrokeTransform.IDENTITY, f.note.state.transformOf(off), "ink off the note moved")
    }

    /** One drag is many small moves; its undo is one step, and it takes the ink back too. */
    @Test
    fun aWholeDragIsOneUndoForTheNoteAndItsInk() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        val before = bounds(f, ink)

        for (step in 1..6) {
            f.note.document.setObjectTransform(
                f.sticky, Transform(100f + step * 10f, 100f + step * 5f, STICKY_SIZE_POINTS, STICKY_SIZE_POINTS), "drag-1",
            )
        }
        f.cache.refresh(f.page)
        assertEquals(before.left + 60f, bounds(f, ink).left, 0.01f, "the steps did not all reach the ink")

        f.note.document.undo()
        f.cache.refresh(f.page)

        assertEquals(100f, f.note.state.transformOfObject(f.sticky).x)
        assertEquals(before.left, bounds(f, ink).left, 0.01f, "undo left the ink where the drag took it")
        assertEquals(before.top, bounds(f, ink).top, 0.01f)
    }

    @Test
    fun resizingFromTheCornerDoesNotMoveTheInk() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        val before = bounds(f, ink)

        f.note.document.setObjectTransform(f.sticky, Transform(100f, 100f, 240f, 240f))
        f.cache.refresh(f.page)

        assertEquals(before, bounds(f, ink))
    }

    @Test
    fun aLockedNoteDoesNotMoveSoNeitherDoesItsInk() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        val before = bounds(f, ink)
        f.note.document.setObjectLocked(f.sticky, true)

        f.note.document.setObjectTransform(f.sticky, Transform(400f, 400f, STICKY_SIZE_POINTS, STICKY_SIZE_POINTS))
        f.cache.refresh(f.page)

        assertEquals(before, bounds(f, ink))
    }

    // ------------------------------------------------------------------ deleting it

    @Test
    fun deletingTheNoteDeletesItsInkAndOneUndoBringsBothBack() {
        val f = Fixture()
        val on = f.draw(y = 150f, from = 120f, to = 200f)
        val off = f.draw(y = 500f, from = 120f, to = 200f)

        f.note.document.deleteTextObject(f.sticky, "Delete note")
        assertEquals(listOf(off), f.note.state.strokesOn(f.page), "the ink stayed behind")

        f.note.document.undo()
        assertEquals(setOf(on, off), f.note.state.strokesOn(f.page).toSet())
        assertEquals(f.sticky, f.note.state.attachedNoteOf(on), "the attachment did not survive the undo")
    }

    // ------------------------------------------------------------------ erasing and selecting

    @Test
    fun whatIsLeftOfPartlyErasedInkIsStillOnTheNote() {
        val f = Fixture()
        f.draw(y = 150f, from = 120f, to = 220f)

        f.committer.erasePartial(f.page, EraserPath.of(170f, 150f, 6f))

        val fragments = f.note.state.strokesOn(f.page)
        assertEquals(2, fragments.size, "the eraser should have cut the stroke in two")
        assertTrue(fragments.all { f.note.state.attachedNoteOf(it) == f.sticky }, "a fragment lost the note")
    }

    @Test
    fun inkDraggedOffTheNoteStopsFollowingIt() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)

        f.committer.transformStrokes(f.page, listOf(ink), StrokeTransform.translate(0f, 400f))

        assertNull(f.note.state.attachedNoteOf(ink))
    }

    @Test
    fun inkDroppedOntoANoteStartsFollowingIt() {
        val f = Fixture()
        val ink = f.draw(y = 500f, from = 120f, to = 200f)

        f.committer.transformStrokes(f.page, listOf(ink), StrokeTransform.translate(0f, -350f))

        assertEquals(f.sticky, f.note.state.attachedNoteOf(ink))
    }

    /**
     * The stored bounds are what a query uses before a stroke's points are loaded; they were once
     * written twice as far away as the move, because the move was applied to bounds the cache had
     * already updated.
     */
    @Test
    fun movingInkStoresItsBoundsWhereItWent() {
        val f = Fixture()
        val ink = f.draw(y = 500f, from = 120f, to = 200f)
        val before = f.strokeBounds(ink) // as drawn, pen width included

        f.committer.transformStrokes(f.page, listOf(ink), StrokeTransform.translate(30f, -40f))

        val stored = f.note.state.boundsOf(ink)!!
        assertEquals(before.left + 30f, stored.left, 0.01f)
        assertEquals(before.top - 40f, stored.top, 0.01f)
    }

    @Test
    fun inkMovedAroundOnTheNoteStaysOnIt() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        f.committer.transformStrokes(f.page, listOf(ink), StrokeTransform.translate(10f, 10f))
        assertEquals(f.sticky, f.note.state.attachedNoteOf(ink))
    }

    // ------------------------------------------------------------------ copies

    @Test
    fun aDuplicatedPageCarriesItsNotesInkWithTheCopyOfTheNote() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        val copy = f.note.document.duplicatePage(f.page)

        val copiedNote = f.note.state.children(copy).single { f.note.state.stickyColorOf(it) != null }
        val copiedInk = f.note.state.strokesOn(copy).single()

        assertEquals(copiedNote, f.note.state.attachedNoteOf(copiedInk), "the copy's ink follows the original note")
        // And the original is untouched.
        assertEquals(f.sticky, f.note.state.attachedNoteOf(ink))

        f.note.document.setObjectTransform(copiedNote, Transform(300f, 300f, STICKY_SIZE_POINTS, STICKY_SIZE_POINTS))
        f.cache.refresh(f.page)
        f.cache.refresh(copy)
        assertEquals(StrokeTransform.IDENTITY, f.note.state.transformOf(ink), "moving the copy moved the original's ink")
    }

    @Test
    fun movingAStrokeToAnotherPageDropsTheNoteItWasOn() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        val other = f.note.document.addPage()

        f.committer.moveStrokesToPage(listOf(ink), f.page, other)

        assertNull(f.note.state.attachedNoteOf(ink))
    }

    @Test
    fun theAttachmentSurvivesReopeningTheNote() {
        val f = Fixture()
        val ink = f.draw(y = 150f, from = 120f, to = 200f)
        f.note.snapshot()
        f.note.close()

        val reopened = f.store.open(NoteId("note000000000001"), ACTOR_A)
        assertEquals(f.sticky, reopened.state.attachedNoteOf(ink))
        reopened.close()
    }

    // ------------------------------------------------------------------ clearing the page

    @Test
    fun clearingAroundALockedNoteLeavesTheNoteAndWhatIsWrittenOnIt() {
        val f = Fixture()
        val onNote = f.draw(y = 150f, from = 120f, to = 200f)
        val loose = f.draw(y = 600f, from = 120f, to = 200f)
        f.note.document.setObjectLocked(f.sticky, true)
        assertEquals(listOf(f.sticky), f.note.state.lockedOn(f.page))

        f.committer.clearPage(f.page, includeLocked = false)

        assertEquals(listOf(onNote), f.note.state.strokesOn(f.page))
        assertTrue(f.sticky in f.note.state.contentOf(f.page))
        f.note.document.undo()
        assertEquals(listOf(onNote, loose), f.note.state.strokesOn(f.page), "one undo should bring the rest back")

        f.committer.clearPage(f.page)
        assertTrue(f.note.state.contentOf(f.page).isEmpty())
    }
}
