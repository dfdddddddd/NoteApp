package com.example.noteapp.core.text

/**
 * Where text may be cut: between characters, between words, and at the end of a line.
 *
 * Three different questions, and they have three different answers for the same string, which is
 * why they are three objects rather than one. Pressing the right arrow moves by *grapheme cluster*
 * so that an accented letter or a flag emoji is one keypress. Ctrl-right moves by *word*. A line
 * wraps at a *break opportunity*, which is neither of those: "e-mail" has a break opportunity
 * after the hyphen but is one word, and a space is a break opportunity but is not a word.
 *
 * All of it is a pragmatic subset of the Unicode algorithms, not a conformant implementation. The
 * honest statement of what that means is in [LineBreaker].
 */
object GraphemeBreaker {

    /**
     * Index of the next grapheme cluster boundary at or after [from], or the text length.
     *
     * What one press of the right arrow, or one backspace from the right, must cover. Deleting
     * half of a surrogate pair produces a broken string; deleting one combining mark at a time
     * from "é" makes the letter change shape under the user's cursor, which reads as a bug.
     */
    fun next(text: String, from: Int): Int {
        if (from >= text.length) return text.length
        var index = from.coerceAtLeast(0)

        // CRLF is one cluster, so a Windows line ending is one keypress.
        if (text[index] == '\r' && index + 1 < text.length && text[index + 1] == '\n') {
            return index + 2
        }

        index += charCountAt(text, index)

        // Regional indicators pair up into flags.
        if (isRegionalIndicator(codePointAt(text, from))) {
            if (index < text.length && isRegionalIndicator(codePointAt(text, index))) {
                index += charCountAt(text, index)
            }
            return index
        }

        while (index < text.length) {
            val code = codePointAt(text, index)
            when {
                isExtending(code) -> index += charCountAt(text, index)
                // A zero-width joiner binds what follows it into this cluster: a family emoji is
                // one character to a user however many code points it is.
                code == ZERO_WIDTH_JOINER -> {
                    index += 1
                    if (index < text.length) index += charCountAt(text, index)
                }
                else -> break
            }
        }
        return index
    }

    /** Index of the previous grapheme cluster boundary before [from], or zero. */
    fun previous(text: String, from: Int): Int {
        if (from <= 0) return 0
        val limit = from.coerceAtMost(text.length)
        // Walking back is done by walking forward from a safe point: the clusters above can span
        // several code points in either direction, and scanning forward is the only way to get
        // a joined sequence right without duplicating the rules backwards.
        var cursor = (limit - MAX_CLUSTER_LOOKBEHIND).coerceAtLeast(0)
        if (cursor > 0) cursor = alignToClusterStart(text, cursor)
        var previous = cursor
        while (cursor < limit) {
            val step = next(text, cursor)
            if (step <= cursor) return previous
            if (step >= limit) return cursor
            previous = cursor
            cursor = step
        }
        return previous
    }

    /** Whether [index] sits on a cluster boundary. */
    fun isBoundary(text: String, index: Int): Boolean {
        if (index <= 0 || index >= text.length) return true
        return next(text, previous(text, index)) == index
    }

    /** Snaps [index] back to the start of the cluster containing it. */
    fun alignToClusterStart(text: String, index: Int): Int {
        if (index <= 0) return 0
        if (index >= text.length) return text.length
        var cursor = index
        // Never leave the caret between the halves of a surrogate pair, nor before a mark that
        // belongs to the letter in front of it.
        while (cursor > 0 && (
                text[cursor].isLowSurrogate() ||
                    isExtending(codePointAt(text, cursor)) ||
                    codePointAt(text, cursor) == ZERO_WIDTH_JOINER ||
                    (cursor > 0 && text[cursor - 1].code == ZERO_WIDTH_JOINER)
                )
        ) {
            cursor -= 1
            if (cursor > 0 && text[cursor].isLowSurrogate()) cursor -= 1
        }
        return cursor
    }

    /** Number of grapheme clusters in [text]. For "it is one character" assertions. */
    fun count(text: String): Int {
        var count = 0
        var cursor = 0
        while (cursor < text.length) {
            val step = next(text, cursor)
            if (step <= cursor) break
            cursor = step
            count += 1
        }
        return count
    }

    private const val ZERO_WIDTH_JOINER = 0x200D

    /**
     * How far back [previous] starts scanning.
     *
     * A cluster longer than this - a very long emoji ZWJ sequence - would report a boundary inside
     * itself. Thirty-two code units covers every sequence in Unicode's own emoji data with room to
     * spare, and bounding it is what keeps a backwards step O(1) in a 100 kB paragraph instead of
     * O(n).
     */
    private const val MAX_CLUSTER_LOOKBEHIND = 32

    private fun isRegionalIndicator(code: Int): Boolean = code in 0x1F1E6..0x1F1FF

