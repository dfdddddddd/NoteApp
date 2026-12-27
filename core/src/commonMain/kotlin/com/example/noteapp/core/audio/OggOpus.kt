package com.example.noteapp.core.audio

import okio.Buffer

/**
 * Puts a recording made on Android into a box that an iPad can open.
 *
 * Android records Opus in an Ogg file. Every iPad can play Opus, but only newer ones know Ogg; all of them know
 * Apple's own box, CAF. The sound itself is the same bytes in both, so nothing is lost and nothing takes time.
 * RFC 3533 and RFC 7845 say how Ogg is made, Apple's "Core Audio Format Specification" says how CAF is.
 */
object OggOpus {
    fun isOgg(file: ByteArray): Boolean = file.size > PAGE_HEADER && file.startsWithAt(0, "OggS")

    /** The same recording as a CAF file, or null when [ogg] is not Opus in Ogg, or is damaged from the start. */
    fun toCaf(ogg: ByteArray): ByteArray? {
        val read = read(ogg) ?: return null
        if (read.packets.isEmpty()) return null
        val lengths = read.packets.map { samplesOf(it) ?: return null }
        val all = lengths.sumOf { it.toLong() }
        val priming = read.skipped.toLong().coerceAtMost(all)
        // The last page says where the sound ends, which may be inside its last packet. One that was cut off says too much or nothing.
        val valid = (read.end - priming).takeIf { it in 1..(all - priming) } ?: (all - priming)
        val same = lengths.first().takeIf { first -> lengths.all { it == first } }
        val table = Buffer()
        for ((i, packet) in read.packets.withIndex()) {
            table.writeNumber(packet.size)
            if (same == null) table.writeNumber(lengths[i])
        }
        return Buffer().apply {
            writeUtf8("caff").writeShort(1).writeShort(0)
            writeUtf8("desc").writeLong(32)
            writeLong(RATE.toDouble().toRawBits())
            writeUtf8("opus").writeInt(0).writeInt(0).writeInt(same ?: 0).writeInt(read.channels).writeInt(0)
            writeUtf8("chan").writeLong(12)
            writeInt(if (read.channels == 1) MONO else STEREO).writeInt(0).writeInt(0)
            writeUtf8("pakt").writeLong(24 + table.size)
            writeLong(read.packets.size.toLong()).writeLong(valid).writeInt(priming.toInt()).writeInt((all - priming - valid).toInt())
            write(table, table.size)
            writeUtf8("data").writeLong(4 + read.packets.sumOf { it.size.toLong() })
            writeInt(0)
            read.packets.forEach { write(it) }
        }.readByteArray()
    }

    private class Recording(val channels: Int, val skipped: Int, val packets: List<ByteArray>, val end: Long)

    private fun read(file: ByteArray): Recording? {
        val packets = ArrayList<ByteArray>()
        var unfinished = Buffer()
        var stream: Int? = null
        var end = 0L
        var at = 0
        while (at + PAGE_HEADER <= file.size && file.startsWithAt(at, "OggS")) {
            val pieces = file.byte(at + 26)
            var from = at + PAGE_HEADER + pieces
            if (from > file.size) break
            val serial = file.little(at + 14, 4).toInt()
            if (stream == null) stream = serial
            // Something else woven in with it is not ours.
            val isOurs = serial == stream
            if (isOurs) {
                // A page that does not go on from the last one: what was begun there is lost.
                if (file.byte(at + 5) and CONTINUED == 0) unfinished = Buffer()
                file.little(at + 6, 8).takeIf { it >= 0 }?.let { end = it }
            }
            for (i in 0 until pieces) {
                val length = file.byte(at + PAGE_HEADER + i)
                // The app was ended while it recorded: what is whole up to here can be played.
                if (from + length > file.size) return finished(packets, end)
                if (isOurs) {
                    unfinished.write(file, from, length)
                    if (length < WHOLE_PIECE) { packets += unfinished.readByteArray() }
                }
                from += length
            }
            at = from
        }
        return finished(packets, end)
    }

    private fun finished(packets: List<ByteArray>, end: Long): Recording? {
        val head = packets.firstOrNull()?.takeIf { it.size >= 19 && it.startsWithAt(0, "OpusHead") } ?: return null
        val channels = head.byte(9)
        // The second packet has the names of the piece and who plays it.
        return if (channels !in 1..2) null else Recording(channels, head.little(10, 2).toInt(), packets.drop(2).filter { it.isNotEmpty() }, end)
    }

    /** How long a packet is, in samples of 48 kHz. Its first byte says so (RFC 6716, 3.1). */
    private fun samplesOf(packet: ByteArray): Int? {
        val first = packet.byte(0)
        val kind = first shr 3
        val one = when {
            kind < 12 -> intArrayOf(480, 960, 1_920, 2_880)[kind and 3]
            kind < 16 -> intArrayOf(480, 960)[kind and 1]
            else -> 120 shl (kind and 3)
        }
        val count = when (first and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size < 2) return null else packet.byte(1) and 0x3F
        }
        return (one * count).takeIf { it in 1..LONGEST_PACKET }
    }

    /** Seven bits in each byte, the big ones first; all but the last have the eighth bit set. */
    private fun Buffer.writeNumber(value: Int) {
        for (shift in listOf(28, 21, 14, 7)) if (value ushr shift != 0) writeByte((value ushr shift and 0x7F) or 0x80)
        writeByte(value and 0x7F)
    }

    private fun ByteArray.byte(at: Int): Int = this[at].toInt() and 0xFF
    private fun ByteArray.little(at: Int, bytes: Int): Long = (bytes - 1 downTo 0).fold(0L) { all, i -> (all shl 8) or byte(at + i).toLong() }
    private fun ByteArray.startsWithAt(at: Int, text: String): Boolean = at + text.length <= size && text.indices.all { byte(at + it) == text[it].code }

    private const val PAGE_HEADER = 27
    private const val CONTINUED = 1
    private const val WHOLE_PIECE = 255
    private const val RATE = 48_000
    private const val LONGEST_PACKET = 5_760
    private const val MONO = (100 shl 16) or 1
    private const val STEREO = (101 shl 16) or 2
}
