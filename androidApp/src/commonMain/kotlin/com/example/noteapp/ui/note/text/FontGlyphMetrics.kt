package com.example.noteapp.ui.note.text

import com.example.noteapp.core.text.FontFamily
import com.example.noteapp.core.text.GlyphMetrics
import com.example.noteapp.core.text.LineMetrics
import com.example.noteapp.core.text.MetricsKey
import com.example.noteapp.graphics.Face
import com.example.noteapp.graphics.GlyphPaint
import com.example.noteapp.graphics.advances
import com.example.noteapp.graphics.glyphPaint
import com.example.noteapp.graphics.lineShape
import com.example.noteapp.graphics.widthOf

/**
 * [GlyphMetrics] over the platform's own fonts.
 *
 * The platform half of the shared text engine's one seam. Everything that decides anything about
 * text layout is in the core; this answers the single question the core cannot: how wide is this
 * string in this face at this size.
 *
 * ## Measuring in points, not pixels
 *
 * The paint is set to a text size in *points*, with no density factor, so the advances come back
 * in points and the layout engine stays in document coordinates. Scale is applied once, as a canvas
 * transform, exactly as it is for ink. Measuring in pixels instead would make the text reflow
 * whenever the user zoomed, which is both wrong and slow.
 *
 * ## Caching
 *
 * One paint per [MetricsKey] and one [LineMetrics] per key. A page of body text asks for the same
 * two or three keys thousands of times, and measuring on a fresh paint is far more
 * expensive than on a reused one because the typeface lookup and the metrics are recomputed.
 *
 * ## What this does not do
 *
 * [advances] reports advances per UTF-16 code unit without shaping. For Latin, Greek,
 * Cyrillic and CJK that is correct. For Arabic, Hebrew, and the Indic scripts it is not: those need
 * contextual shaping and bidirectional reordering, which the shared engine does not do either. See
 * [com.example.noteapp.core.text.LineBreaker] for the statement of that limit. Ligatures and
 * kerning pairs are also lost, which costs a little typographic quality in Latin text and nothing
 * in correctness.
 */
class FontGlyphMetrics : GlyphMetrics {

    private val paints = HashMap<MetricsKey, GlyphPaint>()
    private val lineMetrics = HashMap<MetricsKey, LineMetrics>()

    override fun advances(
        text: String,
        from: Int,
        to: Int,
        style: MetricsKey,
        into: FloatArray,
    ) {
        if (to > from) paintFor(style).advances(text, from, to, into)
    }

    override fun lineMetrics(style: MetricsKey): LineMetrics = lineMetrics.getOrPut(style) {
        val (ascent, descent, leading) = paintFor(style).lineShape()
        LineMetrics.of(ascent = ascent, descent = descent, leading = leading)
    }

    /** One call rather than a sum over the advances, which is what the interface's note about overriding this is for. */
    override fun measure(text: String, style: MetricsKey): Float =
        if (text.isEmpty()) 0f else paintFor(style).widthOf(text)

    /** Drops the caches. For a font or theme change. */
    fun clear() {
        paints.clear()
        lineMetrics.clear()
    }

    /**
     * The paint for a style, also used by the renderer so that what is measured is what is drawn.
     *
     * Returned rather than copied: the renderer sets colour and effects on it per draw, and both
     * happen on the same thread. A copy per draw would allocate on the frame path.
     */
    fun paintFor(style: MetricsKey): GlyphPaint = paints.getOrPut(style) {
        val face = when (style.fontFamily) {
            FontFamily.SERIF -> Face.SERIF
            FontFamily.SANS_SERIF -> Face.SANS_SERIF
            FontFamily.MONOSPACE -> Face.MONOSPACE
            // No platform has a cursive face that is always there; its default is closer to the intent
            // than forcing a serif one.
            else -> Face.DEFAULT
        }
        // Points, deliberately: see the class note.
        glyphPaint(face, style.bold, style.italic, style.sizePoints)
    }
}
