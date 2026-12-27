package com.example.noteapp.core.tools

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.random.Random
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the pointer currently does. */
@Serializable
sealed interface Tool {
    @Serializable
    @SerialName("pen")
    data class Pen(val brush: BrushSpec) : Tool

    @Serializable
    @SerialName("eraser")
    data class Eraser(val settings: EraserSettings) : Tool

    /** Freehand selection: draw a loop round what you want. */
    @Serializable
    @SerialName("lasso")
    data object Lasso : Tool

    /** Rectangle selection: drag a box. The same selection, a different way to make it. */
    @Serializable
    @SerialName("rectangleSelect")
    data object RectangleSelect : Tool

    /** Milestone 4. */
    @Serializable
    @SerialName("text")
    data object Text : Tool

    /** Pointer pans and zooms instead of marking. */
    @Serializable
    @SerialName("pan")
    data object Pan : Tool

    /** Hides what is on the page until it is tapped. */
    @Serializable
    @SerialName("tape")
    data class Tape(val settings: TapeSettings) : Tool

    val marksThePage: Boolean get() = this is Pen || this is Eraser || this is Tape

    /**
     * Whether this tool wants the pointer for itself rather than letting it pan.
     *
     * Wider than [marksThePage], because a selection tool leaves no ink but must still receive the
     * drag that draws its loop. Whether a finger may is for [fingerDraws] to say, as for ink.
     */
    val capturesPointer: Boolean
        get() = marksThePage || this is Lasso || this is RectangleSelect
}

@Serializable
enum class EraserMode {
    /**
     * Removes whole strokes. Faster, and usually what someone wants when crossing out a word.
     */
    WHOLE_STROKE,

    /**
     * Cuts strokes where the eraser crossed them, keeping the rest. Implemented by splitting the
     * stroke into fragments of raw samples rather than by masking pixels - see
     * [com.example.noteapp.core.ink.StrokeSplitter].
     */
    PARTIAL,

    /**
     * Draw a loop, and lifting the pen removes what is in it: every stroke it touches, whole, and
     * the pictures, tables, boxes and sticky notes it goes right round.
     */
    CIRCLE,
}

/** What the eraser takes. */
enum class EraserTarget { EVERYTHING, HIGHLIGHTER, TAPE }

@Serializable
data class EraserSettings(
    val mode: EraserMode = EraserMode.WHOLE_STROKE,
    /** Diameter in points. */
    val sizePoints: Float = 24f,
    /**
     * Erase highlighter strokes and nothing else.
     *
     * The spec calls for this because highlighting is a separate pass over finished writing:
     * cleaning up the highlighting must not risk the words underneath.
     */
    val highlighterOnly: Boolean = false,
    /** Erase cover tape, lifted or not, and nothing else. It and [highlighterOnly] are never both on. */
    val tapeOnly: Boolean = false,
) {
    val target: EraserTarget
        get() = when {
            tapeOnly -> EraserTarget.TAPE
            highlighterOnly -> EraserTarget.HIGHLIGHTER
            else -> EraserTarget.EVERYTHING
        }

    val radiusPoints: Float get() = sizePoints / 2f
}

@Serializable
enum class TapeShape {
    /** Goes where the pen goes. */
    FREEHAND,

    /** Covers the box between where the pen goes down and where it is lifted, however it gets there. */
    RECTANGLE,
}

@Serializable
data class TapeSettings(
    val color: ArgbColor = ArgbColor.of(0xFF, 0xF2, 0xB8, 0x4B),
    /** How wide a freehand tape is, in points. */
    val widthPoints: Float = PenKind.TAPE.defaultSizePoints,
    val shape: TapeShape = TapeShape.RECTANGLE,
) {
    /** Always solid: a tape that can be seen through covers nothing. */
    val brush: BrushSpec
        get() = BrushSpec.of(PenKind.TAPE, ArgbColor(color.packed or (0xFF shl 24))).copy(sizePoints = widthPoints)
}

/** A saved pen, as it appears on the favourites bar. */
@Serializable
data class PenPreset(
    val id: String,
    val brush: BrushSpec,
) {
    companion object {
        fun of(brush: BrushSpec, random: Random = Random.Default): PenPreset =
            PenPreset(id = Base62.random(8, random), brush = brush)
    }
}

@Serializable
data class ColorPalette(
    val name: String,
    val colors: List<ArgbColor>,
)

/**
 * The drawing tools as the user has arranged them.
 *
 * Favourites are capped at ten, matching the spec's one-tap switching bar. The cap is a product
 * decision rather than a technical one: a bar you have to scroll is no longer one-tap.
 */
