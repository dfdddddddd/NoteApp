package com.example.noteapp.ui.note.image

import android.graphics.Bitmap
import android.graphics.Color
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.isAnchoredToText
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A picture locked to the page's text moves with its paragraph; a free one does not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnchorToTextTest {

    private class Setup(val f: CanvasInputFixture, val picture: ObjectId, val first: ObjectId, val second: ObjectId)

    private fun png(): ByteArray {
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    /** Two short paragraphs of page text, and a picture beside the second. */
    private fun setUp(withText: Boolean = true): Setup {
        val f = CanvasInputFixture(pageCount = 1, withText = true)
        val page = f.pageIds.first()
        var first = ObjectId("noneXXXXXXXXXXXX")
        var second = first
        if (withText) {
            val body = f.note.document.addTextBlock(page)
            first = f.note.state.paragraphIdsOf(body).single()
            f.note.document.setParagraph(first, RichParagraph.of("First."))
            second = f.note.document.addParagraph(body, RichParagraph.of("Second."))
        }
        f.syncText()
        val secondTop = f.textController!!.paragraphTopsOn(page).lastOrNull()?.top ?: 100f
        val picture = f.note.document.addImage(page, f.note.writeAsset(png(), "png"), RectPt(300f, secondTop + 10f, 400f, secondTop + 90f))
        f.syncText()
        return Setup(f, picture, first, second)
    }

    private fun Setup.drawnY(): Float =
        f.textController!!.images.imagesOn(f.pageIds.first()).single { it.id == picture }.transform.y

    private fun Setup.lengthenTheFirstParagraph() {
        f.note.document.setParagraph(first, RichParagraph.of("A much longer first paragraph. ".repeat(40)))
        f.textController!!.frames.invalidate()
        f.syncText()
    }

    @Test
    fun aLockedPictureMovesDownWhenTheTextAboveItGrows() {
        val s = setUp()
        assertTrue(s.f.textController!!.setAnchoredToText(s.picture, true))
        val before = s.drawnY()
        val paragraphBefore = s.f.textController!!.paragraphTopsOn(s.f.pageIds.first()).last().top

        s.lengthenTheFirstParagraph()

        val moved = s.f.textController!!.paragraphTopsOn(s.f.pageIds.first()).last().top - paragraphBefore
        assertTrue(moved > 50f, "the test did not push the paragraph down (moved $moved)")
        assertEquals(before + moved, s.drawnY(), 0.5f, "the picture did not follow its paragraph")
    }

    /** Following the text must not write to the document on every keystroke above the picture. */
    @Test
    fun followingTheTextDoesNotRewriteThePicture() {
        val s = setUp()
        s.f.textController!!.setAnchoredToText(s.picture, true)
        val stored = s.f.note.state.transformOfObject(s.picture)

        s.lengthenTheFirstParagraph()

        assertEquals(stored, s.f.note.state.transformOfObject(s.picture))
    }

    @Test
    fun aFreePictureStaysPutWhenTheTextAboveItGrows() {
        val s = setUp()
        val before = s.drawnY()

        s.lengthenTheFirstParagraph()

        assertEquals(before, s.drawnY())
    }

    @Test
    fun freeingAPictureLeavesItWhereTheTextHadCarriedIt() {
        val s = setUp()
        s.f.textController!!.setAnchoredToText(s.picture, true)
        s.lengthenTheFirstParagraph()
        val carried = s.drawnY()

        assertTrue(s.f.textController!!.setAnchoredToText(s.picture, false))

        assertFalse(s.f.note.state.isAnchoredToText(s.picture))
        assertEquals(carried, s.drawnY(), 0.5f, "freeing should not make it jump")
        assertEquals(carried, s.f.note.state.transformOfObject(s.picture).y, 0.5f)
    }

    @Test
    fun aPageWithNoTextHasNothingToAnchorTo() {
        val s = setUp(withText = false)

        assertFalse(s.f.textController!!.setAnchoredToText(s.picture, true))
        assertFalse(s.f.textController!!.describe(s.picture, s.f.layout)!!.canAnchorToText)
    }

    @Test
    fun theHandlesAreWhereThePictureIsDrawnNotWhereItWasStored() {
        val s = setUp()
        s.f.textController!!.setAnchoredToText(s.picture, true)
        s.lengthenTheFirstParagraph()

        val info = s.f.textController!!.describe(s.picture, s.f.layout)!!

        assertTrue(info.anchoredToText)
        assertEquals(s.drawnY(), info.outer.top, 0.5f)
    }

    @Test
    fun draggingALockedPictureKeepsItLocked() {
        val s = setUp()
        s.f.textController!!.setAnchoredToText(s.picture, true)
        val now = s.f.textController!!.placementOf(s.picture)

        s.f.textController!!.moveObject(s.picture, now.copy(y = now.y + 40f, x = now.x - 20f), s.f.layout, "drag")

        assertTrue(s.f.note.state.isAnchoredToText(s.picture))
        assertEquals(now.y + 40f, s.drawnY(), 0.5f)
        assertEquals(now.x - 20f, s.f.note.state.transformOfObject(s.picture).x)
    }

    @Test
    fun aPictureAnchoredToTextIsTappedWhereItIsDrawn() {
        val s = setUp()
        s.f.textController!!.setAnchoredToText(s.picture, true)
        s.lengthenTheFirstParagraph()
        val y = s.drawnY() + 20f

        assertEquals(s.picture, s.f.textController!!.objectAtPoint(s.f.pageIds.first(), 320f, y))
    }
}
