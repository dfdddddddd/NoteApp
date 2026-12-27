package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The invariant here is narrow but important: two holders of one note must share one writer.
 * Two journal handles on one file means interleaved frames and duplicate operation ids, which is
 * corruption rather than a glitch.
 */
class NoteSessionsTest {

    private val noteId = NoteId("note000000000001")

    private fun sessions(
        clock: FakeClock = FakeClock(),
        scope: TestScope,
    ): Pair<NoteSessions, NoteStore> {
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, clock, random = Random(3))
        store.create(noteId, ACTOR_A, "Shared").close()
        return NoteSessions(
            store = store,
            clock = clock,
            actorProvider = { ACTOR_A },
            scope = scope,
        ) to store
    }

    @Test
    fun secondHolderGetsTheSameLiveNote() = runTest {
        val (sessions, _) = sessions(scope = this)

        val first = sessions.acquire(noteId)
        val second = sessions.acquire(noteId)
        assertSame(first, second, "two holders must share one writer")

        // An edit through one holder is visible through the other, because they are one document.
        first.document.setTitle("Renamed from the library")
        assertEquals("Renamed from the library", second.state.noteTitle)

        sessions.release(noteId)
        sessions.release(noteId)
    }

    @Test
    fun noteStaysOpenWhileAnyHolderRemains() = runTest {
        val (sessions, _) = sessions(scope = this)
        sessions.acquire(noteId)
        sessions.acquire(noteId)

        sessions.release(noteId)
        assertEquals(setOf(noteId), sessions.openNoteIds(), "one hold remains")

        sessions.release(noteId)
        assertTrue(sessions.openNoteIds().isEmpty(), "last release should have closed the note")
    }

    @Test
    fun releasingMoreOftenThanAcquiringIsHarmless() = runTest {
        val (sessions, _) = sessions(scope = this)
        sessions.acquire(noteId)
        sessions.release(noteId)
        sessions.release(noteId)
        assertTrue(sessions.openNoteIds().isEmpty())
    }

    @Test
    fun withNoteJoinsAnExistingSessionAndLeavesItOpen() = runTest {
        val (sessions, _) = sessions(scope = this)
        val held = sessions.acquire(noteId)

        val seen = sessions.withNote(noteId) { it }
        assertSame(held, seen, "withNote must join rather than open a second writer")
        assertEquals(setOf(noteId), sessions.openNoteIds(), "the outer hold must survive")

        sessions.release(noteId)
        assertTrue(sessions.openNoteIds().isEmpty())
    }

    @Test
    fun withNoteOpensAndClosesWhenNobodyElseHasIt() = runTest {
        val (sessions, _) = sessions(scope = this)

        sessions.withNote(noteId) { it.document.setTitle("Edited in passing") }
        assertTrue(sessions.openNoteIds().isEmpty(), "withNote should not leak a hold")

        // The edit was committed and survives a fresh open.
        sessions.withNote(noteId) {
            assertEquals("Edited in passing", it.state.noteTitle)
        }
    }

    @Test
    fun packingAnOpenNoteCapturesTheLiveDocument() = runTest {
        val (sessions, store) = sessions(scope = this)
        val held = sessions.acquire(noteId)
        held.document.setTitle("Edited but not snapshotted")

        val destination = TEST_LIBRARY_ROOT / "exports" / "note.inknote"
        sessions.packNote(noteId, destination)

        // The package must contain the edit even though it was only in the journal when packing
        // started, and the note must still be open afterwards.
        assertEquals("Edited but not snapshotted", store.readPackageManifest(destination).title)
        assertEquals(setOf(noteId), sessions.openNoteIds())

        sessions.release(noteId)
    }

    @Test
    fun packingAClosedNoteWorksAndLeavesItClosed() = runTest {
        val (sessions, store) = sessions(scope = this)
        val destination = TEST_LIBRARY_ROOT / "exports" / "closed.inknote"

        sessions.packNote(noteId, destination)

        assertEquals("Shared", store.readPackageManifest(destination).title)
        assertTrue(sessions.openNoteIds().isEmpty(), "packing should not leak a hold")
    }

    @Test
    fun reopeningAfterTheLastReleaseSeesEveryCommittedEdit() = runTest {
        val (sessions, _) = sessions(scope = this)
        sessions.acquire(noteId).document.setTitle("First")
        sessions.release(noteId)

        val reopened = sessions.acquire(noteId)
        assertEquals("First", reopened.state.noteTitle)
        sessions.release(noteId)
    }
}
