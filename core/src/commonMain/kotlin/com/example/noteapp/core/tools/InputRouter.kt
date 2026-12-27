package com.example.noteapp.core.tools

import com.example.noteapp.core.doc.BrushSpec

/** What kind of thing is touching the screen, independent of any platform's constants. */
enum class PointerTool {
    STYLUS,

    /** The eraser end of a pen. Android reports it as a distinct tool type. */
    ERASER_TIP,
    FINGER,
    MOUSE,

    /**
     * Something the digitiser itself classified as a palm.
     *
     * Modern Android panels report this, and when they do it is far more reliable than anything
     * guessable from touch geometry.
     */
    PALM,
    UNKNOWN,
}

/** What a pointer should actually do. */
sealed interface PointerIntent {
    data class Draw(
        val brush: BrushSpec,
        /** A box from the first point to the last, rather than the way between them. */
        val rectangle: Boolean = false,
    ) : PointerIntent
    data class Erase(val settings: EraserSettings) : PointerIntent
    data object Pan : PointerIntent

    /** Draw a selection loop, freehand or as a box. */
    data class Select(val rectangle: Boolean) : PointerIntent

    /** Swallow this pointer entirely: a palm, or a finger while the pen is writing. */
    data object Ignore : PointerIntent
}

/**
 * Decides what each pointer does.
 *
 * ## Why this is shared, tested code
 *
 * Palm rejection and stylus-button handling are the two places where getting the rules subtly wrong
 * produces the complaints that make a note app unusable - a stray mark from the side of a hand, an
 * eraser that will not engage. They are also pure decisions over a handful of inputs, with no
 * platform API involved once the tool type is named. So they live here, where every combination can
 * be enumerated in a test, rather than inside a gesture handler where they cannot.
 *
 * ## The rules, and why
 *
 * * **A palm never marks.** Both an explicitly classified palm and, while a stylus is down, every
 *   finger. A pen user rests their hand on the page constantly; that is the single most important
 *   rule in the whole input path.
 * * **The pen wins.** A stylus always draws with the active tool, whatever a finger is doing.
 * * **A finger that does not draw does not select either.** The switch says whether one finger works
 *   or moves the page, and a lasso drawn by mistake while scrolling is as unwelcome as ink.
 * * **A finger's job depends on whether a pen exists.** [FingerAction.AUTO] - the default - lets a
 *   finger draw on a device that has never seen a stylus, and pans once one has been used. A
 *   tablet with no pen must still be usable; a tablet with a pen should not get stray finger marks.
 * * **Two fingers always pan.** Whatever the finger setting, a second finger means a gesture, not
 *   a second line.
 * * **The side button overrides the tool, it does not change it.** Holding it makes the pen an
 *   eraser for as long as it is held; letting go returns the pen the user chose. A mode that stuck
 *   would be a trap.
 */
object InputRouter {

    fun decide(
        pointer: PointerTool,
        activeTool: Tool,
        palette: ToolPalette,
        stylusSettings: StylusSettings = StylusSettings(),
        fingerAction: FingerAction = FingerAction.AUTO,
        stylusSeen: Boolean = false,
        stylusButtonDown: Boolean = false,
        stylusCurrentlyDown: Boolean = false,
        concurrentPointers: Int = 1,
    ): PointerIntent = when (pointer) {
        PointerTool.PALM -> PointerIntent.Ignore

        PointerTool.ERASER_TIP ->
            if (stylusSettings.useEraserTip) {
                PointerIntent.Erase(palette.eraser)
            } else {
                drawWith(activeTool, palette)
            }

        PointerTool.STYLUS -> when {
            // Held button: an eraser (or whatever it is mapped to) for as long as it is held.
            stylusButtonDown -> heldButtonIntent(activeTool, palette, stylusSettings)
            else -> drawWith(activeTool, palette)
        }

        PointerTool.FINGER -> when {
            // The hand resting beside a writing pen. The most important rule here.
            stylusCurrentlyDown -> PointerIntent.Ignore
            concurrentPointers >= 2 -> PointerIntent.Pan
            !activeTool.capturesPointer -> PointerIntent.Pan
            !fingerDraws(fingerAction, stylusSeen) -> PointerIntent.Pan
            else -> drawWith(activeTool, palette)
        }

        // A mouse or trackpad draws: there is no palm to reject and no pinch to confuse it with.
        PointerTool.MOUSE -> drawWith(activeTool, palette)

        PointerTool.UNKNOWN -> if (stylusCurrentlyDown) PointerIntent.Ignore else PointerIntent.Pan
    }

    private fun heldButtonIntent(
        activeTool: Tool,
        palette: ToolPalette,
        settings: StylusSettings,
    ): PointerIntent = when (settings.holdAction) {
        // The eraser as it is set in the toolbar, in every respect.
        StylusButtonAction.ERASER -> PointerIntent.Erase(palette.eraser)

        StylusButtonAction.HIGHLIGHTER ->
            PointerIntent.Draw(
                palette.favourites
                    .map { it.brush }
                    .firstOrNull { it.drawsBeneathInk }
                    ?: BrushSpec.DEFAULT_HIGHLIGHTER,
            )

        StylusButtonAction.PAN -> PointerIntent.Pan

        StylusButtonAction.LASSO -> PointerIntent.Select(rectangle = false)

        // The remaining actions are momentary commands rather than modes, handled when the button
        // is clicked rather than held, so holding it just keeps drawing.
        else -> drawWith(activeTool, palette)
    }

    private fun drawWith(activeTool: Tool, palette: ToolPalette): PointerIntent =
        when (activeTool) {
            is Tool.Pen -> PointerIntent.Draw(activeTool.brush)
            is Tool.Eraser -> PointerIntent.Erase(activeTool.settings)
            is Tool.Tape -> PointerIntent.Draw(activeTool.settings.brush, activeTool.settings.shape == TapeShape.RECTANGLE)
            Tool.Pan -> PointerIntent.Pan
            Tool.Lasso, Tool.RectangleSelect -> selectWith(activeTool)
            // Typed text arrives with milestone 4; marking the page would be worse than nothing.
            Tool.Text -> PointerIntent.Ignore
        }

    private fun selectWith(activeTool: Tool): PointerIntent =
        PointerIntent.Select(rectangle = activeTool is Tool.RectangleSelect)

    /**
     * Whether a button click should be treated as a command rather than a mode.
     *
     * Click and double-click fire on release while hovering, so they are one-shot actions; hold is
     * the only modal one.
     */
    fun isMomentary(action: StylusButtonAction): Boolean = when (action) {
        StylusButtonAction.UNDO,
        StylusButtonAction.REDO,
        StylusButtonAction.TOGGLE_PEN_ERASER,
        StylusButtonAction.COLOR_PICKER,
        StylusButtonAction.LAST_PEN,
        -> true

        else -> false
    }
}
