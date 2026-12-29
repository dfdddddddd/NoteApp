package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.InkCommitter
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.SelectionHandle
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.StrokeClipboard
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.oplog.FieldValue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Things that are moved as one, against a real (in-memory) note. */
class GroupingTest {
    private val files = newFakeFileSystem()
    private val store = NoteStore(files, TEST_LIBRARY_ROOT, FakeClock(), random = Random(5))
    private val note = store.create(NoteId("note000000000003"), ACTOR_A, "Groups")
    private val document = note.document
    private val state = note.state
    private val cache = PageInkCache(note)
    private val committer = InkCommitter(note, cache)
    private val clipboard = StrokeClipboard()
    private val page = state.pages().single()
    private val selection = SelectionSession(cache, committer, clipboard).apply {
        objectBounds = { _, id -> state.transformOfObject(id).asShown().bounds }
    }

    private fun draw(y: Float, on: ObjectId = page): ObjectId =
        assertNotNull(committer.commitStroke(on, StrokePoints(FloatArray(20) { it * 2f }, FloatArray(20) { y }), BrushSpec.DEFAULT_BALLPOINT))

    private fun picture(top: Float) = document.addImage(page, "a.png", RectPt(100f, top, 200f, top + 50f))
    private fun box(top: Float) = document.addTextBox(page, RectPt(300f, top, 400f, top + 50f))
    private fun at(id: ObjectId) = state.transformOfObject(id).let { it.x to it.y }
    private fun inkAt(id: ObjectId) = state.boundsOf(id)!!.let { (it.top + it.bottom) / 2f }

    private fun drag(dx: Float, dy: Float, landing: (ObjectId, RectPt) -> CanvasLayout.Landing? = { _, _ -> null }): Boolean {
        assertTrue(selection.beginDrag(SelectionHandle.MOVE, 0f, 0f))
        selection.dragTo(dx, dy)
        return selection.endDrag(landing)
    }

    @Test
    fun movingOneMovesAllAndIsOneStepToUndo() {
        val (stroke, picture, box) = Triple(draw(10f), picture(0f), box(0f))
        val alone = box(500f)
        assertNotNull(document.group(page, listOf(stroke, picture, box)))
        document.setObjectTransform(picture, state.transformOfObject(picture).copy(x = 110f, y = 25f), "drag")
        document.setObjectTransform(picture, state.transformOfObject(picture).copy(x = 120f, y = 30f), "drag")
        assertEquals(listOf(120f to 30f, 320f to 30f, 300f to 500f), listOf(picture, box, alone).map(::at))
        assertEquals(40f, inkAt(stroke), 0.01f)
        document.undo()
        assertEquals(listOf(100f to 0f, 300f to 0f), listOf(picture, box).map(::at))
        assertEquals(10f, inkAt(stroke), 0.01f)
    }

    @Test
    fun resizingAndTurningOneLeavesTheOthersAlone() {
        val (picture, box) = picture(0f) to box(0f)
        document.group(page, listOf(picture, box))
        document.setObjectTransform(picture, state.transformOfObject(picture).copy(width = 300f, height = 150f))
        val turned = PictureShape.turned(state.transformOfObject(picture), null)
        document.reshapeImage(picture, turned)
        // Stretched on its side, its stored corner moves although it does not.
        document.setObjectTransform(picture, turned.asShown().copy(width = 200f).asStored())
        assertEquals(300f to 0f, at(box))
    }

    @Test
    fun aGroupTakenIntoAnotherIsPartOfItAndDissolvingLeavesEverythingWhereItIs() {
        val things = listOf(box(0f), box(100f), box(200f))
        val first = document.group(page, things.take(2))!!
        assertFalse(state.canGroup(page, things.take(2)), "they are a group already")
        assertFalse(state.canGroup(page, things.take(1)))
        val second = document.group(page, things.drop(1))!!
        assertEquals(listOf(second, second, second), things.map(state::groupOf))
        assertTrue(state.isDeleted(first))
        document.undo()
        assertEquals(listOf(first, first, null), things.map(state::groupOf))
        assertTrue(document.ungroup(things.take(1)))
        assertEquals(listOf(null, null, null), things.map(state::groupOf))
        assertFalse(document.ungroup(things))
        document.setObjectTransform(things[0], Transform(0f, 0f, 10f, 10f))
        assertEquals(300f to 100f, at(things[1]))
    }

    @Test
    fun whatIsLockedIsNotGroupedAndStaysWhereItIs() {
        val things = listOf(box(0f), box(100f), box(200f))
        document.setObjectLocked(things[2], true)
        document.group(page, things)
        assertNull(state.groupOf(things[2]))
        document.setObjectLocked(things[1], true)
        document.setObjectTransform(things[0], Transform(310f, 0f, 100f, 50f))
        assertEquals(300f to 100f, at(things[1]))
    }

    @Test
    fun aStickyNoteInAGroupBringsItsInkOnce() {
        val sticky = document.addStickyNote(page, 300f, 0f)
        val on = draw(10f)
        document.edit("x") { set(on, Fields.ATTACHED_TO, FieldValue.Ref(sticky)) }
        val box = box(200f)
        // The ink in the group itself, and not.
        for (things in listOf(listOf(sticky, box), listOf(sticky, box, on))) {
            document.group(page, things)
            val before = inkAt(on)
            document.setObjectTransform(box, state.transformOfObject(box).let { it.copy(y = it.y + 7f) })
            assertEquals(before + 7f, inkAt(on), 0.01f)
            document.setObjectTransform(sticky, state.transformOfObject(sticky).let { it.copy(y = it.y + 7f) })
            assertEquals(before + 14f, inkAt(on), 0.01f)
            assertEquals(sticky, state.attachedNoteOf(on))
        }
    }

