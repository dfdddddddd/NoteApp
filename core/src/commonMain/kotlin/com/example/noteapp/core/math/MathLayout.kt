package com.example.noteapp.core.math

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/** How a piece of text in an equation is set. */
enum class GlyphStyle { LETTER, UPRIGHT, BOLD }

/** How large some text comes out. [ascent] and [descent] are of the ink itself, up and down from the line it stands on. */
class GlyphSize(val width: Float, val ascent: Float, val descent: Float)

/** Whatever draws text here. */
fun interface MathGlyphs { fun measure(text: String, size: Float, style: GlyphStyle): GlyphSize }

/** An equation set out to be looked at. Its left end on the line it stands on is at 0, 0, and y goes down. */
class MathPicture(val width: Float, val ascent: Float, val descent: Float, val marks: List<Mark>) {
    val height: Float get() = ascent + descent

    sealed interface Mark
    class Text(val text: String, val x: Float, val y: Float, val size: Float, val style: GlyphStyle) : Mark
    /** A line through these points, one after another. */
    class Line(val x: FloatArray, val y: FloatArray, val thickness: Float) : Mark
}

/** Sets out a [MathExpr] in two dimensions, for any screen: what draws it only has to know text and lines. */
class MathLayout(private val glyphs: MathGlyphs) {

    fun picture(expr: MathExpr, size: Float): MathPicture = finish(set(expr, size))

    /** One under another, as working is written. */
    fun picture(lines: List<MathExpr>, size: Float): MathPicture = finish(stack(lines.map { set(it, size) }, size * 0.6f, size))

    private class Box(val width: Float, val ascent: Float, val descent: Float, val draw: (x: Float, y: Float, out: MutableList<MathPicture.Mark>) -> Unit) {
        val height get() = ascent + descent
    }

    private fun finish(box: Box) = MathPicture(box.width, box.ascent, box.descent, ArrayList<MathPicture.Mark>().also { box.draw(0f, 0f, it) })

    // ------------------------------------------------------------------------ the pieces

    private fun text(text: String, size: Float, style: GlyphStyle = GlyphStyle.UPRIGHT, space: Float = 0f): Box {
        val measured = glyphs.measure(text, size, style)
        return Box(measured.width + 2 * space * size, measured.ascent, measured.descent) { x, y, out -> out += MathPicture.Text(text, x + space * size, y, size, style) }
    }

    private fun space(width: Float) = Box(width, 0f, 0f) { _, _, _ -> }

    private fun row(boxes: List<Box>) = Box(boxes.sumOf { it.width.toDouble() }.toFloat(), boxes.maxOfOrNull { it.ascent } ?: 0f, boxes.maxOfOrNull { it.descent } ?: 0f) { x, y, out ->
        var at = x
        for (box in boxes) { box.draw(at, y, out); at += box.width }
    }

    private fun row(vararg boxes: Box?) = row(boxes.filterNotNull())

    private fun raised(box: Box, by: Float) = Box(box.width, box.ascent + by, box.descent - by) { x, y, out -> box.draw(x, y - by, out) }

    /** Lines one under another, the middle of them all where a minus sign would be. */
    private fun stack(lines: List<Box>, gap: Float, size: Float): Box {
        val height = lines.sumOf { max(it.height, size * 0.7f).toDouble() }.toFloat() + gap * (lines.size - 1)
        val ascent = height / 2 + axis(size)
        return Box(lines.maxOf { it.width }, ascent, height - ascent) { x, y, out ->
            var top = y - ascent
            for (line in lines) {
                val slack = max(0f, size * 0.7f - line.height)
                line.draw(x, top + slack / 2 + line.ascent, out)
                top += line.height + slack + gap
            }
        }
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, size: Float) = MathPicture.Line(floatArrayOf(x1, x2), floatArrayOf(y1, y2), thick(size))
    private fun thick(size: Float) = max(size * 0.055f, 1f)

    /** How far above the line a minus sign, and so the bar of a fraction, is. */
    private fun axis(size: Float) = size * 0.27f

