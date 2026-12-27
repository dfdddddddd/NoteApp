package com.example.noteapp.core.tools

import kotlinx.serialization.Serializable

/** Which mouse button, independent of any platform's bit mask. */
@Serializable
enum class MouseButton { PRIMARY, SECONDARY, TERTIARY }

/** What a mouse drag should do. */
sealed interface MouseIntent {
    /** The active tool, as on a touch screen. */
    data class UseTool(val intent: PointerIntent) : MouseIntent

    data object Pan : MouseIntent

    /** Put the caret, or extend a text selection, at this point. */
    data object PlaceCaret : MouseIntent

    /** Open a context menu for whatever is under the pointer. */
    data object ContextMenu : MouseIntent

    data object Ignore : MouseIntent
}

/** What turning the wheel should do. */
@Serializable
enum class WheelIntent { ZOOM, SCROLL_VERTICAL, SCROLL_HORIZONTAL }

/**
 * The pointer's appearance, which is how a mouse user knows what a click will do.
 *
 * Named by meaning rather than by the platform's cursor constants, for the same reason as
 * [KeyName]: each platform maps these onto its own set in one `when`.
 */
@Serializable
enum class CursorShape {
    DEFAULT,

    /** An I-beam: text can be selected here. */
    TEXT,

    /** Crosshair: a mark will be made here. */
    CROSSHAIR,
    GRAB,
    GRABBING,
    MOVE,
    RESIZE_HORIZONTAL,
    RESIZE_VERTICAL,
    RESIZE_DIAGONAL_DOWN,
    RESIZE_DIAGONAL_UP,
    ROTATE,
}

/** What is under the pointer, which is what decides the cursor and a click's meaning. */
@Serializable
enum class HoverTarget {
    NOTHING,
    INK,
    TEXT,
    SELECTION_INTERIOR,
    SELECTION_HANDLE_CORNER,
    SELECTION_HANDLE_ROTATE,
    TABLE_COLUMN_BORDER,
    TABLE_ROW_BORDER,
    RULER,
}

/**
 * The mouse and trackpad, as decisions.
 *
 * ## Why a mouse is not a finger
 *
 * The spec asks for mouse and trackpad support, and the temptation is to treat a mouse as a
 * one-finger touch. That is wrong in four specific ways, and each of them is a rule here:
 *
 * * **There is no palm to reject and no pinch to confuse a drag with**, so a mouse drag always
 *   does the active tool's job rather than being second-guessed.
 * * **A mouse has a right button**, which means a context menu - the one input affordance a touch
 *   screen does not have and that a desktop user will look for first.
 * * **A mouse has a wheel**, and the wheel means scroll, with Ctrl meaning zoom. Getting that the
 *   wrong way round is the single most irritating thing a canvas app can do on a desktop.
 * * **A mouse hovers**, so the cursor can say in advance what a click will do. On a touch screen
 *   there is nowhere to put that information.
 */
object MouseInput {

    fun decide(
        button: MouseButton,
        activeTool: Tool,
        palette: ToolPalette,
        /** What the pointer is over, which decides whether a click edits text or draws. */
        target: HoverTarget = HoverTarget.NOTHING,
        /** Whether a text frame is currently being edited. */
        editingText: Boolean = false,
        spaceHeld: Boolean = false,
    ): MouseIntent = when (button) {
        // Right-click never marks the page, whatever the tool: a context menu that sometimes drew
        // a line instead would be unusable.
        MouseButton.SECONDARY -> MouseIntent.ContextMenu

        // Middle-drag pans, as it does in every drawing application. It is the one gesture a
        // desktop user can rely on without changing tool.
        MouseButton.TERTIARY -> MouseIntent.Pan

        MouseButton.PRIMARY -> when {
            // Space-drag pans too, for a keyboard-and-mouse user with no middle button.
            spaceHeld -> MouseIntent.Pan
            target == HoverTarget.TEXT && (editingText || activeTool is Tool.Text) ->
                MouseIntent.PlaceCaret
            activeTool is Tool.Text -> MouseIntent.PlaceCaret
            else -> MouseIntent.UseTool(
                InputRouter.decide(
                    pointer = PointerTool.MOUSE,
                    activeTool = activeTool,
                    palette = palette,
                ),
            )
        }
    }

