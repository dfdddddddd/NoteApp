package com.example.noteapp.core.math.graph

import com.example.noteapp.core.math.MathSigns

/**
 * An equation as it is typed on a keyboard - `y = a sin(2x)`, `sqrt(x)/2`, `x^10` - as the LaTeX
 * [com.example.noteapp.core.math.MathParser] reads. LaTeX that is typed comes through as it is.
 */
internal object TypedMaths {
    private val WORDS = MathSigns.GREEK + MathSigns.FUNCTIONS + setOf("sqrt", "abs")
    private val LONGEST_FIRST = WORDS.filter { it.length > 1 }.sortedByDescending { it.length }
    private val POWER = Regex("""\^\s*([-−–]?)\s*(\d+(?:[.,]\d+)?|[a-zA-Z](?![a-zA-Z]))""")
    private val RUN = Regex("""\\?[a-zA-Z]+""")

    fun latex(typed: String): String {
        val words = RUN.replace(typed) { run ->
            // After a backslash it is LaTeX already, and one letter is a letter.
            if (run.value[0] == '\\' || run.value.length == 1) run.value else split(run.value)
        }
        // In LaTeX the 0 of x^10 is no part of the exponent; to whoever types it, it is.
        val powers = POWER.replace(words) { "^{${it.groupValues[1]}${it.groupValues[2]}}" }
        return around(around(powers, "\\abs", "\\left|", "\\right|"), "\\sqrt", "\\sqrt{", "}")
    }

    /** `bcos` is b times a cosine. A word that is known as a whole is that word: `arcsin`. */
    private fun split(run: String): String {
        if (run in WORDS) return command(run)
        val end = LONGEST_FIRST.firstOrNull { run.endsWith(it) } ?: return run
        return run.dropLast(end.length).toList().joinToString(" ") + " " + command(end)
    }

    private fun command(word: String) = when (word) {
        "abs" -> "\\abs"
        "sqrt" -> "\\sqrt "
        in MathSigns.GREEK -> "\\$word "
        // The lexer knows these by themselves.
        else -> word
    }

    /** `abs(x)` as `|x|`, and `sqrt(x)` with the braces it has in LaTeX: [command] and round brackets become [open] and [close]. */
    private fun around(latex: String, command: String, open: String, close: String): String {
        var text = latex
        var from = 0
        while (true) {
            val at = text.indexOf(command, from)
            if (at < 0) return text
            val first = (at + command.length until text.length).firstOrNull { !text[it].isWhitespace() }
            var depth = 0
            val last = first?.takeIf { text[it] == '(' }?.let { start ->
                (start until text.length).firstOrNull { i -> if (text[i] == '(') depth++ else if (text[i] == ')') depth--; depth == 0 }
            }
            if (first != null && last != null) text = text.substring(0, at) + open + text.substring(first + 1, last) + close + text.substring(last + 1)
            from = at + 1
        }
    }
}