    private fun set(expr: MathExpr, size: Float): Box = when (expr) {
        is MathExpr.Number -> text(expr.digits, size)
        is MathExpr.Symbol -> symbol(expr, size)
        is MathExpr.Word -> text(expr.text, size, space = 0.12f)
        is MathExpr.Missing -> Box(size * 0.6f, size * 0.6f, 0f) { x, y, out ->
            val (l, r, t) = Triple(x + size * 0.08f, x + size * 0.52f, y - size * 0.5f)
            out += MathPicture.Line(floatArrayOf(l, r, r, l, l), floatArrayOf(y, y, t, t, y), thick(size))
        }
        is MathExpr.Fraction -> fraction(expr.over, expr.under, size, bar = true)
        is MathExpr.Binomial -> bracketed(MathExpr.Bracket.ROUND, fraction(expr.over, expr.under, size, bar = false), MathExpr.Bracket.ROUND, size)
        is MathExpr.Root -> root(expr, size)
        is MathExpr.Power -> (expr.base as? MathExpr.Subscript)?.let { scripts(set(it.base, size), it.index, expr.exponent, size) } ?: scripts(set(expr.base, size), null, expr.exponent, size)
        is MathExpr.Subscript -> scripts(set(expr.base, size), expr.index, null, size)
        is MathExpr.Postfix -> if (expr.sign == MathExpr.Postfix.Sign.FROM_ABOVE || expr.sign == MathExpr.Postfix.Sign.FROM_BELOW) {
            scripts(set(expr.body, size), null, null, size, sign = SIGNS.getValue(if (expr.sign == MathExpr.Postfix.Sign.FROM_ABOVE) "+" else "-"))
        } else row(
            set(expr.body, size),
            when (expr.sign) {
                MathExpr.Postfix.Sign.FACTORIAL -> text("!", size)
                MathExpr.Postfix.Sign.PERCENT -> text("%", size, space = 0.08f)
                MathExpr.Postfix.Sign.DEGREE -> text("°", size)
                else -> text("′", size)
            },
        )
        is MathExpr.Accent -> accent(expr, size)
        is MathExpr.Group -> bracketed(expr.open, set(expr.body, size), expr.close, size)
        is MathExpr.Sum -> row(expr.terms.flatMapIndexed { i, term -> listOfNotNull(term.sign?.let { text(SIGNS.getValue(it.latex), size, space = if (i == 0) 0.04f else 0.2f) }, set(term.body, size)) })
        is MathExpr.Product -> row(expr.factors.flatMapIndexed { i, factor ->
            val before = when {
                factor.times != MathExpr.Product.Times.NOTHING -> text(SIGNS.getValue(factor.times.latex), size, space = 0.16f)
                // As much as tells "x dx" from "xdx", and "sin x cos x" from "sin xcos x".
                i > 0 && (factor.body.isApart() || expr.factors[i - 1].body.isApart()) -> space(size * 0.18f)
                else -> null
            }
            listOfNotNull(before, set(factor.body, size))
        })
        is MathExpr.FunctionCall -> row(
            scripts(text(expr.name, size), expr.lower, expr.power, size),
            expr.argument?.let { if (it is MathExpr.Group) null else space(size * 0.16f) }, expr.argument?.let { set(it, size) },
        )
        is MathExpr.Large -> row(large(expr, size), expr.body?.let { space(size * 0.16f) }, expr.body?.let { set(it, size) })
        is MathExpr.Integral -> {
            val sign = text(INTEGRAL_SIGNS.getValue(expr.sign), size * 1.7f)
            val lowered = raised(sign, axis(size) - (sign.ascent - sign.descent) / 2)
            row(
                scripts(lowered, expr.lower, expr.upper, size, apart = true), space(size * 0.12f), expr.body?.let { set(it, size) },
                *listOfNotNull(expr.variable).plus(expr.more).flatMap { listOf(space(size * 0.18f), set(it, size)) }.toTypedArray(),
            )
        }
        is MathExpr.Differential -> row(scripts(text(if (expr.partial) "∂" else "d", size), null, expr.order, size), expr.of?.let { set(it, size) })
        is MathExpr.Matrix -> matrix(expr, size)
        is MathExpr.Relation -> row(listOfNotNull(expr.first?.let { set(it, size) }) + expr.links.flatMap { listOf(text(SIGNS.getValue(it.sign.latex), size, space = if (it.sign.joinsStatements) 0.5f else 0.28f), set(it.body, size)) })
        is MathExpr.Listing -> row(expr.items.flatMapIndexed { i, item -> listOfNotNull(if (i > 0) text(if (expr.semicolons) ";" else ",", size) else null, if (i > 0) space(size * 0.3f) else null, set(item, size)) })
    }

