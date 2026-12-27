package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.autosave.AutosaveController
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.eraseStrokes
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.FileHandle
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.use

/** The ink kept a second time, pages read ahead, and snapshots written while the pen goes on. */
class InkPackTest {
    private val files = newFakeFileSystem()
    private val packs = TEST_LIBRARY_ROOT.parent!! / "private" / "ink"
    private val noteId = NoteId("note000000000001")
    private val packFile = packs / "note000000000001.ink"

    /** Says what is read, and does something when a file is about to be made safe. */
    private inner class Watched : ForwardingFileSystem(files) {
        val read = ArrayList<String>()
        var onSaving: () -> Unit = {}
        override fun source(file: Path) = super.source(file).also { read += file.name }
        override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle {
            if (file.name.endsWith(NoteStore.SAVING)) onSaving.also { onSaving = {} }()
            return super.openReadWrite(file, mustCreate, mustExist)
        }
        val strokesRead get() = read.count { it.endsWith(".stroke") }
    }
    private val watched = Watched()

    private fun store(fileSystem: FileSystem = watched, packs: Path? = this.packs, clock: FakeClock = FakeClock()) = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(3), inkPacks = packs)

    private fun points(of: Int) = StrokePoints(FloatArray(3 + of % 5) { it * 2f + of }, FloatArray(3 + of % 5) { of.toFloat() }, FloatArray(3 + of % 5) { 0.5f })
    private fun NoteStore.OpenNote.draw(count: Int, page: ObjectId = state.pages().first()): List<ObjectId> =
        List(count) { document.addStroke(page, writeStrokeData(points(it)), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY) }
    private fun shown(note: NoteStore.OpenNote) = PageInkCache(note).strokesInDrawOrder(note.state.pages().first()).map { it.points.x.toList() }
    private fun pack() = InkPack(files, packFile, NoOpNoteLock)

    @Test
    fun aPackGivesBackWhatWasPutIn() {
        val pieces = (0 until 300).associate { "stroke$it" to Random(it).nextBytes(if (it == 7) 200_000 else it * 3) }
        pack().let { pack ->
            for ((name, bytes) in pieces) { pack.add(name, bytes); if (name.endsWith("50")) pack.flush() }
            for ((name, bytes) in pieces) assertContentEquals(bytes, pack.read(name))
            pack.close()
            assertNull(pack.read("stroke1"))
        }
        val again = pack()
        for (name in pieces.keys.shuffled(Random(1))) assertContentEquals(pieces[name], again.read(name), name)
        assertNull(again.read("other"))
        // What is there already is not put in twice, and new ones go behind.
        val before = files.metadata(packFile).size!!
        again.add("stroke5", pieces.getValue("stroke5")); again.flush()
        assertEquals(before, files.metadata(packFile).size)
        again.add("new", byteArrayOf(1, 2)); again.flush()
        assertContentEquals(byteArrayOf(1, 2), again.read("new"))
        assertContentEquals(pieces["stroke299"], again.read("stroke299"))
        again.close()
    }

    @Test
    fun aPackThatWasCutShortKeepsWhatIsWhole() {
        pack().run { add("a", ByteArray(100) { 1 }); add("b", ByteArray(100) { 2 }); close() }
        files.openReadWrite(packFile).use { it.resize(it.size() - 5) }
        pack().run {
            assertContentEquals(ByteArray(100) { 1 }, read("a"))
            assertNull(read("b"))
            // The piece that is no use to anybody is gone, so that what is added begins where one can begin.
            assertEquals(8L + 9 + 1 + 100, files.metadata(packFile).size)
            add("b", ByteArray(100) { 3 })
            close()
        }
        pack().run { assertContentEquals(ByteArray(100) { 3 }, read("b")); close() }
    }

    @Test
    fun whatIsDamagedInAPackIsNotBelieved() {
        pack().run { add("a", ByteArray(100) { 1 }); add("b", ByteArray(100) { 2 }); close() }
        files.openReadWrite(packFile).use { it.write(8 + 9 + 1 + 50L, byteArrayOf(9), 0, 1) }
        pack().run { assertNull(read("a")); assertContentEquals(ByteArray(100) { 2 }, read("b")); add("a", ByteArray(100) { 1 }); close() }
        pack().run { assertContentEquals(ByteArray(100) { 1 }, read("a")); close() }
        files.write(packFile) { writeUtf8("something else altogether") }
        pack().run { assertNull(read("a")); add("a", byteArrayOf(4)); close() }
        pack().run { assertContentEquals(byteArrayOf(4), read("a")); close() }
    }

    @Test
    fun aNoteIsReadFromItsPackAndLooksTheSame() {
        val before = store().create(noteId, ACTOR_A, "").use { it.draw(40); shown(it) }
        watched.read.clear()
        store().open(noteId, ACTOR_A).use { assertEquals(before, shown(it)) }
        assertEquals(0, watched.strokesRead)
        // Without it, after it was cleared away: from the note itself, and then there is a pack again.
        files.delete(packFile)
        store().open(noteId, ACTOR_A).use { assertEquals(before, shown(it)) }
        assertEquals(40, watched.strokesRead)
        watched.read.clear()
        store().open(noteId, ACTOR_A).use { assertEquals(before, shown(it)) }
        assertEquals(0, watched.strokesRead)
        // And one that is worth nothing changes nothing.
        files.write(packFile) { writeUtf8("NOTEINK1"); write(ByteArray(500) { 0x55 }) }
        store().open(noteId, ACTOR_A).use { assertEquals(before, shown(it)) }
    }

    @Test
    fun aPackGoesWithItsNoteAndWithItsInk() {
        store().create(noteId, ACTOR_A, "").use { it.draw(600) }
        assertTrue(files.exists(packFile))
        store().open(noteId, ACTOR_A).use { note ->
            val page = note.state.pages().first()
            note.document.eraseStrokes(note.state.strokesOn(page).drop(100))
            note.document.undoManager.clear()
            shown(note)
        }
        // Too much in it that nobody can see any more.
        assertFalse(files.exists(packFile))
        store().open(noteId, ACTOR_A).use { note -> assertEquals(100, shown(note).size) }
        assertTrue(files.exists(packFile))
        store().deleteNoteDirectory(noteId)
        assertFalse(files.exists(packFile))
        files.write(packFile) { writeUtf8("of a note that is no longer there") }
        store().cleanStaleStaging()
        assertFalse(files.exists(packFile))
    }

    @Test
    fun aPagePreparedIsDrawnWithoutReadingAnything() {
        store(packs = null).create(noteId, ACTOR_A, "").use { note ->
            val ids = note.draw(20)
            val second = note.document.addPage()
            note.draw(5, second)
            val expected = shown(note)
            val cache = PageInkCache(note)
            val first = note.state.pages().first()
            cache.prepare(first)
            watched.read.clear()
            assertEquals(expected, cache.strokesInDrawOrder(first).map { it.points.x.toList() })
            assertEquals(ids, cache.strokesInDrawOrder(first).map { it.id })
            assertEquals(0, watched.strokesRead)
            // Again there is nothing to do.
            cache.prepare(first)
            assertEquals(0, watched.strokesRead)
            assertEquals(5, cache.strokesInDrawOrder(second).size)
            // The note is not held while the files are read, and each is read once.
            watched.read.clear()
            PageInkCache(note).prepare(first)
            assertEquals(20, watched.strokesRead)
        }
    }

    @Test
    fun aStrokeThatCannotBeReadAheadIsCountedAsMissing() {
        store(packs = null).create(noteId, ACTOR_A, "").use { note ->
            val ids = note.draw(3)
            files.delete(files.list(note.directory / "strokes").first())
            val cache = PageInkCache(note)
            cache.prepare(note.state.pages().first())
            assertEquals(2, cache.strokesInDrawOrder(note.state.pages().first()).size)
            assertEquals(1, cache.missingGeometry.size)
            assertTrue(cache.missingGeometry.single() in ids)
        }
    }

    @Test
    fun whatIsWrittenWhileASnapshotIsMadeIsKept() {
        val store = store()
        val note = store.create(noteId, ACTOR_A, "One")
        note.draw(5)
        watched.onSaving = { note.draw(2); note.document.setTitle("Two") }
        note.snapshotAside()
        assertEquals(3, note.transactionsSinceSnapshot)
        // The app is killed here.
        note.releaseWithoutSnapshot()
        store().open(noteId, ACTOR_A).use {
            assertEquals("Two", it.state.noteTitle)
            assertEquals(7, shown(it).size)
            assertEquals(note.state.contentHash(), it.state.contentHash())
        }
        assertTrue(saving(note).isEmpty())
        assertFalse(files.exists(note.directory / NoteStore.JOURNAL_FILE))
    }

    @Test
    fun aSnapshotWithNothingWrittenMeanwhileEmptiesTheJournal() {
        val note = store().create(noteId, ACTOR_A, "One")
        note.draw(5)
        note.snapshotAside()
        assertEquals(0, note.transactionsSinceSnapshot)
        assertFalse(files.exists(note.directory / NoteStore.JOURNAL_FILE))
        note.draw(1)
        note.releaseWithoutSnapshot()
        store().open(noteId, ACTOR_A).use { assertEquals(6, shown(it).size) }
    }

    private fun saving(note: NoteStore.OpenNote) = files.list(note.directory).filter { it.name.endsWith(NoteStore.SAVING) }

    /** The app going to the background while the autosave is writing. */
    @Test
    fun twoSnapshotsAtOnceDoNotGetInEachOthersWay() {
        val note = store().create(noteId, ACTOR_A, "One")
        note.draw(5)
        val names = HashSet<String>()
        watched.onSaving = {
            names += saving(note).map { it.name }
            note.document.setTitle("Two")
            watched.onSaving = { names += saving(note).map { it.name } }
            note.snapshotAside()
        }
        note.snapshotAside()
        assertEquals(2, names.size)
        note.releaseWithoutSnapshot()
        store().open(noteId, ACTOR_A).use { assertEquals("Two", it.state.noteTitle); assertEquals(5, shown(it).size) }
    }

    @Test
    fun aSnapshotCutShortIsClearedAwayAndNotPacked() {
        val store = store()
        val left = store.create(noteId, ACTOR_A, "One").use { it.draw(1); it.directory / "document.json.abc${NoteStore.SAVING}" }
        files.write(left) { writeUtf8("{ half of") }
        val package1 = TEST_LIBRARY_ROOT / "a.inknote"
        store.pack(noteId, package1)
        assertFalse(files.read(package1) { readByteString() }.utf8().contains("saving"))
        store.open(noteId, ACTOR_A).use { assertEquals("One", it.state.noteTitle) }
        assertFalse(files.exists(left))
    }

    /** Closed and perhaps open anew: what is there is not this one's to replace. */
    @Test
    fun aSnapshotIsNotPutInPlaceOnceTheNoteIsClosed() {
        val note = store().create(noteId, ACTOR_A, "One")
        watched.onSaving = {
            note.document.setTitle("Two"); note.close()
            store().open(noteId, ACTOR_A).use { it.document.setTitle("Three") }
        }
        runCatching { note.snapshotAside() }
        store().open(noteId, ACTOR_A).use { assertEquals("Three", it.state.noteTitle) }
    }

    @Test
    fun aSnapshotThatIsOvertakenIsThrownAway() {
        val note = store().create(noteId, ACTOR_A, "One")
        note.draw(5)
        watched.onSaving = { note.document.setTitle("Two"); note.snapshot() }
        note.snapshotAside()
        // The newer one took the change out of the journal, so the older one must not come after it.
        note.releaseWithoutSnapshot()
        store().open(noteId, ACTOR_A).use { assertEquals("Two", it.state.noteTitle) }
    }

    /** What takes long in a full note, the pen does not wait for. */
    @Test
    fun theAutosaveWritesAndListsWithoutHoldingTheNote() {
        var held = 0
        val whileHeld = ArrayList<String>()
        val slow = object : ForwardingFileSystem(files) {
            private fun seen(what: String) { if (held > 0) whileHeld += what }
            override fun sink(file: Path, mustCreate: Boolean) = super.sink(file, mustCreate).also { seen("write ${file.name}") }
            override fun list(dir: Path) = super.list(dir).also { seen("list ${dir.name}") }
            override fun listOrNull(dir: Path) = super.listOrNull(dir).also { seen("list ${dir.name}") }
        }
        val lock = object : NoteLock { override fun lock() { held += 1 }; override fun unlock() { held -= 1 } }
        val note = NoteStore(slow, TEST_LIBRARY_ROOT, FakeClock(), random = Random(3), noteLockFactory = { lock }).create(noteId, ACTOR_A, "One")
        val strokes = note.draw(3)
        note.document.eraseStrokes(strokes.take(1))
        note.document.undoManager.clear()
        note.writeStrokeData(points(9))
        whileHeld.clear()
        AutosaveController(note, FakeClock()).snapshotNow()
        assertEquals(listOf("write manifest.json.tmp"), whileHeld)
        assertEquals(3, files.list(note.directory / "strokes").size)
        note.close()
    }

    @Test
    fun aNoteThatWasOnlyLookedAtIsNotWrittenAgain() {
        val document = store().create(noteId, ACTOR_A, "One").use { it.draw(3); it.directory / DocumentSnapshot.FILE_NAME }
        // Would be written over if it were.
        val before = files.read(document) { readUtf8() }
        files.write(document) { writeUtf8("$before ") }
        store().open(noteId, ACTOR_A).use { shown(it) }
        assertEquals("$before ", files.read(document) { readUtf8() })
        store().open(noteId, ACTOR_A).use { it.document.setTitle("Two") }
        assertNotEquals("$before ", files.read(document) { readUtf8() })
        // A journal that was left is folded in, though nothing new was written.
        store().open(noteId, ACTOR_A).run { document.let { this.document.setTitle("Three") }; releaseWithoutSnapshot() }
        store().open(noteId, ACTOR_A).use { assertEquals("Three", it.state.noteTitle) }
        assertFalse(files.exists(document.parent!! / NoteStore.JOURNAL_FILE))
    }
}
