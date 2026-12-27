package com.example.noteapp.core.text

import com.example.noteapp.core.doc.ArgbColor
import kotlinx.serialization.Serializable

/**
 * Character-level formatting, stored as *overrides*.
 *
 * Every property is nullable and null means "inherit from the paragraph's role". That is not
 * tidiness for its own sake: it is what makes a style run cheap to store and what makes changing a
 * document's body font actually change the body. If a run that the user only emboldened also
 * carried a copy of the font family and size, a later change of the body style would leave that
 * run behind, and the file would carry a full style record per word. Overrides collapse to
 * `{"bold":true}` on disk and resolve against the role at layout time.
 *
 * The property set is deliberately the intersection of what Word's `.docx` run properties and
 * HTML's inline styles can both express, because milestone 7 has to export to both. Anything that
 * only one of them can say would become a lossy export rather than a feature.
 */
@Serializable
data class CharacterStyle(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val underline: Boolean? = null,
    val strikethrough: Boolean? = null,
    val fontFamily: FontFamily? = null,
    val sizePoints: Float? = null,
    val color: ArgbColor? = null,
    /** Behind the glyphs. Null means no highlight, which is not the same as transparent. */
    val highlight: ArgbColor? = null,
    val baseline: BaselineShift? = null,
    /**
     * Target of a link, or null for ordinary text.
     *
     * Stored on the character style rather than as an object because a link is a property of a
     * span of text and has to survive being split, merged and restyled exactly as bold does.
     */
    val linkHref: String? = null,
) {
    val isEmpty: Boolean
        get() = bold == null && italic == null && underline == null && strikethrough == null &&
            fontFamily == null && sizePoints == null && color == null && highlight == null &&
            baseline == null && linkHref == null

    /**
     * This style layered on top of [under]: whatever this one states wins, the rest shows through.
     *
     * Used when a run inside a run is restyled, and when resolving against a paragraph role.
     */
    fun over(under: CharacterStyle): CharacterStyle = CharacterStyle(
        bold = bold ?: under.bold,
        italic = italic ?: under.italic,
        underline = underline ?: under.underline,
        strikethrough = strikethrough ?: under.strikethrough,
        fontFamily = fontFamily ?: under.fontFamily,
        sizePoints = sizePoints ?: under.sizePoints,
        color = color ?: under.color,
        highlight = highlight ?: under.highlight,
        baseline = baseline ?: under.baseline,
        linkHref = linkHref ?: under.linkHref,
    )

    /**
     * Resolves to a complete style, filling every gap from [role].
     *
     * The one place where "inherit" becomes a number, so the layout engine never has to reason
     * about nulls.
     */
    fun resolveAgainst(role: ResolvedCharacterStyle): ResolvedCharacterStyle =
        ResolvedCharacterStyle(
            bold = bold ?: role.bold,
            italic = italic ?: role.italic,
            underline = underline ?: role.underline,
            strikethrough = strikethrough ?: role.strikethrough,
            fontFamily = fontFamily ?: role.fontFamily,
            sizePoints = (sizePoints ?: role.sizePoints).coerceIn(MIN_SIZE_POINTS, MAX_SIZE_POINTS),
            color = color ?: role.color,
            highlight = highlight ?: role.highlight,
            baseline = baseline ?: role.baseline,
            linkHref = linkHref ?: role.linkHref,
        )

    companion object {
        val NONE = CharacterStyle()
        val BOLD = CharacterStyle(bold = true)
        val ITALIC = CharacterStyle(italic = true)

        /**
         * Bounds on a font size.
         *
         * A zero or negative size would make a line of zero height, which the layout engine would
         * then divide by; an absurd one would allocate a line taller than the document. Both are
         * reachable from a corrupt or hostile file, so the clamp lives in the resolver rather than
         * being checked at every use.
         */
        const val MIN_SIZE_POINTS: Float = 1f
        const val MAX_SIZE_POINTS: Float = 1_600f
    }
}

/**
 * A fully resolved character style: no nulls except [linkHref] and [highlight], which are genuinely
 * optional rather than inherited.
 *
 * The layout engine and the renderers work in these. Keeping it a separate type from
 * [CharacterStyle] means a null can never reach the measuring code by accident.
 */
