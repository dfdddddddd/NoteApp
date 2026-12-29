package com.example.noteapp.core.math

import com.example.noteapp.core.math.MathExpr.Product.Times

/**
 * Writes an expression as LaTeX, always in the same way, so that two are the same maths written the
 * same way exactly when their texts are equal. Braces, which cannot be seen on paper, stand wherever
 * [MathParser] would otherwise put it together differently.
 */
object MathPrinter {
    fun latex(expr: MathExpr): String = expr.write()

    /** How tightly a thing holds together. One inside a tighter one needs braces. */
    internal const val SEMICOLONS = 0
    internal const val COMMAS = 1
    internal const val STATEMENTS = 2
    internal const val RELATION = 3
    internal const val SUM = 4
    internal const val PRODUCT = 5
    internal const val SCRIPT = 6
    internal const val ATOM = 7

    private fun MathExpr.level(): Int = when (this) {
        is MathExpr.Listing -> if (semicolons) SEMICOLONS else COMMAS
        is MathExpr.Relation -> if (joinsStatements) STATEMENTS else RELATION
        is MathExpr.Sum -> SUM
        is MathExpr.Product, is MathExpr.FunctionCall, is MathExpr.Large, is MathExpr.Integral -> PRODUCT
        is MathExpr.Power, is MathExpr.Subscript, is MathExpr.Postfix, is MathExpr.Differential -> SCRIPT
        else -> ATOM
    }

    private fun MathExpr.at(least: Int): String = if (level() >= least) write() else "{${write()}}"

    /** Two pieces beside each other, with a space where they would run together. */
    private fun join(a: String, b: String): String = when {
        a.isEmpty() || b.isEmpty() -> a + b
        b[0].isLetter() && (a.last().isLetter()) -> "$a $b"
        else -> a + b
    }

    private fun joined(vararg pieces: String): String = pieces.fold("", ::join)

    private fun MathExpr.write(): String = when (this) {
        is MathExpr.Number -> digits
        is MathExpr.Symbol -> (if (name.length == 1) name else "\\$name").let { if (style.command == null) it else "\\${style.command}{$it}" }
        is MathExpr.Word -> "\\text{$text}"
        is MathExpr.Missing -> "\\square"
        is MathExpr.Fraction -> {
            val (top, bottom) = over.write() to under.write()
            // A letter d over something's differential would be taken for one itself.
            val brace = top.startsWith("d") && (bottom.startsWith("\\mathrm{d}") || bottom.startsWith("\\partial"))
            "\\frac{${if (brace) "{$top}" else top}}{$bottom}"
        }
        is MathExpr.Binomial -> "\\binom{${over.write()}}{${under.write()}}"
        is MathExpr.Root -> "\\sqrt${degree?.let { "[${it.at(ATOM)}]" }.orEmpty()}{${body.write()}}"
        is MathExpr.Power -> {
            val bare = base.level() == ATOM || base is MathExpr.Subscript || base is MathExpr.Postfix && base.sign != MathExpr.Postfix.Sign.DEGREE ||
                base is MathExpr.Differential && base.of != null
            "${base.braced(!bare)}^{${exponent.write()}}"
        }
        is MathExpr.Subscript -> {
            val bare = base.level() == ATOM || base is MathExpr.Postfix && base.sign != MathExpr.Postfix.Sign.DEGREE
            "${base.braced(!bare)}_{${index.write()}}"
        }
        is MathExpr.Postfix -> {
            val bare = base(body) && !(sign == MathExpr.Postfix.Sign.DEGREE && body is MathExpr.Power)
            body.braced(!bare) + when (sign) {
                MathExpr.Postfix.Sign.FACTORIAL -> "!"
                MathExpr.Postfix.Sign.PERCENT -> "\\%"
                MathExpr.Postfix.Sign.DEGREE -> "^{\\circ}"
                MathExpr.Postfix.Sign.PRIME -> "'"
                MathExpr.Postfix.Sign.FROM_ABOVE -> "^{+}"
                MathExpr.Postfix.Sign.FROM_BELOW -> "^{-}"
            }
        }
        is MathExpr.Accent -> "\\${kind.command}{${body.write()}}"
        is MathExpr.Group -> "${open.left()}${body.write()}${close.right()}"
        is MathExpr.Sum -> terms.withIndex().fold("") { text, (i, term) ->
            joined(text, term.sign?.latex.orEmpty(), term.body.braced(term.body.level() < PRODUCT || i < terms.lastIndex && term.body.isLeftOpen()))
        }
        is MathExpr.Product -> writeProduct()
        is MathExpr.FunctionCall -> {
            val name = if (name in MathSigns.LATEX_FUNCTIONS) "\\$name" else "\\operatorname{$name}"
            val scripts = lower?.let { "_{${it.write()}}" }.orEmpty() + power?.let { "^{${it.write()}}" }.orEmpty()
            join(name + scripts, argument?.let { it.braced(!it.standsAsArgument()) }.orEmpty())
        }
        is MathExpr.Large -> join("\\${sign.command}" + limits(lower, upper), body?.let { it.at(PRODUCT) }.orEmpty())
        is MathExpr.Integral -> {
            // A dx in the body that is not in braces would be taken for the one that ends it.
            val inside = body?.let { it.braced(it.level() < (if (variable == null) PRODUCT else SUM) || it.isLeftOpen() || it.loose().any { part -> part is MathExpr.Differential }) }
            joined("\\${sign.command}" + limits(lower, upper), inside.orEmpty(), more.fold(variable?.write().orEmpty()) { all, it -> join(all, it.write()) })
        }
        is MathExpr.Differential -> {
            val sign = (if (partial) "\\partial" else "\\mathrm{d}") + order?.let { "^{${it.write()}}" }.orEmpty()
            val whole = (if (of is MathExpr.Subscript) of.base else of).let { it is MathExpr.Symbol && it.name != "d" && (it.name.length == 1 || it.name in MathSigns.GREEK || it.style.command != null) || it is MathExpr.Accent }
            join(sign, of?.braced(!whole).orEmpty())
        }
        is MathExpr.Matrix -> if (bar != null) barred(bar) else "\\begin{${kind.environment}}" + rows.joinToString("\\\\") { row -> row.joinToString("&") { it.write() } } + "\\end{${kind.environment}}"
        is MathExpr.Relation -> links.fold(first?.at(if (joinsStatements) RELATION else SUM).orEmpty()) { text, link ->
            joined(text, link.sign.latex, link.body.at(if (joinsStatements) RELATION else SUM))
        }
        is MathExpr.Listing -> items.joinToString(if (semicolons) "; " else ", ") { it.at(if (semicolons) COMMAS else STATEMENTS) }
    }

