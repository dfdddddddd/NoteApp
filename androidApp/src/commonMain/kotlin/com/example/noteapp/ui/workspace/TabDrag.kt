package com.example.noteapp.ui.workspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.example.noteapp.core.workspace.PaneId
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.core.workspace.TabId

/**
 * Where a dragged tab should land.
 *
 * The arithmetic of a reorderable row, pulled out of the gesture so that it is a function of
 * numbers rather than of a pointer: given where the dragged tab's middle has got to and where the
 * other tabs' middles are, which index does it take. Everything else about the drag is Compose
 * plumbing that cannot be tested here; this is the part that can be wrong by one.
 */
object TabDragMath {

    /**
     * The index [draggedCentre] belongs at, among tabs whose centres are [otherCentres].
     *
     * [otherCentres] is in strip order and excludes the dragged tab. Counting the ones it has
     * passed is the whole rule: it gives 0 at the left end, the last index at the right, and it
     * does not matter that the dragged tab's own slot is missing from the list.
     */
    fun targetIndex(draggedCentre: Float, otherCentres: List<Float>): Int =
        otherCentres.count { it < draggedCentre }

    /**
     * Whether a drag has moved far enough to be worth acting on, in pixels.
     *
     * Below this it is a long press that wobbled, and reordering on it would move a tab the user
     * was only holding.
     */
    const val MINIMUM_TRAVEL_PX: Float = 12f
}

/**
 * Where in a pane a tab was dropped: in the middle of it, or against one of its edges.
 *
 * An edge means "make this a pane of its own, on that side"; the middle means "put it in this
 * pane's strip". That is the whole vocabulary of dragging a tab, and it is an enum rather than a
 * pair of booleans so that the two questions a drop asks - which axis, which side - have one
 * answer each.
 */
enum class DropZone {
    CENTRE,
    LEFT,
    RIGHT,
    TOP,
    BOTTOM,
    ;

    /** How a split made by dropping here divides its space, or null for the middle. */
    val axis: SplitAxis?
        get() = when (this) {
            CENTRE -> null
            LEFT, RIGHT -> SplitAxis.ROW
            TOP, BOTTOM -> SplitAxis.COLUMN
        }

    /** Whether the dropped tab takes the first half of that split. */
    val placeFirst: Boolean get() = this == LEFT || this == TOP

    val isEdge: Boolean get() = this != CENTRE
}

/** A pane, and where in it a drop landed. */
data class PaneDrop(val paneId: PaneId, val zone: DropZone)

/**
 * Which part of a rectangle a point is in.
 *
 * The arithmetic behind dropping a tab against an edge, kept as a function of a point and a
 * rectangle so that it can be tested without a pointer. A corner is in two bands at once and goes
 * to whichever it is further into, measured as a fraction of that band - otherwise a drop near the
 * top left corner of a wide pane would always read as "left" simply because the pane is wide.
 */
object DropZones {

    /**
     * How much of each side counts as its edge.
     *
     * Three tenths: wide enough to hit while watching a tab rather than the pane, and narrow
     * enough that the middle - which is the common case, "put it in this strip" - is most of the
     * pane. The four bands together still leave 40% of each axis to the middle.
     */
    const val EDGE_FRACTION: Float = 0.3f

    fun of(
        position: Offset,
        bounds: Rect,
        edgeFraction: Float = EDGE_FRACTION,
    ): DropZone? {
        if (!bounds.contains(position)) return null
        if (bounds.width <= 0f || bounds.height <= 0f) return null
        val fraction = edgeFraction.coerceIn(0.05f, 0.5f)
        val left = (position.x - bounds.left) / bounds.width
        val top = (position.y - bounds.top) / bounds.height

        // How far into each band the point is, as a fraction of the band itself. Zero means "not
        // in that band at all", one means "hard against that edge".
        val depths = listOf(
            DropZone.LEFT to (fraction - left) / fraction,
            DropZone.RIGHT to (left - (1f - fraction)) / fraction,
            DropZone.TOP to (fraction - top) / fraction,
            DropZone.BOTTOM to (top - (1f - fraction)) / fraction,
        )
        val deepest = depths.maxByOrNull { it.second } ?: return DropZone.CENTRE
        return if (deepest.second > 0f) deepest.first else DropZone.CENTRE
    }

