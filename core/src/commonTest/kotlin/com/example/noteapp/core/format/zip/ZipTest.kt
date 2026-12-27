package com.example.noteapp.core.format.zip

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.newFakeFileSystem
import okio.Buffer
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import okio.use

class ZipTest {

    /**
     * A stand-in codec that is not DEFLATE at all - it is run-length encoding.
     *
     * The writer and reader only require the codec to be its own inverse and to actually shrink
     * compressible input, so this exercises the compressed path, the method flags and the size
     * bookkeeping without pulling a platform dependency into a common test. Real DEFLATE is
     * covered by `ZipDeflateTest` in jvmTest, and interoperability with other tools by the
     * external check described in docs/milestones/M1-foundation.md.
     */
    private object RunLengthCodec : Deflate {
        override fun deflate(data: ByteArray): ByteArray? {
            if (data.isEmpty()) return null
            val out = ArrayList<Byte>(data.size)
            var index = 0
            while (index < data.size) {
                val value = data[index]
                var run = 0
                while (index + run < data.size && run < 255 && data[index + run] == value) run++
                out.add(run.toByte())
                out.add(value)
                index += run
            }
            val encoded = out.toByteArray()
            // Mirrors a real codec: decline when the result would not be smaller.
            return if (encoded.size < data.size) encoded else null
        }

        override fun inflate(data: ByteArray, uncompressedSize: Int): ByteArray {
            val out = ByteArray(uncompressedSize)
            var written = 0
            var index = 0
            while (index + 1 < data.size && written < uncompressedSize) {
                val run = data[index].toInt() and 0xFF
                val value = data[index + 1]
                var remaining = run
                while (remaining > 0 && written < uncompressedSize) {
                    out[written++] = value
                    remaining--
                }
                index += 2
            }
            return out
        }
    }

    private fun write(
        entries: List<Pair<String, ByteArray>>,
        codec: Deflate = StoredOnlyDeflate,
    ): ByteArray {
        val buffer = Buffer()
        ZipWriter(buffer, codec).use { zip ->
            entries.forEach { (name, data) -> zip.addFile(name, data) }
        }
        return buffer.readByteArray()
    }

    @Test
    fun storedEntriesRoundTrip() {
        val entries = listOf(
            "manifest.json" to """{"formatVersion":1}""".encodeToByteArray(),
            "strokes/abc.stroke" to ByteArray(300) { (it * 3).toByte() },
            "assets/photo.png" to ByteArray(1024) { (it % 251).toByte() },
        )
        val bytes = write(entries)

        ZipReader.open(bytes).use { zip ->
            assertEquals(entries.map { it.first }.toSet(), zip.names)
            for ((name, data) in entries) {
                assertContentEquals(data, zip.read(name), "entry '$name' did not round-trip")
            }
        }
    }

    @Test
    fun deflatedEntriesRoundTrip() {
        val data = ByteArray(4096) { 0x41 }
        val bytes = write(listOf("document.json" to data), RunLengthCodec)

        ZipReader.open(bytes, RunLengthCodec).use { zip ->
            assertEquals(
                ZipConstants.METHOD_DEFLATED,
                zip.entry("document.json")!!.method,
                "repetitive input should have taken the compressed path",
            )
            assertContentEquals(data, zip.read("document.json"))
        }
    }

    @Test
    fun entriesThatDoNotShrinkAreStored() {
        // Run-length encoding doubles the size of non-repeating input, so the writer must fall
        // back to STORED - and the file must then be readable by a reader with no codec at all.
        val data = ByteArray(2048) { (it % 256).toByte() }
        val bytes = write(listOf("assets/already-compressed.jpg" to data), RunLengthCodec)

        ZipReader.open(bytes, StoredOnlyDeflate).use { zip ->
            assertEquals(ZipConstants.METHOD_STORED, zip.entry("assets/already-compressed.jpg")!!.method)
            assertContentEquals(data, zip.read("assets/already-compressed.jpg"))
        }
    }

    @Test
    fun emptyAndTinyEntriesRoundTrip() {
        val bytes = write(
            listOf(
                "empty" to ByteArray(0),
                "one" to byteArrayOf(7),
            ),
        )
        ZipReader.open(bytes).use { zip ->
            assertEquals(0, zip.read("empty").size)
            assertContentEquals(byteArrayOf(7), zip.read("one"))
        }
    }

