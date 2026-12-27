package com.example.noteapp.ui.note.audio

import android.graphics.Bitmap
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
import com.example.noteapp.core.doc.AudioColors
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.addParagraph
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addTextBlock
import com.example.noteapp.core.doc.audioTrackOf
import com.example.noteapp.core.doc.beginAudioTrack
import com.example.noteapp.core.doc.finishAudioTrack
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.placeAudioTrack
import com.example.noteapp.core.doc.sendBackward
import com.example.noteapp.core.doc.setAudioColor
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.text.RichParagraph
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
import kotlin.test.assertTrue

/** A recording on a page is an object like a picture: drawn, picked, moved, locked, stacked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecordingOnPageTest {
    private val f = CanvasInputFixture(pageCount = 1, withText = true)
    private val page = f.pageIds.first()
    private val controller get() = f.textController!!

    private fun recording(at: Transform = Transform(100f, 100f, 168f, 40f)): ObjectId {
        val track = f.note.document.beginAudioTrack(1)
        f.note.document.finishAudioTrack(track, f.note.writeAsset("OggS".encodeToByteArray(), "ogg"), 65_000)
        f.note.document.placeAudioTrack(track, page, at)
        f.syncText()
        return track
    }

    private fun placed(track: ObjectId) = f.note.state.audioTrackOf(track)!!.placement!!.transform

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
                recordings = controller.recordings,
            )
        }
        return image.asAndroidBitmap()
    }

    // Between the button and the line, near the top edge: nothing but the recording's own colour.
    private val plain = 150 to 107

    @Test
    fun itIsDrawnOnThePageInItsColour() {
        val track = recording()
        assertEquals(AudioColors.DEFAULT.packed, render().getPixel(plain.first, plain.second))
        assertEquals(android.graphics.Color.WHITE, render().getPixel(300, 120), "nothing beyond its edge")
        f.note.document.setAudioColor(track, AudioColors.ALL[2])
        assertEquals(AudioColors.ALL[2].packed, render().getPixel(plain.first, plain.second))
    }

    @Test
    fun itIsDrawnInItsPlaceInTheStack() {
        val track = recording()
        val sticky = f.note.document.addStickyNote(page, 90f, 90f, StickyColors.BLUE)
        assertEquals(StickyColors.BLUE.packed, render().getPixel(plain.first, plain.second), "the note is in front")
        f.note.document.sendBackward(sticky)
        assertEquals(AudioColors.DEFAULT.packed, render().getPixel(plain.first, plain.second))
        assertEquals(listOf(sticky, track), controller.floatingOrder(page))
    }

    @Test
    fun aRecordingUnderANoteHasNoButtonToPress() {
        val track = recording()
        assertEquals(listOf(track), controller.playableRecordingsOn(page).map { it.id })
        val sticky = f.note.document.addStickyNote(page, 90f, 90f, StickyColors.BLUE)
        f.syncText()
        assertEquals(emptyList(), controller.playableRecordingsOn(page))
        f.note.document.sendBackward(sticky)
        f.syncText()
        assertEquals(listOf(track), controller.playableRecordingsOn(page).map { it.id })
    }

    @Test
    fun aFingerTapSelectsItAndItsMenuIsAPicturesMenuWithAColour() {
        val track = recording()
        val (x, y) = f.screenOf(220f, 110f)
        f.straightDrag(MotionEvent.TOOL_TYPE_FINGER, x, y, x, y)
        assertEquals(track, controller.selectedObjectId)
        val described = assertNotNull(controller.editedObject(f.layout))
        assertTrue(described.isImage && described.isRecording)
        assertEquals(AudioColors.DEFAULT, described.stickyColor)
        assertEquals(RectPt(100f, 100f, 268f, 140f), described.outer)
    }

    @Test
    fun itMovesAndResizesUntilItIsLocked() {
        val track = recording()
        assertTrue(controller.selectObject(track))
        controller.moveObject(track, Transform(20f, 30f, 336f, 80f), f.layout, "drag")
        assertEquals(Transform(20f, 30f, 336f, 80f), placed(track))
        f.note.document.setObjectLocked(track, true)
        controller.moveObject(track, Transform(0f, 0f, 10f, 10f), f.layout, "drag")
        assertEquals(Transform(20f, 30f, 336f, 80f), placed(track))
        assertFalse(controller.deleteObject(track), "a locked recording must not be deleted")
        assertNotNull(f.note.state.audioTrackOf(track))
        f.note.document.setObjectLocked(track, false)
        assertTrue(controller.deleteObject(track))
        assertEquals(null, f.note.state.audioTrackOf(track))
        assertEquals("Delete recording", f.note.document.undoManager.undoLabel)
    }

    @Test
    fun anchoredToTextItMovesWithItsParagraph() {
        val body = f.note.document.addTextBlock(page)
        val first = f.note.state.paragraphIdsOf(body).single()
        f.note.document.setParagraph(first, RichParagraph.of("First."))
        f.note.document.addParagraph(body, RichParagraph.of("Second."))
        f.syncText()
        val top = controller.paragraphTopsOn(page).last().top
        val track = recording(Transform(300f, top + 5f, 168f, 40f))
        assertTrue(controller.setAnchoredToText(track, true))
        val before = controller.recordingsOn(page).single().placement!!.y

        f.note.document.setParagraph(first, RichParagraph.of("First.\u000BA second line.\u000BAnd a third, ".repeat(12)))
        f.syncText()

        assertTrue(controller.recordingsOn(page).single().placement!!.y > before + 5f, "it stayed behind when its paragraph moved")
    }

    @Test
    fun whatIsDrawnFollowsTheDocument() {
        val track = recording()
        assertEquals(100f, controller.recordingsOn(page).single().placement!!.x)
        controller.moveObject(track, Transform(20f, 30f, 168f, 40f), f.layout, null)
        assertEquals(20f, controller.recordingsOn(page).single().placement!!.x)
        f.note.document.undo()
        assertEquals(100f, controller.recordingsOn(page).single().placement!!.x)
    }

    // ---- how it is drawn at any size ---------------------------------------------------------

    private fun face(width: Int, height: Int, playing: Boolean = false, position: Long = 0): Bitmap {
        val track = f.note.state.audioTrackOf(recording())!!
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        RecordingPainter().draw(android.graphics.Canvas(bitmap), RectPt(0f, 0f, width.toFloat(), height.toFloat()), track, playing, position)
        return bitmap
    }

    @Test
    fun playingAndPausedLookDifferent() {
        assertFalse(face(336, 80).sameAs(face(336, 80, playing = true)))
        assertFalse(face(336, 80, playing = true, position = 1).sameAs(face(336, 80, playing = true, position = 60_000)))
    }

    @Test
    fun itDrawsAtAnySizeAndShapeInsideItsBounds() {
        for ((w, h) in listOf(1 to 1, 6 to 40, 400 to 6, 40 to 40, 60 to 40)) {
            assertNotEquals(0, face(w, h, playing = true, position = 30_000).getPixel(w / 2, h / 2), "$w x $h drew nothing")
        }
    }
}