@Serializable
data class ToolPalette(
    val favourites: List<PenPreset> = defaultFavourites(),
    val activeFavouriteIndex: Int = 0,
    val eraser: EraserSettings = EraserSettings(),
    /** Most recent first. */
    val recentColors: List<ArgbColor> = emptyList(),
    val savedPalettes: List<ColorPalette> = emptyList(),
    val tape: TapeSettings = TapeSettings(),
) {
    val activePen: BrushSpec
        get() = favourites.getOrNull(activeFavouriteIndex)?.brush
            ?: favourites.firstOrNull()?.brush
            ?: BrushSpec.DEFAULT_BALLPOINT

    fun withActiveBrush(brush: BrushSpec): ToolPalette {
        if (favourites.isEmpty()) {
            return copy(favourites = listOf(PenPreset.of(brush)), activeFavouriteIndex = 0)
        }
        val index = activeFavouriteIndex.coerceIn(0, favourites.lastIndex)
        val updated = favourites.toMutableList()
        updated[index] = updated[index].copy(brush = brush)
        return copy(favourites = updated)
    }

    fun withFavouriteAdded(brush: BrushSpec, random: Random = Random.Default): ToolPalette {
        if (favourites.size >= MAX_FAVOURITES) return this
        return copy(
            favourites = favourites + PenPreset.of(brush, random),
            activeFavouriteIndex = favourites.size,
        )
    }

    fun withFavouriteRemoved(id: String): ToolPalette {
        val remaining = favourites.filterNot { it.id == id }
        if (remaining.isEmpty()) return copy(favourites = defaultFavourites(), activeFavouriteIndex = 0)
        return copy(
            favourites = remaining,
            activeFavouriteIndex = activeFavouriteIndex.coerceIn(0, remaining.lastIndex),
        )
    }

    fun withFavouriteMoved(from: Int, to: Int): ToolPalette {
        if (from !in favourites.indices) return this
        val target = to.coerceIn(0, favourites.lastIndex)
        if (from == target) return this
        val reordered = favourites.toMutableList()
        val moved = reordered.removeAt(from)
        reordered.add(target, moved)
        // Keep pointing at the same pen the user was using, wherever it ended up.
        val active = favourites.getOrNull(activeFavouriteIndex)?.id
        return copy(
            favourites = reordered,
            activeFavouriteIndex = reordered.indexOfFirst { it.id == active }.coerceAtLeast(0),
        )
    }

    /**
     * Records a colour as recently used.
     *
     * Moves an existing entry to the front rather than duplicating it, so the list stays a set of
     * distinct colours ordered by use - which is what makes it genuinely quicker than the picker.
     */
    fun withRecentColor(color: ArgbColor): ToolPalette {
        val deduplicated = listOf(color) + recentColors.filter { it.packed != color.packed }
        return copy(recentColors = deduplicated.take(MAX_RECENT_COLORS))
    }

    companion object {
        const val MAX_FAVOURITES: Int = 10
        const val MAX_RECENT_COLORS: Int = 18

        /**
         * The bar a new install starts with: the pens someone reaches for first, in the order a
         * right-handed person's thumb finds them.
         */
        fun defaultFavourites(): List<PenPreset> = listOf(
            BrushSpec.of(PenKind.BALLPOINT, ArgbColor.BLACK),
            BrushSpec.of(PenKind.BALLPOINT, ArgbColor.of(0xFF, 0xD3, 0x2F, 0x2F)),
            BrushSpec.of(PenKind.FOUNTAIN, ArgbColor.of(0xFF, 0x1A, 0x3A, 0x6B)),
            BrushSpec.of(PenKind.PENCIL, ArgbColor.of(0xFF, 0x42, 0x42, 0x42)),
            BrushSpec.of(PenKind.HIGHLIGHTER, ArgbColor.of(0xFF, 0xFF, 0xE0, 0x40)),
        ).mapIndexed { index, brush -> PenPreset(id = "default$index", brush = brush) }

        /** Swatches offered by the colour picker before the user saves any of their own. */
        fun defaultSwatches(): List<ArgbColor> = listOf(
            ArgbColor.BLACK,
            ArgbColor.of(0xFF, 0x42, 0x42, 0x42),
            ArgbColor.of(0xFF, 0x75, 0x75, 0x75),
            ArgbColor.WHITE,
            ArgbColor.of(0xFF, 0xD3, 0x2F, 0x2F),
            ArgbColor.of(0xFF, 0xF5, 0x7C, 0x00),
            ArgbColor.of(0xFF, 0xFB, 0xC0, 0x2D),
            ArgbColor.of(0xFF, 0x38, 0x8E, 0x3C),
            ArgbColor.of(0xFF, 0x00, 0x89, 0x7B),
            ArgbColor.of(0xFF, 0x19, 0x76, 0xD2),
            ArgbColor.of(0xFF, 0x1A, 0x3A, 0x6B),
            ArgbColor.of(0xFF, 0x7B, 0x1F, 0xA2),
            ArgbColor.of(0xFF, 0xC2, 0x18, 0x5B),
            ArgbColor.of(0xFF, 0x5D, 0x40, 0x37),
        )

        /**
         * The full grid: every hue in [defaultSwatches] at five lightnesses, plus a greyscale.
         *
         * Fourteen swatches is enough for a pen and visibly not enough for anything else - which
         * a device said out loud. The picker still has a hue square and a hex field, so nothing
         * here is reachable *only* from a swatch; what a grid adds is being able to find a
         * particular shade in one tap instead of aiming at a gradient.
         *
         * Generated from the base hues rather than written out, so the rows stay in step: the
         * shades of red and the shades of blue are the same five steps of the same curve, which is
         * what stops a palette looking hand-mixed.
         */
        fun fullSwatches(): List<ArgbColor> {
            val hues = listOf(
                ArgbColor.of(0xFF, 0xD3, 0x2F, 0x2F),
                ArgbColor.of(0xFF, 0xF5, 0x7C, 0x00),
                ArgbColor.of(0xFF, 0xFB, 0xC0, 0x2D),
                ArgbColor.of(0xFF, 0x8B, 0xC3, 0x4A),
                ArgbColor.of(0xFF, 0x38, 0x8E, 0x3C),
                ArgbColor.of(0xFF, 0x00, 0x89, 0x7B),
                ArgbColor.of(0xFF, 0x00, 0xAC, 0xC1),
                ArgbColor.of(0xFF, 0x19, 0x76, 0xD2),
                ArgbColor.of(0xFF, 0x1A, 0x3A, 0x6B),
                ArgbColor.of(0xFF, 0x7B, 0x1F, 0xA2),
                ArgbColor.of(0xFF, 0xC2, 0x18, 0x5B),
                ArgbColor.of(0xFF, 0x5D, 0x40, 0x37),
            )
            // Lighter than the hue, the hue itself, then darker. Mixing towards white and black
            // rather than towards a named tint, so one table drives every row.
            val mixes = listOf(0.72f, 0.4f, 0f, -0.3f, -0.6f)
            val shades = hues.flatMap { hue -> mixes.map { mix -> hue.mixed(mix) } }
            val greys = listOf(0f, 0.2f, 0.38f, 0.56f, 0.74f, 0.88f, 1f).map { level ->
                val value = (level * 255f).toInt().coerceIn(0, 255)
                ArgbColor.of(0xFF, value, value, value)
            }
            return greys + shades
        }
    }
}

