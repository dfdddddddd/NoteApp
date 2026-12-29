package com.example.noteapp.core.library

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.FakeClock
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import okio.Source
import okio.fakefilesystem.FakeFileSystem

/** The notes are found by an app whose index knows nothing of them: a reinstall, or one with another key. */
class LibraryShelfTest {
    private val files = FakeFileSystem()
    private val path = "/library/library.json".toPath()
    private val clock = FakeClock()
    private val drivers = ArrayList<JdbcSqliteDriver>()
    private val onDisk = LinkedHashMap<NoteId, NoteManifest>()

    /** An install: an index of its own, the same notes. */
    private inner class Install(seed: Int) {
        val repository = LibraryRepository(LibraryDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LibraryDatabase.Schema.create(it); drivers += it }), clock, Random(seed))
        lateinit var shelf: LibraryShelf
        fun start(fileSystem: okio.FileSystem = files) = apply {
            shelf = LibraryShelf(fileSystem, path, repository, random = Random(drivers.size), isThere = { it in onDisk })
            onDisk.values.forEach { if (repository.note(it.noteId) == null) repository.registerNote(it) }
            shelf.takeIn()
        }
        fun note(n: Int, folder: FolderId? = null): NoteId {
            val manifest = NoteManifest(NoteId("note" + "$n".padStart(12, '0')), title = "Note $n", createdAtMillis = clock.nowMillis(), modifiedAtMillis = clock.nowMillis())
            onDisk[manifest.noteId] = manifest
            return repository.registerNote(manifest, folder).id
        }
    }

    @AfterTest fun tearDown() = drivers.forEach { it.close() }

    @Test
    fun aNewIndexGetsTheFoldersTheFavouritesAndTheTrash() {
        val old = Install(1).start()
        val maths = old.repository.createFolder("Maths", color = ArgbColor.parse("#FF2196F3"))
        val algebra = old.repository.createFolder("Algebra", maths.id)
        val gone = old.repository.createFolder("Old things")
        val (inside, favourite, loose, thrown) = listOf(old.note(1, algebra.id), old.note(2, maths.id), old.note(3), old.note(4, gone.id))
        old.repository.setFavourite(favourite, true)
        old.repository.setOnWatch(loose, true)
        old.repository.setCoverColor(favourite, ArgbColor.parse("#FF4CAF50"))
        clock.advance(1000)
        old.repository.markOpened(inside)
        old.repository.trashFolder(gone.id)
        old.shelf.save()

        val new = Install(2).start()

        assertEquals(old.repository.everyFolder().toSet(), new.repository.everyFolder().toSet())
        // The time of the last change comes from the note itself; all else is as it was.
        fun LibraryRepository.all() = everyNote().map { it.copy(modifiedAtMillis = 0) }.toSet()
        assertEquals(old.repository.all(), new.repository.all())
        assertEquals(listOf(loose), new.repository.everyNote().filter { it.onWatch }.map { it.id })
        assertEquals(listOf(thrown), new.repository.trashedNotes().map { it.id })
        assertEquals(listOf(loose), new.repository.notes().map { it.id })
        new.repository.restoreFolder(gone.id)
        assertEquals(gone.id, new.repository.note(thrown)?.folderId)
    }

    /** The one that wrote it has the truth in its index, which may have been changed since. */
    @Test
    fun theIndexThatWroteItLearnsNothingFromIt() {
        val install = Install(1).start()
        val folder = install.repository.createFolder("Maths")
        val note = install.note(1, folder.id)
        install.shelf.save()
        install.repository.moveNote(note, null)
        install.repository.dropFolder(folder.id)

        install.start()

        assertNull(install.repository.note(note)?.folderId)
        assertNull(install.repository.folder(folder.id))
    }

    /** Back in the app that was used before the other one. */
    @Test
    fun whatWasDoneWithAnotherAppMeanwhileIsTakenIn() {
        val first = Install(1).start()
        val (maths, physics) = first.repository.createFolder("Maths") to first.repository.createFolder("Physics")
        val (moved, deleted) = first.note(1, maths.id) to first.note(2)
        first.shelf.save()
        val second = Install(2).start()
        clock.advance(1000)
        second.repository.moveNote(moved, physics.id)
        second.repository.renameFolder(physics.id, "Science")
        second.repository.deleteNoteRow(deleted)
        onDisk -= deleted
        second.shelf.save()
        first.repository.createFolder("Made here since")

        first.start()

        assertEquals(physics.id, first.repository.note(moved)?.folderId)
        assertEquals(listOf("Maths", "Science", "Made here since"), first.repository.folders().map { it.name })
        assertNull(first.repository.note(deleted))
    }

    /** The app was stopped before it could write it down, or the note was copied in by hand. */
    @Test
    fun aNoteTheFileDoesNotNameStays() {
        val old = Install(1).start()
        old.shelf.save()
        val note = old.note(1)
        assertEquals(note, Install(2).start().repository.note(note)?.id)
    }

    @Test
    fun aFolderRenamedHereLaterKeepsItsNewName() {
        val first = Install(1).start()
        val folder = first.repository.createFolder("Maths")
        first.shelf.save()
        Install(2).start().shelf.save()
        clock.advance(1000)
        first.repository.renameFolder(folder.id, "Algebra")
        first.start()
        assertEquals("Algebra", first.repository.folder(folder.id)?.name)
    }

    /** What is in the trash is removed for good after a month, so in doubt a note is not in it. */
    @Test
    fun aNoteWorkedOnSinceItWasThrownAwayIsNotInTheTrash() {
        val old = Install(1).start()
        val note = old.note(1)
        old.repository.trashNote(note)
        old.shelf.save()
        clock.advance(1000)
        onDisk[note] = onDisk.getValue(note).copy(modifiedAtMillis = clock.nowMillis())
        assertFalse(Install(2).start().repository.note(note)!!.isTrashed)
    }

    @Test
    fun nothingIsWrittenBeforeWhatIsThereHasBeenTakenIn() {
        val old = Install(1).start()
        old.repository.createFolder("Maths")
        old.shelf.save()
        val before = files.read(path) { readUtf8() }

        val new = Install(2)
        LibraryShelf(files, path, new.repository).save()
        assertEquals(before, files.read(path) { readUtf8() })

        val failing = object : ForwardingFileSystem(files) {
            override fun source(file: Path): Source = throw IOException("not now")
        }
        new.start(failing).shelf.save()
        assertEquals(before, files.read(path) { readUtf8() })
        assertEquals(listOf("Maths"), new.start().repository.folders().map { it.name })
    }

    @Test
    fun aDamagedFileIsPutAsideAndDoesNotStopAnything() {
        files.createDirectories(path.parent!!)
        files.write(path) { writeUtf8("{ \"folders\": [") }
        val install = Install(1).start()
        install.repository.createFolder("Maths")
        install.shelf.save()
        assertEquals("{ \"folders\": [", files.read("/library/library.json.damaged".toPath()) { readUtf8() })
        assertEquals(listOf("Maths"), Install(2).start().repository.folders().map { it.name })
    }

    @Test
    fun itIsWrittenOnlyWhenSomethingChanged() {
        val install = Install(1).start()
        val note = install.note(1)
        install.shelf.save()
        files.delete(path)
        install.shelf.save()
        assertFalse(files.exists(path))
        install.repository.setFavourite(note, true)
        install.shelf.save()
        assertTrue(files.exists(path))
        assertEquals(emptyList(), install.repository.tags(), "the mark is not a tag of the person's")
    }
}
