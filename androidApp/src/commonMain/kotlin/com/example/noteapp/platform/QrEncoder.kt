package com.example.noteapp.platform

import kotlin.math.abs

/**
 * A QR code (ISO/IEC 18004) where the system has no way to make one that can be relied on: bytes only, correction level M,
 * up to version 20, which is 666 bytes and far more than an invitation. Null when [text] is longer.
 */
internal fun qrSquaresOf(text: String): QrSquares? {
    val bytes = text.encodeToByteArray()
    val version = (1..ECC_PER_BLOCK.size).firstOrNull { 4 + countBits(it) + bytes.size * 8 <= dataWords(it) * 8 } ?: return null
    val words = withCorrection(version, dataOf(version, bytes))
    // The one that is easiest to read, by the penalties of the standard.
    val best = (0 until 8).map { mask -> QrDrawing(version).apply { fill(words, mask) } }.minBy { it.penalty() }
    return QrSquares(best.size) { x, y -> x in 0 until best.size && y in 0 until best.size && best.dark[y][x] }
}

// By version, for correction level M.
private val ECC_PER_BLOCK = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26)
private val BLOCKS = intArrayOf(1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16)

private fun countBits(version: Int) = if (version < 10) 8 else 16

/** All squares that are not part of a pattern, in whole bytes. */
private fun allWords(version: Int): Int {
    var squares = (16 * version + 128) * version + 64
    if (version >= 2) {
        val marks = version / 7 + 2
        squares -= (25 * marks - 10) * marks - 55
        if (version >= 7) squares -= 36
    }
    return squares / 8
}

private fun dataWords(version: Int) = allWords(version) - ECC_PER_BLOCK[version - 1] * BLOCKS[version - 1]

private fun dataOf(version: Int, bytes: ByteArray): IntArray {
    val words = IntArray(dataWords(version))
    var at = 0
    fun put(value: Int, bits: Int) {
        for (bit in bits - 1 downTo 0) { words[at / 8] = words[at / 8] or ((value shr bit and 1) shl (7 - at % 8)); at++ }
    }
    put(4, 4)
    put(bytes.size, countBits(version))
    bytes.forEach { put(it.toInt() and 0xFF, 8) }
    // Up to four zeros end it, then the rest of the byte, then two fillers in turn.
    val used = (minOf(at + 4, words.size * 8) + 7) / 8
    for (i in used until words.size) words[i] = if ((i - used) % 2 == 0) 0xEC else 0x11
    return words
}

private fun times(a: Int, b: Int): Int {
    var product = 0
    for (bit in 7 downTo 0) {
        product = (product shl 1) xor ((product ushr 7) * 0x11D)
        product = product xor ((b ushr bit and 1) * a)
    }
    return product
}

/** Reed-Solomon: each block gets its own correction, and the blocks are then mixed, so that a stain hurts each a little. */
private fun withCorrection(version: Int, data: IntArray): IntArray {
    val eccLength = ECC_PER_BLOCK[version - 1]; val count = BLOCKS[version - 1]
    val divisor = IntArray(eccLength).also { it[eccLength - 1] = 1 }
    var root = 1
    repeat(eccLength) {
        for (j in divisor.indices) divisor[j] = times(divisor[j], root) xor (if (j + 1 < eccLength) divisor[j + 1] else 0)
        root = times(root, 2)
    }
    val short = data.size / count; val long = data.size % count
    var from = 0
    val blocks = List(count) { i ->
        val length = short + if (i >= count - long) 1 else 0
        data.copyOfRange(from, from + length).also { from += length }
    }
    val corrections = blocks.map { block ->
        val rest = IntArray(eccLength)
        for (word in block) {
            val factor = word xor rest[0]
            rest.copyInto(rest, 0, 1)
            rest[eccLength - 1] = 0
            for (i in rest.indices) rest[i] = rest[i] xor times(divisor[i], factor)
        }
        rest
    }
    val mixed = ArrayList<Int>(allWords(version))
    for (i in 0..short) blocks.forEach { if (i < it.size) mixed += it[i] }
    for (i in 0 until eccLength) corrections.forEach { mixed += it[i] }
    return mixed.toIntArray()
}

private class QrDrawing(private val version: Int) {
    val size = version * 4 + 17
    val dark = Array(size) { BooleanArray(size) }
    private val taken = Array(size) { BooleanArray(size) }

