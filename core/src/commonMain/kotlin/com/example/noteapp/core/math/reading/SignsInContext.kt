package com.example.noteapp.core.math.reading

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Weighs what the network says of a shape against what it cannot see: how often a sign is written at all, how
 * large it is beside the others, and whether it stands on their line or hangs below it. By its shape alone a 9 is a g
 * and a q, and an n is an η.
 */
internal object SignsInContext {

    fun weigh(signs: List<WrittenSign>, size: Float): List<WrittenSign> {
        val common = signs.map { sign ->
            if (sign.label != "\\subset" || sign.said != null) again(sign) { commonness(it) }
            else if (isBetweenSets(sign, signs)) sign
            else again(orLetter(sign)) { commonness(it) }
        }
        return common.map { sign ->
            val line = lineBeside(sign, common, size)
            val hung = if (sign.said == null) lineBefore(sign, common, size)?.let { hanging(sign, it, size) } else null
            hung ?: again(sign) { fit(it, sign.box, line, size) }
        }
    }

    /** The line of the sign that [sign] follows, also when it is wholly below that one. */
    private fun lineBefore(sign: WrittenSign, all: List<WrittenSign>, size: Float): Float? = all.filter { other ->
        val measure = SignShape.of(other.label)
        other !== sign && measure != null && other.box.height > size * 0.4f && other.box.right < sign.box.x + size * 0.1f && sign.box.left - other.box.right < size * 0.8f &&
            other.box.bottom > sign.box.top - size * 0.35f && other.box.top < sign.box.top
    }.maxByOrNull { it.box.right }?.let { it.box.bottom - SignShape.of(it.label)!!.below * size }

    /** What only begins at the line and goes down from there: a comma, however long it is, or with a dot above it. */
    private fun hanging(sign: WrittenSign, line: Float, size: Float): WrittenSign? {
        val box = sign.box
        val mark = when {
            box.height < size * 0.12f || box.height > size || box.width > box.height * 0.8f -> return null
            sign.label in STROKES && box.top > line - size * 0.22f && box.bottom > line + size * 0.12f -> ","
            (sign.label == "i" || sign.label == "j") && box.bottom > line + size * 0.15f && box.y > line - size * 0.15f -> ";"
            else -> return null
        }
        return sign.with(listOf(SymbolGuess(mark, 0.85f)) + sign.guesses.filter { it.label != mark }.map { SymbolGuess(it.label, it.chance * 0.15f) })
    }

    private val STROKES = setOf(",", "/", "1", "I", "l", "|", "(", ")", "\\setminus")

    /** What it costs to take something for a sign that is hardly ever written. */
    fun strangeness(label: String): Double = max(0f, ln(2f / commonness(label))) * 0.35

    /** An open c is all but the same as the sign for a subset, which stands between two sets. */
    private fun orLetter(sign: WrittenSign): WrittenSign {
        val rest = sign.guesses.filter { it.label != "c" }.map { SymbolGuess(it.label, it.chance * 0.5f) }
        return sign.with((listOf(SymbolGuess("c", 1 - rest.sumOf { it.chance.toDouble() }.toFloat())) + rest).sortedByDescending { it.chance })
    }

    private fun isBetweenSets(sign: WrittenSign, all: List<WrittenSign>): Boolean {
        fun isSet(it: WrittenSign?) = it != null && (it.label.length == 1 && it.label[0] in 'A'..'Z' || it.label.startsWith("\\mathbb") || it.label == "\\emptyset")
        return isSet(all.filter { it.box.x < sign.box.left }.maxByOrNull { it.box.x }) || isSet(all.filter { it.box.x > sign.box.right }.minByOrNull { it.box.x })
    }

    /** With each chance times [by], all of them together what they were. */
    private fun again(sign: WrittenSign, by: (String) -> Float): WrittenSign {
        val chances = sign.guesses.map { it.chance * by(it.label) }
        val sum = chances.sum()
        if (sum <= 0f) return sign
        val whole = sign.guesses.sumOf { it.chance.toDouble() }.toFloat()
        return sign.with(sign.guesses.mapIndexed { i, it -> SymbolGuess(it.label, chances[i] / sum * whole) }.sortedByDescending { it.chance })
    }

    /** Where the signs right beside [sign] stand, or null when none of them says. */
    private fun lineBeside(sign: WrittenSign, all: List<WrittenSign>, size: Float): Float? {
        val lines = all.filter { it !== sign && it.guesses[0].chance > 0.5f }.mapNotNull { other ->
            val gap = max(other.box.left - sign.box.right, sign.box.left - other.box.right)
            val shared = min(other.box.bottom, sign.box.bottom) - max(other.box.top, sign.box.top)
            if (gap > size * 1.3f || gap < -size * 0.3f || shared < 0.5f * min(other.box.height, sign.box.height)) return@mapNotNull null
            val measure = SignShape.of(other.label)
            val line = when {
                other.label in AXIAL -> other.box.y + SignShape.AXIS * size
                // One that is small may be an index, and stands elsewhere.
                measure == null || other.box.height < measure.height * size * 0.75f -> return@mapNotNull null
                else -> other.box.bottom - measure.below * size
            }
            gap to line
        }.sortedBy { it.first }.take(3).map { it.second }.sorted()
        return lines.getOrNull(lines.size / 2)
    }

