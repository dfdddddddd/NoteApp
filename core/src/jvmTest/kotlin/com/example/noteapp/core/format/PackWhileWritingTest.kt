package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.doc.totalStrokeCount
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.platform.JvmNoteLock
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Source

/** The copy beside a note is written when it is left, and whoever opens it again at once finds it still being written. */
class PackWhileWritingTest {
    private val id = NoteId("note000000000001")
    private var onStroke: () -> Unit = {}
    private var onLook: () -> Unit = {}
    private val files: FileSystem = object : ForwardingFileSystem(newFakeFileSystem()) {
        override fun list(dir: Path): List<Path> {
            if (dir.name == "strokes") onLook()
            return super.list(dir)
        }

        override fun source(file: Path): Source {
            if (file.name.endsWith(".stroke")) onStroke()
            return super.source(file)
        }
    }
    private val clock = FakeClock()
    private val store = NoteStore(files, TEST_LIBRARY_ROOT, clock, noteLockFactory = ::JvmNoteLock)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sessions = NoteSessions(store, clock, { ACTOR_A }, scope)
    private val copy = TEST_LIBRARY_ROOT / "copy.inknote"

    private fun NoteStore.OpenNote.write(strokes: Int) = repeat(strokes) { n ->
        val points = StrokePoints(floatArrayOf(1f, 2f + n), floatArrayOf(1f, 5f), floatArrayOf(0.5f, 0.5f))
        document.addStroke(state.pages().first(), writeStrokeData(points), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
    }

    /** Between the reading of what changes and the looking for the strokes, the pen may come down. */
    @Test
    fun aStrokeThatComesLaterIsNotInTheCopy() = runBlocking {
        store.create(id, ACTOR_A, "Later").use { it.write(3) }
        val note = sessions.acquire(id)
        onLook = {
            onLook = {}
            note.write(1)
        }

        sessions.packNote(id, copy)

        onLook = {}
        sessions.release(id)
        assertEquals(3, ZipReader.open(files, copy, StoredOnlyDeflate).use { zip -> zip.entries.count { it.name.endsWith(".stroke") } })
        scope.cancel()
    }

    /** Tidying up may run while a note is packed. */
    @Test
    fun whatIsTidiedAwayMeanwhileIsLeftOut() = runBlocking {
        store.create(id, ACTOR_A, "Tidy").use { note ->
            note.write(2)
            note.writeStrokeData(StrokePoints(floatArrayOf(9f, 9f), floatArrayOf(1f, 5f), floatArrayOf(0.5f, 0.5f)))
        }
        val note = sessions.acquire(id)
        onStroke = {
            onStroke = {}
            val kept = note.state.referencedStrokeDataIds()
            files.list(TEST_LIBRARY_ROOT / "notes" / id.value / "strokes").filter { it.name.removeSuffix(".stroke") !in kept }.forEach { files.delete(it) }
        }

        sessions.packNote(id, copy)

        sessions.release(id)
        assertEquals(2, ZipReader.open(files, copy, StoredOnlyDeflate).use { zip -> zip.entries.count { it.name.endsWith(".stroke") } })
        scope.cancel()
    }

    @Test
    fun theNoteCanBeWrittenInWhileItIsPackedAndTheCopyIsAsItWasBefore() = runBlocking {
        store.create(id, ACTOR_A, "Before").use { it.write(3) }
        val note = sessions.acquire(id)
        note.write(2)
        var waited = 0
        onStroke = {
            onStroke = {}
            // As the screen does, on a thread of its own.
            val other = thread { note.document.setTitle("Meanwhile"); note.write(1) }
            other.join(TimeUnit.SECONDS.toMillis(5))
            if (other.isAlive) waited += 1
        }

        sessions.packNote(id, copy)

        assertEquals(0, waited, "whoever writes in the note waits for all of it to be packed")
        assertEquals("Meanwhile", note.state.noteTitle)
        sessions.release(id)
        val packed = store.open(id, ACTOR_A).use { it.state.referencedStrokeDataIds() }.size
        val inTheCopy = ZipReader.open(files, copy, StoredOnlyDeflate).use { zip -> zip.entries.count { it.name.endsWith(".stroke") } }
        assertEquals(6, packed)
        assertEquals(5, inTheCopy, "a stroke that came later may be half written, and is not in the copy")
        val again = NoteId("note000000000002")
        store.unpack(copy, asNoteId = again)
        store.open(again, ACTOR_A).use { packed ->
            assertEquals("Before", packed.state.noteTitle)
            assertEquals(5, packed.state.totalStrokeCount())
            packed.state.referencedStrokeDataIds().forEach { assertTrue(packed.strokeDataExists(it), "a stroke is missing in the copy") }
        }
        scope.cancel()
    }
}
