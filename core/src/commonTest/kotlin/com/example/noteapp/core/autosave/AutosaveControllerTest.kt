package com.example.noteapp.core.autosave

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.use

class AutosaveControllerTest {

    private fun openNote(clock: FakeClock): NoteStore.OpenNote {
        val store = NoteStore(
            newFakeFileSystem(),
            TEST_LIBRARY_ROOT,
            clock,
            random = Random(5),
        )
        return store.create(NoteId("note000000000001"), ACTOR_A, "Autosave")
    }

    private fun NoteStore.OpenNote.draw(count: Int) {
        val page = state.pages().single()
        repeat(count) {
            val dataId = writeStrokeData(
                StrokePoints(x = floatArrayOf(0f, 1f), y = floatArrayOf(0f, 1f)),
            )
            document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        }
    }

    @Test
    fun nothingIsDueWhenNothingHasChanged() {
        val clock = FakeClock()
        openNote(clock).use { note ->
            val controller = AutosaveController(note, clock)
            assertFalse(controller.isDue())
            assertFalse(controller.snapshotIfDue())
        }
    }

    @Test
    fun snapshotBecomesDueAfterEnoughTransactions() {
        val clock = FakeClock()
        openNote(clock).use { note ->
            val controller = AutosaveController(
                note,
                clock,
                AutosavePolicy(transactionThreshold = 10, maxJournalAgeMillis = Long.MAX_VALUE),
            )
            note.draw(9)
            assertFalse(controller.isDue(), "9 of 10 transactions should not trigger a snapshot")

            note.draw(1)
            assertTrue(controller.isDue())
            assertTrue(controller.snapshotIfDue())
            assertEquals(1, controller.snapshotsTaken)
            assertEquals(0, note.transactionsSinceSnapshot)
            assertFalse(controller.isDue(), "a fresh snapshot should not be due again")
        }
    }

    /** A note left open with one small edit still gets folded in, on the spec's 10-minute cadence. */
    @Test
    fun snapshotBecomesDueAfterEnoughTime() {
        val clock = FakeClock()
        openNote(clock).use { note ->
            val controller = AutosaveController(
                note,
                clock,
                AutosavePolicy(transactionThreshold = 1_000, maxJournalAgeMillis = 10 * 60 * 1000),
            )
            note.document.setTitle("edited once")
            assertFalse(controller.isDue())

            clock.advance(10 * 60 * 1000)
            assertTrue(controller.isDue())
        }
    }

    @Test
    fun snapshottingPreservesStateAndCollectsOrphanGeometry() {
        val clock = FakeClock()
        openNote(clock).use { note ->
            note.draw(5)
            // An orphan: geometry written but never referenced, as a crash would leave behind.
            val orphan = note.writeStrokeData(
                StrokePoints(x = floatArrayOf(0f), y = floatArrayOf(0f)),
            )
            assertTrue(note.strokeDataExists(orphan))

            val hashBefore = note.state.contentHash()
            AutosaveController(note, clock).snapshotNow()

            assertEquals(hashBefore, note.state.contentHash())
            assertFalse(note.strokeDataExists(orphan), "snapshotting should sweep orphan geometry")
        }
    }

    @Test
    fun timeBasedDeadlineResetsAfterASnapshot() {
        val clock = FakeClock()
        openNote(clock).use { note ->
            val controller = AutosaveController(
                note,
                clock,
                AutosavePolicy(transactionThreshold = 1_000, maxJournalAgeMillis = 1_000),
            )
            note.document.setTitle("a")
            clock.advance(1_000)
            assertTrue(controller.snapshotIfDue())

            note.document.setTitle("b")
            assertFalse(controller.isDue(), "the clock should have restarted from the snapshot")
            clock.advance(1_000)
            assertTrue(controller.isDue())
        }
    }
}