    private fun MathExpr.isApart() = this is MathExpr.FunctionCall || this is MathExpr.Differential || this is MathExpr.Large || this is MathExpr.Integral || this is MathExpr.Word

    private fun symbol(symbol: MathExpr.Symbol, size: Float): Box {
        val name = symbol.name
        val upright = name.length > 1 && (name[0].isUpperCase() || name !in MathSigns.GREEK)
        val written = when (symbol.style) {
            MathExpr.Symbol.Style.BLACKBOARD -> BLACKBOARD[name]
            else -> null
        } ?: NAMES[name] ?: name
        val style = when {
            symbol.style == MathExpr.Symbol.Style.BOLD -> GlyphStyle.BOLD
            symbol.style != MathExpr.Symbol.Style.PLAIN || upright -> GlyphStyle.UPRIGHT
            else -> GlyphStyle.LETTER
        }
        return text(written, size, style)
    }

    private fun small(size: Float) = max(size * 0.68f, SMALLEST)

    private fun scripts(base: Box, lower: MathExpr?, upper: MathExpr?, size: Float, apart: Boolean = false, sign: String? = null): Box {
        if (lower == null && upper == null && sign == null) return base
        val up = sign?.let { text(it, small(size)) } ?: upper?.let { set(it, small(size)) }
        val low = lower?.let { set(it, small(size)) }
        var rise = max(size * 0.38f + (up?.descent ?: 0f), base.ascent - size * 0.25f)
        var drop = max(size * 0.18f, base.descent + size * 0.05f)
        if (low != null) drop = max(drop, low.ascent - size * 0.3f)
        if (up != null && low != null) {
            // They must not touch each other.
            val between = rise - up.descent + drop - low.ascent
            if (between < size * 0.1f) { rise += (size * 0.1f - between) / 2; drop += (size * 0.1f - between) / 2 }
        }
        val gap = size * if (apart) 0.08f else 0.03f
        return Box(
            base.width + gap + max(up?.width ?: 0f, low?.width ?: 0f) + size * 0.04f,
            max(base.ascent, rise + (up?.ascent ?: 0f)).let { if (up == null) base.ascent else it },
            if (low == null) base.descent else max(base.descent, drop + low.descent),
        ) { x, y, out ->
            base.draw(x, y, out)
            up?.draw(x + base.width + gap, y - rise, out)
            low?.draw(x + base.width + gap, y + drop, out)
        }
    }

    private fun fraction(over: MathExpr, under: MathExpr, size: Float, bar: Boolean): Box {
        val inner = max(size * 0.88f, SMALLEST)
        val (top, bottom) = set(over, inner) to set(under, inner)
        val (gap, pad, line) = Triple(size * 0.18f, size * 0.12f, axis(size))
        val width = max(top.width, bottom.width) + 2 * pad
        return Box(width + 2 * pad, line + gap + top.height, gap + bottom.height - line) { x, y, out ->
            top.draw(x + pad + (width - top.width) / 2, y - line - gap - top.descent, out)
            bottom.draw(x + pad + (width - bottom.width) / 2, y - line + gap + bottom.ascent, out)
            if (bar) out += line(x + pad, y - line, x + pad + width, y - line, size)
        }
    }

    private fun root(root: MathExpr.Root, size: Float): Box {
        val body = set(root.body, size)
        val degree = root.degree?.let { set(it, max(size * 0.55f, SMALLEST)) }
        val (ascent, descent) = max(body.ascent, size * 0.6f) + size * 0.16f to max(body.descent, size * 0.04f)
        val hook = size * 0.5f
        val before = max(0f, (degree?.width ?: 0f) - hook * 0.45f)
        val step = -(ascent * 0.45f - descent * 0.55f)
        val degreeLine = step - size * 0.12f - (degree?.descent ?: 0f)
        return Box(before + hook + body.width + size * 0.12f, max(ascent + size * 0.05f, (degree?.ascent ?: 0f) - degreeLine), descent + size * 0.05f) { x, y, out ->
            val left = x + before
            out += MathPicture.Line(
                floatArrayOf(left, left + hook * 0.2f, left + hook * 0.5f, left + hook * 0.9f, left + hook + body.width + size * 0.08f),
                floatArrayOf(y + step + size * 0.08f, y + step, y + descent, y - ascent, y - ascent), thick(size),
            )
            degree?.draw(x, y + degreeLine, out)
            body.draw(left + hook, y, out)
        }
    }

