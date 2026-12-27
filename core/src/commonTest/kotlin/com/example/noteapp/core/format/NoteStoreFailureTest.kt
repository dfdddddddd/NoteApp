package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.autosave.AutosaveController
import com.example.noteapp.core.autosave.AutosavePolicy
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okio.Buffer
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Sink
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.use

/** What happens to a note when a write fails, or lands between two others at a bad moment. */
@OptIn(ExperimentalCoroutinesApi::class)
class NoteStoreFailureTest {

    /** Storage that can run out: while [full], an append gets part of the way and then fails. */
    private class FillableFileSystem(delegate: FileSystem) : ForwardingFileSystem(delegate) {
        var full = false

        override fun appendingSink(file: Path, mustExist: Boolean): Sink {
            val under = super.appendingSink(file, mustExist)
            return object : Sink by under {
                override fun write(source: Buffer, byteCount: Long) {
                    if (full) {
                        // As a real file does: part of it is on the disk, and nothing says how much.
                        val part = Buffer().also { source.copyTo(it, 0, byteCount / 2) }
                        under.write(part, part.size)
                        under.flush()
                        throw IOException("no space left on device")
                    }
                    under.write(source, byteCount)
                }
            }
        }

        override fun sink(file: Path, mustCreate: Boolean): Sink {
            if (full) throw IOException("no space left on device")
            return super.sink(file, mustCreate)
        }
    }

    private val noteId = NoteId("note000000000001")
    private val clock = FakeClock()
    private val fileSystem = FillableFileSystem(newFakeFileSystem())
    private val store = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(7))
    private val photo = ByteArray(500) { it.toByte() }

    // ---------------------------------------------------------------- a full disk

    /** The dangerous part of a failed append is not the edit that failed but the ones after it. */
    @Test
    fun editsMadeAfterAFailedAppendSurviveTheAppBeingKilled() {
        val note = store.create(noteId, ACTOR_A, "start")
        note.document.setTitle("before")
        fileSystem.full = true
        assertFailsWith<IOException> { note.document.setTitle("lost") }
        fileSystem.full = false
        note.document.setTitle("after")
        note.releaseWithoutSnapshot() // the process dies here

        store.open(noteId, ACTOR_A).use { reopened ->
            assertEquals("after", reopened.state.noteTitle)
            assertEquals(0L, reopened.repairedJournalBytes, "part of a frame was left in the journal")
        }
    }

    @Test
    fun autosaveOutlivesASnapshotThatFails() = runTest(StandardTestDispatcher()) {
        val note = store.create(noteId, ACTOR_A, "start")
        val autosave = AutosaveController(note, clock, AutosavePolicy(transactionThreshold = 1, pollIntervalMillis = 100))
        note.document.setTitle("edited")
        fileSystem.full = true
        val job = autosave.start(backgroundScope)
        advanceTimeBy(250)
        assertEquals(0, autosave.snapshotsTaken)
        assertTrue(job.isActive, "a full disk ended autosave")

        fileSystem.full = false
        advanceTimeBy(200)
        assertEquals(1, autosave.snapshotsTaken)
        note.close()
    }

    // ---------------------------------------------------------------- assets

    @Test
    fun anAutosaveBetweenStoringAPictureAndUsingItKeepsThePicture() {
        store.create(noteId, ACTOR_A, "n").use { note ->
            val name = note.writeAsset(photo, "png")
            AutosaveController(note, clock).snapshotNow()
            note.document.addImage(note.state.pages().single(), name, RectPt(0f, 0f, 10f, 10f))
            assertTrue(note.assetExists(name), "the picture was collected before it was used")
        }
    }

    @Test
    fun aPictureNeverUsedIsReclaimedTheNextTimeTheNoteIsOpened() {
        val name = store.create(noteId, ACTOR_A, "n").use { it.writeAsset(photo, "png") }
        store.open(noteId, ACTOR_A).use { note ->
            assertEquals(1, note.collectGarbage())
            assertFalse(note.assetExists(name))
        }
    }

    // ---------------------------------------------------------------- when a note was modified

    @Test
    fun openingReadingAndPackingANoteDoesNotCountAsEditingIt() {
        store.create(noteId, ACTOR_A, "n").close()
        val edited = store.readManifest(noteId).modifiedAtMillis

        clock.advance(60_000)
        store.open(noteId, ACTOR_A).use { it.snapshot() }

        assertEquals(edited, store.readManifest(noteId).modifiedAtMillis)
    }

    @Test
    fun anEditMovesTheModifiedTimeToWhenItWasMade() {
        store.create(noteId, ACTOR_A, "n").close()
        clock.advance(60_000)
        val note = store.open(noteId, ACTOR_A)
        note.document.setTitle("changed")
        val edited = clock.nowMillis()
        clock.advance(60_000)
        note.close()

        assertEquals(edited, store.readManifest(noteId).modifiedAtMillis)
    }

    /** The manifest is only written with a snapshot, so a recovered note's is out of date. */
    @Test
    fun editsRecoveredFromTheJournalCountAsEdits() {
        val note = store.create(noteId, ACTOR_A, "n")
        val before = store.readManifest(noteId).modifiedAtMillis
        clock.advance(60_000)
        note.document.setTitle("changed")
        note.releaseWithoutSnapshot()

        store.open(noteId, ACTOR_A).close()
        assertTrue(store.readManifest(noteId).modifiedAtMillis > before)
    }
}
