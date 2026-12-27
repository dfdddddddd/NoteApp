package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.format.StrokePoints
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One stroke on the clipboard: geometry as placed, plus the brush it was drawn with. */
class ClipStroke(
    val points: StrokePoints,
    val brush: BrushSpec,
)

/** What was cut or copied, with the bounds it came from so a paste can be positioned. */
class ClipContent(
    val strokes: List<ClipStroke>,
    val bounds: RectPt,
) {
    val size: Int get() = strokes.size
}

/**
 * The cut, copy and paste store for ink.
 *
 * ## Why it holds geometry rather than object ids
 *
 * The spec requires copying a selection *across notes*, and an id only means something inside the
 * note that minted it. So the clipboard holds the samples themselves - already transformed, so
 * what is pasted is what was on screen - and a paste writes fresh geometry into whatever note
 * receives it. That also makes the clipboard survive the source note being closed, edited or
 * deleted in the meantime, which an id-based clipboard could not.
 *
 * ## Why it is in shared code and in memory
 *
 * In shared code because the paste has to know how to place the geometry, and that is the same
 * decision on every platform. In memory because the content is ink, and no system clipboard has a
 * type for it: handing Android a bitmap would make the round trip lossy and paste a picture
 * instead of strokes. Exporting to the system clipboard as an image, for pasting into other apps,
 * is a separate feature and belongs with the exporters in milestone 7.
 *
 * One instance per process, so a copy in one note can be pasted into another.
 */
class StrokeClipboard {

    private val held = MutableStateFlow<ClipContent?>(null)

    /** What is on it, for a screen that offers to paste only while there is something to. */
    val contents: StateFlow<ClipContent?> = held.asStateFlow()

    var content: ClipContent?
        get() = held.value
        private set(value) {
            held.value = value
            pastes = 0
            lastPasted = null
        }

    private var pastes = 0
    private var lastPasted: Pair<ObjectId, RectPt>? = null

    /**
     * Where the next paste goes: its top left corner, in the middle of [visible] and on [paper].
     *
     * Pasted again at the same place it steps a little aside each time, or the second copy would lie
     * exactly on the first and look as though nothing had happened.
     */
    fun placeFor(page: ObjectId, visible: RectPt, paper: RectPt?): Pair<Float, Float>? {
        val bounds = content?.bounds ?: return null
        val here = page to visible
        pastes = if (here == lastPasted) pastes + 1 else 0
        lastPasted = here
        val step = (pastes % STEPS) * STEP_POINTS
        val x = (visible.left + visible.right - bounds.width) / 2f + step
        val y = (visible.top + visible.bottom - bounds.height) / 2f + step
        if (paper == null) return x to y
        // What is bigger than the paper starts at its corner.
        return x.coerceAtMost(paper.right - bounds.width).coerceAtLeast(paper.left) to
            y.coerceAtMost(paper.bottom - bounds.height).coerceAtLeast(paper.top)
    }

    val isEmpty: Boolean get() = content?.strokes?.isEmpty() ?: true

    val size: Int get() = content?.size ?: 0

    /** Takes a copy of these strokes as they are currently placed. */
    fun put(strokes: List<LoadedStroke>) {
        if (strokes.isEmpty()) {
            content = null
            return
        }
        var bounds: RectPt? = null
        for (stroke in strokes) {
            bounds = bounds?.union(stroke.bounds) ?: stroke.bounds
        }
        content = ClipContent(
            strokes = strokes.map { ClipStroke(it.points, it.brush) },
            bounds = bounds ?: RectPt.EMPTY,
        )
    }

    fun clear() {
        content = null
    }

    private companion object {
        const val STEP_POINTS = 14f
        const val STEPS = 8
    }
}