data class ResolvedCharacterStyle(
    val bold: Boolean,
    val italic: Boolean,
    val underline: Boolean,
    val strikethrough: Boolean,
    val fontFamily: FontFamily,
    val sizePoints: Float,
    val color: ArgbColor,
    val highlight: ArgbColor?,
    val baseline: BaselineShift,
    val linkHref: String?,
) {
    /**
     * Just the part that affects glyph advances.
     *
     * Colour, underline and links change what is drawn, not how wide it is, so two runs that
     * differ only in colour share one metrics cache entry. On a page of syntax-highlighted or
     * multi-coloured text that is the difference between a handful of cache entries and hundreds.
     */
    val metrics: MetricsKey
        get() = MetricsKey(
            fontFamily = fontFamily,
            sizePoints = sizePoints * baseline.sizeFactor,
            bold = bold,
            italic = italic,
        )

    /** Where this run's baseline sits relative to the line's, in points. */
    val baselineOffsetPoints: Float get() = sizePoints * baseline.offsetFactor

    companion object {
        /** The style everything else inherits from when a document says nothing at all. */
        val DEFAULT = ResolvedCharacterStyle(
            bold = false,
            italic = false,
            underline = false,
            strikethrough = false,
            fontFamily = FontFamily.SERIF,
            sizePoints = 11f,
            color = ArgbColor.BLACK,
            highlight = null,
            baseline = BaselineShift.NORMAL,
            linkHref = null,
        )
    }
}

/**
 * Everything that changes how wide a glyph is.
 *
 * A plain data class rather than the whole style, so it can be a map key in the metrics cache.
 */
data class MetricsKey(
    val fontFamily: FontFamily,
    val sizePoints: Float,
    val bold: Boolean,
    val italic: Boolean,
)

/**
 * Font families named by role, not by file.
 *
 * A note written on a tablet and opened on a desktop must not change shape because the exact font
 * is missing, and a document format that stores "Noto Serif" has to answer what happens when it is
 * not installed. Naming the role instead makes substitution the platform's job, which it is
 * already good at. A user-chosen font is a milestone 10 concern and will be an additional field
 * rather than a replacement for this one.
 */
@Serializable
enum class FontFamily {
    SERIF,
    SANS_SERIF,
    MONOSPACE,

    /** A face with a handwritten feel, for note headings. */
    CURSIVE,
}

/** Superscript and subscript, as a factor on size and a shift of the baseline. */
@Serializable
enum class BaselineShift(val sizeFactor: Float, val offsetFactor: Float) {
    NORMAL(1f, 0f),
    SUPERSCRIPT(0.65f, -0.33f),
    SUBSCRIPT(0.65f, 0.16f),
}

@Serializable
enum class TextAlign {
    START,
    CENTER,
    END,

    /**
     * Stretched to both margins by widening the spaces.
     *
     * The last line of a paragraph is never justified - that is not a special case bolted on, it
     * is what justification means; a justified final word would be spread across the full measure.
     */
    JUSTIFY,
}

/** What marker a paragraph carries, if any. */
@Serializable
enum class ListKind {
    NONE,
    BULLET,
    NUMBERED,

    /** A tappable checkbox, as the spec's task lists require. */
    CHECKBOX,
}

/**
 * Named paragraph styles, so a document has structure rather than just formatting.
 *
 * This is the thing that makes "change every heading" possible, and the thing a DOCX or HTML
 * export maps onto `<h1>`/`Heading 1` instead of onto "18 point bold". The numbers here are the
 * defaults a role resolves to; a paragraph may override any of them.
 */
@Serializable
enum class StyleRole {
    BODY,
    TITLE,
    HEADING_1,
    HEADING_2,
    HEADING_3,
    QUOTE,
    CODE,
    CAPTION,
    ;

    /** Character defaults for this role, before the paragraph's own overrides. */
    fun characterDefaults(base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT):
        ResolvedCharacterStyle = when (this) {
        BODY -> base
        TITLE -> base.copy(sizePoints = base.sizePoints * 2.2f, bold = true)
        HEADING_1 -> base.copy(sizePoints = base.sizePoints * 1.7f, bold = true)
        HEADING_2 -> base.copy(sizePoints = base.sizePoints * 1.4f, bold = true)
        HEADING_3 -> base.copy(sizePoints = base.sizePoints * 1.15f, bold = true)
        QUOTE -> base.copy(italic = true, color = ArgbColor.of(0xFF, 0x55, 0x55, 0x55))
        CODE -> base.copy(fontFamily = FontFamily.MONOSPACE, sizePoints = base.sizePoints * 0.92f)
        CAPTION -> base.copy(
            sizePoints = base.sizePoints * 0.85f,
            color = ArgbColor.of(0xFF, 0x55, 0x55, 0x55),
        )
    }

    /** Paragraph defaults for this role. */
    fun paragraphDefaults(): ParagraphMetrics = when (this) {
        BODY -> ParagraphMetrics(spaceAfterPoints = 6f)
        TITLE -> ParagraphMetrics(spaceBeforePoints = 12f, spaceAfterPoints = 10f)
        HEADING_1 -> ParagraphMetrics(spaceBeforePoints = 14f, spaceAfterPoints = 6f)
        HEADING_2 -> ParagraphMetrics(spaceBeforePoints = 12f, spaceAfterPoints = 5f)
        HEADING_3 -> ParagraphMetrics(spaceBeforePoints = 10f, spaceAfterPoints = 4f)
        QUOTE -> ParagraphMetrics(
            spaceBeforePoints = 6f,
            spaceAfterPoints = 6f,
            indentPoints = 24f,
        )
        CODE -> ParagraphMetrics(
            spaceBeforePoints = 6f,
            spaceAfterPoints = 6f,
            indentPoints = 12f,
            lineHeightMultiple = 1.25f,
        )
        CAPTION -> ParagraphMetrics(spaceAfterPoints = 8f)
    }

