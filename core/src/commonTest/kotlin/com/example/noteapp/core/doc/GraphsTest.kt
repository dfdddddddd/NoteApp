package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.export.PageContent
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.math.graph.GraphEquation
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class GraphsTest {
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(3))
    private val noteId = NoteId("note000000000001")
    private val line = GraphSpec("y = a x + b", mapOf("a" to GraphSlider(2.5), "b" to GraphSlider(-1.0, -5.0, 5.0)), left = -4.0, right = 4.0)
    private val place = Transform(20f, 30f, 260f, 330f)

    private inline fun <T> withNote(block: (NoteStore.OpenNote, ObjectId) -> T): T =
        store.create(noteId, ACTOR_A, "n").use { block(it, it.state.pages().single()) }

    @Test
    fun aGraphIsStillThereWhenTheNoteIsOpenedAgain() {
        val graph = withNote { note, page -> note.document.addGraph(page, line, place) }
        store.open(noteId, ACTOR_A).use { note ->
            val read = assertNotNull(note.state.graphContent(graph))
            assertEquals(line, read.spec)
            assertEquals(place, read.transform)
            assertEquals(listOf(graph), note.state.floatingObjectsOn(note.state.pages().single()))
            assertTrue(PageContent.hasDrawing(note.state, note.state.pages().single()), "an export has to draw it")
        }
    }

    @Test
    fun movingASliderIsOneStepToUndo() = withNote { note, page ->
        val graph = note.document.addGraph(page, line, place)
        note.document.setGraph(graph, line.withValue("a", 3.0))
        assertEquals(3.0, note.state.graphContent(graph)?.spec?.sliders?.get("a")?.value)
        assertEquals(line.sliders["b"], note.state.graphContent(graph)?.spec?.sliders?.get("b"))
        note.document.undo()
        assertEquals(line, note.state.graphContent(graph)?.spec)
        note.document.undo()
        assertNull(note.state.graphContent(graph))
        note.document.redo()
        assertEquals(line, note.state.graphContent(graph)?.spec)
    }

    @Test
    fun aLockedGraphStaysAsItIs() = withNote { note, page ->
        val graph = note.document.addGraph(page, line, place)
        note.document.setObjectLocked(graph, true)
        note.document.setGraph(graph, line.withValue("a", 9.0))
        assertEquals(line, note.state.graphContent(graph)?.spec)
    }

    @Test
    fun aPageIsDuplicatedWithItsGraph() = withNote { note, page ->
        note.document.addGraph(page, line, place)
        val copy = note.document.duplicatePage(page)
        assertEquals(line, note.state.graphsOn(copy).single().spec)
    }

    @Test
    fun aLetterThatComesBackHasTheValueItHad() = withNote { note, page ->
        val graph = note.document.addGraph(page, line, place)
        note.document.setGraph(graph, GraphSpec("y = x"))
        val now = assertNotNull(note.state.graphContent(graph)).spec
        assertEquals("y = x", now.equation)
        assertEquals(GraphSpec.DEFAULT_REACH, now.right, "back to the usual window")
        assertEquals(2.5, now.slider(GraphEquation.Letter("a", "a")).value)
    }

    @Test
    fun aSliderStopsAtRoundValues() {
        val slider = GraphSlider()
        assertEquals("0", slider.copy(value = slider.valueAt(0.5f)).label)
        assertEquals("-10", slider.copy(value = slider.valueAt(-1f)).label)
        assertEquals("3.3", slider.copy(value = slider.valueAt(0.6651f)).label)
        assertEquals("1.1", slider.copy(value = slider.moved(1)).label)
        assertEquals(10.0, slider.copy(value = 10.0).moved(1))
    }

    @Test
    fun theSlidersAreUnderThePlotAndInsideTheGraph() {
        val bounds = RectPt(10f, 20f, 270f, 20f + GraphLayout.heightFor(2))
        val layout = GraphLayout(bounds, 2)
        assertEquals(1f, layout.unit)
        assertEquals(layout.plot.width, layout.plot.height, 0.01f)
        assertTrue(layout.plot.bottom < layout.rows[0].top && layout.rows[1].bottom <= bounds.bottom)
        val track = layout.track(layout.rows[0])
        assertEquals(0f, layout.shareAt(layout.rows[0], track.left))
        assertEquals(1f, layout.shareAt(layout.rows[0], bounds.right))
    }

    @Test
    fun aWholeDragOfASliderIsOneStep() = withNote { note, page ->
        val graph = note.document.addGraph(page, line, place)
        for (value in listOf(2.6, 2.7, 2.8)) note.document.setGraph(graph, line.withValue("a", value), coalesceKey = "drag")
        note.document.undo()
        assertEquals(line, note.state.graphContent(graph)?.spec)
    }

    @Test
    fun anotherSliderMakesTheGraphTallerAndThePlotNoSmaller() {
        val now = Transform(0f, 0f, 260f, GraphLayout.heightFor(0))
        val then = GraphPlacement.withSliders(now, 0, 2, page = null)
        assertEquals(GraphLayout(now.bounds, 0).plot, GraphLayout(then.bounds, 2).plot)
        val low = GraphPlacement.withSliders(now.copy(y = 500f), 0, 2, RectPt(0f, 0f, 595f, 800f))
        assertEquals(800f, low.y + low.height, 0.01f)
        assertEquals(now, GraphPlacement.withSliders(then, 2, 0, page = null))
    }

    @Test
    fun aWindowWithNoSizeIsTheUsualOne() {
        assertEquals(20.0, GraphSpec(left = 3.0, right = 3.0).window.width)
    }
}