    /**
     * What the wheel does.
     *
     * Ctrl zooms and Shift scrolls sideways, which is what every canvas application on a desktop
     * does. Making the bare wheel zoom - the other choice - means a user reading a long note
     * zooms it by accident on every flick.
     */
    fun wheel(ctrl: Boolean, shift: Boolean): WheelIntent = when {
        ctrl -> WheelIntent.ZOOM
        shift -> WheelIntent.SCROLL_HORIZONTAL
        else -> WheelIntent.SCROLL_VERTICAL
    }

    /**
     * The cursor to show, so a click's effect is known before it happens.
     *
     * Order matters here: a handle under the pointer wins over the tool, because the handle is the
     * more specific thing and is what the user is aiming at.
     */
    fun cursorFor(
        activeTool: Tool,
        target: HoverTarget,
        spaceHeld: Boolean = false,
        panning: Boolean = false,
    ): CursorShape = when {
        panning -> CursorShape.GRABBING
        spaceHeld -> CursorShape.GRAB
        target == HoverTarget.SELECTION_HANDLE_ROTATE -> CursorShape.ROTATE
        target == HoverTarget.SELECTION_HANDLE_CORNER -> CursorShape.RESIZE_DIAGONAL_DOWN
        target == HoverTarget.SELECTION_INTERIOR -> CursorShape.MOVE
        target == HoverTarget.TABLE_COLUMN_BORDER -> CursorShape.RESIZE_HORIZONTAL
        target == HoverTarget.TABLE_ROW_BORDER -> CursorShape.RESIZE_VERTICAL
        target == HoverTarget.RULER -> CursorShape.MOVE
        target == HoverTarget.TEXT -> CursorShape.TEXT
        activeTool is Tool.Text -> CursorShape.TEXT
        activeTool is Tool.Pan -> CursorShape.GRAB
        activeTool.capturesPointer -> CursorShape.CROSSHAIR
        else -> CursorShape.DEFAULT
    }

    /**
     * Wheel movement converted to a zoom factor.
     *
     * Exponential in the scroll amount rather than linear, because zoom is multiplicative: two
     * equal flicks of the wheel should change the scale by the same ratio each time, not by the
     * same number of percentage points - otherwise zooming out gets slower and slower and zooming
     * in runs away.
     */
    fun zoomFactorFor(scrollSteps: Float): Float {
        if (scrollSteps == 0f) return 1f
        var factor = 1f
        val steps = scrollSteps.coerceIn(-MAX_STEPS_PER_EVENT, MAX_STEPS_PER_EVENT)
        // A positive scroll is "away from the user", which zooms in.
        val ratio = if (steps > 0) WHEEL_ZOOM_RATIO else 1f / WHEEL_ZOOM_RATIO
        var remaining = if (steps > 0) steps else -steps
        while (remaining >= 1f) {
            factor *= ratio
            remaining -= 1f
        }
        if (remaining > 0f) {
            // The fractional part of a smooth trackpad scroll, interpolated geometrically.
            factor *= 1f + (ratio - 1f) * remaining
        }
        return factor
    }

    /**
     * Wheel movement converted to a pan distance in pixels.
     *
     * The `+ 0f` is not noise: negating zero gives negative zero, which is equal to zero in
     * arithmetic but not to `Float.equals`, so it would make a no-op scroll compare unequal to no
     * scroll at all anywhere a caller holds the value in a data class or a map key.
     */
    fun scrollPixelsFor(scrollSteps: Float): Float =
        -scrollSteps * SCROLL_PIXELS_PER_STEP + 0f

    /** One notch of a wheel changes the scale by this ratio. */
    const val WHEEL_ZOOM_RATIO: Float = 1.15f

    /** One notch of a wheel scrolls this far. About three lines of body text. */
    const val SCROLL_PIXELS_PER_STEP: Float = 64f

    /**
     * Cap on one event's scroll amount.
     *
     * A trackpad can report a very large delta after a pause, and an uncapped zoom would jump from
     * 100% to the limit in one flick.
     */
    const val MAX_STEPS_PER_EVENT: Float = 8f
}
