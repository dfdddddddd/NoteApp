package com.example.noteapp.core.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import kotlin.math.floor

/**
 * Which objects are near a point, without looking at all of them.
 *
 * ## Why an index is needed here specifically
 *
 * An eraser asks "what is under me" on every input sample - up to 240 times a second. Answering by
 * testing every stroke on the page is fine at a hundred strokes and visibly stutters at ten
 * thousand, which is exactly the size the acceptance criteria name. The grid turns that into a test
 * against the handful of strokes in the cells the eraser overlaps.
 *
 * ## Why a uniform grid rather than an R-tree
 *
 * Strokes on a page are small and roughly evenly spread - handwriting covers the page fairly
 * uniformly - which is precisely the distribution a uniform grid handles best, and it rebuilds and
 * updates in constant time per object with no rebalancing. An R-tree earns its complexity when
 * extents vary wildly, which is the infinite canvas in milestone 3, and that will key this grid by
 * tile rather than replace it.
 *
 * Objects spanning an unreasonable number of cells go in an overflow bucket that every query also
 * scans. A single stroke crossing a whole page would otherwise be registered in every cell, making
 * insertion and removal cost grow with its length.
 */
class PageStrokeIndex(
    val cellSizePoints: Float = DEFAULT_CELL_SIZE_POINTS,
) {
    private val cells = HashMap<Long, MutableSet<ObjectId>>()
    private val boundsById = HashMap<ObjectId, RectPt>()
    private val oversized = LinkedHashSet<ObjectId>()

    init {
        require(cellSizePoints > 0f) { "cell size must be positive" }
    }

    /** Objects currently indexed. */
    val size: Int get() = boundsById.size

    fun contains(id: ObjectId): Boolean = boundsById.containsKey(id)

    fun boundsOf(id: ObjectId): RectPt? = boundsById[id]

    /** Adds or replaces an object's entry. */
    fun put(id: ObjectId, bounds: RectPt) {
        remove(id)
        boundsById[id] = bounds

        val minCellX = cellIndex(bounds.left)
        val maxCellX = cellIndex(bounds.right)
        val minCellY = cellIndex(bounds.top)
        val maxCellY = cellIndex(bounds.bottom)

        val spanned = (maxCellX - minCellX + 1).toLong() * (maxCellY - minCellY + 1).toLong()
        if (spanned > MAX_CELLS_PER_OBJECT) {
            oversized += id
            return
        }

        for (cellX in minCellX..maxCellX) {
            for (cellY in minCellY..maxCellY) {
                cells.getOrPut(key(cellX, cellY)) { LinkedHashSet() } += id
            }
        }
    }

    fun remove(id: ObjectId) {
        val bounds = boundsById.remove(id) ?: return
        if (oversized.remove(id)) return

        val minCellX = cellIndex(bounds.left)
        val maxCellX = cellIndex(bounds.right)
        val minCellY = cellIndex(bounds.top)
        val maxCellY = cellIndex(bounds.bottom)
        for (cellX in minCellX..maxCellX) {
            for (cellY in minCellY..maxCellY) {
                val cellKey = key(cellX, cellY)
                val bucket = cells[cellKey] ?: continue
                bucket -= id
                if (bucket.isEmpty()) cells.remove(cellKey)
            }
        }
    }

    fun clear() {
        cells.clear()
        boundsById.clear()
        oversized.clear()
    }

    /**
     * Candidates whose bounds overlap [rect].
     *
     * Candidates, not answers: the grid rejects what is definitely far away, and the caller still
     * does the precise test. That division is the point - the cheap test runs on everything, the
     * expensive one on almost nothing.
     */
    fun candidates(rect: RectPt): Set<ObjectId> {
        val found = LinkedHashSet<ObjectId>()
        val minCellX = cellIndex(rect.left)
        val maxCellX = cellIndex(rect.right)
        val minCellY = cellIndex(rect.top)
        val maxCellY = cellIndex(rect.bottom)

        for (cellX in minCellX..maxCellX) {
            for (cellY in minCellY..maxCellY) {
                cells[key(cellX, cellY)]?.forEach { id ->
                    if (boundsById[id]?.intersects(rect) == true) found += id
                }
            }
        }
        for (id in oversized) {
            if (boundsById[id]?.intersects(rect) == true) found += id
        }
        return found
    }

    fun candidatesNear(cx: Float, cy: Float, radius: Float): Set<ObjectId> =
        candidates(RectPt(cx - radius, cy - radius, cx + radius, cy + radius))

    /** Candidates along an eraser's swept path. */
    fun candidatesAlong(eraser: EraserPath): Set<ObjectId> = candidates(eraser.bounds())

    private fun cellIndex(value: Float): Int = floor(value / cellSizePoints).toInt()

    private fun key(cellX: Int, cellY: Int): Long =
        (cellX.toLong() shl 32) or (cellY.toLong() and 0xFFFFFFFFL)

    companion object {
        /**
         * About 22 mm. Large enough that a word of handwriting lands in one or two cells, small
         * enough that an eraser query touches few strokes.
         */
        const val DEFAULT_CELL_SIZE_POINTS: Float = 64f

        /** Beyond this an object goes in the overflow bucket instead of being spread over cells. */
        const val MAX_CELLS_PER_OBJECT: Int = 256
    }
}
