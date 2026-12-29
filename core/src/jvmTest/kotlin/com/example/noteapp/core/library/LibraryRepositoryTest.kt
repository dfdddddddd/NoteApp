package com.example.noteapp.core.library

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.library.db.LibraryDatabase
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryRepositoryTest {

    private lateinit var driver: JdbcSqliteDriver
    private lateinit var repository: LibraryRepository
    private lateinit var clock: FakeClock

    private val dayMillis = 24L * 60 * 60 * 1000

    @BeforeTest
    fun setUp() {
        driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        LibraryDatabase.Schema.create(driver)
        clock = FakeClock()
        repository = LibraryRepository(LibraryDatabase(driver), clock, Random(11))
    }

    @AfterTest
    fun tearDown() {
        driver.close()
    }

    private fun manifest(
        id: String,
        title: String,
        created: Long = clock.nowMillis(),
        modified: Long = clock.nowMillis(),
        pages: Int = 1,
        strokes: Int = 0,
    ) = NoteManifest(
        noteId = NoteId(id),
        title = title,
        canvasMode = CanvasMode.PAGED,
        createdAtMillis = created,
        modifiedAtMillis = modified,
        pageCount = pages,
        strokeCount = strokes,
    )

    // ----------------------------------------------------------------- folders

    @Test
    fun foldersNestArbitrarilyDeep() {
        val university = repository.createFolder("University")
        val physics = repository.createFolder("Physics", university.id)
        val term1 = repository.createFolder("Term 1", physics.id)

        assertEquals(listOf("University"), repository.folders().map { it.name })
        assertEquals(listOf("Physics"), repository.folders(university.id).map { it.name })
        assertEquals(listOf("Term 1"), repository.folders(physics.id).map { it.name })
        assertEquals(physics.id, repository.folder(term1.id)?.parentId)
    }

    @Test
    fun foldersKeepInsertionOrderAndCanBeReordered() {
        val a = repository.createFolder("Alpha")
        val b = repository.createFolder("Beta")
        val c = repository.createFolder("Gamma")
        assertEquals(listOf(a.id, b.id, c.id), repository.folders().map { it.id })

        repository.moveFolder(c.id, null, 0)
        assertEquals(listOf(c.id, a.id, b.id), repository.folders().map { it.id })
    }

    @Test
    fun renamingAndColouringFolders() {
        val folder = repository.createFolder("Untitled", color = ArgbColor.parse("#FF2196F3"))
        repository.renameFolder(folder.id, "Chemistry")

        val reloaded = repository.folder(folder.id)
        assertEquals("Chemistry", reloaded?.name)
        assertEquals(ArgbColor.parse("#FF2196F3"), reloaded?.color)
    }

    /** Trashing a folder must take its whole subtree, or restoring would give back a broken tree. */
    @Test
    fun trashingAFolderTrashesItsSubtreeAndNotes() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        repository.registerNote(manifest("note000000000001", "In parent"), parent.id)
        repository.registerNote(manifest("note000000000002", "In child"), child.id)
        repository.registerNote(manifest("note000000000003", "Elsewhere"))

        repository.trashFolder(parent.id)

        assertEquals(emptyList(), repository.folders().map { it.name })
        assertEquals(2, repository.trashedNotes().size)
        assertEquals(listOf("Elsewhere"), repository.notes().map { it.title })
    }

    // ------------------------------------------------------------------- notes

    @Test
    fun registeringANoteIndexesItsManifest() {
        val entry = repository.registerNote(manifest("note000000000001", "Thermodynamics", pages = 12, strokes = 843))

        assertEquals("Thermodynamics", entry.title)
        assertEquals(12, entry.pageCount)
        assertEquals(843, entry.strokeCount)
        assertEquals(SyncState.LOCAL_ONLY, entry.syncState)

        val reloaded = repository.note(NoteId("note000000000001"))
        assertNotNull(reloaded)
        assertEquals(entry, reloaded)
    }

    /**
     * Re-indexing after an edit must not undo library-only decisions. Losing which folder a note
     * lives in every time it is saved would be unusable.
     */
    @Test
    fun reRegisteringPreservesFolderFavouriteAndCover() {
        val folder = repository.createFolder("Maths")
        repository.registerNote(manifest("note000000000001", "Algebra"), folder.id)
        repository.setFavourite(NoteId("note000000000001"), true)
        repository.setCoverColor(NoteId("note000000000001"), ArgbColor.parse("#FF4CAF50"))

        clock.advance(5_000)
        repository.registerNote(manifest("note000000000001", "Algebra II", pages = 4))

        val entry = repository.note(NoteId("note000000000001"))!!
        assertEquals("Algebra II", entry.title)
        assertEquals(4, entry.pageCount)
        assertEquals(folder.id, entry.folderId)
        assertTrue(entry.favourite)
        assertEquals(ArgbColor.parse("#FF4CAF50"), entry.coverColor)
    }

    @Test
    fun notesAreScopedToTheirFolder() {
        val folder = repository.createFolder("Biology")
        repository.registerNote(manifest("note000000000001", "Cells"), folder.id)
        repository.registerNote(manifest("note000000000002", "Loose note"))

        assertEquals(listOf("Cells"), repository.notes(folder.id).map { it.title })
        assertEquals(listOf("Loose note"), repository.notes(null).map { it.title })
        assertEquals(2, repository.allNotes().size)
    }

    @Test
    fun sortingByTitleUsesNaturalOrder() {
        repository.registerNote(manifest("note000000000001", "Lecture 10"))
        repository.registerNote(manifest("note000000000002", "Lecture 2"))
        repository.registerNote(manifest("note000000000003", "Lecture 1"))

        assertEquals(
            listOf("Lecture 1", "Lecture 2", "Lecture 10"),
            repository.notes(null, NoteSort.TITLE, SortDirection.ASCENDING).map { it.title },
        )
        assertEquals(
            listOf("Lecture 10", "Lecture 2", "Lecture 1"),
            repository.notes(null, NoteSort.TITLE, SortDirection.DESCENDING).map { it.title },
        )
    }

    @Test
    fun sortingByCreatedAndModified() {
        repository.registerNote(manifest("note000000000001", "oldest", created = 1_000, modified = 9_000))
        repository.registerNote(manifest("note000000000002", "middle", created = 2_000, modified = 5_000))
        repository.registerNote(manifest("note000000000003", "newest", created = 3_000, modified = 1_000))

        assertEquals(
            listOf("oldest", "middle", "newest"),
            repository.notes(null, NoteSort.CREATED, SortDirection.ASCENDING).map { it.title },
        )
        assertEquals(
            listOf("oldest", "middle", "newest"),
            repository.notes(null, NoteSort.MODIFIED, SortDirection.DESCENDING).map { it.title },
        )
    }

    @Test
    fun sortingByTotalTrackedTime() {
        repository.registerNote(manifest("note000000000001", "brief"))
        repository.registerNote(manifest("note000000000002", "long"))
        repository.updateTimeTotals(NoteId("note000000000001"), 60_000, 30_000, 2)
        repository.updateTimeTotals(NoteId("note000000000002"), 7_200_000, 3_600_000, 11)

        val sorted = repository.notes(null, NoteSort.TOTAL_TIME, SortDirection.DESCENDING)
        assertEquals(listOf("long", "brief"), sorted.map { it.title })
        assertEquals(7_200_000, sorted.first().totalOpenMillis)
        assertEquals(11, sorted.first().sessionCount)
    }

    @Test
    fun sortingIsStableForEqualKeys() {
        repeat(5) { repository.registerNote(manifest("note00000000000$it", "same", created = 100)) }
        val first = repository.notes(null, NoteSort.CREATED, SortDirection.ASCENDING).map { it.id }
        val second = repository.notes(null, NoteSort.CREATED, SortDirection.ASCENDING).map { it.id }
        assertEquals(first, second)
    }

    @Test
    fun favouritesAndRecentlyOpened() {
        repository.registerNote(manifest("note000000000001", "one"))
        repository.registerNote(manifest("note000000000002", "two"))
        repository.registerNote(manifest("note000000000003", "three"))

        repository.setFavourite(NoteId("note000000000002"), true)
        assertEquals(listOf("two"), repository.favourites().map { it.title })

        clock.advance(1_000)
        repository.markOpened(NoteId("note000000000003"))
        clock.advance(1_000)
        repository.markOpened(NoteId("note000000000001"))

        assertEquals(listOf("one", "three"), repository.recentlyOpened().map { it.title })
        assertEquals(listOf("one"), repository.recentlyOpened(limit = 1).map { it.title })
    }

    @Test
    fun starringOrFilingANoteIsNotAChangeToIt() {
        val folder = repository.createFolder("Target")
        val id = NoteId("note000000000001")
        repository.registerNote(manifest(id.value, "old"))
        val before = repository.note(id)!!.modifiedAtMillis
        clock.advance(86_400_000)
        repository.setFavourite(id, true)
        repository.moveNote(id, folder.id)
        assertEquals(before, repository.note(id)!!.modifiedAtMillis)
    }

    @Test
    fun aNoteIsChosenForTheWatchAndTakenOffAgain() {
        val id = NoteId("note000000000001")
        val other = NoteId("note000000000002")
        repository.registerNote(manifest(id.value, "Shopping"))
        repository.registerNote(manifest(other.value, "Diary"))
        val before = repository.note(id)!!
        assertFalse(before.onWatch)
        clock.advance(86_400_000)
        repository.setOnWatch(id, true)
        assertEquals(before.copy(onWatch = true), repository.note(id), "nothing else about it is changed")
        assertEquals(listOf(id), repository.allNotes().filter { it.onWatch }.map { it.id })
        repository.setOnWatch(id, false)
        assertEquals(before, repository.note(id))
    }

    @Test
    fun anEditDoesNotTakeANoteOffTheWatchAndRemovingItForGoodDoes() {
        val id = NoteId("note000000000001")
        repository.registerNote(manifest(id.value, "Shopping"))
        repository.setOnWatch(id, true)
        assertTrue(repository.registerNote(manifest(id.value, "Shopping list")).onWatch)
        assertTrue(repository.note(id)!!.onWatch)
        repository.dropNote(id)
        repository.registerNote(manifest(id.value, "Shopping"))
        assertFalse(repository.note(id)!!.onWatch)
    }

    /** It is kept as a tag, which is nobody's business but the library's. */
    @Test
    fun beingOnTheWatchIsNotOneOfThePersonsTags() {
        val id = NoteId("note000000000001")
        repository.registerNote(manifest(id.value, "Shopping"))
        repository.setOnWatch(id, true)
        assertEquals(emptyList(), repository.tags())
        assertEquals(emptyList(), repository.tagsOf(id))
    }

    @Test
    fun aFolderKeepsItsColour() {
        val folder = repository.createFolder("Maths")
        repository.setFolderColor(folder.id, com.example.noteapp.core.doc.ArgbColor(0xFF2F855F.toInt()))
        assertEquals(0xFF2F855F.toInt(), repository.folder(folder.id)!!.color?.packed)
        repository.setFolderColor(folder.id, null)
        assertEquals(null, repository.folder(folder.id)!!.color)
    }

    @Test
    fun movingAndRenamingNotes() {
        val folder = repository.createFolder("Target")
        repository.registerNote(manifest("note000000000001", "Draft"))

        repository.moveNote(NoteId("note000000000001"), folder.id)
        repository.renameNote(NoteId("note000000000001"), "Final")

        val entry = repository.note(NoteId("note000000000001"))!!
        assertEquals(folder.id, entry.folderId)
        assertEquals("Final", entry.title)
    }

    // ------------------------------------------------------------------- trash

    @Test
    fun trashedNotesLeaveTheLibraryAndComeBack() {
        repository.registerNote(manifest("note000000000001", "Deleted soon"))
        repository.registerNote(manifest("note000000000002", "Kept"))

        repository.trashNote(NoteId("note000000000001"))
        assertEquals(listOf("Kept"), repository.notes().map { it.title })
        assertEquals(listOf("Deleted soon"), repository.trashedNotes().map { it.title })
        assertTrue(repository.note(NoteId("note000000000001"))!!.isTrashed)

        repository.restoreNote(NoteId("note000000000001"))
        assertEquals(2, repository.notes().size)
        assertEquals(emptyList(), repository.trashedNotes())
        assertFalse(repository.note(NoteId("note000000000001"))!!.isTrashed)
    }

    @Test
    fun trashIsPurgedAfterThirtyDaysAndNotBefore() {
        repository.registerNote(manifest("note000000000001", "Doomed"))
        repository.trashNote(NoteId("note000000000001"))

        clock.advance(29 * dayMillis)
        assertTrue(repository.purgeExpiredTrash().isEmpty, "nothing should expire before 30 days")
        assertNotNull(repository.note(NoteId("note000000000001")))

        clock.advance(2 * dayMillis)
        val purged = repository.purgeExpiredTrash()
        assertEquals(listOf(NoteId("note000000000001")), purged.purgedNotes)
        assertNull(repository.note(NoteId("note000000000001")))
    }

    @Test
    fun purgeRetentionWindowIsConfigurable() {
        repository.registerNote(manifest("note000000000001", "Doomed"))
        repository.trashNote(NoteId("note000000000001"))
        clock.advance(8 * dayMillis)

        assertTrue(repository.purgeExpiredTrash(retentionDays = 30).isEmpty)
        assertEquals(1, repository.purgeExpiredTrash(retentionDays = 7).purgedNotes.size)
    }

    /** Purging reports what it removed so the caller can reclaim the files; it never deletes them. */
    @Test
    fun purgeReportsFoldersAsWellAsNotes() {
        val folder = repository.createFolder("Old term")
        repository.registerNote(manifest("note000000000001", "Inside"), folder.id)
        repository.trashFolder(folder.id)
        clock.advance(31 * dayMillis)

        val purged = repository.purgeExpiredTrash()
        assertEquals(listOf(folder.id), purged.purgedFolders)
        assertEquals(listOf(NoteId("note000000000001")), purged.purgedNotes)
    }

    // -------------------------------------------------------------------- tags

    @Test
    fun tagsAttachToNotesAndAreDeduplicatedByName() {
        repository.registerNote(manifest("note000000000001", "Heat pump quote"))
        repository.registerNote(manifest("note000000000002", "Boiler service"))

        val house = repository.createTag("house", ArgbColor.parse("#FFFF9800"))
        assertEquals(house.id, repository.createTag("house").id, "tag names must be unique")

        repository.tagNote(NoteId("note000000000001"), house.id)
        repository.tagNote(NoteId("note000000000002"), house.id)
        // Linking twice must be harmless.
        repository.tagNote(NoteId("note000000000002"), house.id)

        assertEquals(2, repository.notesWithTag(house.id).size)
        assertEquals(listOf("house"), repository.tagsOf(NoteId("note000000000001")).map { it.name })

        repository.untagNote(NoteId("note000000000002"), house.id)
        assertEquals(1, repository.notesWithTag(house.id).size)
    }

    @Test
    fun trashedNotesAreExcludedFromTagResults() {
        repository.registerNote(manifest("note000000000001", "Tagged"))
        val tag = repository.createTag("work")
        repository.tagNote(NoteId("note000000000001"), tag.id)
        repository.trashNote(NoteId("note000000000001"))

        assertEquals(emptyList(), repository.notesWithTag(tag.id))
    }

    // ----------------------------------------------------------------- rebuild

    @Test
    fun theIndexCanBeRebuiltFromManifestsAlone() {
        val manifests = (1..25).map {
            manifest("note00000000%04d".format(it), "Note $it", pages = it)
        }
        repository.rebuildFrom(manifests)

        assertEquals(25, repository.countLiveNotes())
        assertEquals(
            listOf("Note 1", "Note 2", "Note 3"),
            repository.allNotes(NoteSort.TITLE, SortDirection.ASCENDING).take(3).map { it.title },
        )
    }

    @Test
    fun syncStateAndLockFlagsPersist() {
        repository.registerNote(manifest("note000000000001", "Shared"))
        repository.setSyncState(NoteId("note000000000001"), SyncState.CONFLICT)
        repository.setLocked(NoteId("note000000000001"), true)

        val entry = repository.note(NoteId("note000000000001"))!!
        assertEquals(SyncState.CONFLICT, entry.syncState)
        assertTrue(entry.locked)
    }

    @Test
    fun untitledNotesGetAReadableFallback() {
        val entry = repository.registerNote(manifest("note000000000001", "   "))
        assertEquals("Untitled note", entry.displayTitle())
    }
}
