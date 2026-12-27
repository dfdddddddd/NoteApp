package com.example.noteapp.core.format

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addPage
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.strokeDataIdOf
import com.example.noteapp.core.doc.strokesOn
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.format.zip.ZipWriter
import com.example.noteapp.core.platform.JavaDeflate
import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Exercises the ZIP code against real DEFLATE, which the common tests cannot do without pulling a
 * platform dependency into `commonMain`.
 *
 * [writesAPackageForExternalVerification] also leaves a real `.inknote` on disk. The build then
 * checks it with the system `unzip` and Python's `zipfile`, because "any tool can open it" is a
 * claim no self-test can honestly make.
 */
class ZipDeflateTest {

    @Test
    fun realDeflateRoundTrips() {
        val cases = listOf(
            "document.json" to """{"objects":{"a":{"ty":"page"}}}""".repeat(200).encodeToByteArray(),
            "flat" to ByteArray(8192) { 0x7A },
            "random" to ByteArray(4096).also { Random(1).nextBytes(it) },
            "empty" to ByteArray(0),
            "tiny" to byteArrayOf(1, 2, 3),
        )

        val buffer = Buffer()
        ZipWriter(buffer, JavaDeflate).use { zip ->
            cases.forEach { (name, data) -> zip.addFile(name, data) }
        }
        val bytes = buffer.readByteArray()

        ZipReader.open(bytes, JavaDeflate).use { zip ->
            for ((name, data) in cases) {
                assertContentEquals(data, zip.read(name), "entry '$name' did not round-trip")
            }
        }
    }

    @Test
    fun deflateActuallyShrinksCompressibleData() {
        val data = """{"formatVersion":1,"objects":{}}""".repeat(500).encodeToByteArray()
        val compressed = JavaDeflate.deflate(data)
        assertTrue(compressed != null && compressed.size < data.size / 4, "JSON should compress well")
        assertContentEquals(data, JavaDeflate.inflate(compressed!!, data.size))
    }

    /** Pinned compression level means the same note packs to the same bytes on every platform. */
    @Test
    fun deflateIsDeterministic() {
        val data = ByteArray(4096) { (it % 37).toByte() }
        assertContentEquals(JavaDeflate.deflate(data), JavaDeflate.deflate(data))
    }

    @Test
    fun writesAPackageForExternalVerification() {
        val fileSystem = FileSystem.SYSTEM
        val root = "build/test-artifacts".toPath()
        fileSystem.createDirectories(root)

        val libraryRoot = root / "library"
        if (fileSystem.exists(libraryRoot)) fileSystem.deleteRecursively(libraryRoot)

        val store = NoteStore(fileSystem, libraryRoot, FakeClock(), JavaDeflate, Random(4))
        val noteId = NoteId("sample0000000001")
        var expectedHash = 0L

        store.create(
            noteId = noteId,
            actor = ACTOR_A,
            title = "Sample note",
            pageSize = PageSize.of(PaperFormat.A4),
            background = BackgroundSpec.LINED_7MM,
        ).use { note ->
            val page = note.state.pages().single()
            var x = 60f
            repeat(40) { index ->
                val points = StrokePoints(
                    x = FloatArray(60) { x += 1.1f; x },
                    y = FloatArray(60) { 120f + index * 4f + it * 0.3f },
                    pressure = FloatArray(60) { 0.4f + 0.003f * it },
                    timeOffsetsMillis = IntArray(60) { it * 8 },
                    startTimeMillis = 1_700_000_000_000 + index * 500L,
                )
                val dataId = note.writeStrokeData(points)
                note.document.addStroke(
                    page,
                    dataId,
                    BrushSpec.DEFAULT_BALLPOINT,
                    points.bounds(),
                )
            }
            note.document.addPage()
            expectedHash = note.state.contentHash()
        }

        val packagePath = root / "sample.inknote"
        store.pack(noteId, packagePath)
        assertTrue(fileSystem.exists(packagePath), "package was not written")

        // It must contain the documented layout.
        ZipReader.open(fileSystem, packagePath, JavaDeflate).use { zip ->
            assertTrue(NoteManifest.FILE_NAME in zip, "package has no manifest: ${zip.names}")
            assertTrue(DocumentSnapshot.FILE_NAME in zip, "package has no document")
            assertTrue(
                zip.names.any { it.startsWith("strokes/") },
                "package carries no stroke geometry: ${zip.names}",
            )
        }

        // And unpacking it elsewhere must give back the identical document.
        val restoredId = NoteId("sample0000000002")
        store.unpack(packagePath, asNoteId = restoredId)
        store.open(restoredId, ACTOR_A).use { note ->
            assertEquals(expectedHash, note.state.contentHash())
            assertEquals("Sample note", note.state.noteTitle)
            assertEquals(40, note.state.strokesOn(note.state.pages().first()).size)
            val first = note.state.strokesOn(note.state.pages().first()).first()
            assertEquals(60, note.readStrokeData(note.state.strokeDataIdOf(first)!!).size)
        }
    }
}
