package com.example.noteapp.ui.note.graph

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.example.noteapp.core.doc.GraphLayout
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addGraph
import com.example.noteapp.core.doc.graphContent
import com.example.noteapp.core.doc.setGraph
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class GraphSlidersTest {
    @get:Rule val compose = createComposeRule()
    private val f = CanvasInputFixture(pageCount = 1, withText = true)
    private val page = f.pageIds.first()
    private val graph = f.note.document.addGraph(page, GraphSpec("y = ax + b"), Transform(10f, 10f, GraphLayout.WIDTH_POINTS, GraphLayout.heightFor(2)))
    private var revision by mutableIntStateOf(0)
    private var drags = 0

    private fun value(letter: String) = f.note.state.graphContent(graph)!!.spec.sliders[letter]?.value

    private fun show() {
        f.syncText()
        compose.setContent {
            // Read, so that a change composes it again as the editor does.
            val graphs = revision.let { f.textController!!.reachableGraphsOn(page) }
            GraphSliders(graphs, f.layout, { Viewport(scale = 1f) }, { "drag-${drags++}" }) { id, letter, value, key ->
                f.note.document.setGraph(id, f.note.state.graphContent(id)!!.spec.withValue(letter, value), coalesceKey = key)
                f.syncText()
                revision++
            }
        }
    }

    @Test
    fun aDragMovesOneSliderAndIsOneStepToUndo() {
        show()
        compose.onNodeWithTag(graphSliderTag(graph, "a")).performTouchInput {
            down(center)
            for (step in 1..5) moveBy(androidx.compose.ui.geometry.Offset(width / 20f, 0f))
            moveBy(androidx.compose.ui.geometry.Offset(width.toFloat(), 0f))
            up()
        }
        compose.runOnIdle {
            assertEquals(10.0, value("a"))
            assertEquals(null, value("b"))
            f.note.document.undo()
            assertEquals(null, value("a"), "all of the drag is undone at once")
        }
    }

    @Test
    fun aScreenReaderCanMoveIt() {
        show()
        compose.onNodeWithTag(graphSliderTag(graph, "b")).performSemanticsAction(SemanticsActions.SetProgress) { it(-4f) }
        compose.runOnIdle { assertEquals(-4.0, value("b")!!, 1e-9) }
        compose.onNodeWithTag(graphSliderTag(graph, "b")).performSemanticsAction(SemanticsActions.SetProgress) { it(-3.99f) }
        compose.runOnIdle { assertNotEquals(-4.0, value("b")) }
    }
}
