package com.example.noteapp.core.doc

import kotlinx.serialization.Serializable

/** Which of the three canvas models a note uses. Chosen at creation, convertible later. */
@Serializable
enum class CanvasMode {
    /** Fixed-size pages. Flowing text body plus an ink layer. */
    PAGED,

    /** Fixed width, unbounded along one axis. */
    INFINITE_SCROLL,

    /** Unbounded in every direction. Text lives only in movable boxes. */
    INFINITE_CANVAS,
}

@Serializable
enum class ScrollAxis { VERTICAL, HORIZONTAL }

/** How a paged note is navigated. */
@Serializable
enum class PageNavigation { CONTINUOUS_VERTICAL, CONTINUOUS_HORIZONTAL, ONE_PAGE_AT_A_TIME }

@Serializable
enum class BackgroundPattern {
    BLANK,
    LINED,
    DOTTED,
    GRID,
    CORNELL,
    ISOMETRIC_DOTS,
    MUSIC_STAFF,

    /** Grid with heavier major lines every [BackgroundSpec.majorEvery] cells. */
    GRAPH,
}

/**
 * A background, described rather than drawn.
 *
 * Backgrounds are generated procedurally at render time from these numbers, never stored as
 * images. That is what keeps ruling crisp at 2000% zoom and what lets a PDF export emit real
 * vector lines instead of a resampled bitmap. It also makes the dark-mode inversion in
 * [invertInDarkTheme] a rendering decision rather than a second stored copy of the page.
 *
 * Spacing is in millimetres because that is how ruled paper is specified and how users think
 * about it (the 5/7/8 mm presets in the spec); it is converted to points on the way to the screen.
 */
@Serializable
data class BackgroundSpec(
    val pattern: BackgroundPattern = BackgroundPattern.BLANK,
    val spacingMm: Float = 7f,
    val lineWidthPoints: Float = 0.5f,
    val lineColor: ArgbColor = ArgbColor.RULE_GREY,
    /** 0..1. The spec's 0-100% slider, normalised. */
    val opacity: Float = 1f,
    val paperColor: ArgbColor = ArgbColor.WHITE,
    val marginLine: Boolean = false,
    val marginOffsetMm: Float = 25f,
    val marginLineColor: ArgbColor = ArgbColor.of(0xFF, 0xE0, 0x80, 0x80),
    /** Every n-th line is drawn heavier. Used by [BackgroundPattern.GRAPH]. */
    val majorEvery: Int = 5,
    /**
     * When the app is in a dark theme, invert paper and ruling but leave ink alone.
     * Per-note override of the global preference, matching Samsung Notes' behaviour.
     */
    val invertInDarkTheme: Boolean = true,
) {
    companion object {
        val BLANK = BackgroundSpec()
        val LINED_7MM = BackgroundSpec(pattern = BackgroundPattern.LINED, spacingMm = 7f)
        val DOTTED_5MM = BackgroundSpec(pattern = BackgroundPattern.DOTTED, spacingMm = 5f)
        val GRID_5MM = BackgroundSpec(pattern = BackgroundPattern.GRID, spacingMm = 5f)
    }
}

/**
 * The pen families the drawing tools expose, each with the feel that distinguishes it.
 *
 * The numbers are the *defaults* a pen starts from; every one is editable per preset. They live on
 * the enum rather than in the UI so that the shared renderer, the tool palette and any future
 * platform all agree on what "a pencil" means, and so the feel of each pen can be tuned and tested
 * in one place without a device.
 */
@Serializable
enum class PenKind(
    val defaultSizePoints: Float,
    val defaultPressureResponse: Float,
    val defaultTiltResponse: Float,
    val defaultSmoothing: Float,
    val defaultOpacity: Float,
    /**
     * Whether a light touch also lays down *less* ink, not just a narrower line.
     *
     * True only for the pencil: graphite genuinely deposits less pigment under light pressure, and
     * modulating opacity as well as width is what separates a pencil from a thin pen. A ballpoint
     * that faded would read as a rendering fault.
     */
    val modulatesOpacityWithPressure: Boolean = false,
    /** Whether the renderer should break the line up with grain. */
    val textured: Boolean = false,
    /**
     * Whether strokes of this kind are drawn *under* every other stroke on the page.
     *
     * The spec requires a highlighter never to darken what it crosses. Multiply blending alone does
     * not achieve that - highlighting over existing ink would still dull it - so highlighter
     * strokes are composited beneath the ink layer regardless of when they were drawn.
     */
    val drawsBeneathInk: Boolean = false,
    /**
     * Whether strokes of this kind lie *over* every other stroke, whenever they were made. A tape
     * that let through what is written later would have to be made anew after every correction.
     */
    val coversInk: Boolean = false,
) {
    BALLPOINT(1.6f, 0.35f, 0f, 0.35f, 1f),
    FOUNTAIN(2.4f, 0.85f, 0.3f, 0.45f, 1f),
    CALLIGRAPHY(3.4f, 0.35f, 0.9f, 0.4f, 1f),
    PENCIL(2.0f, 0.7f, 0.2f, 0.25f, 0.95f, modulatesOpacityWithPressure = true, textured = true),
    BRUSH(6f, 0.95f, 0.5f, 0.55f, 1f),
    MARKER(4.5f, 0.1f, 0f, 0.4f, 1f),
    HIGHLIGHTER(18f, 0f, 0f, 0.5f, 0.35f, drawsBeneathInk = true),

    /**
     * The cover tape: hides what is under it until it is tapped. See
     * [com.example.noteapp.core.ink.CoverTapes]. A tool of its own, and not among [writing].
     */
    TAPE(20f, 0f, 0f, 0.5f, 1f, coversInk = true),
    ;

    companion object {
        /** The pens to choose from; the tape is not something to write with. */
        val writing: List<PenKind> = entries.filterNot { it.coversInk }
    }
}

