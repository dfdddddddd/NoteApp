package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.ReadSign
import com.example.noteapp.core.math.check.QuantityMeaning

/**
 * `m = 5 k9` is five kilograms. Some signs look like the letter of a unit, and where that makes a measured number of a line that was
 * none, it is what was meant. Only what the network thought possible itself is ever put there.
 */
internal object UnitsInContext {
    private val LIKE = mapOf("5" to listOf("s"), "9" to listOf("g"), "v" to listOf("V"), "u" to listOf("U"), "\\partial" to listOf("J"), "p" to listOf("P"), "P" to listOf("p"), "w" to listOf("W"), "S" to listOf("s"), "K" to listOf("k"), "k" to listOf("K"), "M" to listOf("m"))
    private const val MOST = 5

    fun read(line: List<ReadToken>): List<ReadToken> {
        // Something is measured only where a number stands before a letter.
        if (line.none { it.text == "=" } || line.none { it.text.singleOrNull()?.isDigit() == true } || isMeasured(line)) return line
        val doubtful = line.indices.filter { i -> wanted(line, i) != null }.take(MOST)
        if (doubtful.isEmpty()) return line
        return (1 until (1 shl doubtful.size)).sortedBy { it.countOneBits() }.firstNotNullOfOrNull { some ->
            val changed = line.toMutableList()
            for ((k, i) in doubtful.withIndex()) if (some shr k and 1 == 1) {
                val token = line[i]
                val now = wanted(line, i)!!
                changed[i] = ReadToken(now, ReadSign(token.sign.sure, listOf(token.text) + (token.sign.alternatives - now), token.sign.strokeIds))
            }
            changed.takeIf(::isMeasured)
        } ?: line
    }

    /** What the sign at [i] may be instead. A 5 behind a digit may as well be one more. */
    private fun wanted(line: List<ReadToken>, i: Int): String? {
        val token = line[i]
        val before = line.getOrNull(i - 1)?.text
        if (token.text.singleOrNull()?.isDigit() == true && before != null && (before == "." || before.singleOrNull()?.isDigit() == true)) return null
        return LIKE[token.text]?.firstOrNull { it in token.sign.alternatives }
    }

    private fun isMeasured(line: List<ReadToken>): Boolean = MathParser().parse(line.joinToString(" ") { it.text }).orNull()?.let { QuantityMeaning.isAbout(listOf(it)) } == true
}
