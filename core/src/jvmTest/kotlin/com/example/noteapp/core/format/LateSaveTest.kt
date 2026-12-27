package com.example.noteapp.core.format

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.sync.drawStroke
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import okio.Path.Companion.toPath

/**
 * The autosave of a note that is being closed runs on another thread, and may get its turn only once the note is
 * closed and opened again. By then the files are another's: it would write an old note over them, and delete what the
 * new one has written down since.
 */
class LateSaveTest {
    /** Calls [onFree] whenever nobody holds it any more, which is when somebody waiting would have their turn. */
    private class WatchedLock : NoteLock {
        private var depth = 0
        var onFree: () -> Unit = {}
        override fun lock() { depth += 1 }
        override fun unlock() { depth -= 1; if (depth == 0) onFree() }
    }

    private val files = newFakeFileSystem()
    private val store = NoteStore(files, "/library".toPath(), FakeClock(), JavaDeflate, Random(1), noteLockFactory = ::WatchedLock)
    private val id = NoteId("note00000001")
    private val actor = ActorId("actor0000000")

    @Test
    fun nobodyGetsATurnBetweenTheLastSaveAndTheClosing() {
        for (close in listOf(NoteStore.OpenNote::close, NoteStore.OpenNote::releaseWithoutSnapshot)) {
            val note = if (store.exists(id)) store.open(id, actor) else store.create(id, actor, "Note")
            note.drawStroke(Random(2))
            var saved: Boolean? = null
            val lock = note.lock as WatchedLock
            lock.onFree = {
                lock.onFree = {}
                saved = runCatching { note.snapshot() }.isSuccess
            }
            close(note)
            assertEquals(false, saved, "it was saved again after ${close.name} had done so")
        }
    }

    @Test
    fun aClosedNoteDeletesNothing() {
        val old = store.create(id, actor, "Note")
        old.close()
        val new = store.open(id, actor)
        new.drawStroke(Random(2))
        val strokes = store.noteDirectory(id) / "strokes"
        assertEquals(1, files.list(strokes).size)
        old.collectGarbage()
        assertEquals(1, files.list(strokes).size, "the line that was drawn since is gone")
        assertTrue(new.collectGarbage() == 0)
    }
}
