package com.example.noteapp.ui.note.graph

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.GraphContent
import com.example.noteapp.core.doc.GraphLayout
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.audio.over
import org.jetbrains.compose.resources.stringResource

fun graphSliderTag(graph: ObjectId, letter: String): String = "graph-slider-${graph.value}-$letter"

/** A graph whose sliders can be reached, and the page it is on. */
class ReachableGraph(val page: ObjectId, val graph: GraphContent, val worked: WorkedGraph)

/**
 * What a finger, a pen or a mouse touches of the sliders under the graphs. They are drawn by the canvas:
 * see [GraphPainter].
 *
 * Only the line with the knob is a control, and it is one whatever tool is in hand, like a recording's
 * play button. The rest of the graph belongs to the canvas, where a tap selects it and the pen writes on it.
 */
@Composable
fun GraphSliders(
    graphs: List<ReachableGraph>,
    layout: CanvasLayout,
    viewportOf: () -> Viewport?,
    /** A new drag begins: gives the key that makes it one step to undo. */
    beginDrag: () -> String,
    onValue: (graph: ObjectId, letter: String, value: Double, dragKey: String) -> Unit,
) {
    if (graphs.isEmpty()) return
    Box(Modifier.fillMaxSize()) {
        for (reachable in graphs) {
            val graph = reachable.graph
            val letters = reachable.worked.letters
            val places = GraphLayout(graph.transform.bounds, letters.size)
            letters.forEachIndexed { i, letter ->
                key(graph.id, letter.key) {
                    val slider = graph.spec.slider(letter)
                    val now by rememberUpdatedState(slider)
                    val change by rememberUpdatedState(onValue)
                    val begin by rememberUpdatedState(beginDrag)
                    val reach = GraphLayout.KNOB * places.unit
                    val track = places.track(places.rows[i])
                    val touched = RectPt(track.left - reach, track.top, track.right + reach, track.bottom)
                    // The same share of its width at every zoom.
                    val edge by rememberUpdatedState(reach / touched.width)
                    val name = stringResource(Res.string.graph_slider_named, letter.shown, graph.spec.equation)
                    Box(
                        Modifier
                            .over(touched, reachable.page, layout, viewportOf)
                            .testTag(graphSliderTag(graph.id, letter.key))
                            .semantics {
                                contentDescription = name
                                stateDescription = slider.label
                                progressBarRangeInfo = ProgressBarRangeInfo(slider.value.toFloat(), slider.from.toFloat()..slider.to.toFloat())
                                setProgress { wanted ->
                                    val value = now.valueAt(((wanted - now.from) / (now.to - now.from)).toFloat())
                                    // A screen reader's step can be less than the slider's own.
                                    val next = if (value == now.value && wanted.toDouble() != now.value) now.moved(if (wanted > now.value) 1 else -1) else value
                                    (next != now.value).also { if (it) change(graph.id, letter.key, next, begin()) }
                                }
                            }
                            .pointerInput(graph.id, letter.key) {
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    val dragKey = begin()
                                    fun to(x: Float) {
                                        val value = now.valueAt((x / size.width - edge) / (1 - 2 * edge))
                                        if (value != now.value) change(graph.id, letter.key, value, dragKey)
                                    }
                                    down.consume()
                                    to(down.position.x)
                                    drag(down.id) { moved -> moved.consume(); to(moved.position.x) }
                                }
                            },
                    )
                }
            }
        }
    }
}