    @Test
    fun nestedPathsAndUnicodeNamesRoundTrip() {
        val name = "assets/Vorlesung Mathematik – Übung 3/skizze.png"
        val data = ByteArray(64) { it.toByte() }
        ZipReader.open(write(listOf(name to data))).use { zip ->
            assertContentEquals(data, zip.read(name))
        }
    }

    @Test
    fun manyEntriesRoundTrip() {
        val entries = (0 until 500).map { "strokes/s$it.stroke" to ByteArray(32) { b -> (it + b).toByte() } }
        ZipReader.open(write(entries)).use { zip ->
            assertEquals(500, zip.entries.size)
            assertContentEquals(entries[250].second, zip.read(entries[250].first))
        }
    }

    /**
     * Packing is deterministic: the same content in the same order must give identical bytes, so
     * sync can tell "unchanged" from "changed" by hashing a package.
     */
    @Test
    fun packingIsDeterministic() {
        val entries = listOf(
            "manifest.json" to "{}".encodeToByteArray(),
            "document.json" to """{"objects":{}}""".encodeToByteArray(),
        )
        assertContentEquals(write(entries), write(entries))
    }

    @Test
    fun corruptedEntryFailsItsChecksum() {
        val data = ByteArray(200) { it.toByte() }
        val bytes = write(listOf("document.json" to data))
        // The payload starts after the local header and the entry name.
        val payloadStart = ZipConstants.LOCAL_HEADER_BYTES + "document.json".length
        bytes[payloadStart + 10] = (bytes[payloadStart + 10].toInt() xor 0x3C).toByte()

        ZipReader.open(bytes).use { zip ->
            assertFailsWith<MalformedZipException> { zip.read("document.json") }
        }
    }

    @Test
    fun missingEntryIsReported() {
        ZipReader.open(write(listOf("a" to byteArrayOf(1)))).use { zip ->
            assertFailsWith<MalformedZipException> { zip.read("not-there") }
        }
    }

    @Test
    fun nonZipBytesAreRejected() {
        assertFailsWith<MalformedZipException> {
            ZipReader.open("definitely not a zip file, just some text".encodeToByteArray())
        }
    }

    @Test
    fun deflatedEntryWithoutACodecGivesAClearError() {
        val data = ByteArray(4096) { 0x42 }
        val bytes = write(listOf("document.json" to data), RunLengthCodec)

        ZipReader.open(bytes, StoredOnlyDeflate).use { zip ->
            assertFailsWith<com.example.noteapp.core.common.UnsupportedCompressionException> {
                zip.read("document.json")
            }
        }
    }

    @Test
    fun readsFromDiskAsWellAsMemory() {
        val fileSystem = newFakeFileSystem()
        val path = "/tmp/note.inknote".toPath()
        fileSystem.createDirectories(path.parent!!)
        val data = ByteArray(512) { (it * 5).toByte() }
        fileSystem.write(path) { write(write(listOf("strokes/x.stroke" to data))) }

        ZipReader.open(fileSystem, path).use { zip ->
            assertContentEquals(data, zip.read("strokes/x.stroke"))
        }
    }

    @Test
    fun fuzzRoundTrip() {
        val random = Random(515)
        repeat(25) { iteration ->
            val entries = (0 until random.nextInt(1, 30)).map { index ->
                "dir$index/file$index.bin" to
                    ByteArray(random.nextInt(0, 2_000)) { random.nextInt(256).toByte() }
            }
            ZipReader.open(write(entries)).use { zip ->
                for ((name, data) in entries) {
                    assertContentEquals(data, zip.read(name), "iteration $iteration entry '$name'")
                }
            }
        }
    }

    @Test
    fun entryNamesMustBeRelative() {
        val buffer = Buffer()
        ZipWriter(buffer).use { zip ->
            assertFailsWith<IllegalArgumentException> { zip.addFile("/absolute", byteArrayOf(1)) }
            assertFailsWith<IllegalArgumentException> { zip.addFile("", byteArrayOf(1)) }
        }
        assertTrue(true)
    }
}
