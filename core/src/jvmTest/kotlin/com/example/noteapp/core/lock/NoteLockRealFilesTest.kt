package com.example.noteapp.core.lock

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.lock.RecoveryWords.Language
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JvmNoteLock
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.measureTime
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** The same on a real disk, with more than one thread, where a rename and an open file mean what they mean. */
class NoteLockRealFilesTest {
    private val root = Files.createTempDirectory("lock").toOkioPath()
    private val id = NoteId("note000000000001")
    private val locks = NoteLocks(FileSystem.SYSTEM, root, JavaCrypto, Vaults(JavaCrypto, rounds = 5), JvmNoteLock())
    private val store = NoteStore(FileSystem.SYSTEM, root, FakeClock(), noteLockFactory = ::JvmNoteLock, locks = locks)

    private fun NoteStore.OpenNote.draw(from: Int) = withDocumentLock {
        val points = StrokePoints(FloatArray(40) { from + it * 3f }, FloatArray(40) { it * 2f })
        document.addStroke(state.pages().first(), writeStrokeData(points), BrushSpec.DEFAULT_BALLPOINT, points.bounds())
        Unit
    }

    private fun NoteStore.OpenNote.firstOfEach() =
        state.strokesOn(state.pages().first()).map { readStrokeData(state.strokeDataIdOf(it)!!).x.first().toInt() }

    @Test
    fun drawingWhileTheNoteIsBeingSealedLosesNoStroke() {
        try {
            val open = store.create(id, ACTOR_A, "Big")
            repeat(600) { open.draw(it) }
            val picture = Random(3).nextBytes(3_000_000)
            val name = open.writeAsset(picture, "pdf")
            locks.choosePassword("pass", Language.ENGLISH, 1)
            open.lockWith(locks.newKey()!!)
            val pen = thread { repeat(200) { open.draw(1000 + it) } }
            val cleaning = thread { repeat(20) { open.collectGarbage() } }
            val took = try { measureTime { assertTrue(open.settleLock()) } } finally { pen.join(); cleaning.join() }
            println("sealed 600 strokes and 3 MB in $took")
            open.close()
            locks.forget()
            assertTrue(locks.unlock("pass"))
            store.open(id, ACTOR_A).use {
                assertEquals((0 until 600) + (1000 until 1200), it.firstOfEach())
                assertContentEquals(picture, FileSystem.SYSTEM.read(it.assetPath(name)) { readByteArray() })
            }
            for (file in FileSystem.SYSTEM.listRecursively(store.noteDirectory(id)).filter { FileSystem.SYSTEM.metadata(it).isRegularFile }) {
                if (file.name in SealingFileSystem.READABLE) continue
                assertEquals("NOTESEAL", FileSystem.SYSTEM.read(file) { readUtf8(8) }, "$file")
            }
        } finally {
            FileSystem.SYSTEM.deleteRecursively(root)
        }
    }

    /** Locked on another device while it is open here, where the password has not been given. */
    @Test
    fun aNoteThatCannotBeSealedYetIsNotTakenForSealed() {
        try {
            store.create(id, ACTOR_A, "Diary").close()
            locks.choosePassword("pass", Language.ENGLISH, 1)
            val key = locks.newKey()!!
            locks.forget()
            store.open(id, ACTOR_A).use { open ->
                locks.lock(id, key)
                open.draw(1)
                assertFalse(open.settleLock())
                assertEquals(LockState.SEALING, locks.recordOf(id)?.state)
                assertTrue(locks.unlock("pass"))
                assertTrue(open.settleLock())
            }
            assertEverythingSealed()
        } finally {
            FileSystem.SYSTEM.deleteRecursively(root)
        }
    }

    /** As when the copy beside the note, sync and the screen all want it finished. */
    @Test
    fun severalThatFinishTheSameLockDoNotGetInEachOthersWay() {
        try {
            val open = store.create(id, ACTOR_A, "Diary")
            repeat(150) { open.draw(it) }
            val picture = Random(3).nextBytes(3_000_000)
            val name = open.writeAsset(picture, "pdf")
            locks.choosePassword("pass", Language.ENGLISH, 1)
            open.lockWith(locks.newKey()!!)
            val failures = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
            List(4) { thread { try { assertTrue(open.settleLock()) } catch (failure: Throwable) { failures += failure } } }.forEach { it.join() }
            assertEquals(emptyList(), failures)
            assertEquals((0 until 150).toList(), open.firstOfEach())
            assertContentEquals(picture, open.readAsset(name))
            open.close()
            assertEverythingSealed()
        } finally {
            FileSystem.SYSTEM.deleteRecursively(root)
        }
    }

    @Test
    fun aNoteSomethingStillHasOpenAsksForThePasswordAllTheSame() {
        try {
            val open = store.create(id, ACTOR_A, "Diary")
            locks.choosePassword("pass", Language.ENGLISH, 1)
            open.lockWith(locks.newKey()!!)
            locks.forget()
            assertFalse(locks.canOpen(id))
            // Which can still finish what it was doing.
            open.draw(1)
            assertTrue(open.settleLock())
            open.close()
            assertEverythingSealed()
        } finally {
            FileSystem.SYSTEM.deleteRecursively(root)
        }
    }

    private fun assertEverythingSealed() {
        for (file in FileSystem.SYSTEM.listRecursively(store.noteDirectory(id)).filter { FileSystem.SYSTEM.metadata(it).isRegularFile }) {
            if (file.name in SealingFileSystem.READABLE) continue
            assertEquals("NOTESEAL", FileSystem.SYSTEM.read(file) { readUtf8(8) }, "$file")
        }
    }
}
