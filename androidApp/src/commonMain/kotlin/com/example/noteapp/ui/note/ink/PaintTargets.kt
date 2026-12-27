package com.example.noteapp.ui.note.ink

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.render.PaintTarget
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.Tile
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.color
import com.example.noteapp.graphics.drawCircle
import com.example.noteapp.graphics.drawColor
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.drawTiles
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.scale
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.graphics.widthPx
import kotlin.math.roundToInt

/**
 * [PaintTarget] over a Compose draw scope.
 *
 * Lets the Compose page and the low-latency surface share one description of paper and ruling,
 * which is the point: two implementations of the same ruling would eventually disagree by a pixel,
 * and that is the sort of difference a user notices between a page and its thumbnail without being
 * able to say why.
 */
class ComposePaintTarget(private val scope: DrawScope) : PaintTarget {

    override fun fillBackground(color: ArgbColor) {
        scope.drawRect(color = Color(color.packed))
    }

    override fun fillRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: ArgbColor,
    ) {
        scope.drawRect(
            color = Color(color.packed),
            topLeft = Offset(left, top),
            size = Size((right - left).coerceAtLeast(0f), (bottom - top).coerceAtLeast(0f)),
        )
    }

    override fun drawLine(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        strokeWidthPx: Float,
        color: ArgbColor,
    ) {
        scope.drawLine(
            color = Color(color.packed),
            start = Offset(x1, y1),
            end = Offset(x2, y2),
            strokeWidth = strokeWidthPx,
        )
    }

    override fun fillCircle(cx: Float, cy: Float, radiusPx: Float, color: ArgbColor) {
        scope.drawCircle(color = Color(color.packed), radius = radiusPx, center = Offset(cx, cy))
    }
}

/**
 * [PaintTarget] over a raw `android.graphics.Canvas`.
 *
 * This is the one the low-latency path uses: the canvas handed to a front-buffered callback is a
 * plain platform canvas, not a Compose scope. Paint objects are reused rather than allocated per
 * call, because this runs inside the render loop.
 */
class CanvasPaintTarget(private var canvas: Canvas? = null) : PaintTarget {

    private val fillPaint = paintOf()
    private val linePaint = paintOf(stroke = true)

    /** Points the target at a canvas for the duration of one callback. */
    fun on(target: Canvas): CanvasPaintTarget {
        canvas = target
        return this
    }

    override fun fillBackground(color: ArgbColor) {
        canvas?.drawColor(color.packed)
    }

    override fun fillRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: ArgbColor,
    ) {
        val target = canvas ?: return
        fillPaint.color = color.packed
        target.drawRect(left, top, right, bottom, fillPaint)
    }

    override fun drawLine(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        strokeWidthPx: Float,
        color: ArgbColor,
    ) {
        val target = canvas ?: return
        linePaint.color = color.packed
        linePaint.strokeWidth = strokeWidthPx
        target.drawLine(x1, y1, x2, y2, linePaint)
    }

    override fun fillCircle(cx: Float, cy: Float, radiusPx: Float, color: ArgbColor) {
        val target = canvas ?: return
        fillPaint.color = color.packed
        target.drawCircle(cx, cy, radiusPx, fillPaint)
    }

    private var dots: Dots? = null

    /** A piece of dotted paper, laid side by side: one thing to draw, however many dots there are. */
    private class Dots(val stepX: Float, val stepY: Float, val radius: Float, val color: Int, piece: Bitmap) {
        val tile = Tile(piece)
        val scaleX = cells(stepX) * stepX / piece.widthPx
        val scaleY = cells(stepY) * stepY / piece.heightPx
    }

    private fun dotsOf(stepX: Float, stepY: Float, radius: Float, color: Int): Dots? {
        val columns = cells(stepX)
        val rows = cells(stepY)
        val width = (columns * stepX).roundToInt().coerceAtLeast(1)
        val height = (rows * stepY).roundToInt().coerceAtLeast(1)
        val piece = newBitmap(width, height) ?: return null
        val canvas = canvasOn(piece)
        canvas.scale(width / (columns * stepX), height / (rows * stepY))
        val paint = paintOf(color)
        for (row in 0 until rows) for (column in 0 until columns) canvas.drawCircle((column + 0.5f) * stepX, (row + 0.5f) * stepY, radius, paint)
        return Dots(stepX, stepY, radius, color, piece)
    }

    override fun fillDots(firstX: Float, firstY: Float, stepX: Float, stepY: Float, columns: Int, rows: Int, radiusPx: Float, color: ArgbColor) {
        if (columns <= 0 || rows <= 0) return
        if (columns.toLong() * rows <= FEW_DOTS) return super.fillDots(firstX, firstY, stepX, stepY, columns, rows, radiusPx, color)
        val target = canvas ?: return
        val piece = dots?.takeIf { it.stepX == stepX && it.stepY == stepY && it.radius == radiusPx && it.color == color.packed }
            ?: dotsOf(stepX, stepY, radiusPx, color.packed)?.also { dots = it } ?: return
        val left = firstX - stepX / 2f
        val top = firstY - stepY / 2f
        target.drawTiles(piece.tile, left, top, left + columns * stepX, top + rows * stepY, piece.scaleX, piece.scaleY)
    }

    private companion object {
        /** So many are drawn one by one, exactly where they belong: paper seen from near. */
        const val FEW_DOTS = 400
        const val PIECE_PX = 256f
        const val MOST_CELLS = 16

        /** Several, so that rounding the piece to whole pixels moves no dot by more than a trace of one. */
        fun cells(step: Float) = (PIECE_PX / step).toInt().coerceIn(1, MOST_CELLS)
    }
}
