package com.example.noteapp.core.library

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.library.db.LibraryDatabase
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Trash and restore over folder subtrees.
 *
 * Trashing a folder stamps everything in it with one timestamp; restoring matches that stamp, so
 * what went out together comes back together while anything trashed separately stays put. The
 * one-level restore this replaces brought back a folder whose subfolders stayed in the trash and
 * were purged thirty days later.
 */
class FolderTrashTest {

    private lateinit var driver: JdbcSqliteDriver
    private lateinit var repository: LibraryRepository
    private lateinit var clock: FakeClock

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

    private fun note(id: String, title: String, folder: FolderEntry?): NoteEntry =
        repository.registerNote(
            NoteManifest(
                noteId = NoteId(id),
                title = title,
                canvasMode = CanvasMode.PAGED,
                createdAtMillis = clock.nowMillis(),
                modifiedAtMillis = clock.nowMillis(),
                pageCount = 1,
                strokeCount = 0,
            ),
            folderId = folder?.id,
        )

    @Test
    fun restoringAFolderBringsBackItsWholeSubtree() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        val grandchild = repository.createFolder("Grandchild", child.id)
        note("note000000000001", "In parent", parent)
        note("note000000000002", "In grandchild", grandchild)

        clock.advance(1_000)
        val trashed = repository.trashFolder(parent.id)
        assertEquals(2, trashed.size, "both notes go out with the folder")
        assertTrue(repository.folders().isEmpty())
        assertEquals(2, repository.trashedNotes().size)

        clock.advance(1_000)
        repository.restoreFolder(parent.id)