    /** The part of [bounds] a drop in [zone] would take, for showing the user where it will go. */
    fun rectFor(zone: DropZone, bounds: Rect, fraction: Float = 0.5f): Rect = when (zone) {
        DropZone.CENTRE -> bounds
        DropZone.LEFT -> bounds.copy(right = bounds.left + bounds.width * fraction)
        DropZone.RIGHT -> bounds.copy(left = bounds.right - bounds.width * fraction)
        DropZone.TOP -> bounds.copy(bottom = bounds.top + bounds.height * fraction)
        DropZone.BOTTOM -> bounds.copy(top = bounds.bottom - bounds.height * fraction)
    }
}

/**
 * Which pane is where, in window coordinates.
 *
 * A tab dragged out of its strip has to find the pane it was dropped on, and a pane only knows
 * its own bounds. Each one reports them here as it is laid out, and the drag asks.
 *
 * Deliberately not part of the workspace model: these are pixels on this screen this frame, which
 * is the opposite of the kind of thing the model holds.
 */
class PaneBoundsRegistry {
    private val bounds = mutableStateMapOf<PaneId, Rect>()

    fun record(paneId: PaneId, rect: Rect) {
        bounds[paneId] = rect
    }

    fun forget(paneId: PaneId) {
        bounds.remove(paneId)
    }

    /** The pane under a window position, or null if none is. */
    fun paneAt(windowPosition: Offset): PaneId? =
        bounds.entries.firstOrNull { it.value.contains(windowPosition) }?.key

    /** The pane under a window position and which part of it, or null if no pane is. */
    fun dropAt(
        windowPosition: Offset,
        edgeFraction: Float = DropZones.EDGE_FRACTION,
    ): PaneDrop? {
        val entry = bounds.entries.firstOrNull { it.value.contains(windowPosition) } ?: return null
        val zone = DropZones.of(windowPosition, entry.value, edgeFraction) ?: return null
        return PaneDrop(entry.key, zone)
    }

    fun boundsOf(paneId: PaneId): Rect? = bounds[paneId]
}

/**
 * The tab being dragged, where it has got to, and where the other tabs are.
 *
 * One of these per strip, held by the composition. It carries no decisions: the strip asks
 * [TabDragMath] what the offset means and the workspace does the rest.
 */
class TabDragState {
    // Snapshot state, every one of them, because all three are *read while drawing*: the chip's
    // offset follows the finger and the window draws the half of a pane the tab would land in.
    // As plain properties they are perfectly correct and perfectly invisible - the drop would do
    // the right thing while nothing moved on screen, because nothing had subscribed to them.
    var dragged by mutableStateOf<TabId?>(null)
        private set

    /** How far the dragged tab has moved along the strip, in pixels. */
    var offsetPx by mutableFloatStateOf(0f)
        private set

    /** Where the pointer is in the window, for finding another pane to drop onto. */
    var pointerInWindow by mutableStateOf(Offset.Zero)
        private set

    private var startedAt = Offset.Zero

    /** How far the pointer is from where it was pressed, in any direction. */
    val travelled: Float get() = (pointerInWindow - startedAt).getDistance()

    private val centres = mutableStateMapOf<TabId, Float>()

    val isDragging: Boolean get() = dragged != null

    /**
     * Where a tab's middle is, in window coordinates.
     *
     * Ignored for the tab being dragged. Its own position *does* keep changing - the offset that
     * follows the finger is a layout change, so it is reported again on every frame of the drag -
     * and taking it would be counting the drag twice: once in the position and once in the offset.
     * Frozen, the arithmetic is "where it started, plus how far it has come".
     */
    fun recordCentre(tabId: TabId, centre: Float) {
        if (dragged == tabId) return
        centres[tabId] = centre
    }

    fun start(tabId: TabId, pointer: Offset) {
        dragged = tabId
        startedAt = pointer
        offsetPx = 0f
        pointerInWindow = pointer
    }

    fun move(deltaPx: Float, pointer: Offset) {
        offsetPx += deltaPx
        pointerInWindow = pointer
    }

    fun end() {
        dragged = null
        offsetPx = 0f
    }

    /** Whether the drag has travelled far enough to mean anything. */
    val hasTravelled: Boolean get() = kotlin.math.abs(offsetPx) >= TabDragMath.MINIMUM_TRAVEL_PX

    /**
     * The index the dragged tab should take in [order], or null if it has not moved.
     *
     * Returns null rather than its current index when nothing has moved, so a long press that
     * wobbled does not write an edit.
     */
    fun targetIndexIn(order: List<TabId>): Int? {
        val tabId = dragged ?: return null
        if (!hasTravelled) return null
        val origin = centres[tabId] ?: return null
        val others = order.filter { it != tabId }.mapNotNull { centres[it] }
        if (others.size != order.size - 1) return null
        return TabDragMath.targetIndex(origin + offsetPx, others)
    }
}
