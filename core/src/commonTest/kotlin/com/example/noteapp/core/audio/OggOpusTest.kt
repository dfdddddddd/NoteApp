package com.example.noteapp.core.audio

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.Buffer

class OggOpusTest {
    /** 20 ms each (configuration 9, one frame). */
    private fun packet(size: Int, seed: Int, first: Int = 9 shl 3) = ByteArray(size) { (it * 7 + seed).toByte() }.also { it[0] = first.toByte() }
    private fun head(channels: Int = 1, skip: Int = 312) = Buffer().writeUtf8("OpusHead").writeByte(1).writeByte(channels).writeShortLe(skip).writeIntLe(16_000).writeShortLe(0).writeByte(0).readByteArray()
    private val tags = "OpusTagsxxxxxxxx".encodeToByteArray()

    private fun page(end: Long, pieces: List<Int>, body: ByteArray, continued: Boolean = false, stream: Int = 5) = Buffer()
        .writeUtf8("OggS").writeByte(0).writeByte(if (continued) 1 else 0).writeLongLe(end).writeIntLe(stream).writeIntLe(0).writeIntLe(0)
        .writeByte(pieces.size).also { page -> pieces.forEach(page::writeByte) }.write(body).readByteArray()

    private fun whole(end: Long, vararg packets: ByteArray, stream: Int = 5) =
        page(end, packets.flatMap { p -> List(p.size / 255) { 255 } + p.size % 255 }, packets.fold(ByteArray(0)) { a, b -> a + b }, stream = stream)

    private class Caf(bytes: ByteArray) {
        val chunks = LinkedHashMap<String, Buffer>()
        init {
            val all = Buffer().write(bytes)
            assertEquals("caff", all.readUtf8(4))
            assertEquals(0x10000, all.readInt())
            while (!all.exhausted()) chunks[all.readUtf8(4)] = Buffer().also { it.write(all, all.readLong()) }
        }
        val desc = chunks.getValue("desc").let { listOf(Double.fromBits(it.readLong()).toInt(), it.readUtf8(4), it.readInt(), it.readInt(), it.readInt(), it.readInt(), it.readInt()) }
        val table = chunks.getValue("pakt")
        val count = table.readLong()
        val valid = table.readLong()
        val priming = table.readInt()
        val remainder = table.readInt()
        val numbers = buildList { while (!table.exhausted()) { var n = 0; do { val b = table.readByte().toInt(); n = (n shl 7) or (b and 0x7F) } while (b < 0); add(n) } }
        val data = chunks.getValue("data").also { it.skip(4) }.readByteArray()
    }

    @Test
    fun theSoundIsTheSameInTheOtherBox() {
        val packets = listOf(packet(80, 1), packet(255, 2), packet(600, 3))
        val ogg = whole(0, head()) + whole(0, tags) + whole(2_500, *packets.toTypedArray())
        assertTrue(OggOpus.isOgg(ogg))
        val caf = Caf(assertNotNull(OggOpus.toCaf(ogg)))
        assertEquals(listOf<Any>(48_000, "opus", 0, 0, 960, 1, 0), caf.desc)
        assertEquals(3, caf.count)
        assertEquals(listOf(80, 255, 600), caf.numbers)
        assertEquals(312, caf.priming)
        assertEquals(2_500L - 312, caf.valid)
        assertEquals(3 * 960 - 2_500, caf.remainder)
        assertContentEquals(packets.reduce { a, b -> a + b }, caf.data)
    }

    @Test
    fun aPacketMayGoOnOnTheNextPage() {
        val long = packet(700, 4)
        val ogg = whole(0, head()) + whole(0, tags) +
            page(-1, listOf(255, 255), long.copyOf(510)) + page(960, listOf(190), long.copyOfRange(510, 700), continued = true)
        assertContentEquals(long, Caf(assertNotNull(OggOpus.toCaf(ogg))).data)
    }

    @Test
    fun aPacketWhoseEndIsMissingIsNotGluedToTheNext() {
        // The page that would have finished the first is not in the file.
        val ogg = whole(0, head()) + whole(0, tags) + page(-1, listOf(255), packet(255, 4)) + whole(960, packet(80, 1))
        assertContentEquals(packet(80, 1), Caf(assertNotNull(OggOpus.toCaf(ogg))).data)
    }

    @Test
    fun packetsOfDifferentLengthsAreEachSaidToBeSo() {
        // One frame of 20 ms, two of them, and three of 10 ms counted in the second byte.
        val three = packet(40, 3, first = (8 shl 3) or 3).also { it[1] = 3 }
        val ogg = whole(0, head()) + whole(0, tags) + whole(960 + 1_920 + 1_440, packet(50, 1), packet(60, 2, first = (9 shl 3) or 1), three)
        val caf = Caf(assertNotNull(OggOpus.toCaf(ogg)))
        assertEquals(0, caf.desc[4])
        assertEquals(listOf(50, 960, 60, 1_920, 40, 1_440), caf.numbers)
        assertEquals(0, caf.remainder)
    }

    @Test
    fun aRecordingThatWasCutOffPlaysAsFarAsItGoes() {
        val packets = listOf(packet(80, 1), packet(90, 2), packet(100, 3))
        val ogg = whole(0, head()) + whole(0, tags) + whole(2_880, *packets.toTypedArray())
        val caf = Caf(assertNotNull(OggOpus.toCaf(ogg.copyOf(ogg.size - 5))))
        assertContentEquals(packets[0] + packets[1], caf.data)
        assertEquals(2 * 960L - 312, caf.valid)
    }

    @Test
    fun anotherStreamInBetweenIsLeftOut() {
        val ogg = whole(0, head()) + whole(0, tags) + whole(99_999, packet(30, 9), stream = 8) + whole(960, packet(80, 1))
        val caf = Caf(assertNotNull(OggOpus.toCaf(ogg)))
        assertContentEquals(packet(80, 1), caf.data)
        assertEquals(960L - 312, caf.valid)
    }

    @Test
    fun whatIsNoRecordingIsRefused() {
        assertFalse(OggOpus.isOgg("ftypM4A ".encodeToByteArray() + ByteArray(40)))
        assertNull(OggOpus.toCaf(ByteArray(0)))
        assertNull(OggOpus.toCaf(whole(0, "OpusHead".encodeToByteArray())))
        assertNull(OggOpus.toCaf(whole(0, ByteArray(40)) + whole(0, tags) + whole(960, packet(80, 1))), "Vorbis, perhaps")
        assertNull(OggOpus.toCaf(whole(0, head()) + whole(0, tags)), "nothing in it")
        assertNull(OggOpus.toCaf(whole(0, head(channels = 6)) + whole(0, tags) + whole(960, packet(80, 1))))
    }
}