    /** Combining marks, variation selectors and the other things that attach to what precedes. */
    private fun isExtending(code: Int): Boolean = when (code) {
        in 0x0300..0x036F,
        in 0x0483..0x0489,
        in 0x0591..0x05BD,
        in 0x0610..0x061A,
        in 0x064B..0x065F,
        in 0x0670..0x0670,
        in 0x06D6..0x06DC,
        in 0x0900..0x0903,
        in 0x093A..0x094F,
        in 0x0951..0x0957,
        in 0x0E31..0x0E31,
        in 0x0E34..0x0E3A,
        in 0x0E47..0x0E4E,
        in 0x1AB0..0x1AFF,
        in 0x1DC0..0x1DFF,
        in 0x20D0..0x20F0,
        in 0xFE00..0xFE0F,
        in 0xFE20..0xFE2F,
        in 0xE0100..0xE01EF,
        0x200C,
        -> true

        else -> false
    }
}

/**
 * Where a line is allowed to wrap.
 *
 * ## What this is
 *
 * A subset of UAX #14 covering spaces, hyphens, the zero-width family, the no-break family and
 * CJK. It is the part of the algorithm that a document written in a Latin or CJK script actually
 * exercises, and it is implemented as a pair-table over character classes exactly as the standard
 * is, so filling in more classes later is adding rows rather than rewriting.
 *
 * ## What it is not
 *
 * There is no bidirectional reordering, no complex-script shaping and no dictionary. So:
 *
 * * **Arabic, Hebrew and Thaana will lay out left to right**, which is wrong, not merely plain.
 * * **Thai, Lao and Khmer** have no spaces between words and need a dictionary to break at all;
 *   they will wrap only at the punctuation this table knows.
 * * **Indic scripts** will break between code points that should stay together.
 *
 * Those are stated rather than approximated on purpose. Half-implemented bidi is worse than none:
 * it looks as though it works until a document matters.
 */
object LineBreaker {

    /** The classes this table distinguishes. Named after UAX #14's own. */
    enum class Class {
        /** Ordinary letters, digits and anything unrecognised. Never breaks internally. */
        ALPHABETIC,

        /** Space and the other breaking spaces. A break is allowed *after* a run of them. */
        SPACE,

        /** Mandatory break: a newline. Paragraphs are already split, so this is defensive. */
        MANDATORY,

        /** Hyphen-minus and friends: a break is allowed after. */
        HYPHEN,

        /** Zero-width space: a break is allowed after, and nothing is drawn. */
        ZERO_WIDTH_SPACE,

        /** Non-breaking space, non-breaking hyphen, word joiner: a break is forbidden. */
        GLUE,

        /** Opening brackets and quotes: no break *after* them. */
        OPEN_PUNCTUATION,

        /** Closing brackets, full stops, commas: no break *before* them. */
        CLOSE_PUNCTUATION,

        /** Ideographs and kana: a break is allowed on both sides. */
        IDEOGRAPHIC,

        /** Combining marks: never separated from what they follow. */
        COMBINING,

        /** Digits, so that a break is not offered inside "1,000" or "3.14". */
        NUMERIC,

        /** Prefix currency symbols: no break after. */
        PREFIX,

        /** Postfix symbols such as %: no break before. */
        POSTFIX,
    }

    /**
     * Whether a line may break *before* the character at [index].
     *
     * Index zero is never a break opportunity: a line has to hold at least one character, or a
     * paragraph too narrow for its first glyph would loop forever. The layout engine relies on
     * that, and on [nextOpportunity] never returning [from].
     */
    fun canBreakBefore(text: String, index: Int): Boolean {
        if (index <= 0 || index >= text.length) return false
        val after = classOf(text[index])
        if (after == Class.COMBINING) return false
        // UAX #14 LB7: never break *before* a space. Without this a run of spaces offers an
        // opportunity between each pair of them, and a line wraps in the middle of the gap.
        if (after == Class.SPACE) return false

        // Skip back over the spaces: a break after "word   " belongs before the next word, and a
        // run of spaces is one opportunity, not one per space.
        var cursor = index - 1
        var sawSpace = false
        while (cursor >= 0 && classOf(text[cursor]) == Class.SPACE) {
            sawSpace = true
            cursor -= 1
        }
        if (cursor < 0) return false
        val before = classOf(text[cursor])

        // Glue forbids a break on either side, whatever else the table says - that is the whole
        // point of a non-breaking space.
        if (before == Class.GLUE || after == Class.GLUE) return false
        if (sawSpace) return true

        return when {
            before == Class.MANDATORY -> true
            after == Class.MANDATORY -> false
            before == Class.ZERO_WIDTH_SPACE -> true
            after == Class.ZERO_WIDTH_SPACE -> false
            // Never strand a closing bracket or a full stop at the start of a line.
            after == Class.CLOSE_PUNCTUATION -> false
            after == Class.POSTFIX -> false
            before == Class.OPEN_PUNCTUATION -> false
            before == Class.PREFIX -> false
            // "e-mail" may wrap after the hyphen, but "-5" must not wrap after the minus sign.
            before == Class.HYPHEN -> after != Class.NUMERIC
            // CJK wraps between any two ideographs, which is how CJK is set.
            before == Class.IDEOGRAPHIC -> true
            after == Class.IDEOGRAPHIC -> before != Class.NUMERIC
            // "1,000" and "3.14" stay whole: the close punctuation rule above already covers the
            // comma, and this covers a digit following one.
            before == Class.NUMERIC && after == Class.NUMERIC -> false
            before == Class.CLOSE_PUNCTUATION && after == Class.NUMERIC -> false
            else -> false
        }
    }