    private fun accent(accent: MathExpr.Accent, size: Float): Box {
        val body = set(accent.body, size)
        val rise = size * 0.26f
        val under = accent.kind == MathExpr.Accent.Kind.UNDERLINE
        return Box(max(body.width, size * 0.4f), body.ascent + if (under) 0f else rise, body.descent + if (under) size * 0.12f else 0f) { x, y, out ->
            body.draw(x, y, out)
            val (left, right, top) = Triple(x + size * 0.04f, x + body.width, y - body.ascent - size * 0.12f)
            val (middle, tip) = (left + right) / 2 to size * 0.1f
            fun lines(vararg points: Pair<Float, Float>) { out += MathPicture.Line(FloatArray(points.size) { points[it].first }, FloatArray(points.size) { points[it].second }, thick(size)) }
            when (accent.kind) {
                MathExpr.Accent.Kind.BAR, MathExpr.Accent.Kind.OVERLINE -> lines(left to top, right to top)
                MathExpr.Accent.Kind.UNDERLINE -> lines(left to y + body.descent + size * 0.08f, right to y + body.descent + size * 0.08f)
                MathExpr.Accent.Kind.VECTOR, MathExpr.Accent.Kind.LONG_ARROW -> {
                    lines(left to top, right to top)
                    lines(right - tip to top - tip * 0.7f, right to top, right - tip to top + tip * 0.7f)
                }
                MathExpr.Accent.Kind.HAT -> lines(middle - tip * 1.4f to top + tip * 0.6f, middle to top - tip, middle + tip * 1.4f to top + tip * 0.6f)
                MathExpr.Accent.Kind.TILDE -> out += wave(middle - tip * 2, middle + tip * 2, top, tip * 0.6f, size)
                MathExpr.Accent.Kind.DOT -> out += dot(middle, top, size)
                MathExpr.Accent.Kind.TWO_DOTS -> { out += dot(middle - tip, top, size); out += dot(middle + tip, top, size) }
            }
        }
    }

    private fun dot(x: Float, y: Float, size: Float) = MathPicture.Line(floatArrayOf(x, x + 0.01f), floatArrayOf(y, y), size * 0.12f)

    private fun wave(from: Float, to: Float, y: Float, height: Float, size: Float): MathPicture.Line {
        val x = FloatArray(13) { from + (to - from) * it / 12 }
        return MathPicture.Line(x, FloatArray(13) { y - height * sin(2 * PI * it / 12).toFloat() }, thick(size))
    }

    private fun large(large: MathExpr.Large, size: Float): Box {
        val sign = when (large.sign) {
            MathExpr.Large.Sign.LIMIT -> text("lim", size)
            else -> text(LARGE_SIGNS.getValue(large.sign), size * 1.5f).let { raised(it, axis(size) - (it.ascent - it.descent) / 2) }
        }
        val up = large.upper?.let { set(it, small(size)) }
        val low = large.lower?.let { set(it, small(size)) }
        val gap = size * 0.12f
        val width = maxOf(sign.width, up?.width ?: 0f, low?.width ?: 0f)
        return Box(width, sign.ascent + (up?.let { gap + it.height } ?: 0f), sign.descent + (low?.let { gap + it.height } ?: 0f)) { x, y, out ->
            sign.draw(x + (width - sign.width) / 2, y, out)
            up?.draw(x + (width - up.width) / 2, y - sign.ascent - gap - up.descent, out)
            low?.draw(x + (width - low.width) / 2, y + sign.descent + gap + low.ascent, out)
        }
    }

