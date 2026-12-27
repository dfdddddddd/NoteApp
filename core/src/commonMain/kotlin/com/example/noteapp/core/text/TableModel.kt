package com.example.noteapp.core.text

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import kotlinx.serialization.Serializable

/** Which edges of a table or cell are drawn. */
@Serializable
data class Borders(
    val left: Boolean = true,
    val top: Boolean = true,
    val right: Boolean = true,
    val bottom: Boolean = true,
) {
    companion object {
        val ALL = Borders()
        val NONE = Borders(left = false, top = false, right = false, bottom = false)
        val HORIZONTAL = Borders(left = false, right = false)
    }
}

/** A cell's own appearance, over the table's. */
@Serializable
data class CellStyle(
    val fill: ArgbColor? = null,
    val borders: Borders? = null,
    val verticalAlign: VerticalAlign? = null,
)

/**
 * A table's shape and appearance.
 *
 * ## Column widths are stored, row heights are not
 *
 * A column's width is a decision the user makes by dragging a border, so it is stored. A row's
 * height is a *consequence* of what is typed in it, so storing it would mean rewriting it on every
 * keystroke and would go stale the moment the font changed. [rowMinHeightsPoints] is the user's
 * floor on it; the actual height comes from measuring the cells, in [TableLayout].
 *
 * ## Merges live on the cells
 *
 * A merged region is stored once, as a span on its top-left cell, rather than as a list of regions
 * here. A span is then one field on one object, so merging is one write and a cell always knows
 * its own extent without consulting the table.
 */
@Serializable
data class TableSpec(
    val columnWidthsPoints: List<Float> = listOf(120f, 120f, 120f),
    /** The user's floor on each row's height. Missing entries mean [DEFAULT_ROW_MIN_POINTS]. */
    val rowMinHeightsPoints: List<Float> = emptyList(),
    val rowCount: Int = 3,
    val borderWidthPoints: Float = 0.75f,
    val borderColor: ArgbColor = ArgbColor.of(0xFF, 0x80, 0x80, 0x80),
    val borders: Borders = Borders.ALL,
    /** Draw inner lines between cells, not just the outer frame. */
    val innerBorders: Boolean = true,
    /** The first row is a header: emphasised, and repeated if the table ever splits. */
    val headerRow: Boolean = false,
    val headerFill: ArgbColor? = ArgbColor.of(0xFF, 0xF0, 0xF0, 0xF0),
    val cellFrame: TextFrameSpec = TextFrameSpec.CELL,
) {
    val columnCount: Int get() = columnWidthsPoints.size

    val totalWidthPoints: Float get() = columnWidthsPoints.sum()

    fun columnWidth(column: Int): Float =
        columnWidthsPoints.getOrNull(column) ?: DEFAULT_COLUMN_POINTS

    fun rowMinHeight(row: Int): Float =
        (rowMinHeightsPoints.getOrNull(row) ?: DEFAULT_ROW_MIN_POINTS)
            .coerceIn(MIN_ROW_POINTS, MAX_ROW_POINTS)

    /** Left edge of a column, relative to the table's own origin. */
    fun columnLeft(column: Int): Float {
        var x = 0f
        for (index in 0 until column.coerceIn(0, columnCount)) x += columnWidth(index)
        return x
    }

    fun withColumnWidth(column: Int, points: Float): TableSpec {
        if (column !in columnWidthsPoints.indices) return this
        val updated = columnWidthsPoints.toMutableList()
        updated[column] = points.coerceIn(MIN_COLUMN_POINTS, MAX_COLUMN_POINTS)
        return copy(columnWidthsPoints = updated)
    }

    /**
     * Inserts a column, taking its width from the one it was inserted beside.
     *
     * Splitting the neighbour's width instead would make the table narrower by surprise; matching
     * it keeps the new column usable and lets the user drag it where they want.
     */
    fun withColumnInserted(at: Int): TableSpec {
        val index = at.coerceIn(0, columnCount)
        val width = columnWidthsPoints.getOrNull(index)
            ?: columnWidthsPoints.lastOrNull()
            ?: DEFAULT_COLUMN_POINTS
        val updated = columnWidthsPoints.toMutableList()
        updated.add(index, width)
        return copy(columnWidthsPoints = updated)
    }

    fun withColumnRemoved(at: Int): TableSpec {
        if (columnCount <= 1 || at !in columnWidthsPoints.indices) return this
        val updated = columnWidthsPoints.toMutableList()
        updated.removeAt(at)
        return copy(columnWidthsPoints = updated)
    }

    fun withRowInserted(at: Int): TableSpec {
        val index = at.coerceIn(0, rowCount)
        val heights = rowMinHeightsPoints.toMutableList()
        while (heights.size < rowCount) heights += DEFAULT_ROW_MIN_POINTS
        heights.add(index, heights.getOrNull(index) ?: DEFAULT_ROW_MIN_POINTS)
        return copy(rowCount = rowCount + 1, rowMinHeightsPoints = heights)
    }

    fun withRowRemoved(at: Int): TableSpec {
        if (rowCount <= 1 || at < 0 || at >= rowCount) return this
        val heights = rowMinHeightsPoints.toMutableList()
        if (at in heights.indices) heights.removeAt(at)
        return copy(rowCount = rowCount - 1, rowMinHeightsPoints = heights)
    }

    fun withRowMinHeight(row: Int, points: Float): TableSpec {
        val heights = rowMinHeightsPoints.toMutableList()
        while (heights.size <= row) heights += DEFAULT_ROW_MIN_POINTS
        heights[row] = points.coerceIn(MIN_ROW_POINTS, MAX_ROW_POINTS)
        return copy(rowMinHeightsPoints = heights)
    }

    /** Spreads the table evenly across [widthPoints]. What "fit to page" does. */
    fun fittedTo(widthPoints: Float): TableSpec {
        if (columnCount == 0) return this
        val each = (widthPoints / columnCount).coerceIn(MIN_COLUMN_POINTS, MAX_COLUMN_POINTS)
        return copy(columnWidthsPoints = List(columnCount) { each })
    }

    companion object {
        const val DEFAULT_COLUMN_POINTS: Float = 120f
        const val DEFAULT_ROW_MIN_POINTS: Float = 24f
        const val MIN_COLUMN_POINTS: Float = 16f
        const val MAX_COLUMN_POINTS: Float = 4_000f
        const val MIN_ROW_POINTS: Float = 8f
        const val MAX_ROW_POINTS: Float = 4_000f

        val DEFAULT = TableSpec()

        /** A table of [rows] by [columns], spread across [widthPoints]. */
        fun of(rows: Int, columns: Int, widthPoints: Float? = null): TableSpec {
            val count = columns.coerceIn(1, MAX_COLUMNS)
            val width = widthPoints?.let { it / count } ?: DEFAULT_COLUMN_POINTS
            return TableSpec(
                columnWidthsPoints = List(count) {
                    width.coerceIn(MIN_COLUMN_POINTS, MAX_COLUMN_POINTS)
                },
                rowCount = rows.coerceIn(1, MAX_ROWS),
            )
        }

        /**
         * Caps on a table's size.
         *
         * Not an arbitrary limit: every cell is an object with paragraph children, so a table is
         * the one place in this format where a single gesture can create thousands of objects. A
         * hundred by a hundred is already ten thousand cells.
         */
        const val MAX_ROWS: Int = 1_000
        const val MAX_COLUMNS: Int = 64
    }
}

