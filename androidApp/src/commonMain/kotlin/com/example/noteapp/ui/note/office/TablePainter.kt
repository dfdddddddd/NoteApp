package com.example.noteapp.ui.note.office

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.office.FilledCell
import com.example.noteapp.core.office.FilledTable
import com.example.noteapp.core.office.SheetPlacement
import com.example.noteapp.core.office.TablePiece
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.TextLayoutEngine
import com.example.noteapp.ui.note.text.FontGlyphMetrics
import com.example.noteapp.ui.note.text.drawTextFrame

/** Draws a table that is not in a note, a page of it at a time. The letters are set by the same engine as in one. */
class TablePainter(private val table: FilledTable, private val metrics: FontGlyphMetrics) {
    private val engine = TextLayoutEngine(metrics)
    private val lefts = edges(table.spec.columnWidthsPoints)
    private val tops = edges(table.rowHeightsPoints)
    private val byRow: Map<Int, List<FilledCell>> = table.cells.filter { it.span.rowSpan == 1 }.groupBy { it.span.position.row }
    private val tall: List<FilledCell> = table.cells.filter { it.span.rowSpan > 1 }

    fun draw(canvas: Canvas, piece: TablePiece) {
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(piece.widthPoints, piece.heightPoints)) { drawPiece(piece) }
    }

    private fun DrawScope.drawPiece(piece: TablePiece) {
        val left = lefts[piece.columns.first]
        val top = tops[piece.rows.first]
        val width = lefts[piece.columns.last + 1] - left
        val height = tops[piece.rows.last + 1] - top
        val cells = (piece.rows.flatMap { byRow[it].orEmpty() } + tall.filter { it.rows.meets(piece.rows) }).filter { it.columns.meets(piece.columns) }
        translate(SheetPlacement.MARGIN_POINTS, SheetPlacement.MARGIN_POINTS) {
            // Half a line more, for the outer lines lie on the edge.
            clipRect(-0.5f, -0.5f, width + 0.5f, height + 0.5f) {
                translate(-left, -top) {
                    val line = Color(table.spec.borderColor.packed)
                    for (row in piece.rows.first..piece.rows.last + 1) drawLine(line, Offset(left, tops[row]), Offset(left + width, tops[row]), table.spec.borderWidthPoints)
                    for (column in piece.columns.first..piece.columns.last + 1) drawLine(line, Offset(lefts[column], top), Offset(lefts[column], top + height), table.spec.borderWidthPoints)
                    for (cell in cells) drawCell(cell, line)
                }
            }
        }
    }

    private fun DrawScope.drawCell(cell: FilledCell, line: Color) {
        val outer = RectPt(lefts[cell.columns.first], tops[cell.rows.first], lefts[cell.columns.last + 1], tops[cell.rows.last + 1])
        val fill = cell.style.fill
        val merged = cell.span.rowSpan * cell.span.columnSpan > 1
        if (fill != null || merged) {
            // Over the lines that run through a merged cell; paper is white here.
            drawRect(fill?.let { Color(it.packed) } ?: Color.White, Offset(outer.left, outer.top), Size(outer.width, outer.height))
            drawRect(line, Offset(outer.left, outer.top), Size(outer.width, outer.height), style = Stroke(table.spec.borderWidthPoints))
        }
        if (cell.paragraphs.isEmpty()) return
        val frame = table.spec.cellFrame.let { it.copy(verticalAlign = cell.style.verticalAlign ?: it.verticalAlign) }
        val base = ResolvedCharacterStyle.DEFAULT.let { if (fill == null) it else it.copy(color = PaperColors.inkOn(fill)) }
        val layout = engine.layout(cell.paragraphs, frame.constraintsIn(outer, base))
        val area = frame.textAreaIn(outer)
        clipRect(outer.left, outer.top, outer.right, outer.bottom) {
            drawTextFrame(layout, metrics, area.left, area.top + frame.verticalOffsetIn(outer, layout.heightPoints))
        }
    }

    private val FilledCell.rows: IntRange get() = span.position.row until span.position.row + span.rowSpan
    private val FilledCell.columns: IntRange get() = span.position.column until span.position.column + span.columnSpan

    private fun IntRange.meets(other: IntRange) = first <= other.last && other.first <= last

    private fun edges(sizes: List<Float>): FloatArray = FloatArray(sizes.size + 1).also { for (i in sizes.indices) it[i + 1] = it[i] + sizes[i] }
}