    private fun matrix(matrix: MathExpr.Matrix, size: Float): Box {
        val cells = matrix.rows.map { row -> row.map { set(it, size) } }
        val widths = cells[0].indices.map { column -> cells.maxOf { it[column].width } }
        val left = matrix.kind == MathExpr.Matrix.Kind.CASES
        val lines = cells.map { row ->
            row(row.flatMapIndexed { i, cell ->
                val slack = widths[i] - cell.width
                listOf(space((if (i > 0) size * 0.7f else 0f) + if (left) 0f else slack / 2), cell, space(if (left) slack else slack / 2))
            })
        }
        val table = stack(lines, size * 0.45f, size)
        val body = if (matrix.bar == null) table else Box(table.width, table.ascent, table.descent) { x, y, out ->
            table.draw(x, y, out)
            val at = x + widths.take(matrix.bar).sum() + (matrix.bar - 0.5f) * size * 0.7f
            out += MathPicture.Line(floatArrayOf(at, at), floatArrayOf(y - table.ascent, y + table.descent), thick(size))
        }
        val (open, close) = when (matrix.kind) {
            MathExpr.Matrix.Kind.PLAIN -> MathExpr.Bracket.NONE to MathExpr.Bracket.NONE
            MathExpr.Matrix.Kind.ROUND -> MathExpr.Bracket.ROUND to MathExpr.Bracket.ROUND
            MathExpr.Matrix.Kind.SQUARE -> MathExpr.Bracket.SQUARE to MathExpr.Bracket.SQUARE
            MathExpr.Matrix.Kind.CURLY -> MathExpr.Bracket.CURLY to MathExpr.Bracket.CURLY
            MathExpr.Matrix.Kind.BAR -> MathExpr.Bracket.BAR to MathExpr.Bracket.BAR
            MathExpr.Matrix.Kind.DOUBLE_BAR -> MathExpr.Bracket.DOUBLE_BAR to MathExpr.Bracket.DOUBLE_BAR
            MathExpr.Matrix.Kind.CASES -> MathExpr.Bracket.CURLY to MathExpr.Bracket.NONE
        }
        return bracketed(open, body, close, size)
    }

    private fun bracketed(open: MathExpr.Bracket, body: Box, close: MathExpr.Bracket, size: Float): Box {
        // As far up as down from the middle, or the two would look out of place.
        val half = maxOf(body.ascent - axis(size), body.descent + axis(size), size * 0.45f) + size * 0.06f
        return row(bracket(open, half, size, 1f), body, bracket(close, half, size, -1f))
    }

    /** Drawn and not set, so that it is as tall as what is in it. [side] is -1 for the right one. */
    private fun bracket(bracket: MathExpr.Bracket, half: Float, size: Float, side: Float): Box? {
        if (bracket == MathExpr.Bracket.NONE) return null
        val depth = size * if (bracket == MathExpr.Bracket.DOUBLE_BAR) 0.16f else if (bracket == MathExpr.Bracket.BAR) 0f else minOf(0.2f, 0.12f + half / size * 0.04f)
        val pad = size * 0.09f
        return Box(depth + 2 * pad, half + axis(size), half - axis(size)) { x, y, out ->
            val middle = y - axis(size)
            val back = if (side > 0) x + pad else x + pad + depth
            val front = back + side * depth
            fun lines(vararg points: Pair<Float, Float>) { out += MathPicture.Line(FloatArray(points.size) { points[it].first }, FloatArray(points.size) { middle + points[it].second }, thick(size)) }
            fun curve(at: (Float) -> Pair<Float, Float>) = lines(*Array(25) { at(it / 12f - 1f) })
            when (bracket) {
                MathExpr.Bracket.ROUND -> curve { t -> front - side * depth * (1 - t * t) to half * t }
                MathExpr.Bracket.SQUARE -> lines(front to -half, back to -half, back to half, front to half)
                MathExpr.Bracket.ANGLE -> lines(front to -half, back to 0f, front to half)
                MathExpr.Bracket.BAR -> lines(back to -half, back to half)
                MathExpr.Bracket.DOUBLE_BAR -> { lines(back to -half, back to half); lines(front to -half, front to half) }
                MathExpr.Bracket.FLOOR -> lines(back to -half, back to half, front to half)
                MathExpr.Bracket.CEILING -> lines(front to -half, back to -half, back to half)
                MathExpr.Bracket.CURLY -> curve { t ->
                    // From the tip in the middle to a straight part, and out again at the end.
                    val far = if (t < 0) -t else t
                    val out = if (far < 0.25f) 0.5f * (1 - (1 - far / 0.25f) * (1 - far / 0.25f)) else if (far > 0.75f) 0.5f + 0.5f * ((far - 0.75f) / 0.25f) * ((far - 0.75f) / 0.25f) else 0.5f
                    back + side * depth * out to half * t
                }
                MathExpr.Bracket.NONE -> Unit
            }
        }
    }

