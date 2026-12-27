package com.example.noteapp.core.text

import kotlinx.serialization.Serializable

/**
 * Which glyph or numeral sequence a list's markers are drawn from.
 *
 * ## Why this is separate from [ListKind]
 *
 * [ListKind] answers a structural question - is this item bulleted, numbered, or a task with a
 * box - and that is the part an export has to preserve: `<ul>` against `<ol>`, and a DOCX
 * numbering definition's `numFmt`. The marker *style* is presentation on top of it. Keeping them
 * apart means a list can be restyled from decimal to letters without the document changing shape,
 * and means a reader that does not know a style still knows it is looking at an ordered list.
 *
 * ## Why [AUTO] exists and is the default
 *
 * Every word processor cycles markers by nesting level - disc, circle, square; 1., a., i. - and
 * doing that by storing an explicit style on every item would mean rewriting them all when a list
 * is indented. [AUTO] asks the level, so indenting an item changes one field and the marker
 * follows. An explicit style is then an override for someone who wants squares all the way down.
 */
@Serializable
enum class ListMarkerStyle {
    /** Follow the nesting level. See [ListMarkers.resolve]. */
    AUTO,

    /** A filled round bullet, the usual first level. */
    DISC,

    /** A hollow round bullet, the usual second level. */
    CIRCLE,

    /** A small filled square, the usual third level. */
    SQUARE,

    /** An en dash, for lists that should read as parts of a sentence. */
    DASH,

    /** 1. 2. 3. */
    DECIMAL,

    /** a. b. c., then aa. ab. ac. - the sequence CSS calls `lower-alpha`. */
    LOWER_ALPHA,

    /** A. B. C. */
    UPPER_ALPHA,

    /** i. ii. iii. */
    LOWER_ROMAN,

    /** I. II. III. */
    UPPER_ROMAN,

    /**
     * Enclosed numerals: (1) (2) (3), drawn as single characters.
     *
     * Only defined by Unicode up to twenty, so an item past that falls back to [DECIMAL] rather
     * than drawing an empty box - a list silently losing its numbering at item 21 would be worse
     * than one that changes shape there.
     */
    CIRCLED_DECIMAL,
    ;

    /** Whether this style counts. An ordered style on a bulleted list means nothing. */
    val isOrdered: Boolean
        get() = this == DECIMAL || this == LOWER_ALPHA || this == UPPER_ALPHA ||
            this == LOWER_ROMAN || this == UPPER_ROMAN || this == CIRCLED_DECIMAL

    /** Whether this style is a fixed glyph repeated for every item. */
    val isBullet: Boolean
        get() = this == DISC || this == CIRCLE || this == SQUARE || this == DASH

    /**
     * Whether this style can be used for [kind].
     *
     * A bullet cannot be numbered and a number is not a glyph, so the two sets do not overlap -
     * and offering a user "squares, numbered" would be offering nonsense.
     */
    fun appliesTo(kind: ListKind): Boolean = when (kind) {
        ListKind.NONE -> false
        ListKind.BULLET -> this == AUTO || isBullet
        ListKind.NUMBERED -> this == AUTO || isOrdered
        // A checkbox is drawn rather than set, so it has no marker text to style.
        ListKind.CHECKBOX -> this == AUTO
    }
}

/**
 * Turns a list item's kind, style, level and position into the text of its marker.
 *
 * ## Why the numbers are computed here and not stored
 *
 * Storing "3." on the third item means inserting an item above it leaves it saying three, and
 * renumbering on insert would rewrite every item below - one keystroke becoming a hundred
 * operations in the journal. The caller keeps one counter per nesting level and asks here for the
 * text, so inserting an item costs one write and the numbering follows on the next layout pass.
 *
 * Pure and therefore testable, which matters more than it looks: roman numerals, letter sequences
 * past z and the enclosed numerals' limit are all small pieces of arithmetic that are easy to get
 * subtly wrong and impossible to notice in review.
 */
object ListMarkers {

    /** What [ListMarkerStyle.AUTO] means for a bulleted list, by level. */
    val BULLET_CYCLE: List<ListMarkerStyle> = listOf(
        ListMarkerStyle.DISC,
        ListMarkerStyle.CIRCLE,
        ListMarkerStyle.SQUARE,
    )

    /** What [ListMarkerStyle.AUTO] means for a numbered list, by level. */
    val ORDERED_CYCLE: List<ListMarkerStyle> = listOf(
        ListMarkerStyle.DECIMAL,
        ListMarkerStyle.LOWER_ALPHA,
        ListMarkerStyle.LOWER_ROMAN,
    )

