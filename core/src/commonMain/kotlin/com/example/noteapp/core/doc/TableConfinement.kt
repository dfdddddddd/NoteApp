package com.example.noteapp.core.doc

import com.example.noteapp.core.text.TableSpec

/**
 * Keeping a table on its page.
 *
 * A table is not like a text box, and the difference is why this is separate from [ObjectDrag].
 * A box may hang a little into the margin - a label half off the edge is a real thing to want, so
 * [ObjectDrag] only insists that a corner stays reachable. A table is a grid whose *every column
 * matters*: one that runs off the page is cut off in print and export, and the last column of a
 * table that has slid off the right-hand edge cannot be reached to drag back. So a table is held
 * entirely inside, on every route that could push it out - moving it, dragging a column border,
 * the corner handle, and inserting a column.
 *
 * Every function takes the page as `within`, or null on an unbounded canvas where there is no edge.
 *
 * ## Already out of bounds
 *
 * A note written before this rule can hold a table wider than its page, and a rule that snapped it
 * back the moment it was touched would be a surprise. So [columnWidth] and [rowMinHeight] let an
 * oversized table *shrink* but never grow, and [confined] pulls it back only when it is moved.
 */
object TableConfinement {

    /**
     * [at] pulled inside [within], for a table [widthPoints] by [heightPoints].
     *
     * A table larger than the page on an axis is pinned to the page's near edge on that axis -
     * there is no position that fits it, and the near edge keeps its first column and row visible.
     */
    fun confined(
        at: Transform,
        widthPoints: Float,
        heightPoints: Float,
        within: RectPt?,
    ): Transform {
        if (within == null) return at
        val x = if (widthPoints >= within.width) {
            within.left
        } else {
            at.x.coerceIn(within.left, within.right - widthPoints)
        }
        val y = if (heightPoints >= within.height) {
            within.top
        } else {
            at.y.coerceIn(within.top, within.bottom - heightPoints)
        }
        return at.copy(x = x, y = y)
    }

    /**
     * The width to give [column], given that the user asked for [requested].
     *
     * Capped so the table's right edge stays on the page. The columns beside it keep their widths
     * - the dragged border is the only thing that moves - so the ceiling is whatever room the
     * others leave. A table that is already too wide may shrink a column but not grow one.
     */
    fun columnWidth(
        spec: TableSpec,
        column: Int,
        requested: Float,
        tableLeft: Float,
        within: RectPt?,
    ): Float {
        val wanted = requested.coerceIn(TableSpec.MIN_COLUMN_POINTS, TableSpec.MAX_COLUMN_POINTS)
        if (within == null) return wanted
        val current = spec.columnWidth(column)
        val others = spec.totalWidthPoints - current
        val room = within.right - tableLeft - others
        return minOf(wanted, maxOf(room, current)).coerceAtLeast(TableSpec.MIN_COLUMN_POINTS)
    }

    /**
     * The least height to give [row], given the heights the rows have *measured* to.
     *
     * Measured rather than stored, because a row is as tall as its text needs and the stored
     * number is only a floor. The row being dragged is as tall as the larger of the two, so the
     * measured height is what the table is occupying now and what the others are added to.
     */
    fun rowMinHeight(
        row: Int,
        requested: Float,
        measuredHeights: List<Float>,
        tableTop: Float,
        within: RectPt?,
    ): Float {
        val wanted = requested.coerceIn(TableSpec.MIN_ROW_POINTS, TableSpec.MAX_ROW_POINTS)
        if (within == null) return wanted
        val current = measuredHeights.getOrNull(row) ?: return wanted
        val others = measuredHeights.sum() - current
        val room = within.bottom - tableTop - others
        return minOf(wanted, maxOf(room, current)).coerceAtLeast(TableSpec.MIN_ROW_POINTS)
    }

    /**
     * [spec] with every column scaled down together until the table fits in [availableWidth].
     *
     * What inserting a column needs: the new column makes the table wider, and the fair answer is
     * for all of them to give a little, not for the new one to arrive at zero or the table to run
     * off the page. Proportional, so the columns keep the ratios the user had set. A table that
     * already fits is returned untouched, and the columns never go below their minimum - past
     * that the table simply stays as wide as it can be.
     */
    fun fittedWidth(spec: TableSpec, availableWidth: Float): TableSpec {
        val total = spec.totalWidthPoints
        if (total <= availableWidth || total <= 0f || availableWidth <= 0f) return spec
        val scale = availableWidth / total
        return spec.copy(
            columnWidthsPoints = spec.columnWidthsPoints.map {
                (it * scale).coerceAtLeast(TableSpec.MIN_COLUMN_POINTS)
            },
        )
    }
}
