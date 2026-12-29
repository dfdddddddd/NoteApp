package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.math.graph.GraphEquation
import com.example.noteapp.core.math.graph.GraphTicks
import com.example.noteapp.core.math.graph.GraphWindow
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.jsonOrNull
import kotlin.math.roundToLong
import kotlinx.serialization.Serializable

/**
 * Graphs on a page.
 *
 * A graph is kept as what it is *of*: the equation as it was typed, where each slider stands, and
 * which part of the plane is shown. The curve is worked out when it is drawn, so it is as sharp in
 * print as on the screen, a slider can be moved on any device, and two devices that agree on the
 * equation cannot disagree on the picture.
 */
@Serializable
data class GraphSpec(
    /** As it was typed. What cannot be read any more is still shown, and can be corrected. */
    val equation: String = "",
    /**
     * By the letter's LaTeX name. A letter that is no longer in the equation may still be here: put
     * back, it has the value it had.
     */
    val sliders: Map<String, GraphSlider> = emptyMap(),
    val left: Double = -DEFAULT_REACH,
    val right: Double = DEFAULT_REACH,
    val bottom: Double = -DEFAULT_REACH,
    val top: Double = DEFAULT_REACH,
) {
    /** What is shown. A window with no size, which no build of the app writes, is the usual one. */
    val window: GraphWindow
        get() {
            val across = left < right && (right - left).isFinite()
            val up = bottom < top && (top - bottom).isFinite()
            return GraphWindow(
                if (across) left else -DEFAULT_REACH, if (across) right else DEFAULT_REACH,
                if (up) bottom else -DEFAULT_REACH, if (up) top else DEFAULT_REACH,
            )
        }

    fun slider(letter: GraphEquation.Letter): GraphSlider = sliders[letter.key]?.takeIf { it.from < it.to } ?: GraphSlider()

    fun valuesFor(equation: GraphEquation): Map<String, Double> = equation.letters.associate { it.key to slider(it).value }

    fun withValue(letter: String, value: Double): GraphSpec =
        copy(sliders = sliders + (letter to (sliders[letter] ?: GraphSlider()).copy(value = value)))

    companion object {
        const val DEFAULT_REACH = 10.0
    }
}

/** One letter of an equation: where it stands, and how far it can be moved. */
@Serializable
data class GraphSlider(val value: Double = 1.0, val from: Double = -10.0, val to: Double = 10.0) {
    /** What it goes up by: round numbers, about two hundred of them from end to end. */
    val step: Double get() = GraphTicks.step(to - from, 200)

    /** How far along it stands, from 0 to 1. */
    val share: Float get() = ((value - from) / (to - from)).toFloat().coerceIn(0f, 1f)

    /** The round value nearest to [share] of the way along. */
    fun valueAt(share: Float): Double {
        val exact = from + (to - from) * share.coerceIn(0f, 1f)
        return ((exact / step).roundToLong() * step).coerceIn(from, to)
    }

    /** The value [steps] further on, for a keyboard or a screen reader. */
    fun moved(steps: Int): Double = (((value / step).roundToLong() + steps) * step).coerceIn(from, to)

    val label: String get() = GraphTicks.number(value, 6.coerceAtMost(maxOf(2, placesOf(step))))

    private fun placesOf(step: Double): Int = GraphTicks.label(step, step).substringAfter('.', "").length
}

data class GraphContent(val id: ObjectId, val spec: GraphSpec, val transform: Transform, val locked: Boolean)

/** Where the parts of a graph are inside its [bounds]. Shared by drawing and by touch. */
class GraphLayout(bounds: RectPt, sliders: Int) {
    /** How large letters and rows are here: a graph made larger is a larger graph, not the same one with more room. */
    val unit: Float = minOf(bounds.width / WIDTH_POINTS, bounds.height / heightFor(sliders)).coerceAtLeast(0.01f)
    val title: RectPt = RectPt(bounds.left + PADDING * unit, bounds.top, bounds.right - PADDING * unit, bounds.top + TITLE * unit)
    private val slidersTop = bounds.bottom - (sliders * ROW + if (sliders > 0) PADDING / 2 else 0f) * unit
    val plot: RectPt = RectPt(bounds.left + PADDING * unit, title.bottom, bounds.right - PADDING * unit, slidersTop - PADDING * unit)

