package com.example.noteapp.core.format.zip

import com.example.noteapp.core.common.Crc32
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.StoredOnlyDeflate
import okio.BufferedSink
import okio.Closeable

/**
 * Minimal ZIP32 writer, used to pack a `.inknote`.
 *
 * ## Why hand-written
 *
 * The project's rule is to prefer a maintained library over hand-rolling, and on the JVM
 * `java.util.zip` would do. The exception is made here on purpose: this is the one piece of code
 * whose output has to be *bit-for-bit identical across platforms*, because the acceptance
 * criterion is that a note exported on one device opens identically on another, and later
 * milestones add iOS and Windows. Letting each platform's zip implementation choose its own
 * compression levels, entry ordering and metadata would quietly break the deduplication that sync
 * depends on. The format is small, frozen and fully specified, so the risk of owning it is low.
 *
 * Compression is optional. Where no [Deflate] is available the output is STORED - larger, but a
 * perfectly ordinary ZIP that any tool opens. Entries that do not shrink are stored too, which is
 * the right answer for the PNGs, JPEGs and Opus audio that dominate a note's size.
 */
class ZipWriter(
    private val sink: BufferedSink,
    private val deflate: Deflate = StoredOnlyDeflate,
) : Closeable {

    private class Record(
        val name: ByteArray,
        val crc32: Int,
        val compressedSize: Int,
        val uncompressedSize: Int,
        val method: Int,
        val localHeaderOffset: Long,
    )

    private val records = mutableListOf<Record>()
    private var offset = 0L
    private var finished = false

    val entryCount: Int get() = records.size

    /**
     * Appends one file. Names use forward slashes and are written as UTF-8.
     *
     * Entries are added in the caller's order and that order is preserved, which together with the
     * pinned timestamps is what makes packing deterministic.
     */
    fun addFile(name: String, data: ByteArray) {
        check(!finished) { "writer already finished" }
        require(name.isNotEmpty()) { "entry name cannot be empty" }
        require(!name.startsWith("/")) { "entry name must be relative: '$name'" }
        require(data.size <= ZipConstants.MAX_ENTRY_BYTES) {
            "entry '$name' is ${data.size} bytes, beyond the ZIP32 limit"
        }
        require(records.size < ZipConstants.MAX_ENTRIES) {
            "package would exceed ${ZipConstants.MAX_ENTRIES} entries"
        }

        val crc = Crc32.compute(data)
        val compressed = if (data.size >= MIN_WORTH_COMPRESSING) deflate.deflate(data) else null
        val useDeflate = compressed != null && compressed.size < data.size
        val payload = if (useDeflate) compressed!! else data
        val method =
            if (useDeflate) ZipConstants.METHOD_DEFLATED else ZipConstants.METHOD_STORED

        val nameBytes = name.encodeToByteArray()
        val localHeaderOffset = offset

        sink.writeIntLe(ZipConstants.LOCAL_HEADER_SIGNATURE)
        sink.writeShortLe(ZipConstants.VERSION_NEEDED)
        sink.writeShortLe(ZipConstants.FLAG_UTF8)
        sink.writeShortLe(method)
        sink.writeShortLe(ZipConstants.DOS_TIME)
        sink.writeShortLe(ZipConstants.DOS_DATE)
        sink.writeIntLe(crc)
        sink.writeIntLe(payload.size)
        sink.writeIntLe(data.size)
        sink.writeShortLe(nameBytes.size)
        sink.writeShortLe(0)
        sink.write(nameBytes)
        sink.write(payload)

        offset += ZipConstants.LOCAL_HEADER_BYTES + nameBytes.size + payload.size
        records += Record(
            name = nameBytes,
            crc32 = crc,
            compressedSize = payload.size,
            uncompressedSize = data.size,
            method = method,
            localHeaderOffset = localHeaderOffset,
        )
    }

    /** Writes the central directory. Must be called before the sink is closed. */
    fun finish() {
        check(!finished) { "writer already finished" }
        finished = true

        val directoryOffset = offset
        for (record in records) {
            sink.writeIntLe(ZipConstants.CENTRAL_HEADER_SIGNATURE)
            sink.writeShortLe(ZipConstants.VERSION_NEEDED)
            sink.writeShortLe(ZipConstants.VERSION_NEEDED)
            sink.writeShortLe(ZipConstants.FLAG_UTF8)
            sink.writeShortLe(record.method)
            sink.writeShortLe(ZipConstants.DOS_TIME)
            sink.writeShortLe(ZipConstants.DOS_DATE)
            sink.writeIntLe(record.crc32)
            sink.writeIntLe(record.compressedSize)
            sink.writeIntLe(record.uncompressedSize)
            sink.writeShortLe(record.name.size)
            sink.writeShortLe(0)
            sink.writeShortLe(0)
            sink.writeShortLe(0)
            sink.writeShortLe(0)
            sink.writeIntLe(0)
            sink.writeIntLe(record.localHeaderOffset.toInt())
            sink.write(record.name)
            offset += ZipConstants.CENTRAL_HEADER_BYTES + record.name.size
        }
        val directorySize = offset - directoryOffset

        sink.writeIntLe(ZipConstants.END_OF_CENTRAL_DIRECTORY_SIGNATURE)
        sink.writeShortLe(0)
        sink.writeShortLe(0)
        sink.writeShortLe(records.size)
        sink.writeShortLe(records.size)
        sink.writeIntLe(directorySize.toInt())
        sink.writeIntLe(directoryOffset.toInt())
        sink.writeShortLe(0)
        sink.flush()
    }

    override fun close() {
        if (!finished) finish()
        sink.close()
    }

    companion object {
        /** Below this, the deflate header costs more than it saves. */
        private const val MIN_WORTH_COMPRESSING = 64
    }
}
