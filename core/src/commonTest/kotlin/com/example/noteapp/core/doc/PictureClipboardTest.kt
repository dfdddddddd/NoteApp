package com.example.noteapp.core.doc

import com.example.noteapp.core.ACTOR_A
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.TEST_LIBRARY_ROOT
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import okio.use

class PictureClipboardTest {
    private val page = RectPt(0f, 0f, 595f, 842f)

    @Test
    fun aPasteLandsOffsetFromTheOriginalKeepingItsSizeAndTurn() {
        val original = Transform(100f, 100f, 200f, 120f, rotationDegrees = 15f)

        val placed = PictureClipboard.placementFor(original, page)

        assertEquals(Transform(116f, 116f, 200f, 120f, rotationDegrees = 15f), placed)
    }

    @Test
    fun aPasteThatWouldLeaveThePageGoesToTheMarginInstead() {
        val nearTheEdge = Transform(380f, 100f, 200f, 120f)

        val placed = PictureClipboard.placementFor(nearTheEdge, page)

        assertEquals(36f to 36f, placed.x to placed.y)
        assertEquals(200f to 120f, placed.width to placed.height)
    }

    @Test
    fun aPictureLargerThanTheNewPageIsShrunkToFitKeepingItsShape() {
        val huge = Transform(0f, 0f, 2000f, 1000f)

        val placed = PictureClipboard.placementFor(huge, page)

        assertTrue(placed.width <= 595f - 72f + 0.01f)
        assertEquals(2f, placed.width / placed.height, 0.01f)
    }

    @Test
    fun onAnUnboundedCanvasTheOffsetIsAllThereIs() {
        val placed = PictureClipboard.placementFor(Transform(5000f, -300f, 200f, 100f), within = null)
        assertEquals(5016f to -284f, placed.x to placed.y)
    }

    @Test
    fun theClipboardHoldsOneEntryAndCanBeEmptied() {
        val clipboard = PictureClipboard()
        assertFalse(clipboard.hasPicture)
        clipboard.copy(PictureClipboard.Entry(byteArrayOf(1), "png", Transform(0f, 0f, 10f, 10f)))
        clipboard.copy(PictureClipboard.Entry(byteArrayOf(2), "jpg", Transform(0f, 0f, 20f, 20f)))
        assertEquals("jpg", clipboard.entry!!.extension)
        clipboard.clear()
        assertNull(clipboard.entry)
    }

    @Test
    fun pastingIntoAnotherNoteStoresItsOwnCopyOfTheFile() {
        val store = NoteStore(newFakeFileSystem(), TEST_LIBRARY_ROOT, FakeClock(), random = Random(3))
        val bytes = byteArrayOf(9, 8, 7, 6)
        val clipboard = PictureClipboard()
        store.create(NoteId("note000000000001"), ACTOR_A, "a").use { source ->
            val image = source.document.addImage(source.state.pages().single(), source.writeAsset(bytes, "png"), RectPt(10f, 10f, 110f, 60f))
            val content = source.state.imageContent(image)!!
            clipboard.copy(PictureClipboard.Entry(source.readAsset(content.asset), "png", content.transform))
        }
        store.create(NoteId("note000000000002"), ACTOR_A, "b").use { target ->
            val entry = clipboard.entry!!
            val asset = target.writeAsset(entry.bytes, entry.extension)
            val page = target.state.pages().single()
            val pasted = target.document.pastePicture(page, asset, PictureClipboard.placementFor(entry.transform, null))

            assertTrue(target.assetExists(asset), "the second note has no file of its own")
            assertEquals(Transform(26f, 26f, 100f, 50f), target.state.imageContent(pasted)!!.transform)
            target.document.undo()
            assertTrue(target.state.imagesOn(page).isEmpty(), "a paste should be one undo step")
        }
    }
}
