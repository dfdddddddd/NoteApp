package com.example.noteapp.core.common

/**
 * CRC-32 (IEEE 802.3, reflected, polynomial 0xEDB88320) - the checksum ZIP uses.
 *
 * Implemented here rather than taken from a platform API for two reasons: the journal and the
 * .inknote writer both need it on every target including Kotlin/Native, and keeping it in
 * `commonMain` means a journal written on Android is byte-identically verifiable on iOS.
 */
object Crc32 {
    private const val POLYNOMIAL = 0xEDB88320.toInt()

    private val TABLE: IntArray = IntArray(256) { index ->
        var c = index
        repeat(8) {
            c = if (c and 1 != 0) POLYNOMIAL xor (c ushr 1) else c ushr 1
        }
        c
    }

    fun compute(
        bytes: ByteArray,
        offset: Int = 0,
        length: Int = bytes.size - offset,
    ): Int = update(0, bytes, offset, length)

    /**
     * Incremental form, so a large payload can be checksummed without being held in one array.
     * Pass 0 as [crc] to start; the returned value is the finished checksum.
     */
    fun update(crc: Int, bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Int {
        require(offset >= 0 && length >= 0 && offset + length <= bytes.size) {
            "range $offset..${offset + length} outside array of ${bytes.size}"
        }
        var c = crc.inv()
        for (i in offset until offset + length) {
            c = TABLE[(c xor bytes[i].toInt()) and 0xFF] xor (c ushr 8)
        }
        return c.inv()
    }
}
