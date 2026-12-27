package com.example.noteapp.core.common

import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource

/**
 * LEB128 varints and zig-zag mapping, the two primitives the stroke codec is built from.
 *
 * Stroke points are stored as deltas, and deltas are small and often negative, so zig-zag plus
 * varint turns a typical 2-byte coordinate delta into one byte. See
 * [com.example.noteapp.core.format.StrokeCodec].
 */

/** Maps a signed value onto an unsigned one so that small magnitudes stay small. */
fun zigZagEncode(value: Long): Long = (value shl 1) xor (value shr 63)

fun zigZagDecode(value: Long): Long = (value ushr 1) xor -(value and 1L)

/** Writes an unsigned LEB128 varint. Treats [value] as unsigned 64-bit. */
fun BufferedSink.writeVarULong(value: Long) {
    var v = value
    while (true) {
        val byte = (v and 0x7F).toInt()
        v = v ushr 7
        if (v == 0L) {
            writeByte(byte)
            return
        }
        writeByte(byte or 0x80)
    }
}

fun BufferedSink.writeVarLong(value: Long) = writeVarULong(zigZagEncode(value))

fun BufferedSink.writeVarUInt(value: Int) = writeVarULong(value.toLong() and 0xFFFFFFFFL)

fun BufferedSink.writeVarInt(value: Int) = writeVarLong(value.toLong())

class MalformedVarintException(message: String) : RuntimeException(message)

fun BufferedSource.readVarULong(): Long {
    var result = 0L
    var shift = 0
    while (true) {
        if (shift > 63) throw MalformedVarintException("varint longer than 10 bytes")
        val byte = readByte().toInt() and 0xFF
        result = result or ((byte and 0x7F).toLong() shl shift)
        if (byte and 0x80 == 0) return result
        shift += 7
    }
}

fun BufferedSource.readVarLong(): Long = zigZagDecode(readVarULong())

fun BufferedSource.readVarUInt(): Int {
    val value = readVarULong()
    if (value < 0 || value > 0xFFFFFFFFL) throw MalformedVarintException("varint $value out of uint32 range")
    return value.toInt()
}

fun BufferedSource.readVarInt(): Int {
    val value = readVarLong()
    if (value < Int.MIN_VALUE || value > Int.MAX_VALUE) {
        throw MalformedVarintException("varint $value out of int32 range")
    }
    return value.toInt()
}

/** Convenience for the codecs, which build small payloads in memory. */
inline fun buildBytes(block: BufferedSink.() -> Unit): ByteArray {
    val buffer = Buffer()
    buffer.block()
    return buffer.readByteArray()
}

inline fun <T> ByteArray.readBytes(block: BufferedSource.() -> T): T {
    val buffer = Buffer()
    buffer.write(this)
    return buffer.block()
}
