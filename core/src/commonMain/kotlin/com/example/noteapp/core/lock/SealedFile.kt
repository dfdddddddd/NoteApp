package com.example.noteapp.core.lock

import okio.Buffer
import okio.BufferedSink
import okio.ByteString.Companion.toByteString
import okio.FileHandle
import okio.IOException
import okio.Sink
import okio.Timeout
import okio.buffer
import okio.use

/**
 * How a file of a locked note is stored.
 *
 * ```
 * "NOTESEAL" version:1 kind:1 keyId:8 fileId:16
 * piece*     [length:4][nonce:12][AES-256-GCM of length bytes, and its 16 byte tag]
 * ```
 *
 * Each piece is sealed together with the header, its number and whether it is the last, so that
 * pieces cannot be swapped, left out or brought in from another file without it being noticed.
 *
 * A file written in one go has pieces of [PIECE] bytes and a last one marked as such: a missing end
 * is an error. The journal is written bit by bit and has no last piece. Whatever is broken at its
 * end is what was being written when the app was killed, and is left out - as it is for a journal
 * that is not sealed.
 */
internal object SealedFile {
    const val PIECE = 64 * 1024
    const val HEADER_BYTES = 34
    const val OVERHEAD = 4 + NONCE_BYTES + TAG_BYTES
    const val KEY_ID_BYTES = 8
    private const val VERSION: Byte = 1
    val MAGIC = "NOTESEAL".encodeToByteArray()

    enum class Kind { WHOLE, GROWING }

    class Header(val bytes: ByteArray) {
        val kind: Kind get() = Kind.entries[bytes[9].toInt()]
        val keyId: String get() = bytes.toByteString(10, KEY_ID_BYTES).hex()
    }

    fun newHeader(crypto: Crypto, kind: Kind, keyId: ByteArray): Header =
        Header(MAGIC + byteArrayOf(VERSION, kind.ordinal.toByte()) + keyId + crypto.randomBytes(16))

    /** The header of the file in [handle], or null when it is not a sealed file. */
    fun headerOf(handle: FileHandle): Header? {
        val bytes = ByteArray(HEADER_BYTES)
        val read = readFully(handle, 0, bytes)
        if (read < MAGIC.size || !bytes.copyOf(MAGIC.size).contentEquals(MAGIC)) return null
        if (read < HEADER_BYTES) throw IOException("a sealed file ends in its header")
        if (bytes[8] != VERSION || bytes[9] !in Kind.entries.indices.map { it.toByte() }) throw IOException("sealed by a newer version of the app")
        return Header(bytes)
    }

    /** What is sealed along with piece number [index]. */
    fun about(header: Header, index: Long, last: Boolean): ByteArray {
        val about = header.bytes.copyOf(HEADER_BYTES + 9)
        for (byte in 0 until 8) about[HEADER_BYTES + byte] = (index ushr (56 - 8 * byte)).toByte()
        about[HEADER_BYTES + 8] = if (last) 1 else 0
        return about
    }

    fun readFully(handle: FileHandle, offset: Long, into: ByteArray): Int {
        var done = 0
        while (done < into.size) {
            val read = handle.read(offset + done, into, done, into.size - done)
            if (read <= 0) break
            done += read
        }
        return done
    }
}

/**
 * Seals what is written to it. For a [SealedFile.Kind.GROWING] file every flush is a piece of its
 * own, written with one write, so that a flush keeps what it promises.
 */
internal class SealingSink(
    delegate: Sink,
    private val crypto: Crypto,
    private val key: ByteArray,
    private val header: SealedFile.Header,
    /** How many pieces the file has already, or null for a new file, which has no header yet either. */
    pieces: Long? = null,
) : Sink {
    private val out: BufferedSink = delegate.buffer()
    private val waiting = Buffer()
    private var headerWritten = pieces != null
    private var index = pieces ?: 0
    private val growing = header.kind == SealedFile.Kind.GROWING
    private var closed = false

    override fun write(source: Buffer, byteCount: Long) {
        waiting.write(source, byteCount)
        // One byte more than a piece: only then is it certain that this one is not the last.
        while (waiting.size > SealedFile.PIECE) emit(SealedFile.PIECE.toLong(), last = false)
    }

    private fun emit(count: Long, last: Boolean) {
        val plain = waiting.readByteArray(count)
        val sealed = crypto.sealWithNonce(key, SealedFile.about(header, index, last), plain)
        val piece = Buffer()
        if (!headerWritten) piece.write(header.bytes)
        piece.writeInt(plain.size).write(sealed)
        out.write(piece, piece.size)
        headerWritten = true
        index += 1
    }

    override fun flush() {
        if (growing && waiting.size > 0) emit(waiting.size, last = false)
        out.flush()
    }

    override fun timeout(): Timeout = out.timeout()

    override fun close() {
        if (closed) return
        closed = true
        out.use { if (growing) flush() else emit(waiting.size, last = true) }
    }
}

