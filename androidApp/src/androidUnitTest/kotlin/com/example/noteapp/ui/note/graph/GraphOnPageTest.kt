package com.example.noteapp.ui.note.graph

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.MotionEvent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.GraphLayout
import com.example.noteapp.core.doc.GraphSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addGraph
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.graphContent
import com.example.noteapp.core.doc.sendBackward
import com.example.noteapp.core.doc.setGraph
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.text.drawTextLayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A graph on a page is an object like a picture: drawn, picked, moved, locked, stacked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GraphOnPageTest {
    private val f = CanvasInputFixture(pageCount = 1, withText = true)
    private val page = f.pageIds.first()
    private val controller get() = f.textController!!
    private val spec = GraphSpec("y = b")
    private val place = Transform(20f, 20f, GraphLayout.WIDTH_POINTS, GraphLayout.heightFor(1))
    private val layout = GraphLayout(place.bounds, 1)

    private fun graph(): ObjectId = f.note.document.addGraph(page, spec, place).also { f.syncText() }

    private fun render(): Bitmap {
        f.syncText()
        val image = ImageBitmap(400, 400)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(400f, 400f)) {
            drawRect(Color.White)
            drawTextLayer(
                page = f.layout.pages.first(), pageViewport = Viewport(scale = 1f), visiblePage = RectPt(0f, 0f, 400f, 400f),
                cache = controller.frames, metrics = controller.metrics, activeFrame = null,
                selection = null, composing = null, caretVisible = false,
                selectionColor = ArgbColor.BLACK, boxOutlineColor = ArgbColor.BLACK,
                images = controller.images, floatingOrder = controller.floatingOrder(page), pdf = controller.pdf,
                graphs = controller.graphs,
            )
        }
        return image.asAndroidBitmap()
    }

    /** Whether the line y = [value] is drawn, a quarter of the way along. */
    private fun Bitmap.hasLineAt(value: Double): Boolean {
        val x = (layout.plot.left + layout.plot.width * 0.23f).toInt()
        val y = (layout.plot.bottom - (value + 10) / 20 * layout.plot.height).toInt()
        return (y - 1..y + 1).any { getPixel(x, it).let { c -> android.graphics.Color.blue(c) - android.graphics.Color.red(c) > 90 } }
    }

    @Test
    fun theCurveFollowsItsSlider() {
        val graph = graph()
        assertTrue(render().hasLineAt(1.0))
        f.note.document.setGraph(graph, spec.withValue("b", 6.0))
        val moved = render()
        assertTrue(moved.hasLineAt(6.0))
        assertFalse(moved.hasLineAt(1.0))
    }

    @Test
    fun whatCannotBeReadIsStillAGraph() {
        val graph = f.note.document.addGraph(page, GraphSpec("y = )"), place)
        render()
        assertNull(controller.graphsOn(page).single().let(controller.graphs::workedOut).equation)
        assertTrue(controller.selectObject(graph))
    }

    @Test
    fun aFingerTapSelectsItAndItCanBeEdited() {
        val graph = graph()
        val (x, y) = f.screenOf(150f, 150f)
        f.straightDrag(MotionEvent.TOOL_TYPE_FINGER, x, y, x, y)
        assertEquals(graph, controller.selectedObjectId)
        val described = assertNotNull(controller.editedObject(f.layout))
        assertTrue(described.isImage && described.isGraph && !described.isRecording)
        assertEquals(place.bounds, described.outer)
    }

    @Test
    fun itMovesAndIsDeletedUnlessItIsLocked() {
        val graph = graph()
        val there = place.copy(x = 90f)
        controller.moveObject(graph, there, f.layout, "drag")
        assertEquals(there, f.note.state.graphContent(graph)?.transform)
        f.note.document.setObjectLocked(graph, true)
        assertFalse(controller.deleteObject(graph))
        f.note.document.setObjectLocked(graph, false)
        assertTrue(controller.deleteObject(graph))
        assertNull(f.note.state.graphContent(graph))
    }

    @Test
    fun aSliderThatIsCoveredOrLockedCannotBeMoved() {
        val graph = graph()
        assertEquals(listOf(graph), controller.reachableGraphsOn(page).map { it.graph.id })
        val row = layout.rows.single()
        val sticky = f.note.document.addStickyNote(page, row.left + 20f, row.top, StickyColors.BLUE)
        f.syncText()
        assertEquals(emptyList(), controller.reachableGraphsOn(page))
        f.note.document.sendBackward(sticky)
        f.syncText()
        assertEquals(1, controller.reachableGraphsOn(page).size)
        f.note.document.setObjectLocked(graph, true)
        f.syncText()
        assertEquals(emptyList(), controller.reachableGraphsOn(page))
    }

    @Test
    fun aPictureOfItCanBeRead() {
        val bytes = assertNotNull(GraphPainter.picture(spec))
        val picture = assertNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        assertEquals((GraphLayout.WIDTH_POINTS * 3).toInt(), picture.width)
        assertNotEquals(0, picture.getPixel(picture.width / 2, picture.height / 2))
    }
}