    private fun set(x: Int, y: Int, isDark: Boolean) { dark[y][x] = isDark; taken[y][x] = true }

    fun fill(words: IntArray, mask: Int) {
        for (i in 0 until size) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) for (dy in -4..4) for (dx in -4..4) {
            val x = cx + dx; val y = cy + dy
            if (x in 0 until size && y in 0 until size) set(x, y, maxOf(abs(dx), abs(dy)).let { it != 2 && it != 4 })
        }
        val marks = markPlaces()
        for (i in marks.indices) for (j in marks.indices) {
            val last = marks.lastIndex
            if ((i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)) continue
            for (dy in -2..2) for (dx in -2..2) set(marks[i] + dx, marks[j] + dy, maxOf(abs(dx), abs(dy)) != 1)
        }
        drawFormat(mask)
        drawVersion()
        drawWords(words, mask)
    }

    private fun markPlaces(): List<Int> {
        if (version == 1) return emptyList()
        val count = version / 7 + 2
        val step = (version * 8 + count * 3 + 5) / (count * 4 - 4) * 2
        return listOf(6) + (0 until count - 1).map { size - 7 - it * step }.reversed()
    }

    /** Level M is 00, so only the mask is said, with its own correction. */
    private fun drawFormat(mask: Int) {
        var rest = mask
        repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
        val bits = (mask shl 10 or rest) xor 0x5412
        fun bit(i: Int) = bits ushr i and 1 == 1
        for (i in 0..5) set(8, i, bit(i))
        set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
        for (i in 9..14) set(14 - i, 8, bit(i))
        for (i in 0..7) set(size - 1 - i, 8, bit(i))
        for (i in 8..14) set(8, size - 15 + i, bit(i))
        set(8, size - 8, true)
    }

    private fun drawVersion() {
        if (version < 7) return
        var rest = version
        repeat(12) { rest = (rest shl 1) xor ((rest ushr 11) * 0x1F25) }
        val bits = version shl 12 or rest
        for (i in 0 until 18) {
            val isDark = bits ushr i and 1 == 1
            set(size - 11 + i % 3, i / 3, isDark); set(i / 3, size - 11 + i % 3, isDark)
        }
    }

    /** In pairs of columns from the right, up and down in turn, past the column of the timing pattern. */
    private fun drawWords(words: IntArray, mask: Int) {
        var at = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (x in right downTo right - 1) {
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (taken[y][x]) continue
                val bit = at < words.size * 8 && words[at / 8] ushr (7 - at % 8) and 1 == 1
                at++
                dark[y][x] = bit != isTurned(mask, x, y)
            }
            right -= 2
        }
    }

    private fun isTurned(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2
        1 -> y % 2
        2 -> x % 3
        3 -> (x + y) % 3
        4 -> (x / 3 + y / 2) % 2
        5 -> x * y % 2 + x * y % 3
        6 -> (x * y % 2 + x * y % 3) % 2
        else -> ((x + y) % 2 + x * y % 3) % 2
    } == 0

    fun penalty(): Int {
        var sum = 0
        for (sideways in listOf(true, false)) for (line in 0 until size) {
            fun at(i: Int) = if (sideways) dark[line][i] else dark[i][line]
            var run = 0
            for (i in 0 until size) {
                run = if (i > 0 && at(i) == at(i - 1)) run + 1 else 1
                if (run == 5) sum += 3 else if (run > 5) sum++
            }
            // What looks like the middle of a corner, with an empty place on one side.
            for (i in 0..size - 7) if (CORNER.indices.all { at(i + it) == CORNER[it] }) {
                if ((i - 4 until i).all { it < 0 || !at(it) } || (i + 7 until i + 11).all { it >= size || !at(it) }) sum += 40
            }
        }
        for (y in 0 until size - 1) for (x in 0 until size - 1) {
            val one = dark[y][x]
            if (one == dark[y][x + 1] && one == dark[y + 1][x] && one == dark[y + 1][x + 1]) sum += 3
        }
        val share = dark.sumOf { row -> row.count { it } } * 100 / (size * size)
        return sum + abs(share - 50) / 5 * 10
    }

    private companion object {
        val CORNER = booleanArrayOf(true, false, true, true, true, false, true)
    }
}
