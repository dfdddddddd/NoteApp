package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.zip.MalformedZipException
import com.example.noteapp.core.format.zip.ZipWriter
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * A `.inknote` package is the one input that arrives from outside the app, so [NoteStore.unpack]
 * is a security boundary and is tested as one: hostile names are refused, nothing existing is
 * touched until the whole archive has verified, and the packed journal is actually replayed.
 */
class NoteStoreImportSafetyTest {

    private val noteId = NoteId("note000000000001")

    private fun store(
        fileSystem: FileSystem = newFakeFileSystem(),
        clock: FakeClock = FakeClock(),
    ) = NoteStore(fileSystem, TEST_LIBRARY_ROOT, clock, random = Random(42)) to fileSystem

    private fun manifestBytes(id: String): ByteArray = (
        """{"formatVersion":1,"noteId":"$id","title":"T","canvasMode":"PAGED",""" +
            """"createdAt":0,"modifiedAt":0,"pageCount":1,"strokeCount":0}"""
        ).encodeToByteArray()

    private fun packageOf(fileSystem: FileSystem, path: Path, entries: Map<String, ByteArray>) {
        path.parent?.let { fileSystem.createDirectories(it) }
        ZipWriter(fileSystem.sink(path).buffer()).use { zip ->
            for ((name, data) in entries) zip.addFile(name, data)
        }
    }

    @Test
    fun entryNamesMayNotLeaveTheNoteDirectory() {
        val (store, fileSystem) = store()
        val source = TEST_LIBRARY_ROOT / "incoming.inknote"
        packageOf(
            fileSystem,
            source,
            mapOf(
                NoteManifest.FILE_NAME to manifestBytes(noteId.value),
                "../escape.txt" to "x".encodeToByteArray(),
            ),
        )
        assertFailsWith<MalformedZipException> { store.unpack(source) }
        assertFalse(store.exists(noteId), "a refused import must leave nothing behind")
        assertFalse(
            fileSystem.exists(TEST_LIBRARY_ROOT / "escape.txt"),
            "no file may land outside the note directory",
        )
    }

    @Test
    fun dotSegmentsInEntryNamesAreRefused() {
        val (store, fileSystem) = store()
        val source = TEST_LIBRARY_ROOT / "incoming.inknote"
        packageOf(
            fileSystem,
            source,
            mapOf(
                NoteManifest.FILE_NAME to manifestBytes(noteId.value),
                "strokes/./x.stroke" to "x".encodeToByteArray(),
            ),
        )
        assertFailsWith<MalformedZipException> { store.unpack(source) }
    }

    @Test
    fun aManifestIdThatIsNotADirectoryNameIsRefused() {
        val (store, fileSystem) = store()
        val source = TEST_LIBRARY_ROOT / "incoming.inknote"
        packageOf(
            fileSystem,
            source,
            mapOf(NoteManifest.FILE_NAME to manifestBytes("..")),
        )
        assertFailsWith<MalformedManifestException> { store.unpack(source) }
        assertTrue(
            fileSystem.exists(source),
            "the library root and its contents must be exactly as they were",
        )
    }

    @Test
    fun aCorruptArchiveLeavesAnExistingNoteUntouched() {
        val (store, fileSystem) = store()
        store.create(noteId, ACTOR_A, "Original").close()

        // A package for the same id whose second entry fails its checksum: the stored CRC is
        // computed for different bytes than the file carries.
        val source = TEST_LIBRARY_ROOT / "incoming.inknote"
        val marker = "MARKER-PAYLOAD-BYTES".encodeToByteArray()
        packageOf(
            fileSystem,
            source,
            mapOf(
                NoteManifest.FILE_NAME to manifestBytes(noteId.value),
                "strokes/a.stroke" to marker,
            ),
        )
        val bytes = fileSystem.read(source) { readByteArray() }
        val at = bytes.indexOfSubArray(marker)
        assertTrue(at > 0, "the stored payload must be findable")
        bytes[at] = (bytes[at] + 1).toByte()
        fileSystem.write(source) { write(bytes) }

        assertFailsWith<MalformedZipException> { store.unpack(source, asNoteId = noteId) }

        store.open(noteId, ACTOR_A).use { note ->
            assertEquals("Original", note.state.noteTitle, "the existing note must survive")
        }
        assertTrue(
            fileSystem.listOrNull(TEST_LIBRARY_ROOT / NoteStore.STAGING_DIRECTORY).isNullOrEmpty(),
            "a failed import must clean its staging directory",
        )
    }

    @Test
    fun thePackedJournalIsReplayedOnImport() {
        val (store, fileSystem) = store()

        // A note whose latest stroke lives only in the journal: packed without snapshotting,
        // exactly what a crash-time backup or another conformant writer produces.
        val created = store.create(noteId, ACTOR_A, "Journaled")
        val page = created.state.pages().single()
        val points = StrokePoints(
            x = floatArrayOf(1f, 2f, 3f),
            y = floatArrayOf(1f, 2f, 3f),
            startTimeMillis = 0L,
        )
        val dataId = created.writeStrokeData(points)
        created.document.addStroke(page, dataId, BrushSpec.DEFAULT_BALLPOINT, RectPt(0f, 0f, 3f, 3f))
        val expectedHash = created.state.contentHash()
        created.releaseWithoutSnapshot()

        val packagePath = TEST_LIBRARY_ROOT / "journaled.inknote"
        store.pack(noteId, packagePath)

        val restoredId = NoteId("restored00000001")
        store.unpack(packagePath, asNoteId = restoredId)
        store.open(restoredId, ACTOR_A).use { note ->
            assertEquals(
                1,
                note.state.strokesOn(note.state.pages().single()).size,
                "the journaled stroke must be there after import",
            )
            assertEquals(
                expectedHash,
                note.state.contentHash(),
                "the imported note must materialise identically",
            )
        }
    }

    private fun ByteArray.indexOfSubArray(needle: ByteArray): Int {
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) {
                if (this[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun FileSystem.listOrNull(path: Path): List<Path>? =
        if (exists(path)) list(path) else null
}