    /** Each slider from edge to edge: what a finger may touch. */
    val rows: List<RectPt> = List(sliders) { RectPt(bounds.left, slidersTop + it * ROW * unit, bounds.right, slidersTop + (it + 1) * ROW * unit) }

    /** The line the knob is on, beside the letter and its value. */
    fun track(row: RectPt): RectPt = RectPt(row.left + LABEL * unit, row.top, row.right - (PADDING + KNOB) * unit, row.bottom)

    /** How far along the track of [row] a finger at [x] is. */
    fun shareAt(row: RectPt, x: Float): Float = track(row).let { ((x - it.left) / it.width).coerceIn(0f, 1f) }

    companion object {
        const val WIDTH_POINTS = 260f
        const val PADDING = 8f
        const val TITLE = 24f
        const val ROW = 24f
        const val KNOB = 6f
        private const val LABEL = 76f
        private const val PLOT_HEIGHT = WIDTH_POINTS - 2 * PADDING

        /** The height of a graph of the usual width: a square to draw on, and room for the sliders. */
        fun heightFor(sliders: Int): Float = TITLE + PLOT_HEIGHT + PADDING + sliders * ROW + if (sliders > 0) PADDING / 2 else 0f
    }
}

fun DocumentState.graphsOn(page: ObjectId): List<GraphContent> =
    children(page, ObjectTypes.GRAPH).mapNotNull(::graphContent)

/** A graph's content, or null when [id] is no graph or says nothing of what it is of. */
fun DocumentState.graphContent(id: ObjectId): GraphContent? {
    if (typeOf(id) != ObjectTypes.GRAPH || isDeleted(id) || field(id, Fields.GRAPH).jsonOrNull() == null) return null
    return GraphContent(id, spec(id, Fields.GRAPH, GraphSpec()), transformOfObject(id), isLocked(id))
}

fun NoteDocument.addGraph(page: ObjectId, spec: GraphSpec, at: Transform): ObjectId = edit("Add graph") {
    val graph = create(type = ObjectTypes.GRAPH, parent = page)
    setSpec(graph, Fields.GRAPH, spec)
    setSpec(graph, Fields.TRANSFORM, at)
    graph
}

/**
 * Changes what a graph is of, or where its sliders stand. Refused when it is locked. [at] is its new
 * size when the number of sliders changed; both are one step to undo. So is a whole drag of a slider,
 * by its [coalesceKey].
 */
fun NoteDocument.setGraph(graph: ObjectId, spec: GraphSpec, at: Transform? = null, coalesceKey: String? = null) {
    if (state.isLocked(graph) || state.typeOf(graph) != ObjectTypes.GRAPH) return
    if (state.graphContent(graph)?.spec == spec && at == null) return
    edit("Change graph", coalesceKey) {
        setSpec(graph, Fields.GRAPH, spec)
        if (at != null) setSpec(graph, Fields.TRANSFORM, at)
    }
}

fun NoteDocument.deleteGraph(graph: ObjectId) {
    if (state.isLocked(graph)) return
    edit("Delete graph") { delete(graph) }
}

/** The size and place a graph gets when it is put on a page. */
object GraphPlacement {
    /** At [x], [y], as large as usual or as fits in [maxWidth] and [maxHeight]. */
    fun at(x: Float, y: Float, sliders: Int, maxWidth: Float, maxHeight: Float): Transform {
        val height = GraphLayout.heightFor(sliders)
        val scale = minOf(1f, maxWidth / GraphLayout.WIDTH_POINTS, maxHeight / height).coerceAtLeast(0.1f)
        return Transform(x, y, GraphLayout.WIDTH_POINTS * scale, height * scale)
    }

    /**
     * [current] with room for [after] sliders where there were [before]: what is drawn on stays as large
     * as it is. Moved up when it would hang over the bottom of [page]; null is paper with no edge.
     */
    fun withSliders(current: Transform, before: Int, after: Int, page: RectPt?): Transform {
        if (before == after) return current
        val unit = GraphLayout(current.bounds, before).unit
        val height = current.height + (GraphLayout.heightFor(after) - GraphLayout.heightFor(before)) * unit
        val y = if (page != null && current.y + height > page.bottom) maxOf(page.top, page.bottom - height) else current.y
        return current.copy(y = y, height = height)
    }
}