    val isHeading: Boolean get() = this == TITLE || this == HEADING_1 ||
        this == HEADING_2 || this == HEADING_3
}

/** Spacing and indentation, in points, resolved from a role plus overrides. */
data class ParagraphMetrics(
    val spaceBeforePoints: Float = 0f,
    val spaceAfterPoints: Float = 0f,
    /** Left inset of the whole paragraph. */
    val indentPoints: Float = 0f,
    /** Right inset. */
    val indentEndPoints: Float = 0f,
    /** Extra inset of the first line only; negative gives a hanging indent. */
    val firstLineIndentPoints: Float = 0f,
    /** Multiple of the font's natural line height. */
    val lineHeightMultiple: Float = 1.2f,
)

/**
 * Paragraph-level formatting, stored as a role plus overrides.
 *
 * The same override-with-nulls scheme as [CharacterStyle], for the same reason: a paragraph the
 * user only centred must still follow the body style when the body style changes.
 */
@Serializable
data class ParagraphStyle(
    val role: StyleRole = StyleRole.BODY,
    val align: TextAlign? = null,
    val listKind: ListKind = ListKind.NONE,
    /** Nesting depth of a list item, from zero. Each level indents by [INDENT_STEP_POINTS]. */
    val listLevel: Int = 0,
    /**
     * Which glyph or numeral sequence this item's marker is drawn from.
     *
     * [ListMarkerStyle.AUTO] - the default - follows the nesting level, so indenting an item
     * changes one field and the marker follows. See [ListMarkers].
     */
    val listMarker: ListMarkerStyle = ListMarkerStyle.AUTO,
    /** State of a [ListKind.CHECKBOX] item. */
    val checked: Boolean = false,
    /**
     * Number this item restarts a numbered list at, or null to continue the previous one.
     *
     * Needed because numbering is computed at layout time from the preceding paragraphs rather
     * than stored per item - storing the number would go stale the moment an item was inserted.
     */
    val listRestartAt: Int? = null,
    val spaceBeforePoints: Float? = null,
    val spaceAfterPoints: Float? = null,
    val indentPoints: Float? = null,
    val indentEndPoints: Float? = null,
    val firstLineIndentPoints: Float? = null,
    val lineHeightMultiple: Float? = null,
    /** Character overrides applied to the whole paragraph, under any run's own. */
    val character: CharacterStyle = CharacterStyle.NONE,
) {
    val resolvedAlign: TextAlign get() = align ?: TextAlign.START

    /**
     * Spacing for this paragraph: the role's defaults with the overrides applied, plus the indent
     * a list level contributes.
     */
    fun metrics(): ParagraphMetrics {
        val base = role.paragraphDefaults()
        val listIndent = if (listKind == ListKind.NONE) {
            0f
        } else {
            (listLevel + 1) * INDENT_STEP_POINTS
        }
        return ParagraphMetrics(
            spaceBeforePoints = (spaceBeforePoints ?: base.spaceBeforePoints)
                .coerceIn(0f, MAX_SPACING_POINTS),
            spaceAfterPoints = (spaceAfterPoints ?: base.spaceAfterPoints)
                .coerceIn(0f, MAX_SPACING_POINTS),
            indentPoints = (indentPoints ?: base.indentPoints) + listIndent,
            indentEndPoints = (indentEndPoints ?: base.indentEndPoints)
                .coerceAtLeast(0f),
            // A list marker sits in the first line's indent, so a list item cannot also have one.
            firstLineIndentPoints = if (listKind == ListKind.NONE) {
                firstLineIndentPoints ?: base.firstLineIndentPoints
            } else {
                0f
            },
            lineHeightMultiple = (lineHeightMultiple ?: base.lineHeightMultiple)
                .coerceIn(MIN_LINE_HEIGHT, MAX_LINE_HEIGHT),
        )
    }

    /** Character style every run in this paragraph inherits from. */
    fun resolvedCharacter(
        base: ResolvedCharacterStyle = ResolvedCharacterStyle.DEFAULT,
    ): ResolvedCharacterStyle = character.resolveAgainst(role.characterDefaults(base))

    companion object {
        val BODY = ParagraphStyle()

        /** One level of list nesting or one press of Tab in a paragraph. */
        const val INDENT_STEP_POINTS: Float = 18f

        /** Guards against a corrupt file asking for a mile of space before a paragraph. */
        const val MAX_SPACING_POINTS: Float = 720f
        const val MIN_LINE_HEIGHT: Float = 0.5f
        const val MAX_LINE_HEIGHT: Float = 8f

        /** Deepest list nesting offered; beyond this the indent eats the measure. */
        const val MAX_LIST_LEVEL: Int = 8
    }
}
