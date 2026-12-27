package com.example.noteapp.core.library

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibraryGroupingTest {
    private val day = 24L * 60 * 60 * 1000
    private val today = 100 * day

    private fun note(id: String, at: Long, favourite: Boolean = false, folder: String? = null) =
        NoteEntry(NoteId(id), id, modifiedAtMillis = at, favourite = favourite, folderId = folder?.let(::FolderId))

    private fun group(notes: List<NoteEntry>, by: NoteGrouping = NoteGrouping.DATE, sort: NoteSort = NoteSort.MODIFIED, favouritesFirst: Boolean = true) =
        LibraryGrouping.group(notes, by, sort, today, favouritesFirst).map { g -> g.key to g.notes.map { it.id.value } }

    @Test
    fun aDayBelongsToTheHeadingItFallsUnder() {
        val notes = listOf(
            note("midnight", today), note("yesterday", today - 1), note("sixDays", today - 6 * day),
            note("week", today - 6 * day - 1), note("month", today - 29 * day), note("old", today - 29 * day - 1),
        )
        assertEquals(
            listOf(
                NoteGroupKey.Today to listOf("midnight"),
                NoteGroupKey.ThisWeek to listOf("yesterday", "sixDays"),
                NoteGroupKey.ThisMonth to listOf("week", "month"),
                NoteGroupKey.Earlier to listOf("old"),
            ),
            group(notes),
        )
    }

    @Test
    fun oldestFirstPutsTheOldestHeadingFirst() {
        assertEquals(
            listOf(NoteGroupKey.Earlier, NoteGroupKey.Today),
            group(listOf(note("old", 0), note("new", today))).map { it.first },
        )
    }

    @Test
    fun aFavouriteIsListedOnceAtTheTop() {
        val notes = listOf(note("a", today), note("b", today, favourite = true))
        assertEquals(listOf(NoteGroupKey.Favourites to listOf("b"), NoteGroupKey.Today to listOf("a")), group(notes))
        assertEquals(listOf(NoteGroupKey.Today to listOf("a", "b")), group(notes, favouritesFirst = false))
    }

    @Test
    fun aListSortedByTitleIsNotBrokenUpByDate() {
        val notes = listOf(note("a", today), note("b", 0), note("c", today))
        assertEquals(listOf(NoteGroupKey.Rest to listOf("a", "b", "c")), group(notes, sort = NoteSort.TITLE))
    }

    @Test
    fun theDateIsTheOneSortedBy() {
        val note = NoteEntry(NoteId("n"), "n", createdAtMillis = 0, modifiedAtMillis = today)
        assertEquals(NoteGroupKey.Earlier, group(listOf(note), sort = NoteSort.CREATED).single().first)
        assertEquals(NoteGroupKey.Earlier, group(listOf(note), sort = NoteSort.OPENED).single().first)
    }

    @Test
    fun byFolderKeepsNotesInNoFolderTogether() {
        val notes = listOf(note("a", 3, folder = "f"), note("b", 2), note("c", 1, folder = "f"))
        assertEquals(
            listOf(NoteGroupKey.InFolder(FolderId("f")) to listOf("a", "c"), NoteGroupKey.NoFolder to listOf("b")),
            group(notes, NoteGrouping.FOLDER),
        )
        assertTrue(group(emptyList()).isEmpty())
    }

    // ---- folders ----

    private fun folder(id: String, parent: String? = null, order: String = id, trashed: Long? = null) =
        FolderEntry(FolderId(id), id, parent?.let(::FolderId), orderKey = order, trashedAtMillis = trashed)

    private fun lines(folders: List<FolderEntry>, notes: List<NoteEntry>, vararg expanded: String) =
        FolderTree.lines(folders, notes, expanded.map(::FolderId).toSet()).map { Triple(it.folder.name, it.depth, it.noteCount) }

    @Test
    fun aFolderCountsWhatIsInTheFoldersBelowIt() {
        val folders = listOf(folder("maths", "school"), folder("school"), folder("algebra", "maths"), folder("home"))
        val notes = listOf(note("1", 0, folder = "algebra"), note("2", 0, folder = "maths"), note("3", 0, folder = "school"), note("4", 0))
        assertEquals(listOf(Triple("home", 0, 0), Triple("school", 0, 3)), lines(folders, notes))
        assertEquals(
            listOf(Triple("home", 0, 0), Triple("school", 0, 3), Triple("maths", 1, 2), Triple("algebra", 2, 1)),
            lines(folders, notes, "school", "maths"),
        )
    }

    @Test
    fun foldersComeInTheirOwnOrder() {
        assertEquals(listOf("b", "a"), lines(listOf(folder("a", order = "2"), folder("b", order = "1")), emptyList()).map { it.first })
    }

    @Test
    fun aFolderWhoseParentIsGoneIsStillReachable() {
        assertEquals(listOf("lost"), lines(listOf(folder("lost", "gone")), emptyList()).map { it.first })
        assertEquals(listOf("lost"), lines(listOf(folder("lost", "bin"), folder("bin", trashed = 1)), emptyList()).map { it.first })
    }

    @Test
    fun foldersThatHoldEachOtherDoNotHang() {
        val loop = listOf(folder("a", "b"), folder("b", "a"), folder("c"))
        assertEquals(listOf("c"), lines(loop, emptyList(), "a", "b").map { it.first })
        assertEquals(2, FolderTree.pathTo(FolderId("a"), loop).size)
    }

    @Test
    fun thePathRunsFromTheTopDown() {
        val folders = listOf(folder("algebra", "maths"), folder("maths", "school"), folder("school"))
        assertEquals(listOf("school", "maths", "algebra"), FolderTree.pathTo(FolderId("algebra"), folders).map { it.name })
        assertTrue(FolderTree.pathTo(FolderId("nope"), folders).isEmpty())
    }

    @Test
    fun aFolderHoldsWhatIsDirectlyInItAndOneWithoutAParentIsAtTheTop() {
        val folders = listOf(folder("b", order = "2"), folder("a", order = "1"), folder("in-a", "a"), folder("lost", "gone", order = "3"), folder("thrown", trashed = 1))
        assertEquals(listOf("a", "b", "lost"), FolderTree.inside(null, folders).map { it.name })
        assertEquals(listOf("in-a"), FolderTree.inside(FolderId("a"), folders).map { it.name })
    }

    @Test
    fun aFolderChangesWhenANoteAnywhereBelowItDoes() {
        val folders = listOf(folder("a"), folder("in-a", "a"), folder("b"))
        val changed = FolderTree.changedAt(folders, listOf(note("1", 50, folder = "in-a"), note("2", 90), note("3", 20, folder = "a"), note("4", 70, folder = "gone")))
        assertEquals(mapOf(FolderId("a") to 50L, FolderId("in-a") to 50L, FolderId("b") to 0L), changed)
    }
}
