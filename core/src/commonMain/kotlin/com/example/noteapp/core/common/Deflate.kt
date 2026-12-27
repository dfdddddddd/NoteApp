package com.example.noteapp.core.common

/**
 * Raw DEFLATE (RFC 1951, no zlib wrapper) - the one compression method ZIP mandates.
 *
 * Injected rather than implemented here. Android and the JVM get a `java.util.zip` backed
 * implementation; a target without one still produces and reads perfectly valid .inknote files,
 * because the writer falls back to STORED entries and the reader only needs to inflate when it
 * meets a deflated entry written elsewhere. That keeps the format portable to platforms we have
 * not built yet (milestones 11-12) without a hard dependency.
 */
interface Deflate {
    /** Returns null when this platform cannot deflate; the caller then stores uncompressed. */
    fun deflate(data: ByteArray): ByteArray?

    /**
     * Inflates [data] which is known to expand to exactly [uncompressedSize] bytes.
     * Throws [UnsupportedCompressionException] when this platform cannot inflate.
     */
    fun inflate(data: ByteArray, uncompressedSize: Int): ByteArray
}

class UnsupportedCompressionException(message: String) : RuntimeException(message)

/** Always stores. Valid, portable, just larger. */
object StoredOnlyDeflate : Deflate {
    override fun deflate(data: ByteArray): ByteArray? = null

    override fun inflate(data: ByteArray, uncompressedSize: Int): ByteArray =
        throw UnsupportedCompressionException(
            "this build cannot inflate DEFLATE entries; the archive was written by another tool",
        )
}
