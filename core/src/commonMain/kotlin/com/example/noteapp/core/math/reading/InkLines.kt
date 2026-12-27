package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.max

internal val InkStroke.box: Box get() = Box(x.min(), y.min(), x.max(), y.max())

/** How large the writing is, a capital being 0.7 of it, before anything is known of what it says. */
internal fun sizeOfWriting(strokes: List<InkStroke>): Float {
    val boxes = strokes.map { it.box }
    // The bars of fractions and equals signs are as long as they like.
    val telling = boxes.filter { it.height > it.width * 0.25f }.ifEmpty { boxes }
    val sizes = telling.map { max(it.height, it.width * 0.5f) }.sorted()
    // The middle one, a stroke counting by its size: there may be more dots, tips of arrows and exponents than letters.
    var left = sizes.sum() / 2
    val middle = sizes.firstOrNull { left -= it; left <= 0 } ?: sizes.last()
    return max(middle / SignShape.CAPITAL, 0.01f)
}

/**
 * Cuts ink into its lines, by place and by the order it was written in. People write the next line of
 * working when the one before is done, so what goes below that is a new line, unless it is under a
 * fraction bar, beside a tall bracket, or the pen went back up afterwards.
 */
internal object InkLines {
    fun split(ink: List<InkStroke>): List<List<InkStroke>> {
        val strokes = ink.filter { it.x.isNotEmpty() }
        if (strokes.isEmpty()) return emptyList()
        val size = sizeOfWriting(strokes)
        val lines = ArrayList<MutableList<Int>>()
        val boxes = strokes.map { it.box }
        fun boxOf(line: List<Int>) = line.map(boxes::get).together()

        for (i in strokes.indices) {
            val box = boxes[i]
            val byPlace = lines.lastOrNull { line ->
                val whole = boxOf(line)
                // Someone who goes on to the right is still writing the same line, even an exponent high up.
                val goesOn = box.left > whole.right - size * 0.2f && box.left < whole.right + size
                if (goesOn) box.y > whole.top - size && box.y < whole.bottom + size * 0.5f
                else box.y > whole.top - size * 0.45f && box.y < whole.bottom + size * 0.12f
            }
            val home = byPlace ?: lines.lastOrNull { line -> line.any { isOverIn(line.map(boxes::get), boxes[it], box, size) } }
            if (home != null) home += i else lines += arrayListOf(i)
        }
        // What was begun as a line and is part of another: under a sum, above a bar drawn later.
        var i = 0
        while (i < lines.size) {
            val whole = boxOf(lines[i])
            val other = lines.indices.firstOrNull { o ->
                if (o == i) return@firstOrNull false
                val there = boxOf(lines[o])
                val shared = minOf(whole.bottom, there.bottom) - maxOf(whole.top, there.top)
                val goesBack = lines[o].first() < lines[i].first() && lines[o].last() > lines[i].last() && whole.top - there.bottom < size * 0.4f
                shared > minOf(whole.height, there.height) * 0.6f || goesBack ||
                    lines[o].any { isBarOver(boxes[it], whole, size) || isBarUnder(boxes[it], whole, size) } ||
                    // The bar was drawn last, and went to what is below it.
                    lines[i].any { bar ->
                        boxes[bar].y < whole.top + size * 0.15f && lines[i].any { boxes[it].height > size * 0.3f && isBarOver(boxes[bar], boxes[it], size) } &&
                            lines[o].any { isBarUnder(boxes[bar], boxes[it], size) }
                    }
            }
            if (other == null) i++ else { lines[other] += lines[i]; lines[other].sort(); lines.removeAt(i); i = 0 }
        }
        return lines.sortedBy { boxOf(it).y }.map { line -> line.map(strokes::get) }
    }

    private fun isBar(box: Box, size: Float) = box.width > size * 0.45f && box.height < box.width * 0.25f

    private fun isBarOver(bar: Box, box: Box, size: Float, reach: Float = size * 0.45f) =
        isBar(bar, size) && box.x in bar.left - size * 0.1f..bar.right + size * 0.1f && box.width < bar.width * 1.3f && box.y > bar.y && box.top - bar.bottom < reach

    /** Below a long bar there may be a fraction again, and what is beside that one stands further down. */
    private fun isOverIn(line: List<Box>, bar: Box, box: Box, size: Float) =
        isBarOver(bar, box, size) || bar.width > size * 1.2f && isBarOver(bar, box, size, size) && line.none { it.top > bar.bottom && it.bottom < box.top }

    private fun isBarUnder(bar: Box, box: Box, size: Float) =
        isBar(bar, size) && box.x in bar.left - size * 0.1f..bar.right + size * 0.1f && box.width < bar.width * 1.3f && box.y < bar.y && bar.top - box.bottom < size * 0.45f
}
