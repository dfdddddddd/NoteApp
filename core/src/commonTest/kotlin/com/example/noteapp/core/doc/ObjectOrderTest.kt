package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import okio.use

class ObjectOrderTest {
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(8))

    private inline fun <T> withNote(block: (NoteStore.OpenNote) -> T): T =
        store.create(NoteId("note000000000001"), ACTOR_A, "n").use(block)

    private fun NoteStore.OpenNote.picture(): com.example.noteapp.core.common.ObjectId =
        document.addImage(state.pages().single(), writeAsset(byteArrayOf(1, 2, 3), "png"), RectPt(0f, 0f, 50f, 50f))

    @Test
    fun floatingObjectsAreBoxesTablesAndPicturesInTheOrderTheyWereAdded() {
        withNote { note ->
            val page = note.state.pages().single()
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            val image = note.picture()
            val sticky = note.document.addStickyNote(page, 10f, 10f)
            note.document.addStroke(page, note.writeStrokeData(StrokePoints(floatArrayOf(1f), floatArrayOf(1f), startTimeMillis = 1)), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

            assertEquals(listOf(box, image, sticky), note.state.floatingObjectsOn(page), "strokes are not floating objects")
        }
    }

    @Test
    fun bringingForwardPassesTheObjectAboveAndNoMore() {
        withNote { note ->
            val page = note.state.pages().single()
            val image = note.picture()
            val a = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            val b = note.document.addStickyNote(page, 10f, 10f)

            assertTrue(note.document.bringForward(image))

            assertEquals(listOf(a, image, b), note.state.floatingObjectsOn(page))
        }
    }

    @Test
    fun sendingBackwardPassesTheObjectBelow() {
        withNote { note ->
            val page = note.state.pages().single()
            val a = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            val b = note.document.addStickyNote(page, 10f, 10f)
            val image = note.picture()

            assertTrue(note.document.sendBackward(image))

            assertEquals(listOf(a, image, b), note.state.floatingObjectsOn(page))
        }
    }

    @Test
    fun theTopCannotGoHigherNorTheBottomLower() {
        withNote { note ->
            val page = note.state.pages().single()
            val bottom = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            val top = note.picture()

            assertFalse(note.document.bringForward(top))
            assertFalse(note.document.sendBackward(bottom))
            assertEquals(listOf(bottom, top), note.state.floatingObjectsOn(page))
        }
    }

    /** Strokes between two objects in the child list must not stop or confuse a step. */
    @Test
    fun strokesInBetweenDoNotGetInTheWay() {
        withNote { note ->
            val page = note.state.pages().single()
            val image = note.picture()
            repeat(3) {
                note.document.addStroke(page, note.writeStrokeData(StrokePoints(floatArrayOf(1f), floatArrayOf(1f), startTimeMillis = 1)), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            }
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))

            assertTrue(note.document.bringForward(image))

            assertEquals(listOf(box, image), note.state.floatingObjectsOn(page))
        }
    }

    @Test
    fun aStepIsOneUndo() {
        withNote { note ->
            val page = note.state.pages().single()
            val image = note.picture()
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            note.document.bringForward(image)

            note.document.undo()

            assertEquals(listOf(image, box), note.state.floatingObjectsOn(page))
        }
    }

    @Test
    fun aLockedObjectKeepsItsPlaceInTheStack() {
        withNote { note ->
            val page = note.state.pages().single()
            val image = note.picture()
            val box = note.document.addTextBox(page, RectPt(0f, 0f, 50f, 20f))
            note.document.setObjectLocked(image, true)

            assertFalse(note.document.bringForward(image))
            assertEquals(listOf(image, box), note.state.floatingObjectsOn(page))
        }
    }

    @Test
    fun aStrokeIsNotRestacked() {
        withNote { note ->
            val page = note.state.pages().single()
            val stroke = note.document.addStroke(page, note.writeStrokeData(StrokePoints(floatArrayOf(1f), floatArrayOf(1f), startTimeMillis = 1)), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)
            note.picture()
            assertFalse(note.document.bringForward(stroke))
        }
    }

    // ------------------------------------------------------------------ the resize handles

    private val photo = Transform(x = 100f, y = 100f, width = 200f, height = 100f)

    @Test
    fun theCornerKeepsProportionsWhicheverWayItIsPulled() {
        val wider = ObjectDrag.resizedProportionally(photo, 100f, 0f)
        assertEquals(300f to 150f, wider.width to wider.height)
        val taller = ObjectDrag.resizedProportionally(photo, 0f, 50f)
        assertEquals(300f to 150f, taller.width to taller.height)
        assertEquals(100f to 100f, taller.x to taller.y, "the top-left corner should stay put")
    }

    @Test
    fun theCornerStopsAtThePageAndAtTheMinimumKeepingItsShape() {
        val page = RectPt(0f, 0f, 400f, 1000f)
        val capped = ObjectDrag.resizedProportionally(photo, 900f, 0f, within = page)
        assertEquals(300f, capped.width, 0.01f, "the right edge should stop at the page")
        assertEquals(150f, capped.height, 0.01f)
        val tiny = ObjectDrag.resizedProportionally(photo, -1000f, 0f)
        assertEquals(ObjectDrag.MIN_SIZE_POINTS, tiny.height, 0.01f)
        assertEquals(tiny.height * 2f, tiny.width, 0.01f)
    }

    @Test
    fun theSideHandlesStretchOneWayOnly() {
        val wide = ObjectDrag.widened(photo, 80f)
        assertEquals(280f to 100f, wide.width to wide.height)
        val tall = ObjectDrag.heightened(photo, 60f)
        assertEquals(200f to 160f, tall.width to tall.height)
    }

    @Test
    fun theSideHandlesStopAtThePageAndTheMinimum() {
        val page = RectPt(0f, 0f, 350f, 250f)
        assertEquals(250f, ObjectDrag.widened(photo, 900f, page).width)
        assertEquals(150f, ObjectDrag.heightened(photo, 900f, page).height)
        assertEquals(ObjectDrag.MIN_SIZE_POINTS, ObjectDrag.widened(photo, -900f).width)
    }
}