/**
 * What the S Pen's side button does.
 *
 * Read through the standard [MotionEvent][android.view.MotionEvent] button state, so it works on
 * any stylus that reports a barrel button and needs no vendor SDK.
 */
@Serializable
enum class StylusButtonAction {
    NONE,
    ERASER,
    LASSO,
    HIGHLIGHTER,
    LAST_PEN,
    PAN,
    UNDO,
    REDO,
    TOGGLE_PEN_ERASER,
    COLOR_PICKER,
}

@Serializable
data class StylusSettings(
    /** While the button is held and the pen is writing. */
    val holdAction: StylusButtonAction = StylusButtonAction.ERASER,
    /** A click while hovering, not touching. */
    val clickAction: StylusButtonAction = StylusButtonAction.UNDO,
    val doubleClickAction: StylusButtonAction = StylusButtonAction.TOGGLE_PEN_ERASER,
    /** Show the pen tip's size and colour under a hovering stylus. */
    val showHoverCursor: Boolean = true,
    /**
     * Treat the pen's eraser end as an eraser.
     *
     * Android reports it as a distinct tool type, so this needs no calibration - but a user who
     * has remapped the button may prefer the tip to keep drawing.
     */
    val useEraserTip: Boolean = true,
    /** An Apple Pencil Pro squeezed. [StylusButtonAction.ERASER] erases for as long as it is; anything else happens on letting go. */
    val squeezeAction: StylusButtonAction = StylusButtonAction.TOGGLE_PEN_ERASER,
    /** An Apple Pencil tapped twice on its side. */
    val sideTapAction: StylusButtonAction = StylusButtonAction.TOGGLE_PEN_ERASER,
    /** An Apple Pencil Pro is felt in the hand when a shape is put straight. */
    val vibrates: Boolean = true,
)

