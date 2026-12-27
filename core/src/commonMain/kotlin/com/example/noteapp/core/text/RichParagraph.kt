package com.example.noteapp.core.text

import kotlinx.serialization.Serializable

/**
 * A span of text carrying one set of character overrides.
 *
 * `[from, to)`, half-open, in the same indices the [String] uses. Half-open is not an arbitrary
 * choice: a cursor sits *between* characters, so an insertion point and a run boundary have to be
 * the same kind of number, and closed ranges make every adjacency test an off-by-one hazard.
 */
@Serializable
data class StyleRun(
    val from: Int,
    val to: Int,
    val style: CharacterStyle,
) {
    val length: Int get() = to - from
    val isEmpty: Boolean get() = to <= from

    fun shifted(by: Int): StyleRun = StyleRun(from + by, to + by, style)

    /** This run clipped to `[start, end)`, or null if nothing is left. */
    fun clippedTo(start: Int, end: Int): StyleRun? {
        val lower = maxOf(from, start)
        val upper = minOf(to, end)
        return if (upper > lower) StyleRun(lower, upper, style) else null
    }

    operator fun contains(index: Int): Boolean = index >= from && index < to
}

/**
 * One paragraph: its text, its character runs, and its own paragraph formatting.
 *
 * ## Why a paragraph is the unit
 *
 * This is the object that gets stored, and it is the reason typing in a long note is affordable.
 * The document model has exactly two operations - create an object and set a field - so there is no
 * character-level edit to record. A text body stored as one field would therefore be rewritten in
 * full on every keystroke; a 40-page chapter would put 80 kB in the journal per letter typed.
 * Storing a paragraph per object makes a keystroke rewrite one paragraph, which is the granularity
 * at which the existing log is already the right shape: `parent`, `order` and `deleted` give
 * paragraph insertion, reordering and deletion with no new machinery at all.
 *
 * The bill for that choice falls in milestone 13. Two people typing in the *same* paragraph at the
 * same time resolve last-writer-wins over the whole paragraph rather than merging letter by letter.
 * Genuine concurrent text editing needs a sequence CRDT, which is a change to the format rather
 * than a layer above it. For one person across several devices - which is what milestone 9 sync
 * actually needs - paragraph granularity converges correctly.
 *
 * ## Invariants
 *
 * [runs] is always sorted, non-overlapping, non-empty, inside the text, and free of adjacent runs
 * with equal styles. Every operation here returns a paragraph with those invariants restored, so
 * nothing downstream has to check. [normalised] is what restores them, and it is also what keeps
 * the stored form small: typing a word in bold produces one run, not seven.
 */