    /**
     * The first break opportunity strictly after [from], or the text length when there is none.
     *
     * Strictly after, so a caller walking opportunities always makes progress.
     */
    fun nextOpportunity(text: String, from: Int): Int {
        var index = (from + 1).coerceAtLeast(1)
        while (index < text.length) {
            if (canBreakBefore(text, index)) return index
            index += 1
        }
        return text.length
    }

    /**
     * The last break opportunity at or before [limit] and strictly after [floor], or -1.
     *
     * What the line-filling loop needs: having measured past the right margin, step back to the
     * last place a break was allowed.
     */
    fun lastOpportunityBefore(text: String, floor: Int, limit: Int): Int {
        var index = limit.coerceAtMost(text.length)
        while (index > floor + 1) {
            if (canBreakBefore(text, index)) return index
            index -= 1
        }
        return -1
    }

    /**
     * Trailing characters of a line that need no room.
     *
     * The spaces at a line break hang past the right margin rather than forcing a wrap, which is
     * what every typesetter does and what stops a justified line from being pulled apart by the
     * space that ended it.
     */
    fun trailingSpaceCount(text: String, from: Int, to: Int): Int {
        var count = 0
        var index = to - 1
        while (index >= from && classOf(text[index]) == Class.SPACE) {
            count += 1
            index -= 1
        }
        return count
    }

    fun classOf(char: Char): Class = when (char) {
        '\n', '\u000B', '\u000C', '\r', '\u0085', ' ', ' ' -> Class.MANDATORY
        ' ', '\t', ' ', ' ', ' ', ' ', ' ', ' ', ' ',
        ' ', ' ', ' ', ' ', ' ', '　',
        -> Class.SPACE

        ' ', ' ', '‑', ' ', '⁠', '﻿' -> Class.GLUE
        '​' -> Class.ZERO_WIDTH_SPACE
        '-', '֊', '‐', '‒', '–', '­' -> Class.HYPHEN
        '(', '[', '{', '‘', '“', '«', '〈', '《', '「', '（',
        -> Class.OPEN_PUNCTUATION

        ')', ']', '}', '’', '”', '»', '〉', '》', '」', '）',
        '.', ',', ';', ':', '!', '?', '、', '。', '，', '．', '：',
        '；', '！', '？',
        -> Class.CLOSE_PUNCTUATION

        '%', '‰', '°', '′', '″' -> Class.POSTFIX
        '$', '£', '¥', '€', '¢', '#' -> Class.PREFIX
        else -> when (char.code) {
            in 0x0030..0x0039 -> Class.NUMERIC
            in 0x0300..0x036F, in 0x1AB0..0x1AFF, in 0x20D0..0x20F0,
            in 0xFE00..0xFE0F, in 0xFE20..0xFE2F,
            -> Class.COMBINING

            // CJK unified ideographs, kana, Hangul syllables and the compatibility blocks. All
            // set without spaces, so every pair of them is a break opportunity.
            in 0x1100..0x11FF, in 0x2E80..0x2FFF, in 0x3040..0x30FF, in 0x3130..0x318F,
            in 0x3400..0x4DBF, in 0x4E00..0x9FFF, in 0xA000..0xA4CF, in 0xAC00..0xD7AF,
            in 0xF900..0xFAFF, in 0xFF66..0xFF9F,
            -> Class.IDEOGRAPHIC

            else -> Class.ALPHABETIC
        }
    }
}

/**
 * Word boundaries, for Ctrl-arrow, double-click and delete-word.
 *
 * Three character classes and the rule that a word is a maximal run of one of them. Apostrophes
 * and hyphens inside a word count as part of it, so Ctrl-right crosses "don't" and "e-mail" in one
 * press - which is the behaviour a user notices the absence of.
 */
object WordBoundary {

    enum class Kind { WHITESPACE, WORD, PUNCTUATION }

    fun kindOf(char: Char): Kind = when {
        char.isWhitespace() -> Kind.WHITESPACE
        char.isLetterOrDigit() || char == '_' -> Kind.WORD
        else -> Kind.PUNCTUATION
    }

