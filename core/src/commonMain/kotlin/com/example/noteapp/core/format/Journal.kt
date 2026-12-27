package com.example.noteapp.core.format

import com.example.noteapp.core.common.Crc32
import com.example.noteapp.core.oplog.MalformedOperationException
import com.example.noteapp.core.oplog.OpCodec
import com.example.noteapp.core.oplog.Operation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okio.BufferedSink
import okio.Closeable
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * What a damaged journal gave up.
 *
 * [damagedTailBytes] is the interesting field. A non-zero value means the process died partway
 * through a write, which is expected rather than exceptional: it is exactly what happens when a
 * user force-closes the app. Everything before that point is intact and has been returned.
 */
data class JournalReadResult(
    val operations: List<Operation>,
    val transactionCount: Int,
    val validBytes: Long,
    val damagedTailBytes: Long,
) {
    val wasTruncated: Boolean get() = damagedTailBytes > 0
}

/**
 * Append-only transaction log for one note. This is what makes autosave real.
 *
 * ## The durability argument
 *
 * The acceptance criterion is that force-closing the app mid-stroke loses at most that stroke.
 * That rules out saving the document periodically, and it rules out rewriting a ZIP on every pen
 * lift. What it needs is an append: finishing a stroke writes a few hundred bytes to the end of a
 * file and flushes, which costs well under a millisecond and never touches data already written.
 *
 * ## Framing
 *
 * ```
 * "NOTEJRN1"  8 bytes magic
 * version     4 bytes big-endian
 * frame*      [length:4][crc32:4][payload:length]
 * ```
 *
 * One frame holds one transaction as a JSON array of operations, so a transaction is atomic on
 * disk - a half-written frame fails its length or checksum test and is discarded whole, never
 * leaving a stroke with some of its fields applied. Reading stops at the first frame that does
 * not verify and reports the damaged tail, which the caller then truncates so later appends do
 * not follow garbage.
 *
 * ## Flush, and the limit of it
 *
 * [append] flushes to the operating system, which is what survives the app being killed - the
 * page cache belongs to the kernel, not the process. It is deliberately *not* an `fsync`: that
 * would cost several milliseconds per stroke on flash, and Okio exposes no portable fsync anyway.
 * The gap is sudden power loss, which can lose recently flushed frames. Closing that gap is a
 * hardening item recorded in KNOWN_ISSUES.md, not something to pay for on the pen path.
 */
