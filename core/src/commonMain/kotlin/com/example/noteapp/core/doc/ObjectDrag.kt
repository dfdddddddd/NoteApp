package com.example.noteapp.core.doc

/**
 * Moving and resizing a placed object - a text box, a table - by dragging a handle.
 *
 * Pure arithmetic over a [Transform] and the page it sits on, here rather than in the gesture
 * code for the usual reason: "where does the object end up" is the part that is wrong by a sign,
 * a stale anchor or a missing clamp, and none of those are visible in a review of a drag handler.
 *
 * ## Deltas from an anchor, not from the last event
 *
 * Every function takes the transform the object had when the drag *started* and the total
 * movement since. A drag that accumulates per event drifts: each step rounds, each step clamps,
 * and the clamping is the worse of the two - an object dragged into the edge of the page and back
 * out again would not return to where it came from, because the clamp had already eaten the
 * part of the movement that went past the edge.
 */
object ObjectDrag {

    /** The smallest a dragged object may be made, in points. About a line of text. */
    const val MIN_SIZE_POINTS: Float = 24f

    /**
     * How much of an object must stay on the page, in points.
     *
     * Enough to get hold of again. Nothing stops an object from hanging off the edge - a label
     * half in the margin is a real thing to want - but an object dragged entirely off the paper
     * would be invisible, unselectable and still in the note, which is a way of losing work.
     */
    const val KEEP_ON_PAGE_POINTS: Float = 24f

    /**
     * The object [from] moved by a total of [dxPoints], [dyPoints] since the drag began.
     *
     * [within] is the page, or null on an unbounded canvas where there is no edge to fall off.
     */
    fun moved(
        from: Transform,
        dxPoints: Float,
        dyPoints: Float,
        within: RectPt? = null,
    ): Transform {
        val x = from.x + dxPoints
        val y = from.y + dyPoints
        if (within == null) return from.copy(x = x, y = y)
        val keepX = minOf(KEEP_ON_PAGE_POINTS, from.width)
        val keepY = minOf(KEEP_ON_PAGE_POINTS, from.height)
        return from.copy(
            x = x.coerceIn(within.left - (from.width - keepX), within.right - keepX),
            y = y.coerceIn(within.top - (from.height - keepY), within.bottom - keepY),
        )
    }

    /**
     * The object [from] resized by a total of [dWidthPoints], [dHeightPoints] since the drag began.
     *
     * The top-left corner stays put, because the handle that does this is the bottom-right one.
     * A height of zero means "as tall as its contents" for a growing frame, so a drag that has
     * not touched the height leaves it alone rather than pinning it to the minimum.
     */
    fun resized(
        from: Transform,
        dWidthPoints: Float,
        dHeightPoints: Float,
        within: RectPt? = null,
        minWidthPoints: Float = MIN_SIZE_POINTS,
        minHeightPoints: Float = MIN_SIZE_POINTS,
    ): Transform {
        val maxWidth = within?.let { (it.right - from.x).coerceAtLeast(minWidthPoints) }
        val maxHeight = within?.let { (it.bottom - from.y).coerceAtLeast(minHeightPoints) }
        val width = (from.width + dWidthPoints)
            .coerceAtLeast(minWidthPoints)
            .let { if (maxWidth != null) minOf(it, maxWidth) else it }
        val height = if (from.height <= 0f && dHeightPoints == 0f) {
            from.height
        } else {
            (from.height + dHeightPoints)
                .coerceAtLeast(minHeightPoints)
                .let { if (maxHeight != null) minOf(it, maxHeight) else it }
        }
        return from.copy(width = width, height = height)
    }

    /**
     * [from] scaled from its top-left corner, keeping its proportions - the corner handle of a
     * picture. The pointer's movement is read as whichever of width or height it changed more, in
     * proportion, so the corner follows the finger along either edge.
     */
    fun resizedProportionally(
        from: Transform,
        dWidthPoints: Float,
        dHeightPoints: Float,
        within: RectPt? = null,
    ): Transform {
        if (from.width <= 0f || from.height <= 0f) return resized(from, dWidthPoints, dHeightPoints, within)
        val byWidth = (from.width + dWidthPoints) / from.width
        val byHeight = (from.height + dHeightPoints) / from.height
        var factor = if (kotlin.math.abs(byWidth - 1f) >= kotlin.math.abs(byHeight - 1f)) byWidth else byHeight
        // Not below the minimum on its shorter side, and not past the page on either.
        val least = MIN_SIZE_POINTS / minOf(from.width, from.height)
        factor = factor.coerceAtLeast(least)
        if (within != null) {
            val most = minOf(
                (within.right - from.x).coerceAtLeast(MIN_SIZE_POINTS) / from.width,
                (within.bottom - from.y).coerceAtLeast(MIN_SIZE_POINTS) / from.height,
            )
            factor = minOf(factor, maxOf(most, least))
        }
        return from.copy(width = from.width * factor, height = from.height * factor)
    }

    /** [from] made wider or narrower from its right edge, its height untouched. A side handle. */
    fun widened(from: Transform, dWidthPoints: Float, within: RectPt? = null): Transform {
        val most = within?.let { (it.right - from.x).coerceAtLeast(MIN_SIZE_POINTS) }
        val width = (from.width + dWidthPoints).coerceAtLeast(MIN_SIZE_POINTS)
            .let { if (most != null) minOf(it, most) else it }
        return from.copy(width = width)
    }

    /** [from] made taller or shorter from its bottom edge, its width untouched. A side handle. */
    fun heightened(from: Transform, dHeightPoints: Float, within: RectPt? = null): Transform {
        val most = within?.let { (it.bottom - from.y).coerceAtLeast(MIN_SIZE_POINTS) }
        val height = (from.height + dHeightPoints).coerceAtLeast(MIN_SIZE_POINTS)
            .let { if (most != null) minOf(it, most) else it }
        return from.copy(height = height)
    }
}
