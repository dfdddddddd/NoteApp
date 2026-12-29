package com.example.noteapp.ui.note.graph

import androidx.compose.ui.graphics.Path
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.GraphContent
import com.example.noteapp.core.doc.GraphLayout
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.graph.GraphCurve
import com.example.noteapp.core.math.graph.GraphEquation
import com.example.noteapp.core.math.graph.GraphTicks
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.Face
import com.example.noteapp.graphics.GlyphPaint
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.color
import com.example.noteapp.graphics.drawCircle
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.drawRoundRect
import com.example.noteapp.graphics.drawShape
import com.example.noteapp.graphics.drawText
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.finished
import com.example.noteapp.graphics.glyphPaint
import com.example.noteapp.graphics.ink
import com.example.noteapp.graphics.lineShape
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.recycle
import com.example.noteapp.graphics.scale
import com.example.noteapp.graphics.size
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.graphics.widthOf
import com.example.noteapp.platform.SharedMap
import kotlin.math.roundToInt

/** A graph worked out: what is drawn, but not yet where. */
class WorkedGraph(val spec: GraphSpec) {
    /** Null when what was typed cannot be read: then only the typed text is shown. */
    val equation: GraphEquation? = (GraphEquation.read(spec.equation) as? GraphEquation.Reading.Good)?.equation
    val curve: GraphCurve? = equation?.let { GraphCurve.of(it, spec.valuesFor(it), spec.window) }
    val letters: List<GraphEquation.Letter> get() = equation?.letters.orEmpty()
}

/**
 * The graphs on a page, drawn where they sit among the pictures and notes.
 *
 * Part of the canvas, sliders and all, so that one can be written over, put behind a picture and
 * printed. What a finger does to a slider is for [GraphSliders].
 */
class GraphLayer(private val graphsOf: (ObjectId) -> List<GraphContent>) {
    // The canvas draws many times a second, and a curve is worked out at hundreds of places.
    private val worked = SharedMap<ObjectId, WorkedGraph>()

    fun graphsOn(page: ObjectId): List<GraphContent> = graphsOf(page)

    fun workedOut(graph: GraphContent): WorkedGraph =
        worked[graph.id]?.takeIf { it.spec == graph.spec } ?: WorkedGraph(graph.spec).also { worked[graph.id] = it }

    fun drawOne(canvas: Canvas, graph: GraphContent, visible: RectPt) {
        val bounds = graph.transform.bounds
        if (bounds.width <= 0f || bounds.height <= 0f || !bounds.intersects(visible)) return
        // One of its own each time: an export draws on another thread than the screen does.
        GraphPainter().draw(canvas, bounds, workedOut(graph))
    }
}

/** Draws one graph: its equation, the plane with the curve, and a row for each slider. */
class GraphPainter {
    private val fill = paintOf()
    private val line = paintOf(stroke = true)
    private val curve = paintOf(CURVE, stroke = true, round = true)
    private val text = glyphPaint(Face.DEFAULT, bold = false, italic = false, size = 1f)

