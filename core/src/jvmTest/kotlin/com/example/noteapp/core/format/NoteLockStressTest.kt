package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.platform.JvmNoteLock
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * The single-writer contract under real contention.
 *
 * On a device one note is touched from three threads at once: input commits on the main thread,
 * page and selection edits on an IO dispatcher, and the autosave loop snapshots and collects
 * garbage on another. The document model is deliberately unsynchronised, so [JvmNoteLock] is what
 * holds that together - and this test is what fails if anyone takes the lock out again. Without
 * it, a snapshot serialising mid-commit tears, journal frames interleave, and a commit landing in
 * the window where the snapshot swaps journal files is lost even though it was reported durable.
 */
class NoteLockStressTest {

    @Test
    fun concurrentCommitsAndSnapshotsLoseNothing() {
        val root = Files.createTempDirectory("notelock").toString().toPath()
        val store = NoteStore(
            fileSystem = FileSystem.SYSTEM,
            root = root,
            clock = FakeClock(),
            random = Random(7),
            noteLockFactory = ::JvmNoteLock,
            newInk = root / "private" / "new-ink",
        )
        val noteId = NoteId("stress0000000001")
        val note = store.create(noteId, ACTOR_A, "Stress")
        val page = note.state.pages().single()

        val writers = 3
        val strokesPerWriter = 120
        val start = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>(null)

        val writerThreads = (0 until writers).map { writer ->
            thread(name = "writer-$writer") {
                start.await()
                try {
                    repeat(strokesPerWriter) { i ->
                        val points = StrokePoints(
                            x = floatArrayOf(writer.toFloat(), i.toFloat()),
                            y = floatArrayOf(i.toFloat(), writer.toFloat()),
                            startTimeMillis = 0L,
                        )
                        // Write-then-reference as one unit, the way InkCommitter commits: between
                        // the two the geometry is unreferenced and the compactor would sweep it.
                        note.withDocumentLock {
                            val dataId = note.writeStrokeData(points)
                            note.document.addStroke(
                                page = page,
                                strokeDataId = dataId,
                                brush = BrushSpec.DEFAULT_BALLPOINT,
                                bounds = RectPt(0f, 0f, 10f, 10f),
                            )
                        }
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }
        }
        val compactor = thread(name = "compactor") {
            start.await()
            try {
                repeat(40) {
                    note.snapshot()
                    note.collectGarbage()
                }
            } catch (t: Throwable) {
                failure.compareAndSet(null, t)
            }
        }

        // What the autosave does a moment after each stroke, and somebody drawing the page meanwhile.
        val isOver = java.util.concurrent.atomic.AtomicBoolean()
        val others = listOf({ note.settleInk() }, { note.withDocumentLock { note.state.strokesOn(page) }.takeLast(20).forEach { note.readStrokeAside(note.withDocumentLock { note.state.strokeDataIdOf(it)!! }) } }).map { work ->
            thread { start.await(); try { while (!isOver.get()) work() } catch (t: Throwable) { failure.compareAndSet(null, t) } }
        }

        start.countDown()
        writerThreads.forEach { it.join() }
        compactor.join()
        isOver.set(true)
        others.forEach { it.join() }
        failure.get()?.let { throw AssertionError("a thread failed under contention", it) }

        assertEquals(
            writers * strokesPerWriter,
            note.state.strokesOn(page).size,
            "every committed stroke must be in the live document",
        )
        note.releaseWithoutSnapshot()

        // The journal and snapshot on disk, replayed cold, must hold every stroke too: a commit
        // that fell into a snapshot's journal swap would be missing exactly here.
        store.open(noteId, ACTOR_A).use { reopened ->
            val strokes = reopened.state.strokesOn(reopened.state.pages().single())
            assertEquals(
                writers * strokesPerWriter,
                strokes.size,
                "every committed stroke must survive a cold reopen",
            )
            val missingGeometry = strokes.firstOrNull { strokeId ->
                val dataId = reopened.state.strokeDataIdOf(strokeId)
                dataId == null || !reopened.strokeDataExists(dataId)
            }
            assertNull(missingGeometry, "no stroke may reference missing geometry")
        }
    }
}
