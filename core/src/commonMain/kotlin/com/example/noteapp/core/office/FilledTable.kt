package com.example.noteapp.core.office

import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.text.CellPosition
import com.example.noteapp.core.text.CellSpan
import com.example.noteapp.core.text.CellStyle
import com.example.noteapp.core.text.GlyphMetrics
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TableLayout
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.core.text.TextConstraints
import com.example.noteapp.core.text.TextFrameSpec
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.core.text.VerticalAlign

/** A cell and what is in it, before it is in a note. */
class FilledCell(val span: CellSpan, val paragraphs: List<RichParagraph>, val style: CellStyle = CellStyle())

/** A whole table and what is in it, before it is in a note. */
class FilledTable(val spec: TableSpec, val cells: List<FilledCell>, val rowHeightsPoints: List<Float>) {
    val widthPoints: Float get() = spec.totalWidthPoints
    val heightPoints: Float = rowHeightsPoints.sum()

    /** The same table larger or smaller, letters and all. */
    fun scaled(by: Float): FilledTable {
        if (by == 1f) return this
        val frame = spec.cellFrame
        return FilledTable(
            spec.copy(
                columnWidthsPoints = spec.columnWidthsPoints.map { it * by },
                rowMinHeightsPoints = spec.rowMinHeightsPoints.map { it * by },
                cellFrame = frame.copy(
                    insetLeftPoints = frame.insetLeftPoints * by, insetTopPoints = frame.insetTopPoints * by,
                    insetRightPoints = frame.insetRightPoints * by, insetBottomPoints = frame.insetBottomPoints * by,
                ),
            ),
            cells.map { cell ->
                FilledCell(
                    cell.span,
                    cell.paragraphs.map { paragraph ->
                        paragraph.copy(
                            runs = paragraph.runs.map { run -> run.copy(style = run.style.copy(sizePoints = run.style.sizePoints?.times(by))) },
                            style = paragraph.style.copy(character = paragraph.style.character.let { it.copy(sizePoints = it.sizePoints?.times(by)) }),
                        )
                    },
                    cell.style,
                )
            },
            rowHeightsPoints.map { it * by },
        )
    }

    companion object {
        /** As wide as a column gets so that its text need not be broken up. */
        private const val WIDEST_FOR_TEXT = 260f

        private val FRAME = TextFrameSpec.CELL.copy(insetTopPoints = 1.5f, insetBottomPoints = 1.5f, verticalAlign = VerticalAlign.BOTTOM)

        /**
         * [sheet] with every row and column as large as what is in it needs.
         *
         * A sheet lets long text run on over the empty cells beside it, which a table does not, and its
         * columns are as wide as they had to be for another font. So a column grows to the longest text in it that
         * is not meant to be broken, up to a limit, and past that the text goes on in a second line.
         */
        fun of(sheet: OfficeSheet, metrics: GlyphMetrics): FilledTable {
            val engine = TextLayoutEngine(metrics)
            val sides = FRAME.insetLeftPoints + FRAME.insetRightPoints
            val widths = sheet.columnWidthsPoints.map { it.coerceIn(TableSpec.MIN_COLUMN_POINTS, TableSpec.MAX_COLUMN_POINTS) }.toFloatArray()
            for (cell in sheet.cells) {
                if (cell.wraps || cell.columnSpan > 1 || cell.paragraphs.isEmpty()) continue
                val needed = cell.paragraphs.maxOf { paragraph -> paragraph.resolvedSpans().sumOf { metrics.measure(paragraph.text.substring(it.from, it.to), it.style.metrics).toDouble() } }.toFloat()
                // Half a point to spare, for the sum of the letters may come out a little wider than the whole.
                widths[cell.column] = maxOf(widths[cell.column], minOf(needed + sides + 0.5f, WIDEST_FOR_TEXT))
            }
            val spec = TableSpec(
                columnWidthsPoints = widths.toList(),
                rowMinHeightsPoints = sheet.rowHeightsPoints.map { it.coerceIn(TableSpec.MIN_ROW_POINTS, TableSpec.MAX_ROW_POINTS) },
                rowCount = sheet.rowCount,
                borderWidthPoints = 0.5f,
                cellFrame = FRAME,
            )
            val cells = sheet.cells.map { cell ->
                FilledCell(
                    CellSpan(CellPosition(cell.row, cell.column), cell.rowSpan, cell.columnSpan), cell.paragraphs,
                    CellStyle(fill = cell.fill, verticalAlign = cell.verticalAlign.takeIf { it != FRAME.verticalAlign }),
                )
            }
            val heights = cells.associate { cell ->
                val across = cell.span.position.column until cell.span.position.column + cell.span.columnSpan
                val width = across.sumOf { spec.columnWidth(it).toDouble() }.toFloat() - sides
                cell.span.position to if (cell.paragraphs.isEmpty()) 0f else FRAME.outerHeightFor(engine.measureHeight(cell.paragraphs, TextConstraints(width)))
            }
            return FilledTable(spec, cells, TableLayout.of(spec, cells.map { it.span }, heights).rowHeightsPoints)
        }
    }
}

