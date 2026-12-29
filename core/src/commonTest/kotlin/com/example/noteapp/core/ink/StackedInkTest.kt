package com.example.noteapp.core.ink

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.bringForward
import com.example.noteapp.core.doc.floatingObjectsOn
import com.example.noteapp.core.doc.isStacked
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.sendBackward
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Ink that was sent to the back lies among the pictures, notes and boxes, and all other ink over them. */
class StackedInkTest {

    private class Fixture {
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(11))
        val note = store.create(NoteId("note000000000003"), ACTOR_A, "Stack")
        val cache = PageInkCache(note)
        val committer = InkCommitter(note, cache)
        val selection = SelectionSession(cache, committer, StrokeClipboard())
        val page: ObjectId = note.state.pages().single()

        fun draw(y: Float, brush: BrushSpec = BrushSpec.DEFAULT_BALLPOINT): ObjectId = assertNotNull(
            committer.commitStroke(
                page,
                StrokePoints(
                    x = FloatArray(21) { it * 2f }, y = FloatArray(21) { y }, pressure = FloatArray(21) { 0.5f },
                    timeOffsetsMillis = IntArray(21) { it * 8 }, startTimeMillis = 1,
                ),
                brush,
            ),
        )

        fun picture() = note.document.addImage(page, note.writeAsset(byteArrayOf(1, 2, 3), "png"), RectPt(0f, 0f, 50f, 50f))

        fun sendToBack(strokes: List<ObjectId>) {
            selection.selectStrokes(page, strokes)
            assertTrue(selection.sendToBack())
        }

