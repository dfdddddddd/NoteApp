package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.TextAnchoring.ParagraphTop
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.text.RichParagraph
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class TextAnchoringTest {
    private val a = ObjectId("paraAAAAAAAAAAAA")
    private val b = ObjectId("paraBBBBBBBBBBBB")
    private val c = ObjectId("paraCCCCCCCCCCCC")
    private val tops = listOf(ParagraphTop(a, 50f), ParagraphTop(b, 120f), ParagraphTop(c, 300f))

    @Test
    fun aPictureBelongsToTheParagraphItSitsBesideOrBelow() {
        assertEquals(b, TextAnchoring.paragraphFor(150f, tops)!!.paragraph)
        assertEquals(b, TextAnchoring.paragraphFor(120f, tops)!!.paragraph, "level with a paragraph is that paragraph")
        assertEquals(c, TextAnchoring.paragraphFor(900f, tops)!!.paragraph)
    }

    @Test
    fun aPictureAboveAllTheTextBelongsToTheFirstParagraph() {
        assertEquals(a, TextAnchoring.paragraphFor(10f, tops)!!.paragraph)
    }

    @Test
    fun withNoTextThereIsNothingToAnchorTo() {
        assertNull(TextAnchoring.paragraphFor(10f, emptyList()))
    }

    @Test
    fun theOrderTheParagraphsAreGivenInDoesNotMatter() {
        assertEquals(b, TextAnchoring.paragraphFor(150f, tops.reversed())!!.paragraph)
    }

    /** The point of it: the paragraph moves down, the picture moves down with it. */
    @Test
    fun anAnchoredPictureFollowsItsParagraph() {
        val stored = Transform(40f, 160f, 100f, 80f)
        val anchor = TextAnchor(b, dy = 40f)

        assertEquals(160f, TextAnchoring.resolve(stored, anchor, tops).y)
        val pushedDown = listOf(ParagraphTop(a, 50f), ParagraphTop(b, 200f))
        assertEquals(240f, TextAnchoring.resolve(stored, anchor, pushedDown).y)
        assertEquals(40f, TextAnchoring.resolve(stored, anchor, pushedDown).x, "only the height follows the text")
    }

    @Test
    fun aPictureWhoseParagraphIsNotOnThePageStaysWhereItWasLastPut() {
        val stored = Transform(40f, 160f, 100f, 80f)
        assertEquals(stored, TextAnchoring.resolve(stored, TextAnchor(ObjectId("goneXXXXXXXXXXXX"), 40f), tops))
        assertEquals(stored, TextAnchoring.resolve(stored, null, tops))
    }

    // ------------------------------------------------------------------ in a document

    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(6))

    private fun <T> withPicture(block: (NoteStore.OpenNote, ObjectId, ObjectId) -> T): T =
        store.create(NoteId("note000000000001"), ACTOR_A, "n").use { note ->
            val page = note.state.pages().single()
            val body = note.document.addTextBlock(page)
            val paragraph = note.state.paragraphIdsOf(body).single()
            note.document.setParagraph(paragraph, RichParagraph.of("Some text"))
            val image = note.document.addImage(page, note.writeAsset(byteArrayOf(1, 2), "png"), RectPt(40f, 100f, 140f, 180f))
            block(note, image, paragraph)
        }

    @Test
    fun anchoringKeepsThePictureWhereItIsAndRecordsTheOffset() {
        withPicture { note, image, paragraph ->
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, paragraphTop = 70f)

            assertEquals(TextAnchor(paragraph, 30f), note.state.textAnchorOf(image))
            assertTrue(note.state.isAnchoredToText(image))
            assertEquals(100f, note.state.transformOfObject(image).y)
        }
    }

    @Test
    fun freeingRemovesTheLockAndLeavesItWhereItWasDrawn() {
        withPicture { note, image, paragraph ->
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, 70f)

            note.document.freeFromText(image, Transform(40f, 260f, 100f, 80f))

            assertNull(note.state.textAnchorOf(image))
            assertFalse(note.state.isAnchoredToText(image))
            assertEquals(260f, note.state.transformOfObject(image).y, "it should stay where the text had carried it")
        }
    }

    @Test
    fun anchoringAndFreeingAreEachOneUndo() {
        withPicture { note, image, paragraph ->
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, 70f)
            note.document.undo()
            assertFalse(note.state.isAnchoredToText(image))
        }
    }

    @Test
    fun aDeletedParagraphLeavesNoAnchorToFollow() {
        withPicture { note, image, paragraph ->
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, 70f)
            note.document.edit("delete paragraph") { delete(paragraph) }

            assertNull(note.state.textAnchorOf(image), "an anchor to a deleted paragraph should not be followed")
            assertTrue(note.state.isAnchoredToText(image), "but the picture is still meant to be locked")
        }
    }

    @Test
    fun movingALockedPictureRepinsItAndStaysLocked() {
        withPicture { note, image, paragraph ->
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, 70f)

            note.document.moveAnchoredToText(image, Transform(60f, 400f, 100f, 80f), paragraph, 70f, "drag")

            assertEquals(TextAnchor(paragraph, 330f), note.state.textAnchorOf(image))
            assertEquals(60f, note.state.transformOfObject(image).x)
        }
    }

    @Test
    fun aLockedObjectCannotBeAnchoredToTextOrFreed() {
        withPicture { note, image, paragraph ->
            note.document.setObjectLocked(image, true)
            note.document.anchorToText(image, Transform(40f, 100f, 100f, 80f), paragraph, 70f)
            assertFalse(note.state.isAnchoredToText(image))
        }
    }
}
