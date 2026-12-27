package com.example.noteapp.core.tools

import kotlinx.serialization.Serializable

/**
 * What a gesture does to the text it lands on.
 *
 * One list for both gestures, because the two questions are the same question: "I have pointed at
 * some text - what should happen to it?". [OFF] is first and is the default of both, deliberately:
 * a gesture that edits text must be something the user chose, not something they discover by
 * deleting a paragraph while writing.
 */
@Serializable
enum class GestureAction {
    /**
     * Nothing special. A scribble is just a stroke; a double-tap does what it always did.
     */
    OFF,

    /** Select what was pointed at. Non-destructive: nothing changes until the user acts on it. */
    SELECT,

    /** Delete what was pointed at. One undo step. */
    REMOVE,

    /**
     * Switch between the pen and the eraser. A double-tap only, and with the pen only.
     *
     * Needs nothing under the tap - it is the same command as the S Pen button's double-click, on
     * the tip. A finger's double-tap keeps resetting the zoom, because a finger is not where the
     * eraser lives.
     */
    TOGGLE_ERASER,
}

/**
 * The gestures that act on text, and what each does.
 *
 * ## "Text" means both kinds
 *
 * Typed text and handwriting. A scribble over a word of handwriting and a scribble over a word of
 * typing are the same gesture to the person making it, so both are targets - handwriting first,
 * because it is what the pen was already drawing.
 *
 * ## Both are off until chosen
 *
 * Adding a setting must not change what the app does until it is used. A double-tap used to reset
 * the zoom wherever it landed, and it still does while this is [GestureAction.OFF]; and a
 * scribble-to-delete is the single gesture most likely to misfire on ordinary handwriting, so it
 * has to be an informed opt-in.
 */
@Serializable
data class GestureSettings(
    /**
     * A back-and-forth scribble over text. In effect, [GestureAction.REMOVE] or nothing: see
     * [effectiveScribble].
     */
    val scribble: GestureAction = GestureAction.OFF,
    /**
     * Two quick taps with the pen, or with a finger.
     *
     * With a finger on bare paper it is unaffected whatever this is set to: it still resets the
     * zoom.
     */
    val doubleTap: GestureAction = GestureAction.OFF,
    /**
     * How far apart a pen's two taps may land and still be one double-tap, in millimetres.
     *
     * A setting because it is the one number everyone's hand disagrees about. Too small and a
     * double-tap that wanders a little is two dots; too large and two quick dots - a full stop
     * and the next letter's dot - become a double-tap. See [doubleTapSlopPoints].
     *
     * The finger's double-tap has its own, larger reach in screen pixels and is not governed by
     * this.
     */
    val doubleTapSlopMm: Float = DEFAULT_SLOP_MM,
    /**
     * The longest gap between a pen's two taps for them to be one double-tap, in milliseconds.
     *
     * The other half of the same question as [doubleTapSlopMm], and the one that depends on how
     * fast
     * a hand taps rather than how steady it is. Measured from the end of the first tap to the start
     * of the second. Too short and a slower double-tap is two dots; too long and two dots written
     * one after the other become one gesture.
     *
     * Like the distance, it is the pen's: a finger's double-tap has its own timing.
     */
    val doubleTapWindowMillis: Int = DEFAULT_WINDOW_MILLIS,
) {
    /** [doubleTapSlopMm] in the document's own unit, held to the range the slider allows. */
    val doubleTapSlopPoints: Float
        get() = doubleTapSlopMm.coerceIn(MIN_SLOP_MM, MAX_SLOP_MM) * POINTS_PER_MM

    /** [doubleTapWindowMillis], held to the range the slider allows. */
    val doubleTapWindow: Long
        get() = doubleTapWindowMillis.coerceIn(MIN_WINDOW_MILLIS, MAX_WINDOW_MILLIS).toLong()

    /**
     * What a scribble actually does: erase, or nothing.
     *
     * A scribble over your own writing erases it, the way scribbling out a word does on paper and
     * the way GoodNotes' scribble-to-erase works - there is no "select" version of striking
     * something out. An earlier version of this setting offered one, and a settings file written
     * by it may still hold [GestureAction.SELECT]; that reads as *off* here, because it is the one
     * reading that cannot delete anything the user did not ask to delete.
     */
    val effectiveScribble: GestureAction
        get() = if (scribble == GestureAction.REMOVE) GestureAction.REMOVE else GestureAction.OFF

    val isAnyOn: Boolean
        get() = effectiveScribble != GestureAction.OFF || doubleTap != GestureAction.OFF

    companion object {
        /** A point is 1/72 inch, so 72 / 25.4 of them make a millimetre. */
        const val POINTS_PER_MM: Float = 72f / 25.4f

        /** About what it was before it was a setting (8 points). */
        const val DEFAULT_SLOP_MM: Float = 3f

        const val MIN_SLOP_MM: Float = 1f

        /** Generous on purpose: asked for "more", and a hand on a tablet wanders. */
        const val MAX_SLOP_MM: Float = 15f

        /** What it was before it was a setting. */
        const val DEFAULT_WINDOW_MILLIS: Int = 350

        /** Below this a double-tap is faster than a hand makes one on glass. */
        const val MIN_WINDOW_MILLIS: Int = 150

        /** Past this the gap is a pause, and two separate taps stop looking like one gesture. */
        const val MAX_WINDOW_MILLIS: Int = 800
    }
}