        fun lowest() = cache.stackedInk(page).lowest.map { it.id }
        fun over(id: ObjectId) = cache.stackedInk(page).over[id].orEmpty().map { it.id }
        fun onTop() = cache.inkOnTop(page).map { it.id }
        fun all() = cache.strokesInDrawOrder(page).map { it.id }
    }

    @Test
    fun inkIsOverEverythingUntilItIsSentToTheBack() {
        val f = Fixture()
        val stroke = f.draw(20f)
        f.picture()
        f.note.document.addStickyNote(f.page, 10f, 10f)

        assertTrue(f.cache.stackedInk(f.page).isEmpty)
        assertSame(f.cache.inkOnTop(f.page), f.cache.strokesInDrawOrder(f.page), "a page without any must cost nothing")
        assertEquals(listOf(stroke), f.onTop())
        assertNull(f.note.state.field(stroke, Fields.STACKED), "nothing is written about ordinary ink")
    }

    @Test
    fun sentToTheBackItIsUnderAllThatFloatsAndBroughtToTheFrontOverItAgain() {
        val f = Fixture()
        f.picture()
        f.note.document.addTextBox(f.page, RectPt(0f, 0f, 50f, 20f))
        val (first, second) = listOf(f.draw(20f), f.draw(40f))

        f.sendToBack(listOf(second))
        assertEquals(listOf(second), f.lowest())
        assertEquals(listOf(first), f.onTop())
        assertEquals(listOf(second, first), f.all(), "it can still be found and selected")

        assertTrue(f.selection.bringToFront())
        assertTrue(f.cache.stackedInk(f.page).isEmpty)
        assertEquals(listOf(first, second), f.onTop())
    }

    @Test
    fun undoPutsItBackOnTop() {
        val f = Fixture()
        f.picture()
        val stroke = f.draw(20f)
        f.sendToBack(listOf(stroke))
        f.note.document.undo()
        assertEquals(listOf(stroke), f.onTop())
        assertTrue(f.cache.stackedInk(f.page).isEmpty)
        f.note.document.redo()
        assertEquals(listOf(stroke), f.lowest())
    }

    @Test
    fun aPenLineGoesUnderAHighlighterAndATapeStaysOverWhatItCovers() {
        val f = Fixture()
        val pen = f.draw(20f)
        val marker = f.draw(20f, BrushSpec.DEFAULT_HIGHLIGHTER)
        val tape = f.draw(20f, BrushSpec(PenKind.TAPE, sizePoints = 20f))
        assertEquals(listOf(marker, pen, tape), f.all())

        f.sendToBack(listOf(pen))
        assertEquals(listOf(pen, marker, tape), f.all())
        f.sendToBack(listOf(tape))
        assertEquals(listOf(pen, marker, tape), f.all())
        assertEquals(listOf(tape), f.cache.tapesOn(f.page).map { it.id })
    }

    @Test
    fun aDrawingKeepsItsOwnOrderAndTheLastSentIsTheLowest() {
        val f = Fixture()
        f.picture()
        val drawing = List(40) { f.draw(it.toFloat()) }
        val other = f.draw(60f)
        f.sendToBack(drawing.reversed())
        assertEquals(drawing, f.lowest())
        f.sendToBack(listOf(other))
        assertEquals(listOf(other) + drawing, f.lowest())
        val next = f.draw(80f)
        assertEquals(listOf(next), f.onTop(), "what is written next is over everything")
    }

    @Test
    fun aGroupGoesAsItIsWithItsInkOverItsPicture() {
        val f = Fixture()
        val under = f.picture()
        val photo = f.picture()
        val remark = f.draw(20f)
        assertTrue(f.committer.group(f.page, listOf(photo, remark)))

        f.sendToBack(listOf(remark))
        assertEquals(listOf(photo, under), f.note.state.floatingObjectsOn(f.page))
        assertEquals(listOf(remark), f.over(photo))
        assertEquals(emptyList(), f.lowest())

        assertTrue(f.selection.bringToFront())
        assertEquals(listOf(under, photo), f.note.state.floatingObjectsOn(f.page))
        assertEquals(listOf(remark), f.onTop())
    }

    @Test
    fun severalPicturesWithoutInkAreSentToTheBackAsWell() {
        val f = Fixture()
        val (a, b, c) = List(3) { f.picture() }
        f.selection.beginLasso(f.page, 0f, 0f)
        f.selection.cancelLasso()
        f.selection.circle(f.page, listOf(b, c))
        assertTrue(f.selection.sendToBack())
        assertEquals(listOf(b, c, a), f.note.state.floatingObjectsOn(f.page))
        assertTrue(f.selection.bringToFront())
        assertEquals(listOf(a, b, c), f.note.state.floatingObjectsOn(f.page))
    }

    @Test
    fun aPictureGoesPastADrawingInOneStep() {
        val f = Fixture()
        val picture = f.picture()
        val drawing = List(5) { f.draw(it.toFloat()) }
        f.sendToBack(drawing)

        assertTrue(f.note.document.sendBackward(picture))
        assertEquals(drawing, f.over(picture))
        assertFalse(f.note.document.sendBackward(picture))
        assertTrue(f.note.document.bringForward(picture))
        assertEquals(drawing, f.lowest())
    }

    @Test
    fun whatIsLeftOfACutStrokeStaysBehind() {
        val f = Fixture()
        f.picture()
        val stroke = f.draw(20f)
        f.sendToBack(listOf(stroke))
        f.committer.erasePartial(f.page, EraserPath(floatArrayOf(20f), floatArrayOf(20f), 3f))
        assertEquals(2, f.lowest().size)
        assertTrue(f.lowest().all { f.note.state.isStacked(it) })
        assertEquals(emptyList(), f.onTop())
    }

    @Test
    fun itIsStillThereWhenTheNoteIsOpenedAgain() {
        val f = Fixture()
        f.picture()
        val stroke = f.draw(20f)
        f.sendToBack(listOf(stroke))
        f.note.close()
        val again = f.store.open(NoteId("note000000000003"), ACTOR_A)
        val cache = PageInkCache(again)
        cache.prepare(f.page)
        assertEquals(listOf(stroke), cache.stackedInk(f.page).lowest.map { it.id })
    }
}
