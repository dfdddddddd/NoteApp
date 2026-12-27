package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.text.RichParagraph
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import okio.use

class PageFingerprintTest {
    private val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(13))

    private fun <T> withTwoPages(block: (NoteStore.OpenNote, com.example.noteapp.core.common.ObjectId, com.example.noteapp.core.common.ObjectId) -> T): T =
        store.create(NoteId("note000000000001"), ACTOR_A, "n").use { note ->
            val second = note.document.addPage()
            block(note, note.state.pages().first(), second)
        }

    private fun NoteStore.OpenNote.stroke(page: com.example.noteapp.core.common.ObjectId) =
        document.addStroke(page, writeStrokeData(StrokePoints(floatArrayOf(1f, 9f), floatArrayOf(1f, 9f), startTimeMillis = 1)), BrushSpec.DEFAULT_BALLPOINT, RectPt.EMPTY)

    @Test
    fun nothingChangedMeansTheSameNumber() {
        withTwoPages { note, first, _ ->
            assertEquals(note.state.pageFingerprint(first), note.state.pageFingerprint(first))
        }
    }

    @Test
    fun aStrokeChangesItsPageAndNoOther() {
        withTwoPages { note, first, second ->
            val firstBefore = note.state.pageFingerprint(first)
            val secondBefore = note.state.pageFingerprint(second)

            note.stroke(first)

            assertNotEquals(firstBefore, note.state.pageFingerprint(first))
            assertEquals(secondBefore, note.state.pageFingerprint(second), "a stroke on page 1 touched page 2's thumbnail")
        }
    }

    @Test
    fun typingInABoxChangesItsPage() {
        withTwoPages { note, first, _ ->
            val box = note.document.addTextBox(first, RectPt(0f, 0f, 100f, 40f))
            val before = note.state.pageFingerprint(first)

            note.document.setParagraph(note.state.paragraphIdsOf(box).single(), RichParagraph.of("hello"))

            assertNotEquals(before, note.state.pageFingerprint(first), "the words are two levels down and still count")
        }
    }

    @Test
    fun anUndoChangesItBack() {
        withTwoPages { note, first, _ ->
            note.stroke(first)
            val drawn = note.state.pageFingerprint(first)

            note.document.undo()

            assertNotEquals(drawn, note.state.pageFingerprint(first))
        }
    }

    @Test
    fun theNotesDefaultPaperCountsForAPageWithoutItsOwn() {
        withTwoPages { note, first, _ ->
            val before = note.state.pageFingerprint(first)
            note.document.setDefaultBackground(BackgroundSpec.GRID_5MM)
            assertNotEquals(before, note.state.pageFingerprint(first))
        }
    }

    @Test
    fun aPictureOrItsMoveChangesItsPage() {
        withTwoPages { note, first, _ ->
            val image = note.document.addImage(first, note.writeAsset(byteArrayOf(1), "png"), RectPt(0f, 0f, 10f, 10f))
            val placed = note.state.pageFingerprint(first)
            note.document.setObjectTransform(image, Transform(20f, 20f, 10f, 10f))
            assertNotEquals(placed, note.state.pageFingerprint(first))
        }
    }
}