    companion object {
        /** How one sign of LaTeX looks by itself, as text: for a list of signs to choose from. */
        fun shown(sign: String): String = SIGNS[sign] ?: PARTS[sign] ?: when {
            sign.startsWith("\\mathbb{") -> BLACKBOARD[sign.substring(8, sign.length - 1)]
            sign.startsWith("\\mathrm{") -> sign.substring(8, sign.length - 1)
            else -> NAMES[sign.drop(1)]
        } ?: sign.removePrefix("\\")

        private val PARTS = mapOf(
            "\\frac" to "a/b", "\\sqrt" to "√", "\\sum" to "∑", "\\prod" to "∏", "\\int" to "∫", "\\oint" to "∮", "\\partial" to "∂", "\\circ" to "°", "'" to "′",
            "\\bar" to "¯", "\\overline" to "¯", "\\vec" to "→", "\\overrightarrow" to "→", "\\hat" to "ˆ", "\\tilde" to "˜", "\\dot" to "˙", "\\binom" to "( )",
        ) + listOf("pmatrix" to "( )", "bmatrix" to "[ ]", "Bmatrix" to "{ }", "vmatrix" to "| |", "cases" to "{").flatMap { (kind, text) -> listOf("\\begin{$kind}" to text, "\\end{$kind}" to text) }

        /** Smaller than this, scripts of scripts cannot be read. */
        private const val SMALLEST = 9f

        private val SIGNS = mapOf(
            "+" to "+", "-" to "−", "\\pm" to "±", "\\mp" to "∓", "\\cup" to "∪", "\\cap" to "∩", "\\setminus" to "∖", "\\land" to "∧", "\\lor" to "∨",
            "\\cdot" to "·", "\\times" to "×", "*" to "∗", "\\div" to "÷", ":" to ":", "/" to "/",
            "=" to "=", "\\ne" to "≠", "<" to "<", ">" to ">", "\\le" to "≤", "\\ge" to "≥", "\\approx" to "≈", "\\sim" to "∼", "\\equiv" to "≡",
            "\\cong" to "≅", "\\propto" to "∝", "\\to" to "→", "\\mapsto" to "↦", "\\in" to "∈", "\\notin" to "∉", "\\subset" to "⊂", "\\subseteq" to "⊆",
            "\\perp" to "⊥", "\\parallel" to "∥", "\\mid" to "∣", "\\Rightarrow" to "⇒", "\\Leftrightarrow" to "⇔",
        )
        private val INTEGRAL_SIGNS = mapOf(MathExpr.Integral.Sign.ONE to "∫", MathExpr.Integral.Sign.TWO to "∬", MathExpr.Integral.Sign.THREE to "∭", MathExpr.Integral.Sign.CLOSED to "∮")
        private val LARGE_SIGNS = mapOf(MathExpr.Large.Sign.SUM to "∑", MathExpr.Large.Sign.PRODUCT to "∏", MathExpr.Large.Sign.UNION to "⋃", MathExpr.Large.Sign.INTERSECTION to "⋂")
        private val BLACKBOARD = mapOf("R" to "ℝ", "N" to "ℕ", "Z" to "ℤ", "Q" to "ℚ", "C" to "ℂ", "P" to "ℙ")
        private val NAMES: Map<String, String> = mapOf(
            "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ",
            "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ",
            "varrho" to "ϱ", "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
            "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
            "infty" to "∞", "emptyset" to "∅", "hbar" to "ℏ", "ell" to "ℓ", "nabla" to "∇", "forall" to "∀", "exists" to "∃", "dots" to "…", "cdots" to "⋯",
            "vdots" to "⋮", "ddots" to "⋱", "angle" to "∠", "triangle" to "△", "neg" to "¬", "Re" to "Re", "Im" to "Im",
        )
    }
}
