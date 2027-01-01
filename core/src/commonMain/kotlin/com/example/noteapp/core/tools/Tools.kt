package com.example.noteapp.core.tools

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import kotlin.math.abs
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
    /** Whether a closed shape of freehand tape covers what is in it, or is only laid along its edge. */
    val filled: Boolean = true,
) {
    /** Always solid: a tape that can be seen through covers nothing. */
    val brush: BrushSpec
        get() = BrushSpec.of(PenKind.TAPE, ArgbColor(color.packed or (0xFF shl 24))).copy(sizePoints = widthPoints, filled = filled)
}

/**
 * A pen as it was set: one on the bar, one kept among all presets, or the normal pen.
 *
 * Settings files from before presets had names have only the first two.
 */
@Serializable
data class PenPreset(
    val id: String,
    val brush: BrushSpec,
    /** Null where it is called by its kind and colour. */
    val name: String? = null,
    /** Which of the pictures of its kind it has. See [shownPicture]. */
    val picture: Int = 0,
    /**
     * Nobody has picked its colour: it is black, and on dark paper something that can be seen there.
     * The first pen of settings from before this was kept is taken to be one of these while it is black.
     */
    val followsPaper: Boolean = id == FIRST_ID && brush.color == ArgbColor.BLACK,
    /** What it was set to as each other kind of pen it has been. */
    val others: Map<PenKind, BrushSpec> = emptyMap(),
) {
    /** A picture that only a newer version has is shown as the first. */
    val shownPicture: Int get() = if (picture in 0 until PICTURES) picture else 0

    /** As it writes on paper where [unchosen] is the colour of a pen nobody gave one. */
    fun brushOn(unchosen: ArgbColor): BrushSpec = if (followsPaper && !brush.drawsBeneathInk) brush.copy(color = unchosen) else brush

    /** Set to [changed], which may be another kind of pen: what it was as this kind is kept then. */
    fun withBrush(changed: BrushSpec): PenPreset = copy(
        brush = changed,
        followsPaper = followsPaper && changed.color == brush.color,
        others = if (changed.pen == brush.pen) others else others + (brush.pen to brush) - changed.pen,
    )

    /** The same place as another kind of pen: as it was set when it last was one, in the colour it has now. */
    fun ofKind(kind: PenKind): PenPreset = if (kind == brush.pen) this
    else withBrush((others[kind] ?: BrushSpec.of(kind).copy(line = brush.line)).copy(color = brush.color))

    /** The kind's own settings again. */
    fun asUsual(): PenPreset = withBrush(BrushSpec.of(brush.pen, brush.color))

    companion object {
        /** How many pictures there are of each kind of pen. */
        const val PICTURES: Int = 5
        const val MAX_NAME_LENGTH: Int = 40
        internal const val FIRST_ID: String = "default0"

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
 * The drawing tools as the user has arranged them. One for the whole app; only [inHand] is each open note's own.
 *
 * The bar holds [MAX_FAVOURITES], and [offBar] what there is beside them, without a limit. The [normal] pen is
 * no preset: it takes what a size or a colour picked with a preset in hand would otherwise change in that.
 */
@Serializable
data class ToolPalette(
    /** The presets on the bar. */
    val favourites: List<PenPreset> = defaultFavourites(),
    /** Which was in hand, in settings from before there was [inHand]. Kept up for an older version to read. */
    val activeFavouriteIndex: Int = 0,
    val eraser: EraserSettings = EraserSettings(),
    /** Most recent first. */
    val recentColors: List<ArgbColor> = emptyList(),
    val savedPalettes: List<ColorPalette> = emptyList(),
    val tape: TapeSettings = TapeSettings(),
    /** The presets that are not on the bar. */
    val offBar: List<PenPreset> = emptyList(),
    val normal: PenPreset = PenPreset(NORMAL_ID, BrushSpec.DEFAULT_BALLPOINT, followsPaper = true),
    /** The id of the pen in hand, which need not be on the bar. As saved, that of the pen taken up last. */
    val inHand: String? = null,
    /** The three sizes of each kind of pen for which one was set. See [sizesOf]. */
    val sizes: Map<PenKind, List<Float>> = emptyMap(),
) {
    /** Every preset there is, those on the bar first. */
    val presets: List<PenPreset> get() = favourites + offBar

    /** One that was deleted, perhaps in another note, leaves the normal pen in hand. */
    val penInHand: PenPreset
        get() = if (inHand == null) favourites.getOrNull(activeFavouriteIndex) ?: favourites.firstOrNull() ?: normal
        else find(inHand) ?: normal

    val isNormalInHand: Boolean get() = penInHand.id == NORMAL_ID

    val activePen: BrushSpec get() = penInHand.brush

    fun find(id: String): PenPreset? = if (id == NORMAL_ID) normal else favourites.firstOrNull { it.id == id } ?: offBar.firstOrNull { it.id == id }

    fun isOnBar(id: String): Boolean = favourites.any { it.id == id }

    /** Where on the bar a preset is, or null for one that is not on it. */
    fun placeOf(id: String): Int? = favourites.indexOfFirst { it.id == id }.takeIf { it >= 0 }

    fun withTakenUp(id: String): ToolPalette =
        if (find(id) == null) this else copy(inHand = id, activeFavouriteIndex = placeOf(id) ?: activeFavouriteIndex)

    /** Changes one pen and nothing else. */
    fun edited(id: String, change: (PenPreset) -> PenPreset): ToolPalette {
        fun List<PenPreset>.changed() = map { if (it.id == id) change(it) else it }
        return if (id == NORMAL_ID) copy(normal = change(normal)) else copy(favourites = favourites.changed(), offBar = offBar.changed())
    }

    fun withActiveBrush(brush: BrushSpec): ToolPalette = edited(penInHand.id) { it.withBrush(brush) }

    // ----------------------------------------------------------------- presets

    /** A copy of the pen in hand beside it on the bar, and in hand. With the bar full it is only among all presets. */
    fun withSavedAsNew(random: Random = Random.Default): ToolPalette {
        val from = penInHand
        val copy = from.copy(id = Base62.random(8, random), name = null, picture = freePicture(from.brush.pen, after = if (isNormalInHand) -1 else from.shownPicture))
        return withAdded(copy, at = if (isNormalInHand) 0 else placeOf(from.id)?.plus(1))
    }

    /** An ordinary ballpoint, to be made something of. */
    fun withNewPreset(random: Random = Random.Default): ToolPalette = withAdded(
        PenPreset.of(BrushSpec.DEFAULT_BALLPOINT, random).copy(picture = freePicture(PenKind.BALLPOINT, after = -1), followsPaper = true), at = null,
    )

    private fun withAdded(pen: PenPreset, at: Int?): ToolPalette = withPlaced(pen, at).withTakenUp(pen.id)

    /** On the bar at [at], or at its end, as long as there is room. */
    private fun withPlaced(pen: PenPreset, at: Int?): ToolPalette =
        if (favourites.size >= MAX_FAVOURITES) pinned().copy(offBar = offBar + pen)
        else (at ?: favourites.size).coerceIn(0, favourites.size).let { pinned().copy(favourites = favourites.take(it) + pen + favourites.drop(it)) }

    /** The next picture that no pen of [kind] on the bar has, or simply the next one where all are taken. */
    private fun freePicture(kind: PenKind, after: Int): Int {
        val taken = favourites.filter { it.brush.pen == kind }.map { it.shownPicture }.toSet()
        val following = (1..PenPreset.PICTURES).map { (after + it) % PenPreset.PICTURES }
        return following.firstOrNull { it !in taken } ?: following.first()
    }

    /** Puts a preset on the bar, which has to have room for it, or takes it off, which does not delete it. */
    fun withOnBar(id: String, on: Boolean): ToolPalette {
        val pen = presets.firstOrNull { it.id == id } ?: return this
        if (on == isOnBar(id) || (on && favourites.size >= MAX_FAVOURITES)) return this
        return if (on) pinned().copy(favourites = favourites + pen, offBar = offBar - pen)
        else pinned().copy(favourites = favourites - pen, offBar = offBar + pen)
    }

    /** The last preset stays, and so does the normal pen. */
    fun withDeleted(id: String): ToolPalette = if (presets.size <= 1 || presets.none { it.id == id }) this
    else pinned().copy(favourites = favourites.filterNot { it.id == id }, offBar = offBar.filterNot { it.id == id })

    /** Takes back [withDeleted]. [place] is what [placeOf] said before. */
    fun withRestored(pen: PenPreset, place: Int?): ToolPalette = when {
        find(pen.id) != null -> this
        place == null -> copy(offBar = offBar + pen)
        else -> withPlaced(pen, place)
    }

    /** Moves a preset [by] places among those on the bar, or among those that are not. */
    fun withMoved(id: String, by: Int): ToolPalette {
        fun List<PenPreset>.moved(): List<PenPreset> {
            val from = indexOfFirst { it.id == id }
            if (from < 0) return this
            return toMutableList().apply { add((from + by).coerceIn(0, lastIndex), removeAt(from)) }
        }
        return pinned().copy(favourites = favourites.moved(), offBar = offBar.moved())
    }

    /** Says which pen is in hand by its id, before its place may come to be another's. */
    private fun pinned(): ToolPalette = if (inHand == null) copy(inHand = penInHand.id) else this

    // ----------------------------------------------------------------- the normal pen and the three sizes

    /** The normal pen in hand, with what [change] makes of the pen that was. A preset stays as it is. */
    private fun withNormalPen(change: (PenPreset) -> PenPreset): ToolPalette {
        val from = penInHand
        val taken = if (isNormalInHand) normal else normal.withBrush(from.brush).copy(followsPaper = from.followsPaper)
        return copy(normal = change(taken), inHand = NORMAL_ID)
    }

    fun withColor(color: ArgbColor): ToolPalette = withNormalPen { it.withBrush(it.brush.copy(color = color)).copy(followsPaper = false) }

    /** Small, middle and big. */
    fun sizesOf(kind: PenKind): List<Float> = sizes[kind]?.takeIf { it.size == SIZES } ?: listOf(0.5f, 1f, 2f).map { kind.defaultSizePoints * it }

    /** Which of the three the pen in hand writes in, or null for a size of its own. */
    val sizeInHand: Int? get() = sizesOf(activePen.pen).indexOfFirst { abs(it - activePen.sizePoints) < 0.05f }.takeIf { it >= 0 }

    fun withSizePicked(index: Int): ToolPalette = withNormalPen { it.withBrush(it.brush.copy(sizePoints = sizesOf(it.brush.pen)[index])) }

    fun withSize(kind: PenKind, index: Int, points: Float): ToolPalette =
        copy(sizes = sizes + (kind to sizesOf(kind).mapIndexed { at, size -> if (at == index) points else size }))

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
        const val MAX_FAVOURITES: Int = 20
        const val NORMAL_ID: String = "normal"
        const val SIZES: Int = 3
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
