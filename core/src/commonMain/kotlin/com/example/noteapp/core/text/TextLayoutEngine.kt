package com.example.noteapp.core.text

/**
 * Turns paragraphs into placed lines.
 *
 * ## Why this is shared code
 *
 * Line breaking is the part of text that users notice when it is wrong and that is impossible to
 * check by eye once a document is long. It is also pure arithmetic over advances and a break table,
 * so with the metrics injected ([GlyphMetrics]) every rule here is a test rather than a thing to
 * try on a tablet: that a word too long for the measure breaks mid-word rather than vanishing,
 * that justification leaves the last line alone, that a list marker does not eat the first word,
 * that a bounded frame reports where its continuation starts.
 *
 * ## Guarantees the rest of the app relies on
 *
 * * Every paragraph produces **at least one line**, including an empty one - a blank line is a
 *   real thing in a document and the caret has to have somewhere to sit.
 * * A bounded frame places **at least one line** even if that line is taller than the frame, so a
 *   chain of continuation frames always advances rather than looping.
 * * Line ranges **tile the paragraph**: the first starts at 0, each starts where the previous
 *   ended, and the last ends at the paragraph's length. Caret arithmetic depends on there being no
 *   gaps.
 */
class TextLayoutEngine(private val metrics: GlyphMetrics) {

    fun layout(
        paragraphs: List<RichParagraph>,
        constraints: TextConstraints,
    ): TextLayout {
        if (paragraphs.isEmpty()) {
            return TextLayout(
                lines = emptyList(),
                paragraphs = paragraphs,
                widthPoints = constraints.widthPoints,
                heightPoints = 0f,
                overflowFrom = null,
            )
        }

        val frameWidth = constraints.usableWidthPoints
        val lines = mutableListOf<LaidOutLine>()
        val numbering = ListNumbering()
        var y = 0f
        var overflow: TextPosition? = null

        paragraphLoop@ for ((index, paragraph) in paragraphs.withIndex()) {
            val paragraphMetrics = paragraph.style.metrics()
            val resolvedBase = paragraph.style.resolvedCharacter(constraints.base)
            val marker = numbering.markerFor(paragraph, resolvedBase, metrics)

            val indentStart = paragraphMetrics.indentPoints.coerceAtLeast(0f)
            val indentEnd = paragraphMetrics.indentEndPoints.coerceAtLeast(0f)
            // A frame narrower than its own indents would give a negative measure, so the measure
            // is floored instead - the text spills rather than the layout failing.
            val fullMeasure = (frameWidth - indentStart - indentEnd)
                .coerceAtLeast(MIN_MEASURE_POINTS)
            val firstMeasure = (fullMeasure - paragraphMetrics.firstLineIndentPoints)
                .coerceAtLeast(MIN_MEASURE_POINTS)

            y += paragraphMetrics.spaceBeforePoints

            val text = paragraph.text
            val spans = paragraph.resolvedSpans(constraints.base)
            val advances = advancesOf(text, spans, resolvedBase)

            var from = 0
            var isFirst = true
            while (true) {
                val measure = if (isFirst) firstMeasure else fullMeasure
                val breakAt = if (text.isEmpty()) 0 else findBreak(text, advances, from, measure)
                val isLast = breakAt >= text.length
                val line = place(
                    paragraph = paragraph,
                    paragraphIndex = index,
                    from = from,
                    to = breakAt,
                    advances = advances,
                    spans = spans,
                    resolvedBase = resolvedBase,
                    paragraphMetrics = paragraphMetrics,
                    measure = measure,
                    indentStart = indentStart +
                        (if (isFirst) paragraphMetrics.firstLineIndentPoints else 0f),
                    topPoints = y,
                    isFirstOfParagraph = isFirst,
                    isLastOfParagraph = isLast,
                    marker = if (isFirst) marker else null,
                )

                val fits = constraints.maxHeightPoints == null ||
                    y + line.heightPoints <= constraints.maxHeightPoints + HEIGHT_EPSILON
                if (!fits && lines.isNotEmpty()) {
                    overflow = TextPosition(index, from)
                    break@paragraphLoop
                }

                lines += line
                y += line.heightPoints
                if (isLast) break
                from = breakAt
                isFirst = false
            }

            y += paragraphMetrics.spaceAfterPoints
        }

        return TextLayout(
            lines = lines,
            paragraphs = paragraphs,
            widthPoints = constraints.widthPoints,
            heightPoints = y,
            overflowFrom = overflow,
        )
    }

