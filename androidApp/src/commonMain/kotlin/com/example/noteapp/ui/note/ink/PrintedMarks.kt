package com.example.noteapp.ui.note.ink

import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.readRow
import com.example.noteapp.graphics.widthPx
import kotlin.math.abs

/** The brightness of a pixel, 0 to 255; one that is see-through is as bright as paper. */
private fun brightness(pixel: Int): Int {
    val value = ((pixel shr 16 and 0xFF) * 77 + (pixel shr 8 and 0xFF) * 150 + (pixel and 0xFF) * 29) shr 8
    val alpha = pixel ushr 24
    return (value * alpha + 255 * (255 - alpha)) / 255
}

/** Whether a picture is light, as paper is, or dark; null for one that is mostly see-through. From a few rows of it. */
internal fun Bitmap.isLight(): Boolean? {
    val row = IntArray(widthPx)
    var sum = 0L
    var seen = 0
    var all = 0
    for (i in 0 until LOOKED_AT) {
        readRow(heightPx * (2 * i + 1) / (2 * LOOKED_AT), row)
        for (x in 0 until widthPx step maxOf(1, widthPx / LOOKED_AT)) {
            all++
            if (row[x] ushr 24 < 128) continue
            seen++
            sum += brightness(row[x])
        }
    }
    return if (seen * 2 < all) null else sum / seen >= HALF
}

private const val LOOKED_AT = 24
private const val HALF = 128

/**
 * Where there is something on the paper in a picture or a PDF page: letters, lines, drawings. One bit for a pixel, of a
 * picture made small enough to keep a few of them.
 *
 * What is paper is decided for each little square by itself, so that a shadow across a photographed page, a coloured box
 * and white letters on black are all read as what they are.
 */
internal class PrintedMarks private constructor(private val width: Int, private val height: Int) {
    private val bits = LongArray((width * height + 63) / 64)

    /** Whether there is ink at [x], [y], which go from 0 to 1 across the picture and down it. */
    fun isMarked(x: Float, y: Float): Boolean {
        if (x < 0f || y < 0f || x >= 1f || y >= 1f) return false
        val at = (y * height).toInt() * width + (x * width).toInt()
        return bits[at shr 6] ushr (at and 63) and 1L != 0L
    }

    companion object {
        /** The longer side, in pixels: a letter of 8 points on a sheet of A4 is 15 high. */
        private const val EDGE = 1600
        private const val SQUARE = 32
        private const val SHADES = 16

        /** How much lighter or darker than the paper something has to be. */
        private const val CONTRAST = 48

        fun of(bitmap: Bitmap): PrintedMarks {
            val every = (maxOf(bitmap.widthPx, bitmap.heightPx) + EDGE - 1) / EDGE
            val marks = PrintedMarks(maxOf(1, bitmap.widthPx / every), maxOf(1, bitmap.heightPx / every))
            val width = marks.width
            val row = IntArray(bitmap.widthPx)
            val band = Array(SQUARE) { IntArray(width) }
            val counts = IntArray(SHADES)
            val sums = IntArray(SHADES)
            for (top in 0 until marks.height step SQUARE) {
                val rows = minOf(SQUARE, marks.height - top)
                for (y in 0 until rows) {
                    bitmap.readRow((top + y) * every, row)
                    for (x in 0 until width) band[y][x] = brightness(row[x * every])
                }
                for (left in 0 until width step SQUARE) {
                    val right = minOf(left + SQUARE, width)
                    counts.fill(0)
                    sums.fill(0)
                    for (y in 0 until rows) for (x in left until right) {
                        val value = band[y][x]
                        counts[value * SHADES / 256]++
                        sums[value * SHADES / 256] += value
                    }
                    // The shade there is most of.
                    val most = counts.indices.maxBy { counts[it] }
                    val paper = sums[most] / counts[most]
                    for (y in 0 until rows) for (x in left until right) if (abs(band[y][x] - paper) > CONTRAST) {
                        val at = (top + y) * width + x
                        marks.bits[at shr 6] = marks.bits[at shr 6] or (1L shl (at and 63))
                    }
                }
            }
            return marks
        }
    }
}
