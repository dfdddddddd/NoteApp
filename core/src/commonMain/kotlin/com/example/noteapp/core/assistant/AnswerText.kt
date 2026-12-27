package com.example.noteapp.core.assistant

/** An answer as it is shown: words, and formulas on lines of their own. */
sealed interface AnswerPart {
    data class Words(val text: String) : AnswerPart
    data class Formula(val latex: String) : AnswerPart
}

object AnswerText {
    /** A line with this alone stands before what is only shown when asked for. */
    private val HIDDEN = Regex("\\n[ \\t]*(-{3,}|\\*{3,})[ \\t]*(\\n|$)")
    private val HEADING = Regex("^#{1,6}\\s+")

    /** What can be seen at once, and what comes after the line that hides the rest, like the answers to questions. */
    fun split(answer: String): Pair<String, String?> {
        val at = HIDDEN.find(answer) ?: return answer to null
        return answer.take(at.range.first) to answer.substring(at.range.last + 1).trim()
    }

    /** Not everybody keeps to plain words: the marks of Markdown are taken out. */
    fun parts(answer: String): List<AnswerPart> {
        val text = answer.replace("\\[", "$$").replace("\\]", "$$")
        val pieces = text.split("$$")
        return pieces.flatMapIndexed { i, piece ->
            // The last one has no end yet while it is still being written.
            val isFormula = i % 2 == 1 && i < pieces.lastIndex
            when {
                piece.isBlank() -> emptyList()
                isFormula -> listOf(AnswerPart.Formula(piece.trim()))
                i % 2 == 1 -> emptyList()
                else -> listOf(AnswerPart.Words(plain(piece)))
            }
        }
    }

    /** To be copied or put into a note, formulas as they are written in LaTeX. */
    fun plainText(answer: String): String = parts(answer).joinToString("\n") { if (it is AnswerPart.Formula) it.latex else (it as AnswerPart.Words).text }

    private fun plain(text: String) = text.trim('\n', ' ').lines().joinToString("\n") { line ->
        line.replace(HEADING, "").replace("**", "").replace("\\(", "").replace("\\)", "").replace(Regex("^(\\s*)\\* "), "$1- ")
    }
}