    /**
     * Height the paragraphs would take at this width, without keeping the lines.
     *
     * What a table cell asks in order to size its row, and what a growing text box asks in order
     * to size itself. Laying out twice would be the obvious implementation and is what this
     * avoids: a table of twenty cells would otherwise lay out forty times per edit.
     */
    fun measureHeight(paragraphs: List<RichParagraph>, constraints: TextConstraints): Float =
        layout(paragraphs, constraints.copy(maxHeightPoints = null)).heightPoints

    /** Per-code-unit advances for the whole paragraph, one platform call per style span. */
    private fun advancesOf(
        text: String,
        spans: List<ResolvedSpan>,
        resolvedBase: ResolvedCharacterStyle,
    ): FloatArray {
        val advances = FloatArray(text.length)
        if (text.isEmpty()) return advances
        if (spans.isEmpty()) {
            metrics.advances(text, 0, text.length, resolvedBase.metrics, advances)
            return advances
        }
        val scratch = FloatArray(text.length)
        for (span in spans) {
            if (span.length <= 0) continue
            metrics.advances(text, span.from, span.to, span.style.metrics, scratch)
            for (offset in 0 until span.length) {
                advances[span.from + offset] = scratch[offset]
            }
        }
        return advances
    }

    /**
     * Where the line starting at [from] ends.
     *
     * Fills to the measure, then steps back to the last break opportunity. Spaces at the end of a
     * line hang past the margin rather than forcing a wrap, which is why a space never ends the
     * fitting loop.
     */
    private fun findBreak(
        text: String,
        advances: FloatArray,
        from: Int,
        measure: Float,
    ): Int {
        var width = 0f
        var fit = from
        var index = from
        while (index < text.length) {
            width += advances[index]
            index += 1
            if (LineBreaker.classOf(text[index - 1]) == LineBreaker.Class.SPACE) {
                // Hangs: a line may always end with spaces, however wide they are.
                fit = index
                continue
            }
            if (width <= measure + WIDTH_EPSILON) fit = index else break
        }
        if (fit >= text.length) return text.length

        // Nothing fit at all: force one cluster, or a measure narrower than a single glyph would
        // produce an empty line and loop forever.
        if (fit <= from) return GraphemeBreaker.next(text, from).coerceAtLeast(from + 1)

        val opportunity = LineBreaker.lastOpportunityBefore(text, from, fit)
        if (opportunity > from) return opportunity
        // No break opportunity in the line: a word longer than the measure. Breaking mid-word is
        // the only option that keeps the text visible, and it breaks on a cluster boundary so a
        // combining mark never ends up alone on the next line.
        return GraphemeBreaker.alignToClusterStart(text, fit).coerceAtLeast(
            GraphemeBreaker.next(text, from),
        )
    }

