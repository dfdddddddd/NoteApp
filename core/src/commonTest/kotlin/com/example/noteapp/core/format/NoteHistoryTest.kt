package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.ACTOR_B
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.deletePage
import com.example.noteapp.core.doc.eraseStrokes
import com.example.noteapp.core.doc.imagesOn
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.stats.TimeStats
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.use

/** Keeping versions of a note, and going back to them. */
class NoteHistoryTest {
    private val id = NoteId("note000000000001")
    private val files = newFakeFileSystem()
    private val clock = FakeClock()
    private val random = Random(5)
    private val store = NoteStore(files, TEST_LIBRARY_ROOT, clock, random = random)

    private inner class Kit(scope: TestScope) {
        val sessions = NoteSessions(store, clock, { ACTOR_A }, scope)
        val history = NoteHistory(store, sessions, clock, { ACTOR_A }, TimeStats.ZoneOffset { 0 }, random)

        suspend fun <T> edit(block: NoteStore.OpenNote.() -> T): T {
            clock.advance(60_000)
            return sessions.withNote(id) { it.block() }
        }

        suspend fun content() = sessions.withNote(id) { VersionContent.of(it.state).encode() }
    }

    private fun kit(scope: TestScope): Kit {
        store.create(id, ACTOR_A, "Lecture").close()
        return Kit(scope)
    }

    private fun NoteStore.OpenNote.draw(page: ObjectId = state.pages().first()): ObjectId {
        val points = StrokePoints(FloatArray(8) { it * 3f + random.nextFloat() }, FloatArray(8) { it * 2f })
        return document.addStroke(page, writeStrokeData(points), BrushSpec.DEFAULT_BALLPOINT, points.bounds())
    }

    private fun strokeFiles(note: NoteId = id) = files.list(store.noteDirectory(note) / NoteStore.STROKES_DIRECTORY).size

    // ---------------------------------------------------------------- keeping

    @Test
    fun aVersionIsKeptOnlyWhenSomethingChanged() = runTest {
        val kit = kit(this)
        assertNull(kit.history.keep(id), "an empty note is nothing to go back to")
        kit.edit { draw() }
        val first = assertNotNull(kit.history.keep(id))
        assertEquals(first, kit.history.keep(id))
        // Done and undone is not a change.
        kit.edit { document.setTitle("x"); document.undo() }
        assertEquals(first.id, kit.history.keep(id)?.id)
        kit.edit { draw() }
        kit.history.keep(id)

        val all = kit.history.versions(id)
        assertEquals(listOf(2, 1), all.map { it.strokeCount })
        assertEquals(listOf("Lecture", "Lecture"), all.map { it.title })
        assertEquals(store.readManifest(id).modifiedAtMillis, all.first().editedAtMillis)
    }

    @Test
    fun aNoteThatWasEmptiedIsAChangeToo() = runTest {
        val kit = kit(this)
        val stroke = kit.edit { draw() }
        kit.history.keep(id)
        kit.edit { document.eraseStrokes(listOf(stroke)) }
        kit.history.keep(id)
        assertEquals(listOf(0, 1), kit.history.versions(id).map { it.strokeCount })
    }

    @Test
    fun anOpenNoteIsKeptAsItIsOnScreen() = runTest {
        val kit = kit(this)
        val open = kit.sessions.acquire(id)
        clock.advance(1000)
        open.draw()
        assertEquals(1, kit.history.keep(id)?.strokeCount)
        clock.advance(1000)
        open.draw()
        assertEquals(2, kit.history.keep(id)?.strokeCount)
        kit.sessions.release(id)
        assertTrue(kit.sessions.openNoteIds().isEmpty())
    }

