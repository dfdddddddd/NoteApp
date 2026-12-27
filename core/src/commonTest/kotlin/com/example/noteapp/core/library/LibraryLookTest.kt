package com.example.noteapp.core.library

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.newFakeFileSystem
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryLookTest {
    private val files = newFakeFileSystem()
    private val path = "/library/library-look.json".toPath()
    private fun store() = LibraryLookStore(files, path).also { it.load() }

    @Test
    fun whatWasChosenIsThereAfterARestart() {
        store().apply { setFolderIcon(FolderId("f"), "school"); setLastPage(NoteId("n"), ObjectId("p")) }
        val again = store().look.value
        assertEquals("school", again.iconOf(FolderId("f")))
        assertEquals("p", again.lastPageOf(NoteId("n")))
    }

    @Test
    fun anIconCanBeTakenAway() {
        val store = store()
        store.setFolderIcon(FolderId("f"), "school")
        store.setFolderIcon(FolderId("f"), null)
        assertNull(store().look.value.iconOf(FolderId("f")))
    }

    @Test
    fun aDamagedFileIsAnAbsentOne() {
        files.createDirectories(path.parent!!)
        files.write(path) { writeUtf8("{ not json") }
        assertEquals(LibraryLook(), store().look.value)
    }

    @Test
    fun onlyTheMostRecentPagesAreKept() {
        val store = store()
        for (i in 0..LibraryLookStore.MAX_LAST_PAGES) store.setLastPage(NoteId("n$i"), ObjectId("p"))
        store.setLastPage(NoteId("n1"), ObjectId("q"))
        store.setLastPage(NoteId("new"), ObjectId("p"))
        val pages = store.look.value.lastPages
        assertEquals(LibraryLookStore.MAX_LAST_PAGES, pages.size)
        assertFalse("n0" in pages || "n2" in pages)
        assertEquals("q", pages["n1"], "visited again, so not among the oldest")
    }

    // ----------------------------------------------------------------- icons of one's own

    @Test
    fun anIconOfOnesOwnIsThereAfterARestartForAnyFolder() {
        val name = store().addIcon(byteArrayOf(1, 2, 3))
        val again = store()
        assertEquals(listOf(name), again.look.value.ownIcons)
        again.setFolderIcon(FolderId("a"), name)
        again.setFolderIcon(FolderId("b"), name)
        assertEquals(name, store().look.value.iconOf(FolderId("b")))
        assertContentEquals(byteArrayOf(1, 2, 3), store().iconPicture(name))
        assertTrue(files.exists("/library/folder-icons/.nomedia".toPath()), "the gallery would show it")
    }

    @Test
    fun aDeletedIconIsTakenOffEveryFolderThatHadIt() {
        val store = store()
        val gone = store.addIcon(byteArrayOf(1))
        val kept = store.addIcon(byteArrayOf(2))
        store.setFolderIcon(FolderId("a"), gone)
        store.setFolderIcon(FolderId("b"), kept)
        store.removeIcon(gone)
        for (look in listOf(store.look.value, store().look.value)) {
            assertEquals(listOf(kept), look.ownIcons)
            assertEquals(mapOf("b" to kept), look.folderIcons)
        }
        assertNull(store.iconPicture(gone))
    }

    /** The name comes out of a file that anyone can edit, and a delete must not follow it anywhere. */
    @Test
    fun aNameThatIsNotAnIconsLeadsNowhere() {
        val note = "/library/folder-icons/notes/secret.png".toPath()
        files.createDirectories(note.parent!!)
        files.write(note) { writeUtf8("x") }
        for (name in listOf("own-notes/secret", "own-../secret", "own-", "school")) {
            assertNull(store().iconPicture(name))
            store().removeIcon(name)
        }
        assertTrue(files.exists(note))
    }
}