    /** Measures and positions one line. */
    private fun place(
        paragraph: RichParagraph,
        paragraphIndex: Int,
        from: Int,
        to: Int,
        advances: FloatArray,
        spans: List<ResolvedSpan>,
        resolvedBase: ResolvedCharacterStyle,
        paragraphMetrics: ParagraphMetrics,
        measure: Float,
        indentStart: Float,
        topPoints: Float,
        isFirstOfParagraph: Boolean,
        isLastOfParagraph: Boolean,
        marker: LineMarker?,
    ): LaidOutLine {
        val text = paragraph.text
        val lineAdvances = FloatArray(maxOf(0, to - from))
        for (index in from until to) lineAdvances[index - from] = advances[index]

        val trailing = LineBreaker.trailingSpaceCount(text, from, to)
        var inkWidth = 0f
        for (index in from until to - trailing) inkWidth += advances[index]

        // Vertical metrics come from the tallest style on the line, so a line with one large word
        // in it is as tall as that word rather than clipping it.
        var ascent = 0f
        var descent = 0f
        val onLine = spans.filter { it.to > from && it.from < to }
            .ifEmpty { listOf(ResolvedSpan(from, to, resolvedBase)) }
        for (span in onLine) {
            val spanMetrics = metrics.lineMetrics(span.style.metrics)
            val shift = span.style.baselineOffsetPoints
            ascent = maxOf(ascent, spanMetrics.ascent - shift)
            descent = maxOf(descent, spanMetrics.descent + shift)
        }
        if (ascent <= 0f && descent <= 0f) {
            val fallback = metrics.lineMetrics(resolvedBase.metrics)
            ascent = fallback.ascent
            descent = fallback.descent
        }
        val natural = ascent + descent
        val height = natural * paragraphMetrics.lineHeightMultiple
        // The extra the line-height multiple adds is split above and below, as it is in CSS, so
        // raising the line height does not push the text off its own first line.
        val extra = (height - natural) / 2f
        val baseline = topPoints + extra + ascent

        val spaceCount = countSpaces(text, from, to - trailing)
        val slack = measure - inkWidth
        val justify = paragraph.style.resolvedAlign == TextAlign.JUSTIFY &&
            !isLastOfParagraph &&
            spaceCount > 0 &&
            slack > 0f
        val justifySpace = if (justify) slack / spaceCount else 0f

        val alignmentOffset = when (paragraph.style.resolvedAlign) {
            TextAlign.START, TextAlign.JUSTIFY -> 0f
            TextAlign.CENTER -> (slack / 2f).coerceAtLeast(0f)
            TextAlign.END -> slack.coerceAtLeast(0f)
        }
        val startX = indentStart + alignmentOffset

        val segments = mutableListOf<LineSegment>()
        var segmentX = startX
        for (span in onLine) {
            val lower = maxOf(span.from, from)
            val upper = minOf(span.to, to)
            if (upper <= lower) continue
            var width = 0f
            for (index in lower until upper) {
                width += advances[index]
                if (justifySpace != 0f &&
                    LineBreaker.classOf(text[index]) == LineBreaker.Class.SPACE &&
                    index < to - trailing
                ) {
                    width += justifySpace
                }
            }
            segments += LineSegment(lower, upper, span.style, segmentX, width)
            segmentX += width
        }

        // The marker hangs to the left of the text, in the indent the list level created.
        val placedMarker = marker?.let {
            LineMarker(
                text = it.text,
                style = it.style,
                xPoints = (startX - it.widthPoints - MARKER_GAP_POINTS).coerceAtLeast(0f),
                widthPoints = it.widthPoints,
                kind = it.kind,
                checked = it.checked,
            )
        }

        return LaidOutLine(
            paragraphIndex = paragraphIndex,
            from = from,
            to = to,
            topPoints = topPoints,
            baselinePoints = baseline,
            heightPoints = height,
            ascentPoints = ascent,
            startXPoints = startX,
            inkWidthPoints = inkWidth,
            isFirstOfParagraph = isFirstOfParagraph,
            isLastOfParagraph = isLastOfParagraph,
            justifySpacePoints = justifySpace,
            spaceCount = spaceCount,
            marker = placedMarker,
            segments = segments,
            advances = lineAdvances,
        )
    }

    private fun countSpaces(text: String, from: Int, to: Int): Int {
        var count = 0
        for (index in from until to) {
            if (LineBreaker.classOf(text[index]) == LineBreaker.Class.SPACE) count += 1
        }
        return count
    }

    companion object {
        /** Gap between a list marker and the text it introduces. */
        const val MARKER_GAP_POINTS: Float = 6f

        /** Floor on a line's measure. See the note where it is applied. */
        const val MIN_MEASURE_POINTS: Float = 4f

        /**
         * Tolerance on the fitting comparison.
         *
         * Advances are floats summed left to right, so the width of a line that exactly fills the
         * measure can land a hair over it. Without this, a paragraph set to precisely its own
         * measure wraps its last character, which is the classic one-character-orphan bug.
         */
        const val WIDTH_EPSILON: Float = 0.01f

        /** The same tolerance for the frame-height comparison. */
        const val HEIGHT_EPSILON: Float = 0.01f
    }
}

/**
 * Running list numbers, across the paragraphs of one frame, as the layout needs them.
 *
 * The counting itself is [ListCounter], shared with the exporters so a printed or exported list
 * says what the screen says.
 */
private class ListNumbering {
    private val counter = ListCounter()

    fun markerFor(
        paragraph: RichParagraph,
        resolvedBase: ResolvedCharacterStyle,
        metrics: GlyphMetrics,
    ): LineMarker? {
        val style = paragraph.style
        val item = counter.next(style) ?: return null
        val resolved = style.character.resolveAgainst(resolvedBase)
        val width = if (item.text.isEmpty()) {
            // A checkbox is drawn, not set, so its width comes from the text size rather than from
            // measuring a glyph that may not exist in the font.
            resolved.sizePoints * CHECKBOX_SIZE_RATIO
        } else {
            metrics.measure(item.text, resolved.metrics)
        }
        return LineMarker(
            text = item.text,
            style = resolved,
            xPoints = 0f,
            widthPoints = width,
            kind = style.listKind,
            checked = style.checked,
        )
    }

    /** Bullet glyphs by depth, as a word processor cycles them. */
    companion object {
        const val CHECKBOX_SIZE_RATIO: Float = 0.85f
    }
}