    @Test
    fun aCopiedPageHasAGroupOfItsOwn() {
        val things = listOf(box(0f), picture(0f))
        val group = document.group(page, things)
        val copy = document.duplicatePage(page)
        val copies = state.floatingObjectsOn(copy)
        assertEquals(2, copies.size)
        val its = assertNotNull(copies.map(state::groupOf).distinct().single())
        assertTrue(its != group)
        document.setObjectTransform(copies[0], Transform(0f, 0f, 1f, 1f))
        assertEquals(listOf(300f to 0f, 100f to 0f), things.map(::at))
    }

    // ------------------------------------------------------------- with the lasso

    @Test
    fun oneStrokeOfAGroupSelectsAllOfItAndADragTakesThePictureAlong() {
        val (first, second, picture) = Triple(draw(10f), draw(300f), picture(400f))
        val alone = draw(600f)
        document.group(page, listOf(first, second, picture))
        selection.selectStrokes(page, listOf(first))
        assertEquals(setOf(first, second), selection.selectedIds)
        assertEquals(setOf(picture), selection.movingObjects)
        assertEquals(450f, selection.bounds()!!.bottom)
        // A picture is not turned or stretched with ink, so there are no handles for it.
        assertFalse(selection.canReshape)
        assertNull(selection.rotateHandlePosition())
        assertEquals(SelectionHandle.MOVE, selection.bounds()!!.let { selection.handleAt(it.left, it.top) })

        assertTrue(drag(5f, 20f))
        assertEquals(105f to 420f, at(picture))
        assertEquals(listOf(30f, 320f, 600f), listOf(first, second, alone).map(::inkAt))
        document.undo()
        assertEquals(100f to 400f, at(picture))
        assertEquals(10f, inkAt(first), 0.01f)
    }

    @Test
    fun whatTheLoopWentRoundIsGroupedAndLetGoAgain() {
        val (stroke, picture) = draw(10f) to picture(0f)
        selection.selectStrokes(page, listOf(stroke))
        assertFalse(selection.canGroup)
        selection.circle(page, listOf(picture))
        assertTrue(selection.canGroup && !selection.canUngroup)
        // Until it is a group, ink is turned and moved without the picture, as ever.
        assertTrue(selection.canReshape)
        assertTrue(selection.group())
        assertEquals(state.groupOf(stroke), assertNotNull(state.groupOf(picture)))
        assertTrue(selection.canUngroup && !selection.canGroup && !selection.canReshape)
        document.undo()
        selection.forgetErased()
        assertFalse(selection.canUngroup, "it is no group any more")
        assertTrue(selection.group() && selection.ungroup())
        assertNull(state.groupOf(picture))
    }

    @Test
    fun picturesAloneCanBeAGroupButOneIsNoSelection() {
        val (one, two) = picture(0f) to picture(100f)
        selection.beginRectangle(page, 0f, 0f)
        selection.circle(page, listOf(one))
        assertEquals(0, selection.objectCount)
        selection.circle(page, listOf(one, two))
        assertEquals(2, selection.objectCount)
        assertTrue(selection.group())
        assertTrue(drag(1f, 2f))
        assertEquals(listOf(101f to 2f, 101f to 102f), listOf(one, two).map(::at))
        assertTrue(selection.delete())
        assertTrue(state.isDeleted(one) && state.isDeleted(two))
        assertEquals(0, selection.objectCount)
        document.undo()
        assertFalse(state.isDeleted(one) || state.isDeleted(two))
    }

    @Test
    fun cuttingTakesOnlyWhatIsOnTheClipboard() {
        val (stroke, picture) = draw(10f) to picture(0f)
        document.group(page, listOf(stroke, picture))
        selection.selectStrokes(page, listOf(stroke))
        assertTrue(selection.cut())
        assertTrue(state.isDeleted(stroke))
        assertFalse(state.isDeleted(picture), "a picture was cut that cannot be pasted")
    }

    @Test
    fun aGroupIsDraggedToAnotherPageWhole() {
        val other = document.addPage()
        val (stroke, picture) = draw(10f) to picture(0f)
        val group = document.group(page, listOf(stroke, picture))
        selection.selectStrokes(page, listOf(stroke))
        assertTrue(drag(0f, 900f) { _, _ -> CanvasLayout.Landing(other, 0f, -890f) })
        assertEquals(listOf(other, other, other), listOf(stroke, picture, group!!).map(state::parentOf))
        assertEquals(group, state.groupOf(picture))
        assertEquals(100f to 10f, at(picture))
        assertEquals(other, selection.pageId)
        document.undo()
        assertEquals(listOf(page, page), listOf(stroke, picture).map(state::parentOf))
        assertEquals(group, state.groupOf(picture))
    }

    @Test
    fun aGroupComesBackWhenTheNoteIsOpenedAgain() {
        val things = listOf(draw(10f), box(0f))
        val group = document.group(page, things)
        note.close()
        val again = store.open(note.noteId, ACTOR_A)
        assertEquals(listOf(group, group), things.map(again.state::groupOf))
    }
}