/** A sealed file read, cut short or flushed as though it were not sealed. Written by [SealingSink] only. */
internal class SealedHandle(
    private val delegate: FileHandle,
    private val crypto: Crypto,
    private val key: ByteArray,
    private val header: SealedFile.Header,
) : FileHandle(delegate.readWrite) {
    private class Piece(val index: Long, val bytes: ByteArray)

    private var last: Piece? = null
    private val content: Growing? = if (header.kind == SealedFile.Kind.GROWING) readGrowing() else null

    /** Everything whole in a growing file, and where it stops being whole. */
    class Growing(val plain: ByteArray, val pieces: Long, val goodBytes: Long)

    val growing: Growing get() = checkNotNull(content)

    private fun readGrowing(): Growing {
        val plain = Buffer()
        val size = delegate.size()
        var at = SealedFile.HEADER_BYTES.toLong()
        var index = 0L
        while (at + SealedFile.OVERHEAD < size) {
            val piece = runCatching { readPiece(at, index, last = false) }.getOrNull() ?: break
            plain.write(piece)
            at += SealedFile.OVERHEAD + piece.size
            index += 1
        }
        return Growing(plain.readByteArray(), index, at)
    }

    private fun readPiece(at: Long, index: Long, last: Boolean): ByteArray {
        val head = ByteArray(4)
        if (SealedFile.readFully(delegate, at, head) < 4) throw IOException("a sealed file ends early")
        val length = Buffer().write(head).readInt()
        if (length !in 0..SealedFile.PIECE) throw IOException("a sealed file is damaged")
        val sealed = ByteArray(NONCE_BYTES + length + TAG_BYTES)
        if (SealedFile.readFully(delegate, at + 4, sealed) < sealed.size) throw IOException("a sealed file ends early")
        return crypto.openWithNonce(key, SealedFile.about(header, index, last), sealed)
    }

    private val stride = (SealedFile.PIECE + SealedFile.OVERHEAD).toLong()

    /** How many pieces a file written in one go has: all of [stride] bytes but the last. */
    private fun pieces(): Long = (delegate.size() - SealedFile.HEADER_BYTES + stride - 1) / stride

    override fun protectedSize(): Long {
        content?.let { return it.plain.size.toLong() }
        val size = delegate.size() - SealedFile.HEADER_BYTES - pieces() * SealedFile.OVERHEAD
        if (pieces() == 0L || size < 0) throw IOException("a sealed file ends early")
        return size
    }

    override fun protectedRead(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int): Int {
        val size = protectedSize()
        content?.let { whole ->
            if (fileOffset >= size) return -1
            val count = minOf(byteCount.toLong(), size - fileOffset).toInt()
            whole.plain.copyInto(array, arrayOffset, fileOffset.toInt(), fileOffset.toInt() + count)
            return count
        }
        val index = fileOffset / SealedFile.PIECE
        // Looked at even when there is nothing to read, so that a file cut short is never taken for a short file.
        if (fileOffset >= size) {
            pieceAt(pieces() - 1)
            return -1
        }
        val piece = pieceAt(index)
        val from = (fileOffset - index * SealedFile.PIECE).toInt()
        val count = minOf(byteCount, piece.size - from)
        if (count <= 0) throw IOException("a sealed file is damaged")
        piece.copyInto(array, arrayOffset, from, from + count)
        return count
    }

    private fun pieceAt(index: Long): ByteArray {
        last?.let { if (it.index == index) return it.bytes }
        val bytes = readPiece(SealedFile.HEADER_BYTES + index * stride, index, last = index == pieces() - 1)
        last = Piece(index, bytes)
        return bytes
    }

    /** Only ever shortens, and only a growing file: it is how a torn end is taken off a journal. */
    override fun protectedResize(size: Long) {
        val whole = content ?: throw IOException("a sealed file is only written whole")
        if (size > whole.plain.size) throw IOException("a sealed file cannot be stretched")
        var kept = 0L
        var at = SealedFile.HEADER_BYTES.toLong()
        var index = 0L
        while (kept < size) {
            val piece = readPiece(at, index, last = false)
            if (kept + piece.size > size) {
                val part = piece.copyOf((size - kept).toInt())
                val sealed = Buffer().writeInt(part.size).write(crypto.sealWithNonce(key, SealedFile.about(header, index, false), part)).readByteArray()
                delegate.write(at, sealed, 0, sealed.size)
                at += sealed.size
                break
            }
            kept += piece.size
            at += SealedFile.OVERHEAD + piece.size
            index += 1
        }
        delegate.resize(at)
    }

    override fun protectedWrite(fileOffset: Long, array: ByteArray, arrayOffset: Int, byteCount: Int): Unit =
        throw IOException("a sealed file is only written whole")

    override fun protectedFlush() = delegate.flush()
    override fun protectedClose() = delegate.close()
}
