package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.ReadSign

/**
 * What stands between two events in `P(...)`: a cup is drawn like a u, a cap like an n, and the line of a condition like a 1.
 * Between two capital letters in there none of those makes sense.
 */
internal object ChancesInContext {
    private val MEANT = buildMap {
        for (it in listOf("u", "U")) put(it, "\\cup")
        for (it in listOf("n", "\\eta", "\\Omega")) put(it, "\\cap")
        for (it in listOf("1", "l", "I", "/", "\\int")) put(it, "|")
    }
    private val MARKS = setOf("'", "}")
    private val LINES = setOf("\\overline", "\\bar")

    fun read(line: List<ReadToken>): List<ReadToken> {
        val out = line.toMutableList()
        for (i in line.indices) {
            if (line[i].text != "P" && line[i].text != "p" || line.getOrNull(i + 1)?.text != "(") continue
            val end = (i + 2 until line.size).firstOrNull { line[it].text == ")" } ?: continue
            var changed = false
            for (k in i + 3 until end - 1) {
                val meant = MEANT[line[k].text] ?: continue
                val (before, after) = line[k - 1].text to line[k + 1].text
                if (!isEvent(before) && before !in MARKS || !isEvent(after) && after !in LINES) continue
                out[k] = instead(line[k], meant)
                changed = true
            }
            if (changed && line[i].text == "p") out[i] = instead(line[i], "P")
        }
        return out
    }

    private fun isEvent(text: String) = text.length == 1 && text[0] in 'A'..'Z'

    private fun instead(token: ReadToken, by: String) = ReadToken(by, ReadSign(token.sign.sure, listOf(token.text) + (token.sign.alternatives - by), token.sign.strokeIds))
}
