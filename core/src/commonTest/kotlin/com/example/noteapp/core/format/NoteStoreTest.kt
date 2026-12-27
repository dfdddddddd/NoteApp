package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.duplicatePage
import com.example.noteapp.core.doc.eraseStrokes
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.newFakeFileSystem
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.use

class NoteStoreTest {

    private val noteId = NoteId("note000000000001")

    private fun store(
        fileSystem: FileSystem = newFakeFileSystem(),
        clock: FakeClock = FakeClock(),
    ) = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(42)) to fileSystem

    private fun strokeOf(seed: Int, count: Int = 40): StrokePoints {
        val random = Random(seed)
        var x = 50f
        var y = 80f
        var t = 0
        return StrokePoints(
            x = FloatArray(count) { x += random.nextFloat() * 4f; x },
            y = FloatArray(count) { y += random.nextFloat() * 4f; y },
            pressure = FloatArray(count) { random.nextFloat() },
            timeOffsetsMillis = IntArray(count) { t += 8; t },
            startTimeMillis = 1_700_000_000_000,
        )
    }

    @Test
    fun createWritesAReadableNote() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "Biology", pageSize = PageSize.of(PaperFormat.A5)).use { note ->
            assertEquals("Biology", note.state.noteTitle)
            assertEquals(1, note.state.pageCount())
        }

        assertTrue(store.exists(noteId))
        val manifest = store.readManifest(noteId)
        assertEquals("Biology", manifest.title)
        assertEquals(noteId, manifest.noteId)
        assertEquals(CanvasMode.PAGED, manifest.canvasMode)
        assertEquals(1, manifest.pageCount)
    }

    @Test
    fun createRefusesToOverwriteAnExistingNote() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "First").close()
        assertFailsWith<IllegalArgumentException> { store.create(noteId, ACTOR_A, "Second") }
    }

    @Test
    fun openingAMissingNoteFails() {
        val (store, _) = store()
        assertFailsWith<NoteNotFoundException> { store.open(NoteId("doesnotexist0001"), ACTOR_A) }
    }

    @Test
    fun editsSurviveCloseAndReopen() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "Draft").use { note ->
            val page = note.state.pages().single()
            val dataId = note.writeStrokeData(strokeOf(1))
            note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt(0f, 0f, 10f, 10f))
            note.document.addPage()
            note.document.setTitle("Final")
        }

        store.open(noteId, ACTOR_A).use { note ->
            assertEquals("Final", note.state.noteTitle)
            assertEquals(2, note.state.pageCount())
            assertEquals(1, note.state.strokesOn(note.state.pages().first()).size)
        }
    }

    /**
     * The headline durability claim. The app is killed without closing the note, so no snapshot is
     * written and the journal is all there is. Everything committed must come back.
     */
    @Test
    fun workCommittedBeforeAHardKillIsRecovered() {
        val fileSystem = newFakeFileSystem()
        val (store, _) = store(fileSystem)

        // Create and snapshot, then draw without ever closing.
        store.create(noteId, ACTOR_A, "Lecture").use { note -> note.snapshot() }
        run {
            val note = store.open(noteId, ACTOR_A)
            val page = note.state.pages().single()
            repeat(20) { index ->
                val dataId = note.writeStrokeData(strokeOf(index))
                note.document.addStroke(
                    page,
                    dataId,
                    BrushSpec.DEFAULT_BALLPOINT,
                    RectPt(0f, 0f, 10f, 10f),
                )
            }
            // Models the process being killed: let go of the file handle without snapshotting,
            // so the journal is the only record of those 20 strokes.
            note.releaseWithoutSnapshot()
        }

        store.open(noteId, ACTOR_A).use { note ->
            assertEquals(20, note.state.strokesOn(note.state.pages().single()).size)
            assertTrue(note.recoveredTransactions >= 20)
        }
    }

    /** A torn journal tail costs the in-flight transaction and nothing more. */
    @Test
    fun tornJournalLosesOnlyTheStrokeInProgress() {
        val fileSystem = newFakeFileSystem()
        val (store, _) = store(fileSystem)
        store.create(noteId, ACTOR_A, "Lecture").use { it.snapshot() }

        run {
            val note = store.open(noteId, ACTOR_A)
            val page = note.state.pages().single()
            repeat(10) { index ->
                val dataId = note.writeStrokeData(strokeOf(index))
                note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            }
            note.releaseWithoutSnapshot()
        }

        val journalPath = store.noteDirectory(noteId) / NoteStore.JOURNAL_FILE
        val bytes = fileSystem.read(journalPath) { readByteArray() }
        fileSystem.write(journalPath) { write(bytes.copyOf(bytes.size - 9)) }

        store.open(noteId, ACTOR_A).use { note ->
            assertEquals(
                9,
                note.state.strokesOn(note.state.pages().single()).size,
                "exactly one stroke should have been lost",
            )
            assertTrue(note.repairedJournalBytes > 0)
        }
    }

    @Test
    fun snapshotCompactsTheJournalWithoutChangingState() {
        val (store, fileSystem) = store()
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            repeat(30) {
                val dataId = note.writeStrokeData(strokeOf(it))
                note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            }
            val hashBefore = note.state.contentHash()
            assertTrue(note.transactionsSinceSnapshot > 0)

            note.snapshot()

            assertEquals(hashBefore, note.state.contentHash())
            assertEquals(0, note.transactionsSinceSnapshot)
            assertFalse(
                fileSystem.exists(store.noteDirectory(noteId) / NoteStore.JOURNAL_FILE),
                "the journal should have been folded into the snapshot",
            )
        }
    }

    /**
     * Replaying operations the snapshot already contains must be a no-op.
     *
     * This models a crash between writing a snapshot and trimming the journal, which [snapshot]
     * deliberately allows rather than paying for a two-phase commit. If replay were not
     * idempotent, that window would silently duplicate the user's strokes.
     */
    @Test
    fun replayingAJournalAlreadyFoldedIntoTheSnapshotChangesNothing() {
        val (store, fileSystem) = store()
        val journalPath = store.noteDirectory(noteId) / NoteStore.JOURNAL_FILE

        store.create(noteId, ACTOR_A, "n").let { note ->
            val page = note.state.pages().single()
            repeat(5) {
                val dataId = note.writeStrokeData(strokeOf(it))
                note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            }
            note.snapshot()
            repeat(3) {
                val dataId = note.writeStrokeData(strokeOf(100 + it))
                note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            }
            // Release before reading: FakeFileSystem refuses to open a file that is still open
            // for writing. A real filesystem allows it, and holding the sink open is what makes
            // appending a stroke cheap.
            note.releaseWithoutSnapshot()
        }

        // Three transactions that the next snapshot will absorb.
        val journalBytes = fileSystem.read(journalPath) { readByteArray() }

        val expectedHash = store.open(noteId, ACTOR_A).let { note ->
            note.snapshot()
            val hash = note.state.contentHash()
            note.releaseWithoutSnapshot()
            hash
        }

        // Put the already-absorbed journal back, as a crash before the trim would leave it.
        fileSystem.write(journalPath) { write(journalBytes) }

        store.open(noteId, ACTOR_A).use { reopened ->
            assertEquals(
                8,
                reopened.state.strokesOn(reopened.state.pages().single()).size,
                "replaying an absorbed journal duplicated strokes",
            )
            assertEquals(expectedHash, reopened.state.contentHash())
        }
    }

    @Test
    fun strokeGeometryRoundTripsThroughTheStore() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "n").use { note ->
            val original = strokeOf(7, count = 120)
            val dataId = note.writeStrokeData(original)
            val read = note.readStrokeData(dataId)
            assertEquals(original.size, read.size)
            assertContentEquals(original.timeOffsetsMillis, read.timeOffsetsMillis)
        }
    }

    @Test
    fun garbageCollectionRemovesOnlyUnreferencedGeometry() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val keptData = note.writeStrokeData(strokeOf(1))
            val orphanData = note.writeStrokeData(strokeOf(2))
            note.document.addStroke(page, keptData, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

            assertTrue(note.strokeDataExists(orphanData))
            assertEquals(1, note.collectGarbage(), "the orphan should have been collected")
            assertTrue(note.strokeDataExists(keptData))
            assertFalse(note.strokeDataExists(orphanData))
        }
    }

    @Test
    fun geometrySharedByADuplicatedPageIsNotCollected() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val dataId = note.writeStrokeData(strokeOf(3))
            note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            val copy = note.document.duplicatePage(page)

            assertEquals(dataId, note.state.strokeDataIdOf(note.state.strokesOn(copy).single()))
            assertEquals(0, note.collectGarbage())
            assertTrue(note.strokeDataExists(dataId))

            // Erasing the original must still not collect it, because the copy references it.
            note.document.eraseStrokes(note.state.strokesOn(page))
            assertEquals(0, note.collectGarbage())
            assertTrue(note.strokeDataExists(dataId))
        }
    }

    /**
     * Erasing tombstones a stroke and undo brings it back, so its points have to outlive the erase
     * for as long as the undo is possible. Autosave collects garbage on a timer, in the middle of
     * exactly this sequence.
     */
    @Test
    fun anErasedStrokeIsStillThereToUndoAfterGarbageCollection() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val dataId = note.writeStrokeData(strokeOf(5))
            note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            note.document.eraseStrokes(note.state.strokesOn(page))

            note.collectGarbage()
            note.document.undo()

            assertEquals(1, note.state.strokesOn(page).size, "undo should restore the stroke")
            assertTrue(note.strokeDataExists(dataId), "the restored stroke has no points left")
        }
    }

    @Test
    fun packAndUnpackReproduceTheNoteExactly() {
        val (store, fileSystem) = store()
        var expectedHash = 0L
        store.create(noteId, ACTOR_A, "Packed", background = BackgroundSpec.GRID_5MM).use { note ->
            val page = note.state.pages().single()
            repeat(12) {
                val dataId = note.writeStrokeData(strokeOf(it))
                note.document.addStroke(page, dataId, BrushSpec.DEFAULT_HIGHLIGHTER, RectPt(0f, 0f, 5f, 5f))
            }
            note.document.addPage()
            expectedHash = note.state.contentHash()
        }

        val packagePath = "/exports/packed.inknote".toPath()
        store.pack(noteId, packagePath)
        assertTrue(fileSystem.exists(packagePath))

        val restoredId = NoteId("note000000000002")
        store.unpack(packagePath, asNoteId = restoredId)

        store.open(restoredId, ACTOR_B).use { note ->
            assertEquals(expectedHash, note.state.contentHash(), "unpacked note diverged")
            assertEquals("Packed", note.state.noteTitle)
            assertEquals(2, note.state.pageCount())
            val strokes = note.state.strokesOn(note.state.pages().first())
            assertEquals(12, strokes.size)
            // Geometry must have travelled with the package, not just the operations.
            for (stroke in strokes) {
                val dataId = note.state.strokeDataIdOf(stroke)!!
                assertEquals(40, note.readStrokeData(dataId).size)
            }
        }
    }

    @Test
    fun packingIsDeterministicForUnchangedContent() {
        val (store, fileSystem) = store()
        store.create(noteId, ACTOR_A, "Stable").use { note ->
            val page = note.state.pages().single()
            val dataId = note.writeStrokeData(strokeOf(1))
            note.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
        }

        store.pack(noteId, "/exports/one.inknote".toPath())
        store.pack(noteId, "/exports/two.inknote".toPath())

        assertContentEquals(
            fileSystem.read("/exports/one.inknote".toPath()) { readByteArray() },
            fileSystem.read("/exports/two.inknote".toPath()) { readByteArray() },
            "packing the same note twice must give identical bytes",
        )
    }

    @Test
    fun listingAndDeletingNotes() {
        val (store, _) = store()
        store.create(NoteId("note000000000001"), ACTOR_A, "one").close()
        store.create(NoteId("note000000000002"), ACTOR_A, "two").close()

        assertEquals(
            listOf("note000000000001", "note000000000002"),
            store.listNoteIds().map { it.value },
        )

        store.deleteNoteDirectory(NoteId("note000000000001"))
        assertEquals(listOf("note000000000002"), store.listNoteIds().map { it.value })
    }

    @Test
    fun reopeningContinuesTheLamportClock() {
        val (store, _) = store()
        store.create(noteId, ACTOR_A, "n").use { note -> note.document.setTitle("a") }
        val afterFirst = store.open(noteId, ACTOR_A).use { note ->
            note.document.setTitle("b")
            note.state.highestOpId!!.lamport
        }
        val afterSecond = store.open(noteId, ACTOR_A).use { note ->
            note.document.setTitle("c")
            note.state.highestOpId!!.lamport
        }
        assertTrue(
            afterSecond > afterFirst,
            "a reopened note must keep stamping after the highest id it has seen",
        )
    }
}