    private fun MathExpr.braced(yes: Boolean) = if (yes) "{${write()}}" else write()

    private fun base(body: MathExpr) = body.level() >= SCRIPT && !(body is MathExpr.Differential && body.of == null)

    private fun limits(lower: MathExpr?, upper: MathExpr?) = lower?.let { "_{${it.write()}}" }.orEmpty() + upper?.let { "^{${it.write()}}" }.orEmpty()

    private fun MathExpr.Product.writeProduct(): String {
        val braces = BooleanArray(factors.size)
        // From the right: whether one needs them depends on whether the next one has them.
        for (i in factors.indices.reversed()) braces[i] = needsBraces(i, nextIsBraced = i < factors.lastIndex && braces[i + 1])
        var text = ""
        for ((i, factor) in factors.withIndex()) {
            var written = factor.body.braced(braces[i])
            if (factor.times == Times.NOTHING && text.isNotEmpty() && text.last().isDigit() && (written[0].isDigit() || written[0] == '.')) written = "{$written}"
            text = joined(text, factor.times.latex, written)
        }
        return text
    }

    private fun MathExpr.Product.needsBraces(i: Int, nextIsBraced: Boolean): Boolean {
        val body = factors[i].body
        if (body.level() < SCRIPT && !body.runsOn()) return true
        val next = factors.getOrNull(i + 1) ?: return false
        if (body.isLeftOpen()) return true
        val touching = next.times == Times.NOTHING
        return when (body) {
            is MathExpr.Large -> true
            is MathExpr.FunctionCall -> touching && !(next.body.runsOn() && !nextIsBraced && body.argument != null) && body.argument?.isBracketed() != true
            is MathExpr.Differential -> touching && body.of == null
            is MathExpr.Symbol -> touching && body.name == "d" && body.style == MathExpr.Symbol.Style.PLAIN
            else -> false
        }
    }

    /** What takes in whatever stands to its right. */
    private fun MathExpr.runsOn() = this is MathExpr.FunctionCall || this is MathExpr.Large || this is MathExpr.Integral

