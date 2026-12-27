package com.example.noteapp.core.format.zip

import okio.Closeable
import okio.FileHandle
import okio.FileSystem
import okio.Path

class MalformedZipException(message: String) : RuntimeException(message)

/**
 * Random-access byte source.
 *
 * ZIP is read back-to-front - the directory of contents lives at the end - so a streaming source
 * is no use. Abstracting it means a package can be read straight off disk without loading it, and
 * also read from memory in tests and when importing an attachment that arrived as bytes.
 */
interface ByteRangeSource : Closeable {
    fun size(): Long
    fun read(offset: Long, length: Int): ByteArray
}

class FileByteRangeSource private constructor(private val handle: FileHandle) : ByteRangeSource {
    override fun size(): Long = handle.size()

    override fun read(offset: Long, length: Int): ByteArray {
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = handle.read(offset + read, out, read, length - read)
            if (n <= 0) break
            read += n
        }
        if (read != length) {
            throw MalformedZipException("wanted $length bytes at $offset, got $read")
        }
        return out
    }

    override fun close() = handle.close()

    companion object {
        fun open(fileSystem: FileSystem, path: Path): FileByteRangeSource =
            FileByteRangeSource(fileSystem.openReadOnly(path))

        fun of(handle: FileHandle): FileByteRangeSource = FileByteRangeSource(handle)
    }
}

class MemoryByteRangeSource(private val bytes: ByteArray) : ByteRangeSource {
    override fun size(): Long = bytes.size.toLong()

    override fun read(offset: Long, length: Int): ByteArray {
        if (offset < 0 || offset + length > bytes.size) {
            throw MalformedZipException("range $offset+$length outside ${bytes.size} bytes")
        }
        return bytes.copyOfRange(offset.toInt(), offset.toInt() + length)
    }

    override fun close() = Unit
}

/** On-the-wire constants from the ZIP appnote. */
internal object ZipConstants {
    const val LOCAL_HEADER_SIGNATURE = 0x04034b50
    const val CENTRAL_HEADER_SIGNATURE = 0x02014b50
    const val END_OF_CENTRAL_DIRECTORY_SIGNATURE = 0x06054b50

    const val LOCAL_HEADER_BYTES = 30
    const val CENTRAL_HEADER_BYTES = 46
    const val END_OF_CENTRAL_DIRECTORY_BYTES = 22

    const val METHOD_STORED = 0
    const val METHOD_DEFLATED = 8

    const val VERSION_NEEDED = 20

    /** Bit 11: filenames are UTF-8. */
    const val FLAG_UTF8 = 0x0800

    /**
     * Fixed 1980-01-01 timestamp on every entry.
     *
     * Real timestamps live in `manifest.json`, where they are unambiguous and timezone-safe.
     * Pinning the ZIP metadata instead means packing the same note twice produces byte-identical
     * output, so sync can tell "unchanged" from "changed" by hashing the file, and a backup does
     * not re-upload a note nobody touched.
     */
    const val DOS_TIME = 0
    const val DOS_DATE = 0x0021

    /** ZIP32 limits. Exceeding them needs ZIP64, which is a milestone-7 item. */
    const val MAX_ENTRY_BYTES = Int.MAX_VALUE
    const val MAX_ENTRIES = 0xFFFF
}

/** One entry as listed in the central directory. */
data class ZipEntry(
    val name: String,
    val uncompressedSize: Int,
    val compressedSize: Int,
    val method: Int,
    val crc32: Int,
    internal val localHeaderOffset: Long,
) {
    val isDirectory: Boolean get() = name.endsWith("/")
}

internal fun readIntLe(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 3].toInt() and 0xFF) shl 24)

internal fun readShortLe(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