        assertEquals(listOf("Parent"), repository.folders().map { it.name })
        assertEquals(listOf("Child"), repository.folders(parent.id).map { it.name })
        assertEquals(listOf("Grandchild"), repository.folders(child.id).map { it.name })
        assertTrue(repository.trashedNotes().isEmpty(), "both notes come back with it")
        assertEquals(1, repository.notes(grandchild.id).size)
    }

    @Test
    fun aNoteTrashedEarlierStaysInTheTrashWhenItsFolderIsRestored() {
        val folder = repository.createFolder("Folder")
        val earlier = note("note000000000001", "Trashed on its own", folder)
        val later = note("note000000000002", "Trashed with the folder", folder)

        clock.advance(1_000)
        repository.trashNote(earlier.id)
        clock.advance(1_000)
        repository.trashFolder(folder.id)
        clock.advance(1_000)
        repository.restoreFolder(folder.id)

        val stillTrashed = repository.trashedNotes().map { it.id }
        assertEquals(listOf(earlier.id), stillTrashed, "a separate trashing keeps its own stamp")
        assertNotNull(repository.note(later.id))
        assertNull(repository.note(later.id)?.trashedAtMillis)
    }

    /** Nothing shows a live note inside a folder that is in the trash, so the folder comes too. */
    @Test
    fun aNoteRestoredFromATrashedFolderBringsItsFoldersBackWithNothingElseInThem() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        val wanted = note("note000000000001", "Wanted", child)
        val sibling = note("note000000000002", "Sibling", child)
        repository.trashFolder(parent.id)

        repository.restoreNote(wanted.id)

        assertEquals(listOf("Parent"), repository.folders().map { it.name })
        assertEquals(listOf("Child"), repository.folders(parent.id).map { it.name })
        assertEquals(listOf(wanted.id), repository.notes(child.id).map { it.id })
        assertEquals(listOf(sibling.id), repository.trashedNotes().map { it.id })
    }

    @Test
    fun aNoteWhoseFolderWasDeletedForGoodIsRestoredToTheTopLevel() {
        val folder = repository.createFolder("Folder")
        val note = note("note000000000001", "Wanted", folder)
        repository.trashFolder(folder.id)
        repository.purgeFolder(folder.id) { false } // its files were in use, so the note stayed

        repository.restoreNote(note.id)

        assertEquals(listOf(note.id), repository.notes().map { it.id })
    }

    @Test
    fun aNoteRestoredFromAFolderThatIsStillThereGoesBackToIt() {
        val folder = repository.createFolder("Folder")
        val note = note("note000000000001", "Wanted", folder)
        repository.trashNote(note.id)

        repository.restoreNote(note.id)

        assertEquals(listOf(note.id), repository.notes(folder.id).map { it.id })
    }

    @Test
    fun aSubfolderRestoredFromATrashedFolderBringsTheFolderBackToo() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        note("note000000000001", "In child", child)
        repository.trashFolder(parent.id)

        repository.restoreFolder(child.id)

        assertEquals(listOf("Parent"), repository.folders().map { it.name })
        assertEquals(listOf("Child"), repository.folders(parent.id).map { it.name })
        assertEquals(1, repository.notes(child.id).size)
    }

    /** What was taken out of the trash is not the trash's to delete any more. */
    @Test
    fun purgingAFolderSparesWhatWasRestoredFromIt() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        val doomed = note("note000000000001", "Doomed", parent)
        val wanted = note("note000000000002", "Wanted", parent)
        val inChild = note("note000000000003", "In child", child)
        repository.trashFolder(parent.id)
        // As an index written before restoring moved things to the top level would have it.
        driver.execute(null, "UPDATE note SET trashedAt = NULL WHERE id IN ('${wanted.id.value}', '${inChild.id.value}')", 0)
        driver.execute(null, "UPDATE folder SET trashedAt = NULL WHERE id = '${child.id.value}'", 0)

        val reclaimed = mutableListOf<NoteId>()
        repository.purgeFolder(parent.id) { reclaimed += it; true }

        assertEquals(listOf(doomed.id), reclaimed, "deleted the files of a note that was not in the trash")
        assertEquals(listOf(wanted.id), repository.notes().map { it.id })
        assertEquals(listOf("Child"), repository.folders().map { it.name })
        assertEquals(listOf(inChild.id), repository.notes(child.id).map { it.id })
    }

    @Test
    fun aFolderCannotBeMovedIntoItsOwnSubfolder() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        repository.moveFolder(parent.id, child.id, 0)
        assertEquals(listOf("Parent"), repository.folders().map { it.name })
    }

    @Test
    fun aSubfolderTrashedEarlierStaysInTheTrashToo() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)

        clock.advance(1_000)
        repository.trashFolder(child.id)
        clock.advance(1_000)
        repository.trashFolder(parent.id)
        clock.advance(1_000)
        repository.restoreFolder(parent.id)

        assertEquals(listOf("Parent"), repository.folders().map { it.name })
        assertTrue(
            repository.folders(parent.id).isEmpty(),
            "the separately trashed child keeps its own stamp and stays in the trash",
        )
        assertEquals(listOf("Child"), repository.trashedFolders().map { it.name })
    }

    @Test
    fun purgingAFolderRemovesItsSubtreeRowsAndReportsTheNotes() {
        val parent = repository.createFolder("Parent")
        val child = repository.createFolder("Child", parent.id)
        val kept = note("note000000000001", "Elsewhere", null)
        note("note000000000002", "Inside", child)

        clock.advance(1_000)
        repository.trashFolder(parent.id)
        val purged = repository.purgeFolder(parent.id)

        assertEquals(listOf(NoteId("note000000000002")), purged.purgedNotes)
        assertEquals(2, purged.purgedFolders.size)
        assertTrue(repository.trashedFolders().isEmpty())
        assertTrue(repository.trashedNotes().isEmpty())
        assertNull(repository.folder(parent.id))
        assertNull(repository.folder(child.id))
        assertNotNull(repository.note(kept.id), "unrelated notes are untouched")
    }

    @Test
    fun purgingALiveFolderIsRefused() {
        val parent = repository.createFolder("Parent")
        note("note000000000001", "Inside", parent)
        val purged = repository.purgeFolder(parent.id)
        assertTrue(purged.purgedNotes.isEmpty())
        assertTrue(purged.purgedFolders.isEmpty())
        assertNotNull(repository.folder(parent.id))
    }
}
