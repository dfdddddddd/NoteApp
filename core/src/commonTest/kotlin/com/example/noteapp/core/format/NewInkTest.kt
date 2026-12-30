package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.autosave.AutosaveController
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Sink
import okio.use

/** Strokes that go to the app's own storage first, and to their note a moment later. */
class NewInkTest {
    private val files = newFakeFileSystem()
    private val aside = TEST_LIBRARY_ROOT.parent!! / "private" / "new-ink"
    private val id = NoteId("note000000000001")
    private var seed = 0

    private fun store(fileSystem: FileSystem = files, first: Boolean = true) =
        NoteStore(fileSystem, TEST_LIBRARY_ROOT, FakeClock(), random = Random(++seed), newInk = aside, isInkStoredAside = first)

    private fun NoteStore.OpenNote.draw(vararg at: Int) {
        for (x in at) document.addStroke(state.pages().first(), writeStrokeData(StrokePoints(floatArrayOf(x.toFloat(), x + 5f), floatArrayOf(1f, 2f))), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
    }

    /** What is drawn, by where it begins. Fails when something named is nowhere. */
    private fun shown(note: NoteStore.OpenNote): List<Int> {
        val cache = PageInkCache(note)
        return cache.strokesInDrawOrder(note.state.pages().first()).map { it.points.x[0].toInt() }.also { assertTrue(cache.missingGeometry.isEmpty()) }
    }

    private fun strokesIn(folder: Path) = files.listOrNull(folder).orEmpty().filter { it.name.endsWith(".stroke") }.size
    private val waiting get() = strokesIn(aside / id.value)
    private val inNote get() = strokesIn(TEST_LIBRARY_ROOT / "notes" / id.value / "strokes")

    @Test
    fun aStrokeWaitsAsideAndIsThenPutInItsNote() {
        val note = store().create(id, ACTOR_A, "")
        note.draw(1, 2, 3)
        assertEquals(3 to 0, waiting to inNote)
        assertEquals(listOf(1, 2, 3), shown(note))
        assertTrue(note.state.referencedStrokeDataIds().all { note.strokeDataExists(it) && note.strokeBytes(it) != null })
        note.settleInk()
        assertEquals(0 to 3, waiting to inNote)
        assertEquals(listOf(1, 2, 3), shown(note))
        note.releaseWithoutSnapshot()
    }

    @Test
    fun whatTheAppWasKilledOverIsTakenOverTheNextTime() {
        store().create(id, ACTOR_A, "").run { draw(1); settleInk(); draw(2, 3); releaseWithoutSnapshot() }
        assertEquals(2 to 1, waiting to inNote)
        // Also when new strokes do not go there any more: the notes may have been moved since.
        store(first = false).open(id, ACTOR_A).use { note ->
            assertEquals(0 to 3, waiting to inNote)
            assertEquals(listOf(1, 2, 3), shown(note))
            note.draw(4)
            assertEquals(0 to 4, waiting to inNote)
        }
        // Without the note being opened: when the library is.
        store().open(id, ACTOR_A).run { draw(5); releaseWithoutSnapshot() }
        store().cleanStaleStaging()
        assertEquals(0 to 5, waiting to inNote)
    }

    /** Whoever reads the note's folder reads it after one of these. */
    @Test
    fun nothingIsMissingFromANoteThatIsSavedClosedCopiedOrPacked() {
        val store = store()
        val note = store.create(id, ACTOR_A, "")
        note.draw(1); note.snapshot()
        assertEquals(0 to 1, waiting to inNote)
        note.draw(2); note.snapshotAside()
        assertEquals(0 to 2, waiting to inNote)
        note.draw(3); note.close()
        assertEquals(0 to 3, waiting to inNote)

        store.open(id, ACTOR_A).run { draw(4); releaseWithoutSnapshot() }
        val packed = TEST_LIBRARY_ROOT / "a.inknote"
        store.pack(id, packed)
        val other = store.unpack(packed, NoteId("note000000000002"))
        store.open(other, ACTOR_A).use { assertEquals(listOf(1, 2, 3, 4), shown(it)) }

        val open = store.open(id, ACTOR_A)
        open.draw(5)
        val version = VersionContent.of(open.state)
        store.openVersion(id, version, ACTOR_A).use { assertEquals(listOf(1, 2, 3, 4, 5), shown(it)) }
        store.createFrom(NoteId("note000000000003"), id, version, "Copy", ACTOR_A)
        store.open(NoteId("note000000000003"), ACTOR_A).use { assertEquals(listOf(1, 2, 3, 4, 5), shown(it)) }
        open.draw(6)
        val last = open.state.referencedStrokeDataIds()
        assertTrue(last.all { store.strokeBytes(id, it) != null })
        open.close()
        assertTrue(last.all { store.strokeBytes(id, it) != null })
    }

    /** Stops for good at its [last] step, as when the app is killed there. A file being written then is there, and empty. */
    private inner class Dying(private val last: Int) : ForwardingFileSystem(files) {
        var steps = 0
        private fun <T> step(half: () -> Unit = {}, block: () -> T): T {
            steps += 1
            if (steps == last) half()
            if (steps >= last) throw IOException("killed")
            return block()
        }
        override fun sink(file: Path, mustCreate: Boolean): Sink = step({ runCatching { super.sink(file, mustCreate).close() } }) { super.sink(file, mustCreate) }
        override fun appendingSink(file: Path, mustExist: Boolean): Sink = step { super.appendingSink(file, mustExist) }
        override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean) = step { super.openReadWrite(file, mustCreate, mustExist) }
        override fun atomicMove(source: Path, target: Path) = step { super.atomicMove(source, target) }
        override fun delete(path: Path, mustExist: Boolean) = step { super.delete(path, mustExist) }
    }