    /**
     * The kind of `text[index]`, counting an interior apostrophe or hyphen as part of its word.
     *
     * [kindOf] looks at one character and so cannot tell the apostrophe in "don't" from the one
     * in "ends' ". Every entry point classifies its starting character through this instead, which
     * is what makes double-clicking the apostrophe in "don't" select the whole word rather than
     * just the apostrophe.
     */
    fun effectiveKindAt(text: String, index: Int): Kind {
        val own = kindOf(text[index])
        if (own != Kind.PUNCTUATION) return own
        return if (isInteriorWordMark(text, index)) Kind.WORD else Kind.PUNCTUATION
    }

    /**
     * Start of the word at [index], treating an index inside whitespace as the start of that run.
     */
    fun startOfWord(text: String, index: Int): Int {
        if (text.isEmpty()) return 0
        val probe = index.coerceIn(0, text.length)
        // A caret at the very end belongs to the word it follows.
        val anchor = if (probe >= text.length) text.length - 1 else probe
        val kind = effectiveKindAt(text, anchor)
        var cursor = anchor
        while (cursor > 0 && isSameWord(text, cursor - 1, kind)) cursor -= 1
        return cursor
    }

    /** End of the word at [index], exclusive. */
    fun endOfWord(text: String, index: Int): Int {
        if (text.isEmpty()) return 0
        val probe = index.coerceIn(0, text.length)
        if (probe >= text.length) return text.length
        val kind = effectiveKindAt(text, probe)
        var cursor = probe
        while (cursor < text.length && isSameWord(text, cursor, kind)) cursor += 1
        return cursor
    }

    /**
     * Where Ctrl-right goes from [from].
     *
     * To the *start of the next word*, skipping the whitespace in between, which is what a word
     * processor does. Stopping at the end of the current word instead - the other common
     * convention - makes a double press needed to get anywhere.
     */
    fun nextWordStart(text: String, from: Int): Int {
        var cursor = from.coerceIn(0, text.length)
        if (cursor >= text.length) return text.length
        val kind = effectiveKindAt(text, cursor)
        // Out of whatever we are in...
        while (cursor < text.length && isSameWord(text, cursor, kind)) cursor += 1
        // ...then over the gap.
        while (cursor < text.length && kindOf(text[cursor]) == Kind.WHITESPACE) cursor += 1
        return cursor
    }

    /** Where Ctrl-left goes from [from]: the start of the word before the caret. */
    fun previousWordStart(text: String, from: Int): Int {
        var cursor = from.coerceIn(0, text.length)
        if (cursor <= 0) return 0
        cursor -= 1
        while (cursor > 0 && kindOf(text[cursor]) == Kind.WHITESPACE) cursor -= 1
        if (kindOf(text[cursor]) == Kind.WHITESPACE) return 0
        val kind = effectiveKindAt(text, cursor)
        while (cursor > 0 && isSameWord(text, cursor - 1, kind)) cursor -= 1
        return cursor
    }

    /**
     * Whether `text[at]` continues a word of [kind].
     *
     * The apostrophe-and-hyphen rule: a punctuation mark inside a word, with a word character on
     * both sides, belongs to the word.
     */
    private fun isSameWord(text: String, at: Int, kind: Kind): Boolean {
        val own = kindOf(text[at])
        if (own == kind) return true
        if (kind != Kind.WORD || own != Kind.PUNCTUATION) return false
        return isInteriorWordMark(text, at)
    }

    /**
     * Whether `text[at]` is a mark that joins the word characters on either side of it.
     *
     * The apostrophe of "don't", the hyphen of "e-mail", the full stop of "1.5". A trailing
     * apostrophe - "ends' " - has no word character after it and so is not one of these.
     */
    private fun isInteriorWordMark(text: String, at: Int): Boolean {
        if (text[at] != '\'' && text[at] != '’' && text[at] != '-' && text[at] != '.') {
            return false
        }
        val before = at > 0 && kindOf(text[at - 1]) == Kind.WORD
        val after = at + 1 < text.length && kindOf(text[at + 1]) == Kind.WORD
        return before && after
    }
}

/** Code point at [index], combining a surrogate pair. */
internal fun codePointAt(text: String, index: Int): Int {
    val high = text[index]
    if (high.isHighSurrogate() && index + 1 < text.length) {
        val low = text[index + 1]
        if (low.isLowSurrogate()) {
            return 0x10000 + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)
        }
    }
    return high.code
}

/** Number of UTF-16 code units the character at [index] occupies: one, or two for a pair. */
internal fun charCountAt(text: String, index: Int): Int {
    if (index + 1 < text.length &&
        text[index].isHighSurrogate() &&
        text[index + 1].isLowSurrogate()
    ) {
        return 2
    }
    return 1
}