    fun draw(canvas: Canvas, bounds: RectPt, graph: WorkedGraph) {
        val letters = graph.letters
        val layout = GraphLayout(bounds, letters.size)
        val unit = layout.unit
        fill.color = PAPER
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, 6 * unit, 6 * unit, fill)
        line.color = EDGE
        line.strokeWidth = 0.75f * unit
        canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, 6 * unit, 6 * unit, line)

        text.ink = INK
        write(canvas, graph.spec.equation, layout.title, 13 * unit)
        if (layout.plot.width > 0f && layout.plot.height > 0f) drawPlane(canvas, layout.plot, unit, graph)
        letters.forEachIndexed { i, letter -> drawSlider(canvas, layout, layout.rows[i], letter, graph.spec) }
    }

    private fun drawPlane(canvas: Canvas, plot: RectPt, unit: Float, graph: WorkedGraph) {
        val window = graph.spec.window
        fun x(value: Double) = (plot.left + (value - window.left) / window.width * plot.width).toFloat()
        fun y(value: Double) = (plot.bottom - (value - window.bottom) / window.height * plot.height).toFloat()

        val wantedAcross = (plot.width / (30 * unit)).roundToInt().coerceIn(2, 40)
        val wantedUp = (plot.height / (30 * unit)).roundToInt().coerceIn(2, 40)
        val across = GraphTicks.between(window.left, window.right, wantedAcross)
        val up = GraphTicks.between(window.bottom, window.top, wantedUp)
        line.color = GRID
        line.strokeWidth = 0.5f * unit
        for (tick in across) canvas.drawLine(x(tick), plot.top, x(tick), plot.bottom, line)
        for (tick in up) canvas.drawLine(plot.left, y(tick), plot.right, y(tick), line)
        canvas.drawRect(plot.left, plot.top, plot.right, plot.bottom, line)

        // The axes, or the edge nearest to one that is out of sight: the numbers have to be somewhere.
        val axisX = x(0.0.coerceIn(window.left, window.right))
        val axisY = y(0.0.coerceIn(window.bottom, window.top))
        line.color = AXIS
        line.strokeWidth = 1f * unit
        if (window.left <= 0 && window.right >= 0) canvas.drawLine(axisX, plot.top, axisX, plot.bottom, line)
        if (window.bottom <= 0 && window.top >= 0) canvas.drawLine(plot.left, axisY, plot.right, axisY, line)

        graph.curve?.takeIf { !it.isEmpty }?.let { found ->
            val path = Path()
            for (piece in found.lines) {
                path.moveTo(x(piece[0]), y(piece[1]))
                for (i in 2 until piece.size step 2) path.lineTo(x(piece[i]), y(piece[i + 1]))
            }
            curve.strokeWidth = 1.75f * unit
            canvas.drawShape(path, curve)
        }

        text.size = 8 * unit
        text.ink = FAINT
        val (ascent, descent) = text.lineShape()
        val stepAcross = GraphTicks.step(window.width, wantedAcross)
        val under = (axisY + ascent + 1.5f * unit).coerceAtMost(plot.bottom - descent)
        for (tick in across) {
            val label = GraphTicks.label(tick, stepAcross)
            // The nought is said once, by the other axis.
            if (label == "0") continue
            val wide = text.widthOf(label)
            val left = x(tick) - wide / 2
            if (left >= plot.left && left + wide <= plot.right) canvas.drawText(label, left, under, text)
        }
        val stepUp = GraphTicks.step(window.height, wantedUp)
        for (tick in up) {
            val label = GraphTicks.label(tick, stepUp)
            val wide = text.widthOf(label)
            val left = (axisX - wide - 2 * unit).coerceIn(plot.left + unit, maxOf(plot.left + unit, plot.right - wide - unit))
            // Beside the corner where the axes cross, or where it belongs when they do not cross in sight.
            val base = if (label == "0" && window.left < 0 && window.right > 0) under else y(tick) + ascent / 2
            if (base - ascent >= plot.top && base <= plot.bottom) canvas.drawText(label, left, base, text)
        }
        graph.equation?.let {
            text.size = 9 * unit
            text.ink = INK
            canvas.drawText(it.across, plot.right - text.widthOf(it.across) - 2 * unit, (axisY - 3 * unit).coerceAtLeast(plot.top + ascent * 1.2f), text)
            canvas.drawText(it.up, (axisX + 3 * unit).coerceAtMost(plot.right - text.widthOf(it.up) - 2 * unit), plot.top + ascent * 1.2f, text)
        }
        if (graph.equation == null) {
            // It says no more here, for there are no words on a page that change with the language. Edit does.
            text.ink = FAINT
            text.size = 40 * unit
            canvas.drawText("?", (plot.left + plot.right - text.widthOf("?")) / 2, (plot.top + plot.bottom) / 2 + 14 * unit, text)
        }
    }

    private fun drawSlider(canvas: Canvas, layout: GraphLayout, row: RectPt, letter: GraphEquation.Letter, spec: GraphSpec) {
        val unit = layout.unit
        val slider = spec.slider(letter)
        val track = layout.track(row)
        text.ink = INK
        write(canvas, "${letter.shown} = ${slider.label}", RectPt(row.left + GraphLayout.PADDING * unit, row.top, track.left - GraphLayout.KNOB * 1.5f * unit, row.bottom), 11 * unit)
        val middle = (row.top + row.bottom) / 2
        val knob = track.left + track.width * slider.share
        line.strokeWidth = 2 * unit
        line.color = GRID
        canvas.drawLine(track.left, middle, track.right, middle, line)
        line.color = CURVE
        canvas.drawLine(track.left, middle, knob, middle, line)
        fill.color = CURVE
        canvas.drawCircle(knob, middle, GraphLayout.KNOB * unit, fill)
    }

    /** [words] in the middle of the height of [room], smaller if there is no room for them. */
    private fun write(canvas: Canvas, words: String, room: RectPt, size: Float) {
        if (words.isEmpty() || room.width <= 0f) return
        text.size = size
        text.widthOf(words).let { if (it > room.width) text.size = size * room.width / it }
        canvas.drawText(words, room.left, (room.top + room.bottom) / 2 + middleOf(text), text)
    }

    private fun middleOf(text: GlyphPaint): Float = text.lineShape().let { (ascent, descent) -> (ascent - descent) / 2 }

    companion object {
        // Fixed, as a sticky note's are: it brings its own paper, whatever is under it.
        private const val PAPER: Int = 0xFFFFFFFF.toInt()
        private const val INK: Int = 0xFF263238.toInt()
        private const val FAINT: Int = 0xFF5F6B72.toInt()
        private const val EDGE: Int = 0xFFB0BEC5.toInt()
        private const val GRID: Int = 0xFFDDE3E7.toInt()
        private const val AXIS: Int = 0xFF546E7A.toInt()
        private const val CURVE: Int = 0xFF1565C0.toInt()
        private const val PIXELS_PER_POINT = 3f

        /** [spec] as a picture, as large as it would be on the page and sharp enough to print. Null when there is no memory for it. */
        fun picture(spec: GraphSpec): ByteArray? {
            val graph = WorkedGraph(spec)
            val bounds = RectPt(0f, 0f, GraphLayout.WIDTH_POINTS, GraphLayout.heightFor(graph.letters.size))
            val bitmap = newBitmap((bounds.width * PIXELS_PER_POINT).roundToInt(), (bounds.height * PIXELS_PER_POINT).roundToInt()) ?: return null
            canvasOn(bitmap).let {
                it.scale(PIXELS_PER_POINT, PIXELS_PER_POINT)
                GraphPainter().draw(it, bounds, graph)
            }
            val done = bitmap.finished()
            return done.encoded(PictureFormat.PNG).also { done.recycle() }
        }
    }
}
