package com.example.noteapp.core.format

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.newFakeFileSystem
import kotlinx.coroutines.test.runTest
import okio.Path
import okio.Path.Companion.toPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The single-file copies kept beside the notes: when they are written, named, replaced and removed. */
class NoteMirrorTest {

    private val fs = newFakeFileSystem()
    private val root = "/library".toPath()
    private val packed = mutableListOf<NoteId>()
    private var failNext = false
    private val modified = mutableMapOf<String, Long>()

    private fun id(n: Int) = NoteId("note${n.toString().padStart(12, '0')}")

    private val mirror = NoteMirror(
        fileSystem = fs,
        root = root,
        pack = { note, destination ->
            if (failNext) { failNext = false; fs.write(destination) { writeUtf8("half") }; error("disk full") }
            packed += note
            fs.write(destination) { writeUtf8("package of ${note.value} v${modified[note.value]}") }
        },
        readManifest = { note -> NoteManifest(noteId = note, title = "t", modifiedAtMillis = modified[note.value] ?: 0L) },
    )

    private fun target(n: Int, title: String = "Note $n", at: Long = 100L): NoteMirror.Target {
        modified[id(n).value] = at
        return NoteMirror.Target(id(n), title, at)
    }

    private fun names(): List<String> =
        if (!fs.exists(root)) emptyList() else fs.list(root).map { it.name }.filter { it.endsWith(".inknote") }.sorted()

    @Test
    fun everyLiveNoteGetsAFileNamedForItsTitle() = runTest {
        val report = mirror.sync(listOf(target(1, "Lecture 3"), target(2, "Shopping")))
        assertEquals(listOf("Lecture 3.inknote", "Shopping.inknote"), names())
        assertEquals(2, report.written.size)
        assertEquals("package of ${id(1).value} v100", fs.read(root / "Lecture 3.inknote") { readUtf8() })
    }

    @Test
    fun anUnchangedNoteIsNotPackedAgain() = runTest {
        mirror.sync(listOf(target(1)))
        packed.clear()
        val report = mirror.sync(listOf(target(1)))
        assertTrue(packed.isEmpty(), "packed a note that had not changed")
        assertTrue(report.written.isEmpty())
    }

    @Test
    fun aChangedNoteIsPackedAgainAndReplacesItsFile() = runTest {
        mirror.sync(listOf(target(1, at = 100)))
        mirror.sync(listOf(target(1, at = 200)))
        assertEquals(listOf("Note 1.inknote"), names())
        assertEquals("package of ${id(1).value} v200", fs.read(root / "Note 1.inknote") { readUtf8() })
    }

    /** The app is killed half way through the first, long run. */
    @Test
    fun anInterruptedRunIsPickedUpWithoutDuplicates() = runTest {
        var calls = 0
        val killed = NoteMirror(
            fileSystem = fs,
            root = root,
            pack = { _, destination ->
                fs.write(destination) { writeUtf8("package") }
                if (++calls == 2) throw kotlinx.coroutines.CancellationException("killed")
            },
            readManifest = { NoteManifest(noteId = it, title = "t") },
        )
        runCatching { killed.sync(listOf(target(1), target(2))) }
        fs.write(root / ".mirror-left0000.tmp") { writeUtf8("half a copy") }

        mirror.sync(listOf(target(1), target(2)))

        assertEquals(listOf("Note 1.inknote", "Note 2.inknote"), names())
        assertEquals(listOf(id(2)), packed, "the copy that was finished did not need making again")
        assertTrue(fs.list(root).none { it.name.endsWith(".tmp") }, "left a half-made copy: ${fs.list(root)}")
    }

    @Test
    fun aRenamedNoteMovesItsFileInsteadOfLeavingTheOldOne() = runTest {
        mirror.sync(listOf(target(1, "Old name")))
        mirror.sync(listOf(target(1, "New name", at = 100)))
        assertEquals(listOf("New name.inknote"), names())
    }

    @Test
    fun twoNotesWithOneTitleGetTwoFilesAndKeepThemAcrossRuns() = runTest {
        mirror.sync(listOf(target(1, "Same"), target(2, "Same")))
        assertEquals(listOf("Same (2).inknote", "Same.inknote"), names())
        // And again, in the other order: nobody swaps names.
        val first = fs.read(root / "Same.inknote") { readUtf8() }
        mirror.sync(listOf(target(2, "Same"), target(1, "Same")))
        assertEquals(first, fs.read(root / "Same.inknote") { readUtf8() })
        assertTrue(packed.size == 2, "nothing should have been repacked")
    }

    @Test
    fun aNoteThatIsNoLongerLiveLosesItsFile() = runTest {
        mirror.sync(listOf(target(1), target(2)))
        val report = mirror.sync(listOf(target(1)))
        assertEquals(listOf("Note 1.inknote"), names())
        assertEquals(listOf(id(2)), report.removed)
    }

