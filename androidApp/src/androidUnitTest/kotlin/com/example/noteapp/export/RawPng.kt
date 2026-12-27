package com.example.noteapp.export

import java.io.File
import java.util.zip.Inflater

/**
 * Reads the pixels of an 8-bit RGBA PNG exactly as stored.
 *
 * Android's decoder premultiplies, which throws away the colour of a fully transparent pixel - the
 * one thing a test of "what does a viewer that ignores transparency see" needs. The JVM's own image
 * reader is not on the Android test classpath, so this reads the file directly: chunks, inflate,
 * and the five scanline filters.
 */
class RawPng(file: File) {
    val width: Int
    val height: Int
    private val pixels: IntArray

    init {
        val bytes = file.readBytes()
        require(bytes.copyOf(8).contentEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))) { "not a PNG" }
        var at = 8
        var w = 0
        var h = 0
        val data = java.io.ByteArrayOutputStream()
        while (at < bytes.size) {
            val length = int(bytes, at)
            val type = String(bytes, at + 4, 4, Charsets.US_ASCII)
            val body = at + 8
            when (type) {
                "IHDR" -> {
                    w = int(bytes, body)
                    h = int(bytes, body + 4)
                    require(bytes[body + 8].toInt() == 8 && bytes[body + 9].toInt() == 6) {
                        "expected 8-bit RGBA, got depth ${bytes[body + 8]} colour type ${bytes[body + 9]}"
                    }
                }
                "IDAT" -> data.write(bytes, body, length)
            }
            at = body + length + 4
        }
        width = w
        height = h
        val raw = ByteArray((w * 4 + 1) * h)
        Inflater().apply { setInput(data.toByteArray()); inflate(raw); end() }
        val stride = w * 4
        val image = ByteArray(stride * h)
        for (y in 0 until h) {
            val filter = raw[y * (stride + 1)].toInt()
            for (i in 0 until stride) {
                val x = raw[y * (stride + 1) + 1 + i].toInt() and 0xFF
                val left = if (i >= 4) image[y * stride + i - 4].toInt() and 0xFF else 0
                val up = if (y > 0) image[(y - 1) * stride + i].toInt() and 0xFF else 0
                val upLeft = if (y > 0 && i >= 4) image[(y - 1) * stride + i - 4].toInt() and 0xFF else 0
                image[y * stride + i] = when (filter) {
                    0 -> x
                    1 -> x + left
                    2 -> x + up
                    3 -> x + (left + up) / 2
                    4 -> x + paeth(left, up, upLeft)
                    else -> error("bad filter $filter")
                }.toByte()
            }
        }
        pixels = IntArray(w * h) { n ->
            val o = n * 4
            ((image[o + 3].toInt() and 0xFF) shl 24) or ((image[o].toInt() and 0xFF) shl 16) or
                ((image[o + 1].toInt() and 0xFF) shl 8) or (image[o + 2].toInt() and 0xFF)
        }
    }

    /** ARGB, straight (not premultiplied). */
    fun pixel(x: Int, y: Int): Int = pixels[y * width + x]

    private fun int(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun paeth(a: Int, b: Int, c: Int): Int {
        val p = a + b - c
        val pa = kotlin.math.abs(p - a)
        val pb = kotlin.math.abs(p - b)
        val pc = kotlin.math.abs(p - c)
        return if (pa <= pb && pa <= pc) a else if (pb <= pc) b else c
    }
}