/** One cell's position in a table. */
data class CellPosition(val row: Int, val column: Int) : Comparable<CellPosition> {
    override fun compareTo(other: CellPosition): Int {
        val byRow = row.compareTo(other.row)
        return if (byRow != 0) byRow else column.compareTo(other.column)
    }
}

/** A cell, measured and placed. [bounds] is relative to the table's origin. */
class PlacedCell(
    val position: CellPosition,
    val rowSpan: Int,
    val columnSpan: Int,
    val bounds: RectPt,
) {
    val coversRows: IntRange get() = position.row until position.row + rowSpan
    val coversColumns: IntRange get() = position.column until position.column + columnSpan

    operator fun contains(cell: CellPosition): Boolean =
        cell.row in coversRows && cell.column in coversColumns
}

/**
 * A table's geometry, once its cells have been measured.
 *
 * Row heights are computed, not stored - see [TableSpec]. A cell that spans rows contributes its
 * height to the *last* row it covers, which is the only distribution that cannot make a merged
 * cell's own rows taller than they need to be.
 */
class TableLayout(
    val spec: TableSpec,
    val rowHeightsPoints: List<Float>,
    val cells: List<PlacedCell>,
) {
    val widthPoints: Float get() = spec.totalWidthPoints
    val heightPoints: Float get() = rowHeightsPoints.sum()

    val bounds: RectPt get() = RectPt(0f, 0f, widthPoints, heightPoints)

    fun rowTop(row: Int): Float {
        var y = 0f
        for (index in 0 until row.coerceIn(0, rowHeightsPoints.size)) y += rowHeightsPoints[index]
        return y
    }

    fun rowHeight(row: Int): Float = rowHeightsPoints.getOrNull(row) ?: 0f

    fun cellAt(position: CellPosition): PlacedCell? = cells.firstOrNull { position in it }

    /** The cell under a point in table-relative coordinates. */
    fun cellAt(x: Float, y: Float): PlacedCell? = cells.firstOrNull { it.bounds.contains(x, y) }

    /**
     * Which column border is within [tolerancePoints] of [x], for a resize drag.
     *
     * Returns the index of the column *left* of the border, so dragging it widens that column.
     * The table's left edge is not offered: dragging it would move the table, not resize a column,
     * and that is a different gesture.
     */
    fun columnBorderNear(x: Float, tolerancePoints: Float): Int? {
        var edge = 0f
        for (column in 0 until spec.columnCount) {
            edge += spec.columnWidth(column)
            if (kotlin.math.abs(x - edge) <= tolerancePoints) return column
        }
        return null
    }

    /** Which row border is within [tolerancePoints] of [y]. See [columnBorderNear]. */
    fun rowBorderNear(y: Float, tolerancePoints: Float): Int? {
        var edge = 0f
        for (row in rowHeightsPoints.indices) {
            edge += rowHeightsPoints[row]
            if (kotlin.math.abs(y - edge) <= tolerancePoints) return row
        }
        return null
    }

    companion object {
        /**
         * Lays a table out, given each cell's position, span and measured content height.
         *
         * [contentHeights] is keyed by the cell's top-left position and holds the *outer* height
         * the cell's text needs. The caller measures, because measuring needs the paragraphs and
         * the metrics; this does the geometry.
         */
        fun of(
            spec: TableSpec,
            cells: List<CellSpan>,
            contentHeights: Map<CellPosition, Float>,
        ): TableLayout {
            val rows = spec.rowCount.coerceAtLeast(1)
            val heights = FloatArray(rows) { spec.rowMinHeight(it) }

            // A single-row cell sets its own row's height directly.
            for (cell in cells) {
                if (cell.rowSpan != 1) continue
                val needed = contentHeights[cell.position] ?: 0f
                val row = cell.position.row
                if (row in 0 until rows) heights[row] = maxOf(heights[row], needed)
            }
            // A spanning cell only forces growth if the rows it covers do not already hold it, and
            // the growth goes on its last row - putting it on the first would make the merge's
            // top row taller than the content above it in neighbouring columns.
            for (cell in cells) {
                if (cell.rowSpan <= 1) continue
                val needed = contentHeights[cell.position] ?: 0f
                val covered = cell.position.row until
                    (cell.position.row + cell.rowSpan).coerceAtMost(rows)
                if (covered.isEmpty()) continue
                var available = 0f
                for (row in covered) available += heights[row]
                if (needed > available) {
                    heights[covered.last] += needed - available
                }
            }

            val placed = cells.mapNotNull { cell ->
                if (cell.position.row >= rows) return@mapNotNull null
                val left = spec.columnLeft(cell.position.column)
                var width = 0f
                for (column in cell.position.column until
                    (cell.position.column + cell.columnSpan).coerceAtMost(spec.columnCount)
                ) {
                    width += spec.columnWidth(column)
                }
                var top = 0f
                for (row in 0 until cell.position.row) top += heights.getOrElse(row) { 0f }
                var height = 0f
                for (row in cell.position.row until
                    (cell.position.row + cell.rowSpan).coerceAtMost(rows)
                ) {
                    height += heights[row]
                }
                PlacedCell(
                    position = cell.position,
                    rowSpan = cell.rowSpan,
                    columnSpan = cell.columnSpan,
                    bounds = RectPt(left, top, left + width, top + height),
                )
            }

            return TableLayout(spec, heights.toList(), placed)
        }
    }
}