    private fun MathExpr.isBracketed(): Boolean = this is MathExpr.Group || this is MathExpr.Power && base is MathExpr.Group

    /** Whether it needs no braces after a function's name: `sin 2x`. */
    private fun MathExpr.standsAsArgument(): Boolean = when {
        this is MathExpr.Product -> factors.all { it.times == Times.NOTHING && it.body.level() >= SCRIPT } && writeProduct().let { it[0] != '{' } && !factors[0].body.opensWithBracket()
        this is MathExpr.Differential -> false
        else -> level() >= SCRIPT && write()[0] != '{'
    }

    private fun MathExpr.opensWithBracket(): Boolean = when (this) {
        is MathExpr.Group -> true
        is MathExpr.Power -> base.opensWithBracket()
        is MathExpr.Subscript -> base.opensWithBracket()
        is MathExpr.Postfix -> body.opensWithBracket()
        else -> false
    }

    private fun MathExpr.Matrix.barred(at: Int): String {
        val (open, close) = when (kind) {
            MathExpr.Matrix.Kind.PLAIN -> null to null
            MathExpr.Matrix.Kind.ROUND -> "(" to ")"
            MathExpr.Matrix.Kind.SQUARE -> "[" to "]"
            MathExpr.Matrix.Kind.CURLY -> "\\{" to "\\}"
            MathExpr.Matrix.Kind.BAR -> "|" to "|"
            MathExpr.Matrix.Kind.DOUBLE_BAR -> "\\|" to "\\|"
            MathExpr.Matrix.Kind.CASES -> "\\{" to "."
        }
        val body = "\\begin{array}{${"c".repeat(at)}|${"c".repeat(rows[0].size - at)}}" + rows.joinToString("\\\\") { row -> row.joinToString("&") { it.write() } } + "\\end{array}"
        return if (open == null) body else "\\left$open$body\\right$close"
    }

    /** Whether a dx further on would be taken for that of an integral in it that has none. */
    private fun MathExpr.isLeftOpen() = loose().any { it is MathExpr.Integral && (it.variable == null || it.more.size + 1 < it.sign.count) }

    /** The parts that are written side by side with it, not inside something. */
    private fun MathExpr.loose(): Sequence<MathExpr> = sequence {
        yield(this@loose)
        when (val e = this@loose) {
            is MathExpr.Sum -> e.terms.forEach { yieldAll(it.body.loose()) }
            is MathExpr.Product -> e.factors.forEach { yieldAll(it.body.loose()) }
            is MathExpr.FunctionCall -> e.argument?.let { yieldAll(it.loose()) }
            is MathExpr.Large -> e.body?.let { yieldAll(it.loose()) }
            is MathExpr.Integral -> if (e.variable == null) e.body?.let { yieldAll(it.loose()) }
            is MathExpr.Power -> yieldAll(e.base.loose())
            is MathExpr.Subscript -> yieldAll(e.base.loose())
            is MathExpr.Postfix -> yieldAll(e.body.loose())
            else -> Unit
        }
    }

    private fun MathExpr.Bracket.left() = when (this) {
        MathExpr.Bracket.NONE -> "\\left."
        MathExpr.Bracket.ROUND -> "("
        MathExpr.Bracket.SQUARE -> "["
        MathExpr.Bracket.CURLY -> "\\{"
        MathExpr.Bracket.ANGLE -> "\\langle "
        MathExpr.Bracket.BAR -> "\\left|"
        MathExpr.Bracket.DOUBLE_BAR -> "\\left\\|"
        MathExpr.Bracket.FLOOR -> "\\lfloor "
        MathExpr.Bracket.CEILING -> "\\lceil "
    }

    private fun MathExpr.Bracket.right() = when (this) {
        MathExpr.Bracket.NONE -> "\\right."
        MathExpr.Bracket.ROUND -> ")"
        MathExpr.Bracket.SQUARE -> "]"
        MathExpr.Bracket.CURLY -> "\\}"
        MathExpr.Bracket.ANGLE -> "\\rangle "
        MathExpr.Bracket.BAR -> "\\right|"
        MathExpr.Bracket.DOUBLE_BAR -> "\\right\\|"
        MathExpr.Bracket.FLOOR -> "\\rfloor "
        MathExpr.Bracket.CEILING -> "\\rceil "
    }
}