@Serializable
data class RichParagraph(
    val text: String = "",
    val runs: List<StyleRun> = emptyList(),
    val style: ParagraphStyle = ParagraphStyle.BODY,
) {
    val length: Int get() = text.length
    val isEmpty: Boolean get() = text.isEmpty()

    /**
     * Character overrides in force at [index].
     *
     * At the very end of the paragraph this reports the style of the last character, because that
     * is the style the next thing typed should take. A cursor parked after a bold word continues
     * in bold, which is what every editor does and what a user assumes.
     */
    fun styleAt(index: Int): CharacterStyle {
        if (runs.isEmpty()) return CharacterStyle.NONE
        val probe = if (index >= text.length) text.length - 1 else index
        if (probe < 0) return CharacterStyle.NONE
        return runs.firstOrNull { probe in it }?.style ?: CharacterStyle.NONE
    }

    /** Fully resolved style of the character at [index], for measuring and drawing. */
    fun resolvedStyleAt(
        index: Int,
        base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    ): ResolvedCharacterStyle = styleAt(index).resolveAgainst(style.resolvedCharacter(base))

    /**
     * The paragraph split into maximal spans of equal resolved style.
     *
     * The form the layout engine wants: it measures and draws a span at a time, and the resolved
     * style is what both of those need. Always covers the whole paragraph, and is a single span
     * covering `[0, 0)`-width nothing for an empty paragraph - callers get an empty list and must
     * still give an empty paragraph a line, since a blank line is a real thing in a document.
     */
    fun resolvedSpans(
        base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    ): List<ResolvedSpan> {
        if (text.isEmpty()) return emptyList()
        val paragraphBase = style.resolvedCharacter(base)
        val result = mutableListOf<ResolvedSpan>()
        var cursor = 0
        for (run in runs) {
            if (run.from > cursor) {
                result += ResolvedSpan(cursor, run.from, paragraphBase)
            }
            result += ResolvedSpan(run.from, run.to, run.style.resolveAgainst(paragraphBase))
            cursor = run.to
        }
        if (cursor < text.length) result += ResolvedSpan(cursor, text.length, paragraphBase)
        return mergeAdjacent(result)
    }

    /** Inserts [inserted] at [at], shifting what follows. */
    fun insert(at: Int, inserted: String, style: CharacterStyle? = null): RichParagraph {
        if (inserted.isEmpty()) return this
        val index = at.coerceIn(0, text.length)
        val applied = style ?: continuedStyleAt(index)
        val shifted = mutableListOf<StyleRun>()
        for (run in runs) {
            when {
                run.to <= index -> shifted += run
                run.from >= index -> shifted += run.shifted(inserted.length)
                // The insertion lands inside this run; it carries the run's own style through, so
                // the run simply grows.
                else -> shifted += StyleRun(run.from, run.to + inserted.length, run.style)
            }
        }
        val withInserted = if (applied.isEmpty) {
            shifted
        } else {
            // Only needed where the surrounding run does not already cover the insertion.
            val covered = runs.any { it.from < index && it.to > index }
            if (covered) shifted else shifted + StyleRun(index, index + inserted.length, applied)
        }
        return copy(
            text = text.substring(0, index) + inserted + text.substring(index),
            runs = normaliseRuns(withInserted, text.length + inserted.length),
        )
    }

    /**
     * The style newly typed text at [index] should take.
     *
     * The character *before* the caret, falling back to the one after it at the very start of the
     * paragraph. Both halves of that rule matter and both are what every word processor does:
     * standing just after a bold word the next letter is bold rather than taking whatever follows
     * the gap, and typing at the very beginning of a bold paragraph gives bold rather than
     * stranding one unstyled character at the front.
     */
    fun continuedStyleAt(index: Int): CharacterStyle {
        val clamped = index.coerceIn(0, text.length)
        if (clamped > 0) return styleAt(clamped - 1)
        return if (text.isEmpty()) CharacterStyle.NONE else styleAt(0)
    }

    /** Removes `[from, to)`, closing the gap. */
    fun delete(from: Int, to: Int): RichParagraph {
        val start = from.coerceIn(0, text.length)
        val end = to.coerceIn(start, text.length)
        if (end == start) return this
        val removed = end - start
        val kept = mutableListOf<StyleRun>()
        for (run in runs) {
            val before = run.clippedTo(0, start)
            val after = run.clippedTo(end, text.length)
            if (before != null) kept += before
            if (after != null) kept += StyleRun(after.from - removed, after.to - removed, run.style)
        }
        return copy(
            text = text.substring(0, start) + text.substring(end),
            runs = normaliseRuns(kept, text.length - removed),
        )
    }

    /** Replaces `[from, to)` with [replacement]. One operation, so one undo step. */
    fun replace(from: Int, to: Int, replacement: String, style: CharacterStyle? = null):
        RichParagraph {
        val start = from.coerceIn(0, text.length)
        val end = to.coerceIn(start, text.length)
        // The style to continue with has to be read before the deletion removes the run it is in.
        val inherited = style ?: continuedStyleAt(start)
        return delete(start, end).insert(start, replacement, inherited)
    }

    /** `[from, to)` as a paragraph of its own, keeping its formatting. Used by copy and split. */
    fun substring(from: Int, to: Int): RichParagraph {
        val start = from.coerceIn(0, text.length)
        val end = to.coerceIn(start, text.length)
        val clipped = runs.mapNotNull { it.clippedTo(start, end)?.shifted(-start) }
        return copy(text = text.substring(start, end), runs = normaliseRuns(clipped, end - start))
    }

    /**
     * Splits at [at] into the part before and the part after.
     *
     * What pressing Return does. The second half keeps the paragraph's formatting, except that a
     * heading splits into a heading followed by body text - continuing to type a heading after
     * pressing Return at the end of one is almost never what is meant.
     */
    fun splitAt(at: Int): Pair<RichParagraph, RichParagraph> {
        val index = at.coerceIn(0, text.length)
        val head = substring(0, index)
        val tailStyle = if (style.role.isHeading && index >= text.length) {
            style.copy(role = StyleRole.BODY)
        } else {
            style
        }
        val tail = substring(index, text.length).copy(style = tailStyle)
        return head to tail
    }

    /**
     * This paragraph followed by [other], as one.
     *
     * What backspace at the start of a paragraph does. The *first* paragraph's formatting wins,
     * matching every word processor: deleting the break between a heading and a body paragraph
     * pulls the body text up into the heading.
     */
    fun append(other: RichParagraph): RichParagraph = copy(
        text = text + other.text,
        runs = normaliseRuns(runs + other.runs.map { it.shifted(text.length) }, text.length + other.text.length),
    )

    /**
     * Rewrites the character style over `[from, to)`.
     *
     * The general operation the specific ones are built from. It works by materialising the style
     * of every boundary-delimited segment, transforming those inside the range, and coalescing -
     * which is longer than clipping runs in place but is correct when the range starts inside one
     * run and ends inside another, which is the case that in-place clipping gets wrong.
     */
    fun restyle(
        from: Int,
        to: Int,
        transform: (CharacterStyle) -> CharacterStyle,
    ): RichParagraph {
        val start = from.coerceIn(0, text.length)
        val end = to.coerceIn(start, text.length)
        if (end == start || text.isEmpty()) return this

        // `sortedSetOf` is JVM-only, and this file is common code.
        val boundaries = mutableListOf(0, text.length, start, end)
        for (run in runs) {
            if (run.from in 1 until text.length) boundaries += run.from
            if (run.to in 1 until text.length) boundaries += run.to
        }
        val edges = boundaries.distinct().sorted()
        val rebuilt = mutableListOf<StyleRun>()
        for (index in 0 until edges.size - 1) {
            val segmentStart = edges[index]
            val segmentEnd = edges[index + 1]
            if (segmentEnd <= segmentStart) continue
            val existing = runs.firstOrNull { segmentStart in it }?.style ?: CharacterStyle.NONE
            val resulting = if (segmentStart >= start && segmentEnd <= end) {
                transform(existing)
            } else {
                existing
            }
            if (!resulting.isEmpty) rebuilt += StyleRun(segmentStart, segmentEnd, resulting)
        }
        return copy(runs = normaliseRuns(rebuilt, text.length))
    }

    /** Layers [overrides] over whatever is already there in `[from, to)`. */
    fun applyStyle(from: Int, to: Int, overrides: CharacterStyle): RichParagraph =
        restyle(from, to) { overrides.over(it) }

    /** Strips every character override in `[from, to)`, back to the paragraph's role. */
    fun clearStyle(from: Int, to: Int): RichParagraph =
        restyle(from, to) { CharacterStyle.NONE }

    /** Restores the invariants. See the class note. */
    fun normalised(): RichParagraph = copy(runs = normaliseRuns(runs, text.length))

    companion object {
        /** An empty body paragraph, which is what a new text block starts with. */
        val EMPTY = RichParagraph()

        fun of(text: String, style: ParagraphStyle = ParagraphStyle.BODY): RichParagraph =
            RichParagraph(text = text, style = style)

        /**
         * Sorts, clips, drops empties and merges equal neighbours.
         *
         * Also the repair path for a file written by something else: a run reaching past the end
         * of the text, or two overlapping runs, is clipped rather than rejected. A note that is
         * slightly wrong must still open.
         */
        fun normaliseRuns(runs: List<StyleRun>, textLength: Int): List<StyleRun> {
            if (runs.isEmpty() || textLength <= 0) return emptyList()
            val clipped = runs
                .mapNotNull { it.clippedTo(0, textLength) }
                .filterNot { it.style.isEmpty }
                .sortedWith(compareBy({ it.from }, { it.to }))
            if (clipped.isEmpty()) return emptyList()

            val result = mutableListOf<StyleRun>()
            for (run in clipped) {
                val previous = result.lastOrNull()
                when {
                    previous == null -> result += run
                    // Overlap: the later run in document order wins the overlapping part, which
                    // makes a repaired file deterministic rather than dependent on list order.
                    run.from < previous.to -> {
                        if (run.style == previous.style) {
                            result[result.lastIndex] =
                                StyleRun(previous.from, maxOf(previous.to, run.to), previous.style)
                        } else {
                            if (run.from > previous.from) {
                                result[result.lastIndex] =
                                    StyleRun(previous.from, run.from, previous.style)
                            } else {
                                result.removeAt(result.lastIndex)
                            }
                            val tail = maxOf(previous.to, run.to)
                            result += StyleRun(run.from, tail, run.style)
                        }
                    }
                    run.from == previous.to && run.style == previous.style ->
                        result[result.lastIndex] =
                            StyleRun(previous.from, run.to, previous.style)

                    else -> result += run
                }
            }
            return result.filterNot { it.isEmpty }
        }

        private fun mergeAdjacent(spans: List<ResolvedSpan>): List<ResolvedSpan> {
            if (spans.size < 2) return spans
            val result = mutableListOf(spans.first())
            for (span in spans.drop(1)) {
                val previous = result.last()
                if (previous.to == span.from && previous.style == span.style) {
                    result[result.lastIndex] = previous.copy(to = span.to)
                } else {
                    result += span
                }
            }
            return result
        }
    }
}

/** A maximal span of equal resolved style. What the layout engine measures and draws. */
data class ResolvedSpan(
    val from: Int,
    val to: Int,
    val style: ResolvedCharacterStyle,
) {
    val length: Int get() = to - from
}
