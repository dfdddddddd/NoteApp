package com.example.noteapp.core.assistant

import com.example.noteapp.core.math.MathLexer
import com.example.noteapp.core.math.MathParse
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.ReadSign

/** Handwritten maths read by a language model. It sees more than the app does, and does not say where it saw what. */
object MathsByAssistant {
    fun question(png: ByteArray) = AssistantQuestion(
        "You read handwritten maths from a picture and write down exactly what is there as LaTeX. You never solve it, go on with it or put a mistake right: the person wants their own mistakes found.",
        "Write what is in the picture as LaTeX, each line of writing on a line of its own. No words, no dollar signs, no \\begin, no explanation. Leave out what is crossed out. If there is no maths in it, answer only NONE.",
        png,
    )

    /**
     * What was answered, with the strokes each sign most likely was read from: those the app itself read the same sign from,
     * and between two of these, those of what it read there instead. Null when there is no maths in the answer.
     */
    fun reading(answer: String, own: MathReading?): MathReading? {
        val lines = answer.lines().map { line -> line.trim().trim('$', '`').removeSuffix("\\\\").trim() }.filter { it.isNotEmpty() && it != "latex" }
        if (lines.isEmpty() || lines.singleOrNull() == "NONE") return null
        val latex = lines.joinToString(" \\\\ ")
        val tokens = MathLexer.tokens(latex)
        if (tokens.isEmpty() || MathParser().parseLines(latex).none { it is MathParse.Good }) return null
        if (own == null || own.signs.isEmpty()) return MathReading(latex)
        return MathReading(latex, aligned(tokens.map { it.text }, own))
    }

    /** [reading] with the sign that was read from these strokes put right. The strokes of several signs are not known apart: the first is meant. */
    fun corrected(reading: MathReading, strokeIds: List<String>, sign: String): MathReading {
        val at = reading.signs.indexOfFirst { it.strokeIds == strokeIds }
        if (at < 0) return reading
        val texts = reading.tokens.mapIndexed { i, token -> if (i == at) sign else token.text }
        val latex = texts.joinToString(" ")
        // A sign that is written as several would move all that follow it.
        if (MathLexer.tokens(latex).size != texts.size) return reading
        return MathReading(latex, reading.signs)
    }

    private fun aligned(theirs: List<String>, own: MathReading): List<ReadSign> {
        val ours = own.tokens.map { it.text }
        // The longest run of signs that both read, in order.
        val longest = Array(theirs.size + 1) { IntArray(ours.size + 1) }
        for (i in theirs.indices.reversed()) for (k in ours.indices.reversed()) {
            longest[i][k] = if (theirs[i] == ours[k]) longest[i + 1][k + 1] + 1 else maxOf(longest[i + 1][k], longest[i][k + 1])
        }
        val signs = ArrayList<ReadSign>()
        var (i, k) = 0 to 0
        while (i < theirs.size) {
            if (k < ours.size && theirs[i] == ours[k]) { signs += ReadSign(1f, own.signs[k].alternatives, own.signs[k].strokeIds); i++; k++; continue }
            val (fromI, fromK) = i to k
            while ((i < theirs.size || k < ours.size) && !(i < theirs.size && k < ours.size && theirs[i] == ours[k])) {
                if (i < theirs.size && (k == ours.size || longest[i + 1][k] >= longest[i][k + 1])) i++ else k++
            }
            val strokes = (fromK until k).flatMap { own.signs[it].strokeIds }.distinct()
            for (at in fromI until i) signs += ReadSign(1f, emptyList(), if (theirs[at] in ONLY_LAYOUT) emptyList() else strokes)
        }
        return signs
    }

    /** They hold others together and are not written. */
    private val ONLY_LAYOUT = setOf("{", "}", "^", "_", "\\\\", "&", "\\left", "\\right")
}