    /** From 0 to 1: how well something of this size and place can be a [label]. */
    fun fit(label: String, box: Box, line: Float?, size: Float): Float {
        val height = max(box.height, 0.001f) / size
        val measure = SignShape.of(label)
        if (measure == null) {
            val (least, most) = HEIGHTS[label] ?: return NEUTRAL
            val off = when { height < least -> ln(least / height); height > most -> ln(height / most); else -> 0f }
            return NEUTRAL * exp(-min(off, 1f) * 2.5f)
        }
        fun cost(scale: Float) = min(abs(ln(height / (measure.height * scale))), 1f) * STRICT
        // An index or exponent: smaller, and not on the line.
        val raised = if (line == null) 1f else line / size - (box.bottom / size - measure.below * 0.68f)
        val script = cost(0.68f) + (if (raised > 0.2f || raised < -0.08f) 0.45f else 1.2f)
        val large = if (label in SignShape.EITHER_CASE && label != "p" || label == "\\epsilon") min(cost(1f), abs(ln(height / SignShape.CAPITAL)) * STRICT + 0.1f) else cost(1f)
        val off = if (line == null) 0f else min(abs(box.bottom / size - measure.below - line / size), 0.5f) * 7f
        return exp(-min(large + off, script))
    }

    /** What it costs that something is much larger than a [label] is written: two brackets back to back are no x. */
    fun tooLarge(label: String, box: Box, size: Float): Double {
        val measure = SignShape.of(label)
        if (measure == null || label in SignShape.BIG) return 0.0
        val most = (if (label in SignShape.EITHER_CASE) SignShape.CAPITAL else measure.height) * size * 1.9f
        return if (box.height > most) ln(box.height / most) * 6.0 else 0.0
    }

    /** What has no place of its own is neither helped nor harmed. */
    private const val NEUTRAL = 0.6f
    private const val STRICT = 2.6f

    private val AXIAL = setOf("-", "+", "=", "\\pm")

    /** The least and greatest height of what is not a letter, in sizes of the writing. */
    private val HEIGHTS: Map<String, Pair<Float, Float>> = buildMap {
        for (it in listOf(",", "/")) put(it, 0.08f to (if (it == ",") 0.4f else 9f))
        put("\\cdot", 0f to 0.25f)
        for (it in listOf("(", ")", "[", "]", "\\{", "\\}", "|", "\\int", "\\oint")) put(it, 0.6f to 99f)
        for (it in listOf("\\subset", "\\subseteq", "<", ">", "\\propto")) put(it, 0.2f to 0.6f)
    }

    /**
     * How often a sign is written, roughly: in school and university maths, by judgement and not counted. It only
     * settles what the shape leaves open, so it need not be exact.
     */
    fun commonness(label: String): Float = COMMON[label] ?: if (label.length == 1) 1f else 0.4f

    private val COMMON: Map<String, Float> = buildMap {
        for (it in "0123456789") put(it.toString(), 2f)
        for (it in listOf("x", "=", "-", "+", "(", ")")) put(it, 3f)
        for (it in listOf("a", "b", "c", "n", "y", "\\cdot", "\\sqrt")) put(it, 2f)
        for (it in listOf("g", "q", "|", "I", "l", ";", "!", "j", "J")) put(it, 0.7f)
        for (it in listOf("\\pi", "\\alpha", "\\beta", "\\int", "\\le", "\\ge", "\\to", "\\Delta", "\\epsilon", "\\Sigma", "\\Pi", "\\lambda", "\\nabla", "\\infty", "\\partial", "\\%", "\\pm")) put(it, 0.8f)
        for (it in listOf("\\zeta", "\\xi", "\\Xi", "\\propto", "\\subseteq", "\\phi", "\\Lambda", "\\sim", "\\cap", "\\gamma", "\\setminus", "\\mp", "\\cong", "\\perp", "\\hbar", "\\neg", "\\emptyset", "\\mapsto")) put(it, 0.12f)
        put("\\eta", 0.02f)
        put("Y", 0.6f)
        put("\\subset", 0.03f)
        put("f", 2f)
        put("<", 0.5f)
        put(">", 0.5f)
        for (it in listOf("\\mathbb{R}", "\\mathbb{N}", "\\mathbb{Z}", "\\mathbb{Q}", "\\mathbb{C}")) put(it, 0.2f)
    }
}
