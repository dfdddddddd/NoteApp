package com.example.noteapp.core.common

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VarintTest {

    @Test
    fun unsignedRoundTrip() {
        val values = listOf(0L, 1L, 127L, 128L, 300L, 16_383L, 16_384L, Long.MAX_VALUE)
        for (value in values) {
            val encoded = buildBytes { writeVarULong(value) }
            assertEquals(value, encoded.readBytes { readVarULong() }, "failed for $value")
        }
    }

    @Test
    fun signedRoundTripViaZigZag() {
        val values = listOf(0L, -1L, 1L, -64L, 63L, -1000L, 1000L, Long.MIN_VALUE, Long.MAX_VALUE)
        for (value in values) {
            val encoded = buildBytes { writeVarLong(value) }
            assertEquals(value, encoded.readBytes { readVarLong() }, "failed for $value")
        }
    }

    @Test
    fun zigZagKeepsSmallMagnitudesSmall() {
        // The property the stroke codec relies on: a delta of -1 must cost one byte, not ten.
        assertEquals(1, buildBytes { writeVarLong(-1L) }.size)
        assertEquals(1, buildBytes { writeVarLong(1L) }.size)
        assertEquals(1, buildBytes { writeVarLong(-63L) }.size)
    }

    @Test
    fun fuzzRoundTrip() {
        val random = Random(1234)
        repeat(5_000) {
            val value = random.nextLong()
            assertEquals(value, buildBytes { writeVarLong(value) }.readBytes { readVarLong() })
        }
    }

    @Test
    fun rejectsOverlongVarint() {
        val overlong = ByteArray(12) { 0xFF.toByte() }
        assertFailsWith<MalformedVarintException> { overlong.readBytes { readVarULong() } }
    }
}

class Crc32Test {

    @Test
    fun matchesKnownValues() {
        // Standard CRC-32 check values.
        assertEquals(0, Crc32.compute(ByteArray(0)))
        assertEquals(0xCBF43926.toInt(), Crc32.compute("123456789".encodeToByteArray()))
        assertEquals(0xE8B7BE43.toInt(), Crc32.compute("a".encodeToByteArray()))
    }

    @Test
    fun detectsSingleBitFlips() {
        val random = Random(7)
        repeat(500) {
            val data = ByteArray(64) { random.nextInt(256).toByte() }
            val original = Crc32.compute(data)
            val index = random.nextInt(data.size)
            val corrupted = data.copyOf()
            corrupted[index] = (corrupted[index].toInt() xor (1 shl random.nextInt(8))).toByte()
            assertTrue(
                original != Crc32.compute(corrupted),
                "a single bit flip went undetected",
            )
        }
    }

    @Test
    fun incrementalMatchesWholeBuffer() {
        val data = ByteArray(300) { (it * 7).toByte() }
        val whole = Crc32.compute(data)
        var running = 0
        running = Crc32.update(running, data, 0, 100)
        // Incremental updates must chain to the same result as a single pass.
        val chained = Crc32.update(Crc32.update(0, data, 0, 100), data, 100, 200)
        assertTrue(running != 0)
        assertEquals(whole, chained)
    }
}

class Base62Test {

    @Test
    fun alphabetIsStrictlyAscending() {
        for (i in 1 until Base62.DIGITS.length) {
            assertTrue(
                Base62.DIGITS[i - 1] < Base62.DIGITS[i],
                "alphabet is not ascending at index $i; every ordering invariant depends on this",
            )
        }
    }

    @Test
    fun encodeDecodeRoundTrip() {
        val values = listOf(0L, 1L, 61L, 62L, 3843L, 123_456_789L, Long.MAX_VALUE)
        for (value in values) {
            assertEquals(value, Base62.decode(Base62.encode(value)), "failed for $value")
        }
    }

    @Test
    fun randomIdsHaveTheRequestedLength() {
        repeat(50) {
            assertEquals(16, Base62.random(16, Random(it)).length)
        }
    }
}
