package com.example.noteapp.core.render

import com.example.noteapp.core.doc.ArgbColor

/**
 * The few drawing primitives page painting needs, in device pixels.
 *
 * Deliberately tiny. It exists so paper and ruling are described *once*, in shared code, and drawn
 * by whatever surface happens to be in front of the user - a Compose canvas, a raw
 * `android.graphics.Canvas` behind a low-latency buffer, and later a PDF page or an iOS context.
 * Before this existed the ruling was written against Compose, which meant a second renderer would
 * have had to reimplement it and the two could drift.
 *
 * Stroke geometry deliberately does *not* go through here: a stroke is a cached platform path,
 * and funnelling thousands of polygon points through an interface per frame would cost more than
 * it saves. The shared part of stroke rendering is the outline maths
 * ([com.example.noteapp.core.ink.StrokeOutlineBuilder]); only the path object is platform-owned.
 */
interface PaintTarget {
    /** Fills the whole target. Used where one page owns the whole surface. */
    fun fillBackground(color: ArgbColor)

    /**
     * Fills a rectangle.
     *
     * Needed from milestone 3 on, because several pages share one canvas: a page that filled the
     * whole target would erase its neighbours.
     */
    fun fillRect(left: Float, top: Float, right: Float, bottom: Float, color: ArgbColor)

    fun drawLine(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        strokeWidthPx: Float,
        color: ArgbColor,
    )

    fun fillCircle(cx: Float, cy: Float, radiusPx: Float, color: ArgbColor)

    /**
     * Dots at even distances, the first of them at [firstX], [firstY].
     *
     * One by one unless a target knows better. A screen of dotted paper seen from afar has more than a
     * hundred thousand, and the one that draws while someone zooms has to.
     */
    fun fillDots(firstX: Float, firstY: Float, stepX: Float, stepY: Float, columns: Int, rows: Int, radiusPx: Float, color: ArgbColor) {
        for (row in 0 until rows) for (column in 0 until columns) fillCircle(firstX + column * stepX, firstY + row * stepY, radiusPx, color)
    }
}

/**
 * Records calls instead of drawing them, so page painting can be tested without a screen.
 *
 * The ruling is pure geometry - how many lines, how far apart, in what colour - and that is exactly
 * the sort of thing that is easy to get subtly wrong and invisible in review.
 */
class RecordingPaintTarget : PaintTarget {

    sealed interface Call {
        data class Background(val color: ArgbColor) : Call

        data class Fill(
            val left: Float,
            val top: Float,
            val right: Float,
            val bottom: Float,
            val color: ArgbColor,
        ) : Call
        data class Line(
            val x1: Float,
            val y1: Float,
            val x2: Float,
            val y2: Float,
            val widthPx: Float,
            val color: ArgbColor,
        ) : Call

        data class Circle(
            val cx: Float,
            val cy: Float,
            val radiusPx: Float,
            val color: ArgbColor,
        ) : Call
    }

    private val recorded = mutableListOf<Call>()

    val calls: List<Call> get() = recorded

    val lines: List<Call.Line> get() = recorded.filterIsInstance<Call.Line>()

    val circles: List<Call.Circle> get() = recorded.filterIsInstance<Call.Circle>()

    val backgrounds: List<Call.Background> get() = recorded.filterIsInstance<Call.Background>()

    val fills: List<Call.Fill> get() = recorded.filterIsInstance<Call.Fill>()

    /** Paper, however it was filled: the whole target or a rectangle on it. */
    val paperFills: Int get() = backgrounds.size + fills.size

    /** Lines that run left to right, i.e. ruling rather than columns. */
    val horizontalLines: List<Call.Line> get() = lines.filter { it.y1 == it.y2 }

    val verticalLines: List<Call.Line> get() = lines.filter { it.x1 == it.x2 }

    override fun fillBackground(color: ArgbColor) {
        recorded += Call.Background(color)
    }

    override fun fillRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: ArgbColor,
    ) {
        recorded += Call.Fill(left, top, right, bottom, color)
    }

    override fun drawLine(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        strokeWidthPx: Float,
        color: ArgbColor,
    ) {
        recorded += Call.Line(x1, y1, x2, y2, strokeWidthPx, color)
    }

    override fun fillCircle(cx: Float, cy: Float, radiusPx: Float, color: ArgbColor) {
        recorded += Call.Circle(cx, cy, radiusPx, color)
    }

    fun clear() = recorded.clear()
}