/** Why a sheet comes as pages to write on, and not as a table to edit. */
sealed interface NoTable {
    data class TooManyCells(val cells: Int) : NoTable
    data class TooManyColumns(val columns: Int) : NoTable

    /** No page is that large, and a table cannot go on on the next one. */
    data object TooLargeForAPage : NoTable

    /** It would have to be made so small to fit the paper that nobody could read it. */
    data object TooSmallToRead : NoTable
}

/** What a table can be, and what page it goes on. */
object SheetPlacement {
    /**
     * As many cells as one table is given.
     *
     * Every cell is an object of the note, with a paragraph in it, and the whole table is laid out again with
     * every letter typed into it.
     */
    const val MOST_CELLS: Int = 1_000

    /** The longest side of a page made for a table: about three sheets of A4. */
    const val LONGEST_PAGE_POINTS: Float = 2_400f

    /** Smaller than this part of its size a table cannot be read. */
    const val SMALLEST_SCALE: Float = 0.5f

    const val MARGIN_POINTS: Float = 36f

    /** What keeps [sheet] from being a table anywhere, or null. */
    fun obstacle(sheet: OfficeSheet): NoTable? = when {
        sheet.columnCount > TableSpec.MAX_COLUMNS -> NoTable.TooManyColumns(sheet.columnCount)
        sheet.rowCount.toLong() * sheet.columnCount > MOST_CELLS -> NoTable.TooManyCells((sheet.rowCount.toLong() * sheet.columnCount).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        else -> null
    }

    /**
     * The page for [table]: the note's own [paper] if it fits, else the paper on its side, else a page as large as it takes.
     * A page of an imported PDF takes its size from the PDF in the same way. Null when that would be too large.
     */
    fun pageFor(table: FilledTable, paper: PageSize): PageSize? {
        val width = table.widthPoints + MARGIN_POINTS * 2
        val height = table.heightPoints + MARGIN_POINTS * 2
        val short = minOf(paper.widthPoints, paper.heightPoints)
        val long = maxOf(paper.widthPoints, paper.heightPoints)
        return when {
            width <= paper.widthPoints && height <= paper.heightPoints -> pdfPageSize(paper.widthPoints, paper.heightPoints)
            width <= short && height <= long -> pdfPageSize(short, long)
            width <= long && height <= short -> pdfPageSize(long, short)
            width > LONGEST_PAGE_POINTS || height > LONGEST_PAGE_POINTS -> null
            // Never narrower than the paper, so that a long list does not make a strip.
            else -> pdfPageSize(maxOf(width, short), maxOf(height, short))
        }
    }
}

/** A piece of a table that is drawn on one page. */
class TablePiece(val rows: IntRange, val columns: IntRange, val widthPoints: Float, val heightPoints: Float)

/** Lays a sheet that is too large for a table out on pages, as print does: down first, and then across. */
object SheetPages {
    /** Wider than this the columns go on on further pages. */
    private const val WIDEST = 1_600f

    fun of(table: FilledTable, paper: PageSize): List<TablePiece> {
        val margin = SheetPlacement.MARGIN_POINTS * 2
        val short = minOf(paper.widthPoints, paper.heightPoints)
        val long = maxOf(paper.widthPoints, paper.heightPoints)
        val pieces = ArrayList<TablePiece>()
        for (columns in split(table.spec.columnWidthsPoints, WIDEST - margin)) {
            val needed = columns.sumOf { table.spec.columnWidth(it).toDouble() }.toFloat() + margin
            val (width, height) = when {
                needed <= short -> short to long
                needed <= long -> long to short
                else -> needed to needed * short / long
            }
            for (rows in split(table.rowHeightsPoints, height - margin)) {
                val tall = rows.sumOf { table.rowHeightsPoints[it].toDouble() }.toFloat() + margin
                pieces += TablePiece(rows, columns, width, maxOf(height, tall))
            }
        }
        return pieces
    }

    /** As many in each part as fit in [room], and at least one. */
    private fun split(sizes: List<Float>, room: Float): List<IntRange> {
        val parts = ArrayList<IntRange>()
        var from = 0
        var used = 0f
        for ((index, size) in sizes.withIndex()) {
            if (index > from && used + size > room) {
                parts += from until index
                from = index
                used = 0f
            }
            used += size
        }
        if (from < sizes.size) parts += from until sizes.size
        return parts
    }
}
