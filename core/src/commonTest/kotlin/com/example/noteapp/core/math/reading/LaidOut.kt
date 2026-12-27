package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.GlyphSize
import com.example.noteapp.core.math.MathExpr
import com.example.noteapp.core.math.MathLayout
import com.example.noteapp.core.math.MathParser
import com.example.noteapp.core.math.MathPicture
import kotlin.random.Random

/** Equations set out by [MathLayout] and cut into the signs a person would have written, with their true labels. */
internal object LaidOut {
    /** Width, and how far above and below the line, by the size of the writing. */
    private fun shape(c: Char): Triple<Float, Float, Float> = when (c) {
        in "gpqyμηγρ" -> Triple(0.45f, 0.48f, 0.22f)
        'j', 'f', 'β', 'φ', 'ψ', 'ζ', 'ξ' -> Triple(0.4f, 0.7f, 0.2f)
        in "acemnorsuvwxzαεπστω∞νκι" -> Triple(if (c in "mw") 0.7f else 0.45f, 0.48f, 0f)
        in "1ilI!|" -> Triple(0.15f, 0.7f, 0f)
        '−', '-' -> Triple(0.5f, 0.29f, -0.25f)
        '+', '±' -> Triple(0.5f, 0.52f, -0.02f)
        '=' -> Triple(0.5f, 0.38f, -0.16f)
        '<', '>', '≤', '≥', '∈', '×', '≠', '≈' -> Triple(0.5f, 0.52f, -0.02f)
        '·' -> Triple(0.08f, 0.31f, -0.23f)
        '.' -> Triple(0.08f, 0.08f, 0f)
        ',' -> Triple(0.1f, 0.1f, 0.13f)
        ':' -> Triple(0.1f, 0.45f, -0.05f)
        ';' -> Triple(0.12f, 0.45f, 0.13f)
        '→', '⇒' -> Triple(0.8f, 0.4f, -0.14f)
        '∑', '∏' -> Triple(0.7f, 0.75f, 0.25f)
        '∫', '∮' -> Triple(0.4f, 0.8f, 0.3f)
        '°' -> Triple(0.22f, 0.72f, -0.5f)
        '′' -> Triple(0.12f, 0.75f, -0.45f)
        else -> Triple(0.5f, 0.7f, 0f)
    }

    private val LABELS: Map<Char, String> = mapOf(
        '−' to "-", '·' to "\\cdot", '.' to "\\cdot", '×' to "x", '≤' to "\\le", '≥' to "\\ge", '≠' to "\\ne", '≈' to "\\approx", '∈' to "\\epsilon", '→' to "\\to", '⇒' to "\\Rightarrow",
        '±' to "\\pm", '∩' to "\\cap", '∪' to "u", '∼' to "\\sim", '∣' to "|", '∞' to "\\infty", '∇' to "\\nabla", '∂' to "\\partial", '∑' to "\\Sigma", '∏' to "\\Pi", '∫' to "\\int", '∮' to "\\oint", '°' to "0", '′' to "/", '%' to "\\%",
        'α' to "\\alpha", 'β' to "\\beta", 'γ' to "\\gamma", 'π' to "\\pi", 'λ' to "\\lambda", 'φ' to "\\phi", 'ε' to "\\epsilon", 'Δ' to "\\Delta", 'ℝ' to "\\mathbb{R}", 'σ' to "\\sigma", 'θ' to "\\theta",
        'μ' to "\\mu", 'ν' to "v", 'Ω' to "\\Omega", 'ω' to "\\omega", 'ρ' to "\\rho", 'ψ' to "\\psi", 'δ' to "\\delta", 'η' to "\\eta", 'τ' to "\\tau", 'Σ' to "\\Sigma", 'o' to "0", 'O' to "0",
    )

    val ALL_LABELS: List<String> = (LABELS.values + ('a'..'z').map(::label) + ('0'..'9').map(::label) + listOf("(", ")", "[", "]", "\\{", "\\}", "|", "/", ",", ":", "=", "+", "\\sqrt", "\\Lambda", "\\sim")).distinct()

    fun label(c: Char): String = LABELS[c] ?: c.toString().let { if (it.lowercase() in SignShape.EITHER_CASE) it.lowercase() else it }

    class Mark(val label: String, val box: Box)

    fun marks(latex: String, size: Float = 40f): List<Mark> {
        val layout = MathLayout { text, s, _ ->
            val shapes = text.map(::shape)
            GlyphSize(shapes.sumOf { (it.first + GAP) * s.toDouble() }.toFloat(), shapes.maxOf { it.second } * s, shapes.maxOf { it.third } * s)
        }
        val picture = layout.picture(MathParser().parseLines(latex).map { checkNotNull(it.orNull()) { latex } }, size)
        val marks = ArrayList<Mark>()
        val lines = ArrayList<MathPicture.Line>()
        for (mark in picture.marks) when (mark) {
            is MathPicture.Text -> {
                var x = mark.x
                for (c in mark.text) {
                    val (width, above, below) = shape(c)
                    marks += Mark(label(c), Box(x + GAP / 2 * mark.size, mark.y - above * mark.size, x + (GAP / 2 + width) * mark.size, mark.y + below * mark.size))
                    x += (width + GAP) * mark.size
                }
            }
            is MathPicture.Line -> lines += mark
        }
        var i = 0
        while (i < lines.size) {
            val (x, y) = lines[i].x to lines[i].y
            var box = Box(x.min(), y.min(), x.max(), y.max())
            val flat = x.size == 2 && y[0] == y[1]
            val label = when {
                flat && lines.getOrNull(i + 1)?.x?.size == 3 -> { i++; val tip = lines[i]; box += Box(tip.x.min(), tip.y.min(), tip.x.max(), tip.y.max()); "\\to" }
                flat -> "-"
                x.size == 2 -> "|"
                x.size == 3 -> "\\Lambda"
                x.size == 5 -> "\\sqrt"
                x.size == 4 -> if (x[0] > x[1]) "[" else "]"
                // A round one goes straight to its middle; a curly one has its tip there.
                else -> { val (end, middle, quarter) = Triple(x[0], x[12], x[4]); val curly = (quarter - middle) * (end - quarter) > 0 && kotlin.math.abs(quarter - middle) < 0.9f * kotlin.math.abs(end - middle) && x[4] == x[6]; if (curly) (if (end > middle) "\\{" else "\\}") else if (end > middle) "(" else ")" }
            }
            marks += Mark(label, box)
            i++
        }
        return marks
    }

    /** As [marks], but each a little out of place and out of size: [off] of the size of the writing. */
    fun signs(latex: String, off: Float = 0f, random: Random = Random(1), size: Float = 40f): List<WrittenSign> = marks(latex, size).mapIndexed { i, mark ->
        fun some() = (random.nextFloat() * 2 - 1) * off * minOf(size, maxOf(mark.box.height, mark.box.width) * 1.4f)
        val (dx, dy) = some() to some()
        val (w, h) = some() / 2 to some() / 2
        val b = mark.box
        WrittenSign(listOf("s$i"), Box(b.left + dx - w, b.top + dy - h, maxOf(b.right + dx + w, b.left + dx - w + 0.5f), maxOf(b.bottom + dy + h, b.top + dy - h + 0.5f)), listOf(SymbolGuess(mark.label, 0.9f)))
    }

    private const val GAP = 0.08f
}