    @Test
    fun aFileThePersonPutThereIsNeverOverwrittenOrDeleted() = runTest {
        fs.createDirectories(root)
        fs.write(root / "Lecture.inknote") { writeUtf8("THEIR OWN EXPORT") }
        mirror.sync(listOf(target(1, "Lecture")))
        assertEquals("THEIR OWN EXPORT", fs.read(root / "Lecture.inknote") { readUtf8() })
        assertEquals(listOf("Lecture (2).inknote", "Lecture.inknote"), names())
        // Even when the note is gone, only our own copy is removed.
        mirror.sync(emptyList())
        assertEquals(listOf("Lecture.inknote"), names())
        assertEquals("THEIR OWN EXPORT", fs.read(root / "Lecture.inknote") { readUtf8() })
    }

    @Test
    fun aFailedPackLeavesThePreviousCopyWholeAndNoTemporaryBehind() = runTest {
        mirror.sync(listOf(target(1, at = 100)))
        failNext = true
        val report = mirror.sync(listOf(target(1, at = 200)))
        assertEquals(1, report.failed.size)
        assertEquals("package of ${id(1).value} v100", fs.read(root / "Note 1.inknote") { readUtf8() })
        assertFalse(fs.list(root).any { it.name.endsWith(".tmp") && it.name.startsWith(".mirror") }, "a temporary file was left behind")
    }

    @Test
    fun aFailureForOneNoteDoesNotStopTheOthers() = runTest {
        failNext = true
        val report = mirror.sync(listOf(target(1), target(2)))
        assertEquals(1, report.failed.size)
        assertEquals(1, report.written.size)
    }

    @Test
    fun aDeletedCopyIsWrittenAgain() = runTest {
        mirror.sync(listOf(target(1)))
        fs.delete(root / "Note 1.inknote")
        mirror.sync(listOf(target(1)))
        assertEquals(listOf("Note 1.inknote"), names())
    }

    @Test
    fun refreshWritesOneNoteNowEvenIfItLooksCurrent() = runTest {
        mirror.sync(listOf(target(1, at = 100)))
        modified[id(1).value] = 100
        packed.clear()
        mirror.refresh(id(1))
        assertEquals(listOf(id(1)), packed)
    }

    @Test
    fun theRecordSurvivesARestartSoRenamesStillCleanUp() = runTest {
        mirror.sync(listOf(target(1, "Before")))
        // A new instance, as after the app restarts.
        val again = NoteMirror(fs, root, { n, d -> fs.write(d) { writeUtf8("x ${n.value}") } }, { n -> NoteManifest(noteId = n, title = "t", modifiedAtMillis = 200) })
        again.sync(listOf(NoteMirror.Target(id(1), "After", 200)))
        assertEquals(listOf("After.inknote"), names())
    }

    @Test
    fun aDamagedRecordIsNotACrashAndNothingOfTheirsIsDeleted() = runTest {
        fs.createDirectories(root)
        fs.write(root / NoteMirror.STATE_FILE) { writeUtf8("{ not json") }
        fs.write(root / "Theirs.inknote") { writeUtf8("keep") }
        mirror.sync(listOf(target(1)))
        assertTrue(fs.exists(root / "Theirs.inknote"))
        assertTrue(fs.exists(root / "Note 1.inknote"))
    }

    @Test
    fun copyOfFindsTheFileOrNothing() = runTest {
        assertEquals(null, mirror.copyOf(id(1)))
        mirror.sync(listOf(target(1)))
        assertNotNull(mirror.copyOf(id(1)))
        fs.delete(root / "Note 1.inknote")
        assertEquals(null, mirror.copyOf(id(1)))
    }

    @Test
    fun removeCopiesClearsAFolderTheLibraryLeft() = runTest {
        mirror.sync(listOf(target(1), target(2)))
        fs.write(root / "Theirs.inknote") { writeUtf8("keep") }
        NoteMirror.removeCopies(fs, root)
        assertEquals(listOf("Theirs.inknote"), names())
        assertFalse(fs.exists(root / NoteMirror.STATE_FILE))
    }

    @Test
    fun aTitleThatIsNotAFileNameIsMadeOneAndNeverEscapesTheFolder() = runTest {
        mirror.sync(listOf(target(1, "../../evil/name")))
        val written: List<Path> = fs.listRecursively("/".toPath()).filter { it.name.endsWith(".inknote") }.toList()
        assertEquals(1, written.size)
        assertEquals(root, written.single().parent)
    }

    @Test
    fun aTamperedRecordCannotMakeItDeleteAFileOutsideTheFolder() = runTest {
        fs.createDirectories(root)
        fs.write("/outside.inknote".toPath()) { writeUtf8("not yours") }
        fs.write(root / NoteMirror.STATE_FILE) {
            writeUtf8("""{"x":{"file":"../outside.inknote","modifiedAtMillis":1}}""")
        }
        NoteMirror.removeCopies(fs, root)
        assertTrue(fs.exists("/outside.inknote".toPath()))
    }

    @Test
    fun aTamperedRecordCannotMakeASyncDeleteOutsideEither() = runTest {
        fs.createDirectories(root)
        fs.write("/outside.inknote".toPath()) { writeUtf8("not yours") }
        fs.write(root / NoteMirror.STATE_FILE) {
            writeUtf8("""{"${id(1).value}":{"file":"../outside.inknote","modifiedAtMillis":1}}""")
        }
        mirror.sync(listOf(target(1, "Renamed")))
        assertTrue(fs.exists("/outside.inknote".toPath()))
        mirror.sync(emptyList())
        assertTrue(fs.exists("/outside.inknote".toPath()))
    }
}
