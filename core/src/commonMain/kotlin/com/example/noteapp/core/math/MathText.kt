package com.example.noteapp.core.math

import com.example.noteapp.core.math.MathExpr.Product.Times
import com.example.noteapp.core.search.SearchText

/**
 * Maths on one line, the way people type it: `(x+1)/2 = sqrt(3)`, `x^2`. For the clipboard, and for finding an equation by what
 * somebody types into a search. [MathPrinter] is the exact one; this one is for reading.
 */
object MathText {
    fun of(expr: MathExpr): String = expr.write()

    /** As it is on a keyboard, where there is a key for it. */
    private fun shown(sign: String) = when (sign) { "-" -> "-"; "*" -> "*"; "\\lim" -> "lim"; "\\iint" -> "∬"; "\\iiint" -> "∭"; "\\bigcup" -> "⋃"; "\\bigcap" -> "⋂"; else -> MathLayout.shown(sign) }

    private const val LOOSE = 0
    private const val SUM = 1
    private const val PRODUCT = 2
    private const val POWER = 3
    private const val ATOM = 4

    private fun MathExpr.level(): Int = when (this) {
        is MathExpr.Listing, is MathExpr.Relation -> LOOSE
        is MathExpr.Sum -> SUM
        is MathExpr.Product, is MathExpr.Fraction, is MathExpr.Large, is MathExpr.Integral -> PRODUCT
        is MathExpr.FunctionCall -> if (argument == null || argument is MathExpr.Group) POWER else PRODUCT
        is MathExpr.Power, is MathExpr.Postfix, is MathExpr.Differential -> POWER
        else -> ATOM
    }

    private fun MathExpr.at(least: Int): String = write().let { if (level() >= least) it else "($it)" }

    private fun MathExpr.write(): String = when (this) {
        is MathExpr.Number -> digits
        is MathExpr.Symbol -> shown(if (name.length == 1) name else "\\$name")
        is MathExpr.Word -> text
        is MathExpr.Missing -> "□"
        is MathExpr.Fraction -> "${over.at(POWER)}/${under.at(POWER)}"
        is MathExpr.Binomial -> "C(${over.write()}, ${under.write()})"
        is MathExpr.Root -> if (degree == null) "sqrt(${body.write()})" else "root${degree.at(ATOM)}(${body.write()})"
        is MathExpr.Power -> "${base.at(ATOM)}^${exponent.at(ATOM)}"
        is MathExpr.Subscript -> "${base.at(ATOM)}_${index.at(ATOM)}"
        is MathExpr.Postfix -> body.at(POWER) + when (sign) {
            MathExpr.Postfix.Sign.FACTORIAL -> "!"
            MathExpr.Postfix.Sign.PERCENT -> "%"
            MathExpr.Postfix.Sign.DEGREE -> "°"
            MathExpr.Postfix.Sign.PRIME -> "'"
            MathExpr.Postfix.Sign.FROM_ABOVE -> "^+"
            MathExpr.Postfix.Sign.FROM_BELOW -> "^-"
        }
        // An arrow or a bar over a letter has no place on a line of text.
        is MathExpr.Accent -> body.at(ATOM)
        is MathExpr.Group -> left(open) + body.write() + right(close)
        is MathExpr.Sum -> terms.withIndex().joinToString("") { (i, term) ->
            val sign = term.sign?.let { shown(it.latex) }.orEmpty()
            (if (i == 0) sign else " $sign ") + term.body.at(PRODUCT)
        }
        is MathExpr.Product -> writeProduct()
        is MathExpr.FunctionCall -> buildString {
            append(name)
            lower?.let { append("_${it.at(ATOM)}") }
            power?.let { append("^${it.at(ATOM)}") }
            argument?.let { append(if (it is MathExpr.Group) it.write() else if (it.level() >= POWER) " ${it.write()}" else "(${it.write()})") }
        }
        is MathExpr.Large -> shown("\\${sign.command}") + limits(lower, upper) + body?.let { " ${it.at(PRODUCT)}" }.orEmpty()
        is MathExpr.Integral -> shown("\\${sign.command}") + limits(lower, upper) + body?.let { " ${it.at(PRODUCT)}" }.orEmpty() + listOfNotNull(variable).plus(more).joinToString("") { " ${it.write()}" }
        is MathExpr.Differential -> (if (partial) "∂" else "d") + order?.let { "^${it.at(ATOM)}" }.orEmpty() + of?.at(ATOM).orEmpty()
        is MathExpr.Matrix -> rows.joinToString("; ", "[", "]") { row -> (if (bar == null) listOf(row) else listOf(row.take(bar), row.drop(bar))).joinToString(" | ") { part -> part.joinToString(", ") { it.write() } } }
        is MathExpr.Relation -> links.fold(first?.at(if (joinsStatements) LOOSE else SUM).orEmpty()) { text, link ->
            "$text ${shown(link.sign.latex)} ${link.body.at(if (joinsStatements) LOOSE else SUM)}".trimStart()
        }
        is MathExpr.Listing -> items.joinToString(if (semicolons) "; " else ", ") { it.write() }
    }