@Serializable
enum class LineKind { DASHES, DOTS, DASH_DOT }

/** Marks laid down at even distances along a stroke instead of one unbroken line. */
@Serializable
data class LinePattern(
    val kind: LineKind = LineKind.DASHES,
    /** How long a dash is, its round ends included, in points. */
    val dashPoints: Float = DEFAULT_DASH_POINTS,
    /** The paper between one mark and the next, in points. */
    val gapPoints: Float = DEFAULT_GAP_POINTS,
) {
    fun scaledBy(factor: Float): LinePattern = copy(dashPoints = dashPoints * factor, gapPoints = gapPoints * factor)

    companion object {
        const val DEFAULT_DASH_POINTS: Float = 9f
        const val DEFAULT_GAP_POINTS: Float = 5f
        const val MIN_POINTS: Float = 0.5f
    }
}

/**
 * A brush, in engine-neutral terms.
 *
 * Nothing here comes from `androidx.ink`, PencilKit, or any other renderer, and that is the whole
 * point: the spec requires strokes to be stored so they re-render perfectly on a future engine.
 * A stroke therefore persists *what the user chose* and *what the pen reported*, and each platform
 * engine maps that onto its own brush at draw time. Swapping ink engines becomes a rendering
 * change, not a file migration.
 */
@Serializable
data class BrushSpec(
    val pen: PenKind = PenKind.BALLPOINT,
    val color: ArgbColor = ArgbColor.BLACK,
    /** Nominal stroke width in points, before pressure. */
    val sizePoints: Float = 2f,
    /** 0..1. */
    val opacity: Float = 1f,
    /** 0 = ignore pressure, 1 = full response. */
    val pressureResponse: Float = 1f,
    /** 0 = ignore tilt. Fountain and calligraphy pens use it for edge shape. */
    val tiltResponse: Float = 0f,
    /** 0..1 input stabilisation, the per-pen smoothing slider. */
    val smoothing: Float = 0.3f,
    /** Dashes or dots, or null for an ordinary line. */
    val line: LinePattern? = null,
    /** Of a cover tape that goes round a closed shape: whether all that is in the shape is covered too. */
    val filled: Boolean = false,
    /** Of a highlighter in the hand: it runs straight from where it goes down to where it is lifted. No stroke keeps this. */
    val straight: Boolean = false,
    /** Of a highlighter in the hand: it is as thick as the text under it is high, where there is any. Nor this. */
    val fitsText: Boolean = false,
) {
    /** Whether a stroke of it is more than the way the pen went. */
    val isGuided: Boolean get() = (straight || fitsText) && drawsBeneathInk

    /** As a stroke keeps it: what it looks like, and not how it was held. */
    val asDrawn: BrushSpec get() = if (straight || fitsText) copy(straight = false, fitsText = false) else this

    /** This brush making marks [factor] times as big: its width, and what its line is broken into. */
    fun scaledBy(factor: Float): BrushSpec =
        copy(sizePoints = sizePoints * factor, line = line?.scaledBy(factor))

    /** Highlighters draw beneath ink so they never darken what they cross. */
    val drawsBeneathInk: Boolean get() = pen.drawsBeneathInk

    val textured: Boolean get() = pen.textured

    val isTape: Boolean get() = pen.coversInk

    /** Whether this covers what is inside its line and not only what is under it. */
    val isFilledTape: Boolean get() = isTape && filled

    /** Effective opacity, combining the pen's own and the colour's alpha. */
    val effectiveOpacity: Float get() = (opacity.coerceIn(0f, 1f)) * (color.alpha / 255f)

    companion object {
        /** A pen of [kind] with its characteristic defaults and the given colour. */
        fun of(kind: PenKind, color: ArgbColor = ArgbColor.BLACK): BrushSpec = BrushSpec(
            pen = kind,
            color = color,
            sizePoints = kind.defaultSizePoints,
            opacity = kind.defaultOpacity,
            pressureResponse = kind.defaultPressureResponse,
            tiltResponse = kind.defaultTiltResponse,
            smoothing = kind.defaultSmoothing,
        )

        val DEFAULT_BALLPOINT = of(PenKind.BALLPOINT)
        val DEFAULT_HIGHLIGHTER = of(
            PenKind.HIGHLIGHTER,
            ArgbColor.of(0xFF, 0xFF, 0xE0, 0x40),
        )
    }
}

/** Affine placement of an object, kept decomposed so handles map onto it directly. */
@Serializable
data class Transform(
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float = 0f,
    val height: Float = 0f,
    val rotationDegrees: Float = 0f,
) {
    val bounds: RectPt get() = RectPt(x, y, x + width, y + height)
}