    @Test
    fun twoWhoKeepAtOnceKeepOne() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        (1..5).map { async { kit.history.keep(id) } }.awaitAll()
        assertEquals(1, kit.history.versions(id).size)
    }

    @Test
    fun aNameGoesToTheLastVersionWhenNothingChangedSince() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        kit.history.keep(id)
        kit.history.keep(id, " Before the exam ")
        assertEquals(listOf<String?>("Before the exam"), kit.history.versions(id).map { it.name })
        kit.edit { draw() }
        kit.history.keep(id, "After")
        assertEquals(listOf<String?>("After", "Before the exam"), kit.history.versions(id).map { it.name })
        kit.history.rename(id, kit.history.versions(id).first().id, " ")
        assertEquals(listOf(null, "Before the exam"), kit.history.versions(id).map { it.name })
    }

    @Test
    fun oldOnesThinOutAsNewOnesAreKept() = runTest {
        val kit = kit(this)
        repeat(3) { kit.edit { draw() }; kit.history.keep(id) }
        clock.advance(2 * 24 * 3_600_000L)
        kit.edit { draw() }
        kit.history.keep(id)
        assertEquals(listOf(4, 3), kit.history.versions(id).map { it.strokeCount })
    }

    @Test
    fun aClockSetBackDoesNotTurnTheListAround() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        kit.history.keep(id)
        clock.advance(-10_000_000)
        kit.edit { draw() }
        kit.history.keep(id)
        assertEquals(listOf(2, 1), kit.history.versions(id).map { it.strokeCount })
    }

    // -------------------------------------------------------------- restoring

    @Test
    fun restoringBringsBackWhatWasThereAndTakesAwayWhatWasNot() = runTest {
        val kit = kit(this)
        val (page, erased) = kit.edit {
            val page = document.addPage()
            draw()
            page to draw(page)
        }
        val before = kit.content()
        val version = kit.history.keep(id)!!
        kit.edit {
            document.eraseStrokes(listOf(erased))
            document.deletePage(page)
            document.setTitle("Other")
            document.edit("Mark") { setText(DocumentState.ROOT, "later", "x") }
            draw(document.addPage())
        }
        assertNotEquals(before, kit.content())

        kit.history.restore(id, version.id)

        assertEquals(before, kit.content())
        kit.edit { assertEquals("Lecture", state.noteTitle); assertEquals(2, state.pages().size) }
    }

    @Test
    fun whatWasJustBeforeIsKeptAndUndoTakesARestoreBackInOneStep() = runTest {
        val kit = kit(this)
        val open = kit.sessions.acquire(id)
        clock.advance(1000)
        open.draw()
        val version = kit.history.keep(id)!!
        clock.advance(1000)
        repeat(3) { open.draw() }
        val before = kit.content()

        kit.history.restore(id, version.id)
        assertEquals(1, open.state.strokesOn(open.state.pages().first()).size)
        assertEquals(listOf(4, 1), kit.history.versions(id).map { it.strokeCount })

        open.document.undo()
        assertEquals(before, kit.content())
        open.document.redo()
        assertEquals(1, open.state.strokesOn(open.state.pages().first()).size)
        kit.sessions.release(id)
    }

    @Test
    fun whatCameFromElsewhereJustBeforeARestoreIsKeptThoughItIsOlder() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        val old = kit.history.keep(id)!!
        kit.edit { draw() }
        kit.history.keep(id)
        val theirs = kit.edit { DocumentState().apply { restore(state.export()) } }
        val before = theirs.versions()
        com.example.noteapp.core.doc.NoteDocument(
            id, theirs, com.example.noteapp.core.oplog.LamportClock(ACTOR_B, 5_000), clock, sink = { }, random = Random(9),
        ).setTitle("From the phone")
        kit.sessions.withNote(id) { it.merge(theirs.operationsBetween(before), modifiedAtMillis = 5) }

        kit.history.restore(id, old.id)
        assertEquals(listOf("From the phone", "Lecture", "Lecture"), kit.history.versions(id).map { it.title })
    }

    @Test
    fun restoringWritesOnlyWhatIsDifferent() = runTest {
        val kit = kit(this)
        kit.edit { repeat(20) { draw() } }
        val version = kit.history.keep(id)!!
        kit.edit { document.setTitle("Other") }
        kit.history.restore(id, version.id)
        val open = kit.sessions.acquire(id)
        val stamp = open.state.register(DocumentState.ROOT, Fields.TITLE)!!.stamp
        assertEquals(stamp, open.state.highestOpId, "something besides the title was written")
        kit.sessions.release(id)
    }

    /** A page that goes takes what is on it along: a line per stroke would be sent to every device for nothing. */
    @Test
    fun aPageThatGoesIsOneChangeHoweverMuchIsOnIt() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        val version = kit.history.keep(id)!!
        val (page, stroke) = kit.edit { document.addPage().let { it to draw(it) } }
        kit.history.restore(id, version.id)
        kit.edit {
            assertTrue(state.isDeleted(page))
            assertNull(state.field(stroke, com.example.noteapp.core.oplog.StructuralFields.DELETED))
        }
    }

    @Test
    fun aRecordingBeingMadeIsLeftAlone() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        val version = kit.history.keep(id)!!
        val (running, done) = kit.edit {
            document.edit("Record") {
                create(ObjectTypes.AUDIO_TRACK, parent = DocumentState.ROOT) to
                    create(ObjectTypes.AUDIO_TRACK, parent = DocumentState.ROOT, fields = mapOf(Fields.ASSET to FieldValue.Text("a.m4a")))
            }
        }
        kit.history.restore(id, version.id)
        kit.edit { assertFalse(state.isDeleted(running)); assertTrue(state.isDeleted(done)) }
    }

    @Test
    fun aRestoreIsAnEditThatOtherDevicesTakeOver() = runTest {
        val kit = kit(this)
        val stroke = kit.edit { draw() }
        val version = kit.history.keep(id)!!
        kit.edit { document.eraseStrokes(listOf(stroke)); draw() }
        val other = kit.edit { DocumentState().apply { restore(state.export()) } }
        kit.history.restore(id, version.id)
        val here = kit.edit { DocumentState().apply { restore(state.export()) } }
        val seen = other.versions()
        other.applyAll(here.operationsBetween(seen))
        assertEquals(VersionContent.of(here).encode(), VersionContent.of(other).encode())
    }

    // ------------------------------------------------------------------ files

    @Test
    fun aStrokeOnlyAVersionNamesKeepsItsFileUntilTheVersionIsGone() = runTest {
        val kit = kit(this)
        val stroke = kit.edit { draw() }
        val version = kit.history.keep(id)!!
        val data = kit.edit {
            state.strokeDataIdOf(stroke)!!.also {
                val straight = writeStrokeData(StrokePoints(FloatArray(4) { it * 9f }, FloatArray(4) { 1f }))
                document.edit("Straighten") { setText(stroke, Fields.STROKE_DATA, straight) }
            }
        }
        kit.edit { assertEquals(0, collectGarbage()); assertEquals(0, collectGarbage()) }
        kit.history.restore(id, version.id)
        kit.edit { assertEquals(data, state.strokeDataIdOf(stroke)); assertTrue(strokeDataExists(data)) }

        kit.edit { document.edit("Straighten") { setText(stroke, Fields.STROKE_DATA, writeStrokeData(StrokePoints(FloatArray(4) { 1f }, FloatArray(4) { 1f }))) } }
        kit.history.versions(id).forEach { kit.history.delete(id, it.id) }
        kit.edit { collectGarbage(); assertFalse(strokeDataExists(data)) }
    }

    @Test
    fun aVersionThatCannotBeReadKeepsEveryFile() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        val version = kit.history.keep(id)!!
        kit.edit { writeStrokeData(StrokePoints(FloatArray(4), FloatArray(4))) }
        val path = store.noteDirectory(id) / NoteStore.VERSIONS_DIRECTORY / "${version.id}.version"
        files.write(path) { writeUtf8("not a version") }
        kit.edit { assertEquals(0, collectGarbage()) }
        assertEquals(2, strokeFiles())
        assertTrue(kit.history.versions(id).isEmpty(), "a damaged file must not take the list down")
        assertTrue(files.exists(path))
    }

    @Test
    fun undoKeepsTheFilesItWouldBringBack() {
        store.create(id, ACTOR_A, "n").use { note ->
            val stroke = note.draw()
            val data = note.state.strokeDataIdOf(stroke)!!
            note.document.edit("Straighten") { setText(stroke, Fields.STROKE_DATA, note.writeStrokeData(StrokePoints(FloatArray(4), FloatArray(4)))) }
            assertEquals(0, note.collectGarbage())
            note.document.undo()
            assertEquals(data, note.state.strokeDataIdOf(stroke))
            // And what redo would.
            assertEquals(0, note.collectGarbage())
        }
    }

    @Test
    fun anExportedNoteHasNoHistoryInIt() = runTest {
        val kit = kit(this)
        kit.edit { draw() }
        kit.history.keep(id)
        val packed = "/out.inknote".toPath()
        kit.sessions.packNote(id, packed)
        com.example.noteapp.core.format.zip.ZipReader.open(files, packed).use { zip ->
            assertTrue(zip.entries.none { NoteStore.VERSIONS_DIRECTORY in it.name })
        }
    }

    // ----------------------------------------------------- looking and copying

    @Test
    fun aVersionIsLookedAtWithoutTouchingTheNote() = runTest {
        val kit = kit(this)
        val stroke = kit.edit { draw() }
        val version = kit.history.keep(id)!!
        kit.edit { document.eraseStrokes(listOf(stroke)) }
        val manifest = store.readManifest(id)
        val now = kit.content()

        val seen = kit.history.open(id, version.id)
        val data = seen.state.strokeDataIdOf(seen.state.strokesOn(seen.state.pages().first()).single())!!
        assertEquals(8, seen.readStrokeData(data).size)
        seen.document.setTitle("Changed while looking")
        assertFailsWith<IllegalStateException> { seen.snapshot() }
        assertFailsWith<IllegalStateException> { seen.writeStrokeData(StrokePoints(FloatArray(2), FloatArray(2))) }
        assertEquals(0, seen.collectGarbage())
        seen.close()

        assertEquals(manifest, store.readManifest(id))
        assertEquals(now, kit.content())
    }

    @Test
    fun aCopyIsANoteOfItsOwnWithItsOwnFiles() = runTest {
        val kit = kit(this)
        val photo = ByteArray(300) { it.toByte() }
        kit.edit {
            draw()
            document.addImage(state.pages().first(), writeAsset(photo, "png"), RectPt(0f, 0f, 9f, 9f))
        }
        val version = kit.history.keep(id)!!
        kit.edit { draw() }
        clock.advance(5000)

        val copy = kit.history.copy(id, version.id, "Lecture, earlier")

        store.deleteNoteDirectory(id)
        val manifest = store.readManifest(copy)
        assertEquals("Lecture, earlier", manifest.title)
        assertEquals(clock.nowMillis(), manifest.createdAtMillis)
        assertEquals(1, strokeFiles(copy))
        store.open(copy, ACTOR_B).use { note ->
            val page = note.state.pages().first()
            assertEquals(8, note.readStrokeData(note.state.strokeDataIdOf(note.state.strokesOn(page).single())!!).size)
            assertContentEquals(photo, note.readAsset(note.state.field(note.state.imagesOn(page).single(), Fields.ASSET).let { (it as FieldValue.Text).value }))
            assertFalse(note.document.undoManager.canUndo)
        }
    }

    @Test
    fun aNameThatIsAPathIsRefused() = runTest {
        val kit = kit(this)
        assertFailsWith<IllegalArgumentException> { kit.history.delete(id, "../manifest") }
        assertFailsWith<NoteNotFoundException> { kit.history.restore(id, "1-gone") }
    }
}
