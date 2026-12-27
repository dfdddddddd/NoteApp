package com.example.noteapp.core.storage

import com.example.noteapp.core.newFakeFileSystem
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryMigrationTest {
    private val fileSystem = newFakeFileSystem()

    /** Replaces a file's contents, bypassing any wrapper, to simulate a bad copy. */
    private fun overwrite(path: Path, bytes: ByteArray) {
        fileSystem.write(path) { write(bytes) }
    }
    private val from = "/internal/library".toPath()
    private val to = "/documents/NoteApp".toPath()
    private val mover = LibraryMigration(fileSystem)

    private val ids = listOf("note000000000001", "note000000000002", "note000000000003")

    private fun write(path: Path, text: String) {
        path.parent?.let { fileSystem.createDirectories(it) }
        fileSystem.write(path) { writeUtf8(text) }
    }

    private fun writeBytes(path: Path, bytes: ByteArray) {
        path.parent?.let { fileSystem.createDirectories(it) }
        fileSystem.write(path) { write(bytes) }
    }

    private fun note(root: Path, id: String, journal: String = "ops of $id") {
        write(root / "notes" / id / "manifest.json", """{"id":"$id"}""")
        write(root / "notes" / id / "document.json", "doc of $id")
        write(root / "notes" / id / "journal.oplog", journal)
        writeBytes(root / "notes" / id / "strokes" / "abc.stroke", ByteArray(5000) { (it * 7).toByte() })
        writeBytes(root / "notes" / id / "assets" / "pic.png", ByteArray(70_000) { (it % 251).toByte() })
    }

    private fun library(root: Path) {
        ids.forEach { note(root, it) }
        write(root / "settings.json", """{"actorId":"actorAAAAAAA"}""")
        write(root / "templates.json", "{}")
        write(root / "library-look.json", "{}")
        write(root / "folder-icons" / "abc.png", "picture")
        write(root / "workspace.json", "{}")
    }

    // ------------------------------------------------------------------ the happy path

    @Test
    fun everyNoteArrivesWholeAndLeavesTheSource() {
        library(from)

        val result = mover.migrate(from, to)

        assertEquals(ids, result.moved.sorted())
        assertTrue(result.isClean)
        for (id in ids) {
            assertEquals("ops of $id", fileSystem.read(to / "notes" / id / "journal.oplog") { readUtf8() })
            assertContentEquals(
                ByteArray(70_000) { (it % 251).toByte() },
                fileSystem.read(to / "notes" / id / "assets" / "pic.png") { readByteArray() },
            )
        }
        assertFalse(fileSystem.exists(from), "an emptied source folder should be removed")
    }

    @Test
    fun theFilesBesideTheNotesComeToo_includingTheActorId() {
        library(from)
        mover.migrate(from, to)
        assertEquals("""{"actorId":"actorAAAAAAA"}""", fileSystem.read(to / "settings.json") { readUtf8() })
        assertTrue(fileSystem.exists(to / "templates.json") && fileSystem.exists(to / "workspace.json"))
        assertTrue(fileSystem.exists(to / "library-look.json") && fileSystem.exists(to / "folder-icons" / "abc.png"), "folders lose their icons")
    }

    @Test
    fun progressIsReportedPerNote() {
        library(from)
        val seen = ArrayList<Pair<Int, Int>>()
        mover.migrate(from, to) { done, total -> seen += done to total }
        assertEquals(listOf(0 to 3, 1 to 3, 2 to 3, 3 to 3), seen)
    }

    @Test
    fun anEmptyLibraryIsANoOp() {
        val result = mover.migrate(from, to)
        assertEquals(0, result.total)
        assertTrue(result.isClean)
    }

    // ------------------------------------------------------------------ never overwrite, never lose

    @Test
    fun aNoteTheDestinationAlreadyHasIsLeftWhereItWasNotOverwritten() {
        library(from)
        note(to, ids[1], journal = "the other device's version")

        val result = mover.migrate(from, to)

        assertEquals(listOf(ids[1]), result.conflicts)
        assertEquals("the other device's version", fileSystem.read(to / "notes" / ids[1] / "journal.oplog") { readUtf8() })
        assertEquals("ops of ${ids[1]}", fileSystem.read(from / "notes" / ids[1] / "journal.oplog") { readUtf8() }, "the original was deleted")
        assertEquals(setOf(ids[0], ids[2]), result.moved.toSet())
        assertTrue(fileSystem.exists(from), "a source with something left in it must not be removed")
    }

    @Test
    fun aSettingsFileTheDestinationAlreadyHasIsKeptAndTheSourcesIsNotDeleted() {
        library(from)
        write(to / "settings.json", """{"actorId":"actorBBBBBBB"}""")

        val result = mover.migrate(from, to)

        assertEquals(listOf("settings.json"), result.keptFiles)
        assertEquals("""{"actorId":"actorBBBBBBB"}""", fileSystem.read(to / "settings.json") { readUtf8() })
        assertTrue(fileSystem.exists(from / "settings.json.kept"))
        // Said once, and not at every start from then on.
        assertFalse(mover.hasLibrary(from))
        assertTrue(mover.migrate(from, to).isClean)

        write(from / "settings.json", "another")
        mover.migrate(from, to)
        assertEquals("another", fileSystem.read(from / "settings.json.kept.kept") { readUtf8() })
    }

    /** Without them the password would be asked for as if there had never been one. */
    @Test
    fun theLocksGoAlongAndTheListOfFoldersIsMadeAnew() {
        library(from)
        write(from / "locks.json", "vaults")
        write(from / "library.json", "folders")

        assertTrue(mover.migrate(from, to).isClean)

        assertEquals("vaults", fileSystem.read(to / "locks.json") { readUtf8() })
        assertFalse(fileSystem.exists(to / "library.json"))
        assertFalse(fileSystem.exists(from))
    }

    /** A copy that is not the original must never be what the original is deleted for. */
    @Test
    fun aCorruptCopyLeavesTheOriginalAndIsReported() {
        library(from)
        val corrupting = object : ForwardingFileSystem(fileSystem) {
            override fun copy(source: Path, target: Path) {
                super.copy(source, target)
                if (source.name == "document.json" && source.toString().contains(ids[1])) {
                    overwrite(target, "flipped".encodeToByteArray())
                }
            }
        }

        val result = LibraryMigration(corrupting).migrate(from, to)

        assertEquals(listOf(ids[1]), result.failed)
        assertEquals("doc of ${ids[1]}", fileSystem.read(from / "notes" / ids[1] / "document.json") { readUtf8() })
        assertFalse(fileSystem.exists(to / "notes" / ids[1]), "a bad copy was put in place")
        assertFalse(fileSystem.exists(to / "notes" / (ids[1] + ".moving")), "the bad staging copy was left behind")
        assertEquals(setOf(ids[0], ids[2]), result.moved.toSet(), "one bad note stopped the others")
    }

    /** Same length, one byte different: only reading both back can tell. */
    @Test
    fun aCopyWithOneFlippedByteIsCaughtEvenThoughTheSizeMatches() {
        library(from)
        val original = fileSystem.read(from / "notes" / ids[0] / "strokes" / "abc.stroke") { readByteArray() }
        val flipping = object : ForwardingFileSystem(fileSystem) {
            override fun copy(source: Path, target: Path) {
                super.copy(source, target)
                if (source.name == "abc.stroke" && source.toString().contains(ids[0])) {
                    overwrite(target, original.copyOf().also { it[2500] = (it[2500] + 1).toByte() })
                }
            }
        }

        val result = LibraryMigration(flipping).migrate(from, to)

        assertEquals(listOf(ids[0]), result.failed, "a copy that differs by one byte was accepted")
        assertContentEquals(original, fileSystem.read(from / "notes" / ids[0] / "strokes" / "abc.stroke") { readByteArray() })
        assertFalse(fileSystem.exists(to / "notes" / ids[0]))
    }

    @Test
    fun aStagingFolderLeftByACrashForANoteNotBeingMovedIsRemoved() {
        library(from)
        write(to / "notes" / "note0000000000ff.moving" / "manifest.json", "orphan")

        mover.migrate(from, to)

        assertFalse(fileSystem.exists(to / "notes" / "note0000000000ff.moving"))
    }

    @Test
    fun aTruncatedCopyIsCaughtBySize() {
        library(from)
        val truncating = object : ForwardingFileSystem(fileSystem) {
            override fun copy(source: Path, target: Path) {
                super.copy(source, target)
                if (source.name == "pic.png") overwrite(target, ByteArray(10))
            }
        }

        val result = LibraryMigration(truncating).migrate(from, to)

        assertEquals(ids, result.failed.sorted())
        assertEquals(0, result.moved.size)
        for (id in ids) assertTrue(fileSystem.exists(from / "notes" / id / "assets" / "pic.png"))
    }

    @Test
    fun aCopyThatThrowsLeavesTheOriginalAndTheRestGoOn() {
        library(from)
        val failing = object : ForwardingFileSystem(fileSystem) {
            override fun copy(source: Path, target: Path) {
                if (source.toString().contains(ids[0]) && source.name == "journal.oplog") throw okio.IOException("disk full")
                super.copy(source, target)
            }
        }

        val result = LibraryMigration(failing).migrate(from, to)

        assertEquals(listOf(ids[0]), result.failed)
        assertTrue(fileSystem.exists(from / "notes" / ids[0] / "journal.oplog"))
        assertEquals(setOf(ids[1], ids[2]), result.moved.toSet())
    }

    @Test
    fun aRunThatWasInterruptedIsFinishedByTheNext() {
        library(from)
        // What a crash leaves: a half-copied staging folder at the destination.
        write(to / "notes" / (ids[0] + ".moving") / "manifest.json", "half")

        val result = mover.migrate(from, to)

        assertTrue(result.isClean)
        assertEquals(ids, result.moved.sorted())
        assertFalse(fileSystem.exists(to / "notes" / (ids[0] + ".moving")))
        assertEquals("ops of ${ids[0]}", fileSystem.read(to / "notes" / ids[0] / "journal.oplog") { readUtf8() })
    }

    @Test
    fun runningItTwiceIsHarmless() {
        library(from)
        mover.migrate(from, to)
        val second = mover.migrate(from, to)
        assertEquals(0, second.total)
        assertEquals(ids, mover.noteIds(to))
    }

    // ------------------------------------------------------------------ what counts as a note

    @Test
    fun onlyDirectoriesWithAManifestAndASafeNameAreNotes() {
        library(from)
        write(from / "notes" / "stray.txt", "x")
        write(from / "notes" / "nomanifest0000001" / "document.json", "x")
        write(from / "notes" / "..hidden" / "manifest.json", "x")

        assertEquals(ids, mover.noteIds(from))
    }

    @Test
    fun hasLibrarySeesNotesOrTheFilesBesideThem() {
        assertFalse(mover.hasLibrary(from))
        write(from / "settings.json", "{}")
        assertTrue(mover.hasLibrary(from))
        val other = "/other".toPath()
        note(other, ids[0])
        assertTrue(mover.hasLibrary(other))
    }

    @Test
    fun anEmptyNotesFolderIsNotALibrary() {
        fileSystem.createDirectories(from / "notes")
        assertFalse(mover.hasLibrary(from))
    }
}
