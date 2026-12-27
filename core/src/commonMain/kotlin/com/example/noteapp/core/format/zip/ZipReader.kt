package com.example.noteapp.core.format.zip

import com.example.noteapp.core.common.Crc32
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.StoredOnlyDeflate
import okio.Closeable
import okio.FileSystem
import okio.Path

/**
 * Reads a ZIP32 archive, verifying each entry's checksum.
 *
 * Entries are located through the central directory at the end of the file rather than by
 * streaming, so opening a 200 MB note package to read its 2 KB manifest costs two small reads.
 * That is what lets the library list notes from packages without unpacking them.
 *
 * Both STORED and DEFLATED entries are accepted even though the writer prefers STORED: a user's
 * note may well have been through another zip tool, and refusing to read it would be indefensible.
 * Inflating needs a platform [Deflate]; without one, a deflated entry raises a clear error rather
 * than returning wrong bytes.
 */
class ZipReader private constructor(
    private val source: ByteRangeSource,
    private val deflate: Deflate,
    private val directory: Map<String, ZipEntry>,
) : Closeable {

    val entries: List<ZipEntry> get() = directory.values.toList()

    val names: Set<String> get() = directory.keys

    operator fun contains(name: String): Boolean = directory.containsKey(name)

    fun entry(name: String): ZipEntry? = directory[name]

    /** Reads and verifies one entry. */
    fun read(name: String): ByteArray {
        val entry = directory[name] ?: throw MalformedZipException("no entry named '$name'")

        // Re-read the local header: its name and extra-field lengths tell us where data starts,
        // and they are allowed to differ from the central directory's.
        val header = source.read(entry.localHeaderOffset, ZipConstants.LOCAL_HEADER_BYTES)
        if (readIntLe(header, 0) != ZipConstants.LOCAL_HEADER_SIGNATURE) {
            throw MalformedZipException("entry '$name' has no local header")
        }
        val nameLength = readShortLe(header, 26)
        val extraLength = readShortLe(header, 28)
        val dataOffset = entry.localHeaderOffset +
            ZipConstants.LOCAL_HEADER_BYTES + nameLength + extraLength

        val stored = source.read(dataOffset, entry.compressedSize)
        val data = when (entry.method) {
            ZipConstants.METHOD_STORED -> stored
            ZipConstants.METHOD_DEFLATED -> deflate.inflate(stored, entry.uncompressedSize)
            else -> throw MalformedZipException(
                "entry '$name' uses unsupported compression method ${entry.method}",
            )
        }
        if (data.size != entry.uncompressedSize) {
            throw MalformedZipException(
                "entry '$name' expanded to ${data.size} bytes, expected ${entry.uncompressedSize}",
            )
        }
        val crc = Crc32.compute(data)
        if (crc != entry.crc32) {
            throw MalformedZipException(
                "entry '$name' failed its checksum (computed $crc, stored ${entry.crc32})",
            )
        }
        return data
    }

    fun readUtf8(name: String): String = read(name).decodeToString()

    override fun close() = source.close()

    companion object {
        fun open(
            fileSystem: FileSystem,
            path: Path,
            deflate: Deflate = StoredOnlyDeflate,
        ): ZipReader = open(FileByteRangeSource.open(fileSystem, path), deflate)

        fun open(bytes: ByteArray, deflate: Deflate = StoredOnlyDeflate): ZipReader =
            open(MemoryByteRangeSource(bytes), deflate)

        fun open(source: ByteRangeSource, deflate: Deflate = StoredOnlyDeflate): ZipReader {
            val size = source.size()
            if (size < ZipConstants.END_OF_CENTRAL_DIRECTORY_BYTES) {
                source.close()
                throw MalformedZipException("file is only $size bytes, too small for a ZIP")
            }

            // The end record may be followed by a comment of up to 64 KiB, so scan backwards.
            val tailLength = minOf(size, (ZipConstants.END_OF_CENTRAL_DIRECTORY_BYTES + 0xFFFF).toLong())
            val tailStart = size - tailLength
            val tail = source.read(tailStart, tailLength.toInt())

            var eocd = -1
            for (i in tail.size - ZipConstants.END_OF_CENTRAL_DIRECTORY_BYTES downTo 0) {
                if (readIntLe(tail, i) == ZipConstants.END_OF_CENTRAL_DIRECTORY_SIGNATURE) {
                    eocd = i
                    break
                }
            }
            if (eocd < 0) {
                source.close()
                throw MalformedZipException("no end-of-central-directory record found")
            }

            val entryCount = readShortLe(tail, eocd + 10)
            val directorySize = readIntLe(tail, eocd + 12)
            val directoryOffset = readIntLe(tail, eocd + 16).toLong() and 0xFFFFFFFFL

            if (directoryOffset + directorySize > size) {
                source.close()
                throw MalformedZipException("central directory lies outside the file")
            }

            val directoryBytes = source.read(directoryOffset, directorySize)
            val directory = LinkedHashMap<String, ZipEntry>(entryCount)
            var cursor = 0
            repeat(entryCount) {
                if (cursor + ZipConstants.CENTRAL_HEADER_BYTES > directoryBytes.size) {
                    source.close()
                    throw MalformedZipException("central directory ended early")
                }
                if (readIntLe(directoryBytes, cursor) != ZipConstants.CENTRAL_HEADER_SIGNATURE) {
                    source.close()
                    throw MalformedZipException("bad central directory header at $cursor")
                }
                val method = readShortLe(directoryBytes, cursor + 10)
                val crc = readIntLe(directoryBytes, cursor + 16)
                val compressedSize = readIntLe(directoryBytes, cursor + 20)
                val uncompressedSize = readIntLe(directoryBytes, cursor + 24)
                val nameLength = readShortLe(directoryBytes, cursor + 28)
                val extraLength = readShortLe(directoryBytes, cursor + 30)
                val commentLength = readShortLe(directoryBytes, cursor + 32)
                val localOffset = readIntLe(directoryBytes, cursor + 42).toLong() and 0xFFFFFFFFL
                val nameStart = cursor + ZipConstants.CENTRAL_HEADER_BYTES
                val name = directoryBytes.decodeToString(nameStart, nameStart + nameLength)

                directory[name] = ZipEntry(
                    name = name,
                    uncompressedSize = uncompressedSize,
                    compressedSize = compressedSize,
                    method = method,
                    crc32 = crc,
                    localHeaderOffset = localOffset,
                )
                cursor = nameStart + nameLength + extraLength + commentLength
            }

            return ZipReader(source, deflate, directory)
        }
    }
}