    @Test
    fun beingKilledAtAnyStepLosesNothingThatWasDrawn() {
        var last = 1
        while (true) {
            files.deleteRecursively(TEST_LIBRARY_ROOT); files.deleteRecursively(aside)
            files.createDirectories(TEST_LIBRARY_ROOT)
            store().create(id, ACTOR_A, "").use { it.draw(1) }
            val dying = Dying(last)
            val done = ArrayList<Int>()
            var open: NoteStore.OpenNote? = null
            runCatching {
                val note = store(dying).open(id, ACTOR_A).also { open = it }
                fun one(at: Int) { note.draw(at); done += at }
                one(2); one(3); note.settleInk(); one(4); note.snapshotAside(); one(5); note.snapshot(); one(6); one(7); note.settleInk()
            }
            runCatching { open?.releaseWithoutSnapshot() }
            store().open(id, ACTOR_A).use { note -> val there = shown(note); assertTrue(there.containsAll(done + 1), "killed at step $last: $there of $done") }
            assertEquals(0, waiting)
            if (dying.steps < last) break
            last += 1
        }
        assertTrue(last > 20, "$last steps")
    }

    /** Fails to write in the one folder or the other. */
    private inner class Full(var where: Path?) : ForwardingFileSystem(files) {
        override fun sink(file: Path, mustCreate: Boolean): Sink {
            if (where?.let { file.toString().startsWith(it.toString()) } == true) throw IOException("full")
            return super.sink(file, mustCreate)
        }
    }

    @Test
    fun whatCannotWaitAsideGoesToTheNoteAtOnce() {
        val note = store(Full(aside)).create(id, ACTOR_A, "")
        note.draw(1, 2)
        assertEquals(0 to 2, waiting to inNote)
        assertEquals(listOf(1, 2), shown(note))
        note.close()
    }

    @Test
    fun whatCannotBePutInTheNoteStaysAside() {
        val full = Full(null)
        val note = store(full).create(id, ACTOR_A, "")
        full.where = note.directory / "strokes"
        note.draw(1, 2)
        assertFailsWith<IOException> { note.settleInk() }
        // Nor is there a snapshot, which others would take for the whole note.
        assertFailsWith<IOException> { note.snapshot() }
        assertFailsWith<IOException> { note.snapshotAside() }
        assertTrue(note.transactionsSinceSnapshot > 0)
        assertEquals(listOf(1, 2), shown(note))
        note.close()
        assertEquals(2, waiting)
        store(full).open(id, ACTOR_A).use { assertEquals(listOf(1, 2), shown(it)) }
        full.where = null
        store(full).open(id, ACTOR_A).use { assertEquals(0 to 2, waiting to inNote) }
    }

    @Test
    fun whatWaitsGoesWithItsNoteAndOnlyWithIt() {
        val store = store()
        store.create(id, ACTOR_A, "").run { draw(1); releaseWithoutSnapshot() }
        // The folder of the notes is out of reach.
        val elsewhere = TEST_LIBRARY_ROOT.parent!! / "elsewhere"
        files.atomicMove(TEST_LIBRARY_ROOT, elsewhere)
        store().cleanStaleStaging()
        assertEquals(1, waiting)
        files.atomicMove(elsewhere, TEST_LIBRARY_ROOT)
        store.deleteNoteDirectory(id)
        assertFalse(files.exists(aside / id.value))
        // Another one under that name has none of it.
        store.create(id, ACTOR_A, "").use { it.draw(7) }
        assertEquals(1, inNote)
        // Nor has one that is put in its place from a file.
        val packed = TEST_LIBRARY_ROOT / "a.inknote"
        store.pack(id, packed)
        store.open(id, ACTOR_A).run { draw(8); releaseWithoutSnapshot() }
        store.unpack(packed)
        store.open(id, ACTOR_A).use { assertEquals(listOf(7), shown(it)) }
        assertEquals(0 to 1, waiting to inNote)
    }

    @Test
    fun aClosedNoteLeavesNothingAside() {
        store().create(id, ACTOR_A, "").use { note ->
            note.snapshot()
            // Of a line that was given up before it was put into the note.
            note.writeStrokeData(StrokePoints(floatArrayOf(1f), floatArrayOf(1f)))
        }
        assertEquals(0, waiting)
    }

    @Test
    fun whatNothingNamesIsClearedAwayToo() {
        val note = store().create(id, ACTOR_A, "")
        note.draw(1, 2)
        note.writeStrokeData(StrokePoints(floatArrayOf(1f), floatArrayOf(1f)))
        assertEquals(3, waiting)
        AutosaveController(note, FakeClock()).snapshotNow()
        assertEquals(0 to 2, waiting to inNote)
        note.close()
    }

    @Test
    fun theAutosavePutsThemInTheNoteAMomentLater() = runTest {
        val note = store().create(id, ACTOR_A, "")
        val job = AutosaveController(note, FakeClock()).start(this)
        note.draw(1)
        advanceTimeBy(100)
        assertEquals(1 to 0, waiting to inNote)
        note.draw(2)
        advanceTimeBy(500)
        assertEquals(0 to 2, waiting to inNote)
        note.draw(3)
        advanceTimeBy(600)
        assertEquals(0 to 3, waiting to inNote)
        job.cancel()
        note.close()
    }
}
