package com.example.noteapp.core.common

import kotlin.random.Random

/**
 * Base62 in strict ASCII-ascending digit order: `0-9`, then `A-Z`, then `a-z`.
 *
 * The ordering matters. Fractional index keys (see
 * [com.example.noteapp.core.oplog.FractionalIndex]) and object ids are compared as plain
 * strings, so the digit alphabet must sort identically to the byte values of its characters.
 */
object Base62 {
    const val DIGITS: String = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    const val RADIX: Int = 62

    init {
        // Cheap guard: the alphabet must be strictly ascending, or every ordering invariant
        // in the document model silently breaks.
        require(DIGITS.length == RADIX) { "alphabet must hold $RADIX digits" }
    }

    fun digitAt(index: Int): Char = DIGITS[index]

    fun indexOf(digit: Char): Int {
        val i = DIGITS.indexOf(digit)
        require(i >= 0) { "'$digit' is not a base62 digit" }
        return i
    }

    /** Fixed-length random string, used for object/note/folder ids. */
    fun random(length: Int, random: Random = Random.Default): String {
        require(length > 0)
        val chars = CharArray(length) { DIGITS[random.nextInt(RADIX)] }
        return chars.concatToString()
    }

    /** Encodes a non-negative value, most significant digit first, no padding. */
    fun encode(value: Long): String {
        require(value >= 0) { "base62 encodes non-negative values only" }
        if (value == 0L) return "0"
        val out = StringBuilder()
        var v = value
        while (v > 0) {
            out.append(DIGITS[(v % RADIX).toInt()])
            v /= RADIX
        }
        return out.reverse().toString()
    }

    fun decode(text: String): Long {
        require(text.isNotEmpty()) { "empty base62 string" }
        var acc = 0L
        for (c in text) acc = acc * RADIX + indexOf(c)
        return acc
    }
}
