package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt

/**
 * A placed object as a picker sees it: an id, a rectangle and nothing else.
 *
 * Deliberately not the object itself. Picking is pure geometry, and keeping it that way is what
 * lets it be tested without a document and shared by the lasso, the tap and anything later.
 */
data class PickableObject(
    val id: ObjectId,
    val bounds: RectPt,
    val isTable: Boolean = false,
) {
    val area: Float get() = bounds.width * bounds.height
}

/**
 * Which placed object a gesture meant.
 *
 * ## The smallest one wins
 *
 * A text box dropped on a table is inside the table's rectangle as well as its own, and so is a
 * cell. There is no ambiguity about which one the user means: the smaller thing is the one they
 * are pointing at. Z-order would be the other candidate and it is worse - it answers "which was
 * added last", which is not the question.
 *
 * ## A lasso only has to touch
 *
 * See [LassoPath.touches]. A stroke is a line, so "did the loop go round it" is a meaningful
 * question; a table is a block the size of half a page, and requiring the loop to enclose all of
 * it means circling a table selects nothing.
 */
object ObjectPick {

    /** The object a lasso caught, or null. */
    fun touchedBy(lasso: LassoPath, candidates: List<PickableObject>): PickableObject? =
        candidates.filter { lasso.touches(it.bounds) }.minByOrNull { it.area }

    /**
     * The object the loop went *round*, or null. Asked when the loop has caught ink too: writing on
     * an imported PDF page is circled for the writing, and the page under it is not meant.
     */
    fun enclosedBy(lasso: LassoPath, candidates: List<PickableObject>): PickableObject? =
        candidates.filter { lasso.shareOf(it.bounds) >= LassoSelection.WHOLE_FRACTION }.minByOrNull { it.area }

    /** The object under a point, or null. */
    fun at(x: Float, y: Float, candidates: List<PickableObject>): PickableObject? =
        candidates.filter { it.bounds.contains(x, y) }.minByOrNull { it.area }
}