    /** The styles worth offering for a kind, in the order a menu should show them. */
    fun choicesFor(kind: ListKind): List<ListMarkerStyle> = when (kind) {
        ListKind.BULLET -> listOf(
            ListMarkerStyle.DISC,
            ListMarkerStyle.CIRCLE,
            ListMarkerStyle.SQUARE,
            ListMarkerStyle.DASH,
        )
        ListKind.NUMBERED -> listOf(
            ListMarkerStyle.DECIMAL,
            ListMarkerStyle.LOWER_ALPHA,
            ListMarkerStyle.UPPER_ALPHA,
            ListMarkerStyle.LOWER_ROMAN,
            ListMarkerStyle.UPPER_ROMAN,
            ListMarkerStyle.CIRCLED_DECIMAL,
        )
        ListKind.CHECKBOX, ListKind.NONE -> emptyList()
    }

    /**
     * The style actually used: the stored one, or what the nesting level says.
     *
     * A style that does not apply to the kind is treated as absent rather than honoured. That
     * happens for real - turn a numbered list into bullets and the stored `DECIMAL` is still
     * there - and drawing "1." against `ListKind.BULLET` would be worse than falling back.
     */
    fun resolve(kind: ListKind, style: ListMarkerStyle, level: Int): ListMarkerStyle {
        if (style != ListMarkerStyle.AUTO && style.appliesTo(kind)) return style
        val cycle = when (kind) {
            ListKind.BULLET -> BULLET_CYCLE
            ListKind.NUMBERED -> ORDERED_CYCLE
            ListKind.CHECKBOX, ListKind.NONE -> return ListMarkerStyle.AUTO
        }
        val index = if (level < 0) 0 else level % cycle.size
        return cycle[index]
    }

    /**
     * The marker's text, or the empty string for a marker that is drawn rather than set.
     *
     * @param number the item's position in its level, counting from one. Ignored by bullets.
     */
    fun text(
        kind: ListKind,
        style: ListMarkerStyle,
        level: Int,
        number: Int,
    ): String = when (resolve(kind, style, level)) {
        ListMarkerStyle.DISC -> "\u2022"
        ListMarkerStyle.CIRCLE -> "\u25E6"
        ListMarkerStyle.SQUARE -> "\u25AA"
        ListMarkerStyle.DASH -> "\u2013"
        ListMarkerStyle.DECIMAL -> "$number."
        ListMarkerStyle.LOWER_ALPHA -> "${alpha(number, upper = false)}."
        ListMarkerStyle.UPPER_ALPHA -> "${alpha(number, upper = true)}."
        ListMarkerStyle.LOWER_ROMAN -> "${roman(number, upper = false)}."
        ListMarkerStyle.UPPER_ROMAN -> "${roman(number, upper = true)}."
        ListMarkerStyle.CIRCLED_DECIMAL -> circled(number)
        // A checkbox, or no list at all: nothing to set.
        ListMarkerStyle.AUTO -> ""
    }

    /** A sample of a style, for a menu that has to show what it is offering. */
    fun sample(kind: ListKind, style: ListMarkerStyle): String = text(kind, style, level = 0, number = 1)

    /**
     * Bijective base 26: a..z, then aa, ab, ac - the sequence CSS calls `lower-alpha`.
     *
     * Not Word's `lowerLetter`, which doubles the letter (aa, bb, cc) past the alphabet. Either is
     * defensible; this one is what a web export would produce, and matching the export mattered
     * more than matching Word, since milestone 7 has to round-trip through HTML.
     */
    fun alpha(number: Int, upper: Boolean): String {
        if (number <= 0) return if (upper) "A" else "a"
        val first = if (upper) 'A' else 'a'
        val letters = StringBuilder()
        var remaining = number
        while (remaining > 0) {
            val index = (remaining - 1) % 26
            letters.append(first + index)
            remaining = (remaining - 1) / 26
        }
        return letters.reverse().toString()
    }

    /**
     * Roman numerals, subtractive form.
     *
     * Falls back to the decimal above 3 999, which is where the notation runs out of letters; a
     * list that long is not a list, but it still has to render something.
     */
    fun roman(number: Int, upper: Boolean): String {
        if (number <= 0 || number > 3_999) return number.toString()
        val letters = StringBuilder()
        var remaining = number
        for ((value, symbol) in ROMAN) {
            while (remaining >= value) {
                letters.append(symbol)
                remaining -= value
            }
        }
        val text = letters.toString()
        return if (upper) text else text.lowercase()
    }

    /**
     * Unicode's enclosed numerals, which stop at twenty.
     *
     * Past that the plain decimal is used. Drawing a tofu box for item 21 would look like a
     * missing font rather than a limit of the notation.
     */
    fun circled(number: Int): String = when {
        number == 0 -> "\u24EA"
        number in 1..20 -> (CIRCLED_ONE + (number - 1)).toChar().toString()
        else -> "$number."
    }

    private const val CIRCLED_ONE = 0x2460

    private val ROMAN = listOf(
        1_000 to "M",
        900 to "CM",
        500 to "D",
        400 to "CD",
        100 to "C",
        90 to "XC",
        50 to "L",
        40 to "XL",
        10 to "X",
        9 to "IX",
        5 to "V",
        4 to "IV",
        1 to "I",
    )
}