/** What a finger does on the canvas. */
@Serializable
enum class FingerAction {
    DRAW,
    PAN_AND_ZOOM,

    /**
     * Draw until a stylus is seen, then pan.
     *
     * The spec's default, and the right one: on a tablet with no pen a finger must be able to
     * write, but the moment a pen is in play a finger resting on the page is almost always the
     * user's hand rather than an intent to draw.
     */
    AUTO,
}

/**
 * Whether one finger draws, given the setting and whether a pen has been seen.
 *
 * What the toolbar's finger toggle shows as its state. With [FingerAction.AUTO] it changes by
 * itself the first time a pen touches the screen, which is exactly what the toggle has to reflect.
 */
fun fingerDraws(action: FingerAction, stylusSeen: Boolean): Boolean = when (action) {
    FingerAction.DRAW -> true
    FingerAction.PAN_AND_ZOOM -> false
    FingerAction.AUTO -> !stylusSeen
}

/**
 * The setting that makes a finger draw or not, chosen from the toolbar.
 *
 * Always an explicit [FingerAction.DRAW] or [FingerAction.PAN_AND_ZOOM], never back to AUTO: once
 * someone has said what they want, a pen appearing must not quietly change it.
 */
fun fingerActionFor(draws: Boolean): FingerAction =
    if (draws) FingerAction.DRAW else FingerAction.PAN_AND_ZOOM

@Serializable
enum class ToolbarPosition { TOP, BOTTOM, LEFT, RIGHT, FLOATING }

@Serializable
enum class ToolSlot {
    PEN,
    FAVOURITES,
    ERASER,
    COLOUR,
    UNDO,
    REDO,
    PAGE,
    LASSO,
    RECTANGLE_SELECT,
    SHAPES,
    RULER,
    ZOOM,
    TEXT,
}

@Serializable
data class ToolbarSettings(
    val position: ToolbarPosition = ToolbarPosition.BOTTOM,
    /** Ordered and filtered by the user; anything absent is hidden. */
    val slots: List<ToolSlot> = defaultSlots(),
    /** Where the handle of a floating one is, across and down the room there is, 0 to 1. */
    val x: Float = 0.2f,
    val y: Float = 0.3f,
    /** A floating one is as it was at the edge it came from: from the left or right it stands. */
    val stands: Boolean = false,
) {
    /** Its tools are one under another. */
    val isUpright: Boolean
        get() = when (position) {
            ToolbarPosition.LEFT, ToolbarPosition.RIGHT -> true
            ToolbarPosition.TOP, ToolbarPosition.BOTTOM -> false
            ToolbarPosition.FLOATING -> stands
        }

    fun at(position: ToolbarPosition): ToolbarSettings = copy(position = position, stands = isUpright)

    /**
     * Let go by a finger at [x], [y] in a room of [width] by [height]. Within [reach] of an edge it goes to that edge,
     * the nearest; else it stays under the finger.
     */
    fun droppedAt(x: Float, y: Float, width: Float, height: Float, reach: Float): ToolbarSettings {
        val edge = edgeNear(x, y, width, height, reach)
        return if (edge != null) at(edge) else at(ToolbarPosition.FLOATING).copy(x = (x / width).coerceIn(0f, 1f), y = (y / height).coerceIn(0f, 1f))
    }

    companion object {
        fun edgeNear(x: Float, y: Float, width: Float, height: Float, reach: Float): ToolbarPosition? = listOf(
            ToolbarPosition.BOTTOM to height - y, ToolbarPosition.TOP to y,
            ToolbarPosition.LEFT to x, ToolbarPosition.RIGHT to width - x,
        ).minBy { it.second }.takeIf { it.second <= reach }?.first

        /** Tools the app actually implements. Text joins the default with milestone 4. */
        fun defaultSlots(): List<ToolSlot> = listOf(
            ToolSlot.PEN,
            ToolSlot.FAVOURITES,
            ToolSlot.ERASER,
            ToolSlot.LASSO,
            ToolSlot.COLOUR,
            ToolSlot.SHAPES,
            ToolSlot.RULER,
            ToolSlot.UNDO,
            ToolSlot.REDO,
            ToolSlot.ZOOM,
            ToolSlot.PAGE,
        )
    }
}