/** A cell's position and extent, as the document stores it. */
data class CellSpan(
    val position: CellPosition,
    val rowSpan: Int = 1,
    val columnSpan: Int = 1,
)

/**
 * Moving between cells with Tab and the arrow keys.
 *
 * Separate from the geometry because it is where the one behaviour users rely on lives: Tab in the
 * last cell of a table adds a row. Without it a table is a fixed grid you have to reach for a menu
 * to extend, which is not how anyone fills one in.
 */
object TableNavigation {

    /** What Tab did, so the caller knows whether to add a row. */
    data class Move(val position: CellPosition?, val needsNewRow: Boolean = false)

    fun tab(spec: TableSpec, from: CellPosition): Move {
        val nextColumn = from.column + 1
        if (nextColumn < spec.columnCount) return Move(CellPosition(from.row, nextColumn))
        val nextRow = from.row + 1
        if (nextRow < spec.rowCount) return Move(CellPosition(nextRow, 0))
        // The last cell: Tab extends the table rather than doing nothing.
        return Move(CellPosition(nextRow, 0), needsNewRow = true)
    }

    fun shiftTab(spec: TableSpec, from: CellPosition): Move {
        val previousColumn = from.column - 1
        if (previousColumn >= 0) return Move(CellPosition(from.row, previousColumn))
        val previousRow = from.row - 1
        // Out of the top-left cell, Shift-Tab leaves the table rather than wrapping to the end.
        if (previousRow < 0) return Move(null)
        return Move(CellPosition(previousRow, spec.columnCount - 1))
    }

    /** Arrow-key movement between cells, used when the caret is already at a cell's edge. */
    fun step(spec: TableSpec, from: CellPosition, rows: Int, columns: Int): CellPosition? {
        val row = from.row + rows
        val column = from.column + columns
        if (row < 0 || row >= spec.rowCount) return null
        if (column < 0 || column >= spec.columnCount) return null
        return CellPosition(row, column)
    }
}
