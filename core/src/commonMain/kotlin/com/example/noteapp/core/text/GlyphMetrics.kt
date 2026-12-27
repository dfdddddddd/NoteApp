package com.example.noteapp.core.text

/**
 * How wide text is, and how tall a line of it is.
 *
 * ## The fifth seam
 *
 * The shared core cannot measure text. It has no fonts, no rasteriser and - deliberately - no
 * `expect`/`actual` declarations, so this joins the clock, the filesystem, the DEFLATE codec and
 * the SQL driver as something the platform hands in. Android implements it over
 * `android.graphics.Paint`; a test uses [FixedGlyphMetrics], whose advances are arithmetic.
 *
 * ## What that does and does not buy
 *
 * Everything that *decides* anything - where a line breaks, how a paragraph is aligned, where the
 * caret goes for a given tap, how tall a table row has to be - is shared code with a test. What
 * stays unverified in this module is the one thing that genuinely needs a font: whether a
 * particular sentence in a particular face wraps where a user expects. That is checked on a
 * device, not here.
 *
 * ## Why the batch form
 *
 * [advances] fills an array rather than returning one width per call. Measuring a 2 000-character
 * paragraph a character at a time through a platform boundary is the difference between one call
 * and two thousand, and text layout happens on every reflow.
 */
interface GlyphMetrics {

    /**
     * Writes the advance of each UTF-16 code unit of `text[from until to]` into [into], starting
     * at index 0.
     *
     * One entry per code unit, not per character. The second half of a surrogate pair and every
     * combining mark gets an advance of zero, so that a prefix sum over any range of code units is
     * the correct width of that range - which is what makes caret positioning a lookup rather
     * than a re-measure. [into] must have room for `to - from` entries.
     */
    fun advances(text: String, from: Int, to: Int, style: MetricsKey, into: FloatArray)

    /** Vertical metrics of a line set in [style], independent of its content. */
    fun lineMetrics(style: MetricsKey): LineMetrics

    /**
     * Width of a whole string, when the per-code-unit breakdown is not needed.
     *
     * Default implementation sums [advances]; a platform that can measure a run in one call
     * should override it, because list markers and table headers ask for exactly this.
     */
    fun measure(text: String, style: MetricsKey): Float {
        if (text.isEmpty()) return 0f
        val buffer = FloatArray(text.length)
        advances(text, 0, text.length, style, buffer)
        var total = 0f
        for (value in buffer) total += value
        return total
    }
}

/**
 * Vertical metrics, in points, all positive.
 *
 * [ascent] is measured up from the baseline and [descent] down from it, which is the opposite sign
 * convention from `android.graphics.Paint` - converted at the boundary so that nothing in the
 * shared engine has to remember which way is up.
 */
data class LineMetrics(
    val ascent: Float,
    val descent: Float,
    /** Extra space between consecutive lines, before any line-height multiple. */
    val leading: Float = 0f,
) {
    /** Natural height of one line: ascent + descent + leading. */
    val height: Float get() = ascent + descent + leading

    companion object {
        /** Guards against a platform reporting nonsense, which would make a line of zero height. */
        fun of(ascent: Float, descent: Float, leading: Float = 0f): LineMetrics = LineMetrics(
            // The `+ 0f` turns negative zero into zero. A platform that reports an ascent of
            // -0.0 - which happens when a font has no metrics at all - would otherwise pass the
            // coerce unchanged and surface as a height of -0.0, equal to zero in arithmetic but
            // not to Float.equals.
            ascent = ascent.coerceAtLeast(0f) + 0f,
            descent = descent.coerceAtLeast(0f) + 0f,
            leading = leading.coerceAtLeast(0f) + 0f,
        )
    }
}

/**
 * Deterministic metrics: every glyph the same fraction of the point size.
 *
 * Two jobs. In tests it makes layout arithmetic exact, so a test can assert that a line holds
 * precisely eleven characters rather than asserting something vague about a real font. In
 * production it is the fallback when no platform metrics have been supplied, which keeps the core
 * usable - a note still paginates and a PDF still has the right number of pages - rather than
 * throwing on a platform that has not implemented the seam yet.
 *
 * The proportions are those of a typical monospaced face, so the fallback is wrong by a believable
 * margin rather than absurdly.
 */
class FixedGlyphMetrics(
    private val advanceRatio: Float = DEFAULT_ADVANCE_RATIO,
    private val ascentRatio: Float = DEFAULT_ASCENT_RATIO,
    private val descentRatio: Float = DEFAULT_DESCENT_RATIO,
    private val leadingRatio: Float = 0f,
    /** Bold is slightly wider, as it is in a real face; set to 1 to make bold free. */
    private val boldFactor: Float = 1f,
) : GlyphMetrics {

    override fun advances(
        text: String,
        from: Int,
        to: Int,
        style: MetricsKey,
        into: FloatArray,
    ) {
        val width = style.sizePoints * advanceRatio * (if (style.bold) boldFactor else 1f)
        var out = 0
        var index = from
        while (index < to) {
            val char = text[index]
            into[out] = when {
                // A trailing surrogate is the second half of one character: the pair has one
                // advance between them, carried by the leading surrogate.
                char.isLowSurrogate() -> 0f
                isZeroWidth(char) -> 0f
                else -> width
            }
            out += 1
            index += 1
        }
    }

    override fun lineMetrics(style: MetricsKey): LineMetrics = LineMetrics.of(
        ascent = style.sizePoints * ascentRatio,
        descent = style.sizePoints * descentRatio,
        leading = style.sizePoints * leadingRatio,
    )

    companion object {
        const val DEFAULT_ADVANCE_RATIO: Float = 0.6f
        const val DEFAULT_ASCENT_RATIO: Float = 0.8f
        const val DEFAULT_DESCENT_RATIO: Float = 0.2f

        /**
         * Characters that take no horizontal room.
         *
         * Combining marks and the zero-width family. Not an exhaustive Unicode property lookup -
         * that is the platform's job and a real face reports it - but enough that an accent or a
         * zero-width joiner does not widen a line in a test or in the fallback.
         */
        fun isZeroWidth(char: Char): Boolean = when (char.code) {
            in 0x0300..0x036F, // combining diacritical marks
            in 0x1AB0..0x1AFF,
            in 0x20D0..0x20FF, // combining marks for symbols
            in 0xFE00..0xFE0F, // variation selectors
            in 0xFE20..0xFE2F,
            0x200B, 0x200C, 0x200D, 0x2060, 0xFEFF,
            -> true

            else -> false
        }
    }
}
