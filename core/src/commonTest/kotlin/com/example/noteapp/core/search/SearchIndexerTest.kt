package com.example.noteapp.core.search

import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StoredSearchText
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchIndexerTest {
    private val fs = newFakeFileSystem()
    private val store = NoteStore(fs, "/library".toPath(), FakeClock(), random = Random(2))
    private val index = SearchIndex()
    private val reads = mutableListOf<NoteId>()
    private val texts = mutableMapOf<String, String>()
    private var failFor: String? = null
    private var method = ""

    private val indexer = SearchIndexer(store, index) { id ->
        reads += id
        if (id.value == failFor) error("cannot open")
        SearchIndexer.NoteText(texts[id.value] ?: "", method)
    }

    private fun note(n: Int, title: String = "Note $n", modified: Long = 100): NoteEntry {
        val id = NoteId("note${n.toString().padStart(12, '0')}")
        store.create(id, ActorId("actorAAAAAAA"), title).close()
        return NoteEntry(id = id, title = title, modifiedAtMillis = modified)
    }

    @Test
    fun aNoteWithNoStoredTextIsStaleAndSearchableByTitleMeanwhile() {
        val a = note(1, "Fyzika")
        val stale = indexer.load(listOf(a))
        assertEquals(listOf(a), stale)
        assertEquals(listOf(a.id.value), index.search("fyzika").map { it.noteId })
    }

    @Test
    fun rebuildStoresTheTextAndMakesItSearchable() = runTest {
        val a = note(1)
        texts[a.id.value] = "Newtonův zákon"
        assertTrue(indexer.rebuild(a))
        assertEquals(StoredSearchText(100, "Newtonův zákon"), store.readSearchText(a.id))
        assertEquals(listOf(a.id.value), index.search("newtonuv").map { it.noteId })
    }

    @Test
    fun aFreshNoteIsLoadedFromItsFileWithoutBeingOpened() = runTest {
        val a = note(1)
        texts[a.id.value] = "integrál"
        indexer.rebuild(a)
        reads.clear()
        index.clear()
        val stale = indexer.load(listOf(a))
        assertEquals(emptyList(), stale)
        assertTrue(reads.isEmpty())
        assertEquals(listOf(a.id.value), index.search("integral").map { it.noteId })
    }

    @Test
    fun aNoteEditedSinceItsTextWasStoredIsStale() = runTest {
        val a = note(1, modified = 100)
        texts[a.id.value] = "old words"
        indexer.rebuild(a)
        val edited = a.copy(modifiedAtMillis = 200)
        assertEquals(listOf(edited), indexer.load(listOf(edited)))
        // Until it is rebuilt it is still found by what it had.
        assertEquals(listOf(a.id.value), index.search("old").map { it.noteId })
    }

    @Test
    fun aNoteStampedAsNewAsTheNoteIsNotStale() = runTest {
        val a = note(1, modified = 100)
        indexer.rebuild(a)
        assertEquals(emptyList(), indexer.load(listOf(a)))
    }

    @Test
    fun aNoteThatCannotBeReadKeepsWhatItHadAndDoesNotStopTheOthers() = runTest {
        val a = note(1)
        val b = note(2)
        texts[a.id.value] = "first"
        texts[b.id.value] = "second"
        indexer.rebuild(a)
        failFor = a.id.value
        assertFalse(indexer.rebuild(a.copy(modifiedAtMillis = 300)))
        assertEquals(StoredSearchText(100, "first"), store.readSearchText(a.id))
        assertTrue(indexer.rebuild(b))
        assertEquals(listOf(b.id.value), index.search("second").map { it.noteId })
    }

    @Test
    fun aRemovedNoteIsNoLongerFound() = runTest {
        val a = note(1)
        texts[a.id.value] = "gone soon"
        indexer.rebuild(a)
        indexer.remove(a.id)
        assertEquals(emptyList(), index.search("gone"))
    }

    @Test
    fun aMissingFolderForANoteIsNotACrash() {
        val ghost = NoteEntry(id = NoteId("note0000000000ff"), title = "Ghost", modifiedAtMillis = 5)
        val stale = indexer.load(listOf(ghost))
        assertEquals(listOf(ghost), stale)
    }

    // ---- handwriting that nobody has read yet ----------------------------------------------------

    @Test
    fun textFromBeforeHandwritingCouldBeReadIsStaleOnceItCan() = runTest {
        val a = note(1)
        indexer.rebuild(a)
        assertEquals(emptyList(), indexer.load(listOf(a)), "nothing to gain while it still cannot")
        assertEquals(listOf(a), indexer.load(listOf(a), "en/1"))
        method = "en/1"
        indexer.rebuild(a)
        assertEquals(emptyList(), indexer.load(listOf(a), "en/1"))
        assertEquals(listOf(a), indexer.load(listOf(a), "cs/1"), "another language is another reading")
        assertEquals(emptyList(), indexer.load(listOf(a)), "not being able to any more loses nothing")
    }

    @Test
    fun aFileFromBeforeThisWasRecordedIsReadAndCountsAsUnread() {
        val a = note(1)
        store.writeSearchText(a.id, 100, "typed")
        assertEquals(StoredSearchText(100, "typed", ""), store.readSearchText(a.id))
        assertEquals(listOf(a), indexer.load(listOf(a), "en/1"))
        assertEquals(1, index.search("typed").size)
    }
}
