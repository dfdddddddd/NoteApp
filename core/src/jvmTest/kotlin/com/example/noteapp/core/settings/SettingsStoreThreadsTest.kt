package com.example.noteapp.core.settings

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.platform.JvmNoteLock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem

class SettingsStoreThreadsTest {
    /** The second change starts while the first is being worked out, and used to be written over by it. */
    @Test
    fun twoSettingsChangedAtOnceAreBothKept() {
        val files = FakeFileSystem()
        val lock: NoteLock = JvmNoteLock()
        val store = SettingsStore(files, "/settings.json".toPath(), lock = lock)
        val before = store.load()
        val inFirst = CountDownLatch(1)
        val secondDone = CountDownLatch(1)

        val first = thread {
            store.update {
                inFirst.countDown()
                // With the lock the second cannot finish meanwhile, so this just runs out.
                secondDone.await(300, TimeUnit.MILLISECONDS)
                it.copy(foldersFirst = !before.foldersFirst)
            }
        }
        assertTrue(inFirst.await(5, TimeUnit.SECONDS))
        val second = thread {
            store.update { it.copy(fullscreen = !before.fullscreen) }
            secondDone.countDown()
        }
        first.join(5_000)
        second.join(5_000)

        assertFalse(first.isAlive || second.isAlive)
        for (now in listOf(store.current, SettingsStore(files, "/settings.json".toPath()).load())) {
            assertEquals(before.copy(foldersFirst = !before.foldersFirst, fullscreen = !before.fullscreen), now)
        }
    }

    @Test
    fun folderIconsSetOnTwoThreadsAreAllKept() {
        val files = java.nio.file.Files.createTempDirectory("look").toFile()
        val store = LibraryLookStore(okio.FileSystem.SYSTEM, files.toOkioPath() / "look.json", JvmNoteLock())
        listOf("a", "b").map { who -> thread { repeat(150) { store.setFolderIcon(FolderId("$who$it"), "star") } } }.forEach { it.join(20_000) }
        assertEquals(300, store.look.value.folderIcons.size)
        files.deleteRecursively()
    }
}
