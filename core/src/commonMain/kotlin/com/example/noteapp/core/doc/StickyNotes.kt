package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.TextFrameSpec

/**
 * Sticky notes.
 *
 * A sticky note is a text box with a fill colour - [TextFrameSpec.fill] - and nothing more. That
 * is a decision, and the reserved `stickyNote` type name in [ObjectTypes] is deliberately not
 * used: a separate type would need its own copy of everything a text box already does (typing,
 * the keyboard, selection, locking, deleting, undo, export), and each copy is a place for the two
 * to drift. As a box it gets all of it, and a build that has never heard of sticky notes opens the
 * note and shows a plain text box, with the text intact.
 */
object StickyColors {
    val YELLOW = ArgbColor.of(0xFF, 0xFF, 0xF0, 0x8A)
    val PINK = ArgbColor.of(0xFF, 0xFF, 0xB8, 0xD0)
    val GREEN = ArgbColor.of(0xFF, 0xB9, 0xF0, 0xB0)
    val BLUE = ArgbColor.of(0xFF, 0xB5, 0xDC, 0xFF)
    val ORANGE = ArgbColor.of(0xFF, 0xFF, 0xD0, 0x9A)
    val LAVENDER = ArgbColor.of(0xFF, 0xDD, 0xC8, 0xFF)

    /** The palette the colour menu offers, in order. */
    val ALL: List<ArgbColor> = listOf(YELLOW, PINK, GREEN, BLUE, ORANGE, LAVENDER)
}

/** How big a new sticky note is, in points. Square, like the paper ones. */
const val STICKY_SIZE_POINTS: Float = 160f

/** Places a new sticky note with its top-left at ([x], [y]). */
fun NoteDocument.addStickyNote(
    page: ObjectId,
    x: Float,
    y: Float,
    color: ArgbColor = StickyColors.YELLOW,
): ObjectId = addTextBox(
    page = page,
    bounds = RectPt(x, y, x + STICKY_SIZE_POINTS, y + STICKY_SIZE_POINTS),
    frame = TextFrameSpec.sticky(color),
)

/** The fill of a sticky note, or null when [box] is not one. */
fun DocumentState.stickyColorOf(box: ObjectId): ArgbColor? =
    if (typeOf(box) == ObjectTypes.TEXT_BOX) textFrameOf(box).fill else null

/**
 * Recolours a sticky note. Refused when it is locked - a lock that let the colour change would be
 * a lock on the position only - and for anything that is not a sticky note.
 */
fun NoteDocument.setStickyColor(box: ObjectId, color: ArgbColor) {
    if (state.isLocked(box) || state.stickyColorOf(box) == null) return
    edit("Change note colour") {
        setSpec(box, Fields.TEXT_FRAME, state.textFrameOf(box).copy(fill = color))
    }
}