class Journal(
    private val fileSystem: FileSystem,
    val path: Path,
) : Closeable {

    private var sink: BufferedSink? = null

    /** How much of the file is whole frames. Kept here so that appending needs no file queries. */
    private var verifiedLength: Long = 0L
    var bytesAppended: Long = 0L
        private set
    var transactionsAppended: Int = 0
        private set

    /** Appends one transaction and flushes it. A no-op for an empty transaction. */
    fun append(operations: List<Operation>) {
        if (operations.isEmpty()) return
        val payload = encodeTransaction(operations)
        val out = openSink()
        try {
            out.writeInt(payload.size)
            out.writeInt(Crc32.compute(payload))
            out.write(payload)
            out.flush()
        } catch (error: Throwable) {
            // Usually a full disk, which can leave part of a frame behind. Reading stops at the
            // first bad frame, so anything appended after it - once there is room again - would be
            // written faithfully and then never read. Take the partial frame out before that.
            runCatching { sink?.close() }
            sink = null
            runCatching { truncateTo(fileSystem, path, verifiedLength) }
            throw error
        }
        verifiedLength += FRAME_HEADER_BYTES + payload.size
        bytesAppended += FRAME_HEADER_BYTES + payload.size
        transactionsAppended += 1
    }

    fun flush() {
        sink?.flush()
    }

    /**
     * Forgets the current file and starts a fresh journal on the next append.
     *
     * Called straight after a snapshot has been written: those transactions are now folded into
     * `document.json`, so keeping them would only make the next open slower.
     */
    fun reset() {
        close()
        bytesAppended = 0
        transactionsAppended = 0
    }

    override fun close() {
        sink?.flush()
        sink?.close()
        sink = null
    }

    private fun openSink(): BufferedSink {
        sink?.let { return it }
        path.parent?.let { fileSystem.createDirectories(it) }
        val isNew = !fileSystem.exists(path) || fileSystem.metadata(path).size == 0L
        // Not the size of the file, which for a locked note is more than what is in it.
        val length = if (isNew) 0L else fileSystem.openReadOnly(path).use { it.size() }
        val opened = fileSystem.appendingSink(path).buffer()
        if (isNew) {
            opened.writeUtf8(MAGIC)
            opened.writeInt(VERSION)
            opened.flush()
        }
        verifiedLength = if (isNew) HEADER_BYTES.toLong() else length
        sink = opened
        return opened
    }

    companion object {
        const val MAGIC: String = "NOTEJRN1"
        const val VERSION: Int = 1

        private const val FRAME_HEADER_BYTES = 8
        private val HEADER_BYTES = MAGIC.length + 4

        private val json = Json { encodeDefaults = false; explicitNulls = false }

        private fun encodeTransaction(operations: List<Operation>): ByteArray {
            val array = JsonArray(operations.map { OpCodec.encode(it) })
            return json.encodeToString(JsonArray.serializer(), array).encodeToByteArray()
        }

        /**
         * Replays the journal, stopping at the first frame that does not verify.
         *
         * Never throws for a damaged file. A journal is the most recent few minutes of a user's
         * work; refusing to open it because the last 30 bytes are torn would throw away everything
         * before them, which is the opposite of what this code exists to do.
         */
        fun read(fileSystem: FileSystem, path: Path): JournalReadResult {
            if (!fileSystem.exists(path)) {
                return JournalReadResult(emptyList(), 0, 0, 0)
            }
            val bytes = fileSystem.read(path) { readByteArray() }
            if (bytes.size < HEADER_BYTES) {
                return JournalReadResult(emptyList(), 0, 0, bytes.size.toLong())
            }
            val magic = bytes.decodeToString(0, MAGIC.length)
            if (magic != MAGIC) {
                return JournalReadResult(emptyList(), 0, 0, bytes.size.toLong())
            }

            val operations = mutableListOf<Operation>()
            var transactions = 0
            var offset = HEADER_BYTES

            while (offset + FRAME_HEADER_BYTES <= bytes.size) {
                val length = readIntBigEndian(bytes, offset)
                val expectedCrc = readIntBigEndian(bytes, offset + 4)
                val payloadStart = offset + FRAME_HEADER_BYTES

                // Torn write: the frame claims more bytes than the file holds.
                if (length < 0 || payloadStart.toLong() + length > bytes.size) break
                if (Crc32.compute(bytes, payloadStart, length) != expectedCrc) break

                val decoded = runCatching {
                    val text = bytes.decodeToString(payloadStart, payloadStart + length)
                    val array = json.parseToJsonElement(text) as? JsonArray
                        ?: throw MalformedOperationException("frame payload is not an array")
                    array.map { element ->
                        OpCodec.decode(element as? JsonObject ?: error("frame entry not an object"))
                    }
                }.getOrNull() ?: break

                operations += decoded
                transactions += 1
                offset = payloadStart + length
            }

            return JournalReadResult(
                operations = operations,
                transactionCount = transactions,
                validBytes = offset.toLong(),
                damagedTailBytes = bytes.size.toLong() - offset,
            )
        }

        /**
         * Cuts a damaged tail off, so the next append starts from a verified boundary.
         *
         * Called after [read] reports [JournalReadResult.wasTruncated]. The bytes removed are the
         * transaction that was in flight when the process died; they could not be applied, so
         * there is nothing to salvage from them.
         */
        fun truncateTo(fileSystem: FileSystem, path: Path, validBytes: Long) {
            if (!fileSystem.exists(path)) return
            fileSystem.openReadWrite(path).use { handle ->
                if (handle.size() > validBytes) handle.resize(validBytes)
            }
        }

        private fun readIntBigEndian(bytes: ByteArray, offset: Int): Int =
            ((bytes[offset].toInt() and 0xFF) shl 24) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                (bytes[offset + 3].toInt() and 0xFF)
    }
}