    private fun limits(lower: MathExpr?, upper: MathExpr?) = lower?.let { "_${it.at(ATOM)}" }.orEmpty() + upper?.let { "^${it.at(ATOM)}" }.orEmpty()

    private fun MathExpr.Product.writeProduct(): String = buildString {
        for ((i, factor) in factors.withIndex()) {
            val text = if (i == factors.lastIndex) factor.body.at(PRODUCT) else factor.body.at(POWER)
            // 2·3 and x·sin x would run together.
            val runTogether = factor.times == Times.NOTHING && isNotEmpty() && (last().isDigit() && text[0].isDigit() || last().isLetter() && text[0].isLetter() && (factor.body.isWordy() || factors[i - 1].body.isWordy()))
            append(if (runTogether) " " else when (factor.times) { Times.NOTHING -> ""; Times.SLASH -> "/"; else -> " ${shown(factor.times.latex)} " })
            append(text)
        }
    }

    private fun MathExpr.isWordy() = this is MathExpr.FunctionCall || this is MathExpr.Word || this is MathExpr.Differential

    private fun left(bracket: MathExpr.Bracket) = when (bracket) {
        MathExpr.Bracket.NONE -> ""; MathExpr.Bracket.ROUND -> "("; MathExpr.Bracket.SQUARE -> "["; MathExpr.Bracket.CURLY -> "{"
        MathExpr.Bracket.ANGLE -> "⟨"; MathExpr.Bracket.BAR -> "|"; MathExpr.Bracket.DOUBLE_BAR -> "‖"; MathExpr.Bracket.FLOOR -> "⌊"; MathExpr.Bracket.CEILING -> "⌈"
    }
    private fun right(bracket: MathExpr.Bracket) = when (bracket) {
        MathExpr.Bracket.NONE -> ""; MathExpr.Bracket.ROUND -> ")"; MathExpr.Bracket.SQUARE -> "]"; MathExpr.Bracket.CURLY -> "}"
        MathExpr.Bracket.ANGLE -> "⟩"; MathExpr.Bracket.BAR -> "|"; MathExpr.Bracket.DOUBLE_BAR -> "‖"; MathExpr.Bracket.FLOOR -> "⌋"; MathExpr.Bracket.CEILING -> "⌉"
    }

    /**
     * [text] so that two ways of typing the same maths are the same: without spaces and round brackets, `²` as `^2`, `π` as `pi`.
     * Only good for looking for one in another.
     */
    fun key(text: String): String = buildString {
        val folded = SearchText.foldQuery(text)
        for ((i, c) in folded.withIndex()) when (c) {
            ' ', '\n', '\t', '(', ')', '\u00A0' -> Unit
            '−', '–', '—' -> append('-')
            '·', '×', '∗' -> append('*')
            '÷', ':' -> append('/')
            '′', '’' -> append('\'')
            '√' -> append("sqrt")
            // A comma between digits is how a decimal point is written in most of Europe.
            ',' -> append(if (folded.getOrNull(i - 1)?.isDigit() == true && folded.getOrNull(i + 1)?.isDigit() == true) '.' else ',')
            else -> SUPERSCRIPTS.indexOf(c).let { power -> if (power >= 0) { if (folded.getOrNull(i - 1)?.let { it in SUPERSCRIPTS } != true) append('^'); append(power) } else append(LETTERS[c] ?: c) }
        }
    }

    /** Whether somebody typed maths rather than words: there is a sign in it that words do not have. */
    fun isMaths(query: String): Boolean = query.any { it in "=+^<>≤≥≠≈√∫∑²³*/·×÷" }

    private const val SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹"
    /** Small letters only: what is compared has no capitals. */
    private val LETTERS: Map<Char, String> = MathSigns.GREEK.filter { it[0].isLowerCase() }.associate { MathLayout.shown("\\$it").single() to it.removePrefix("var") } + ('≤' to "<=") + ('≥' to ">=")
}
