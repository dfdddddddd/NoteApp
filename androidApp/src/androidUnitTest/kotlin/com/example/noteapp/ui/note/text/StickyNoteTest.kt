package com.example.noteapp.ui.note.text

import com.example.noteapp.core.doc.PaperColors
import android.graphics.Bitmap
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
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.STICKY_SIZE_POINTS
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.setObjectLocked
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.doc.stickyColorOf
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Sticky notes through the real controller, layout and drawing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StickyNoteTest {

    private fun fixture() = CanvasInputFixture(withText = true)

    private fun CanvasInputFixture.sticky(x: Float = 100f, y: Float = 100f): ObjectId {
        val id = textController!!.run {
            addStickyAt(pageIds.first(), x, y, layout)
            selectedOrEditedId()
        }
        return id
    }

    private fun NoteTextController.selectedOrEditedId(): ObjectId =
        activeFrameId ?: error("no sticky note is being edited")

    // ------------------------------------------------------------------ inserting

    @Test
    fun anInsertedStickyNoteIsAFilledBoxAndTheCaretIsInIt() {
        val f = fixture()
        val id = f.sticky()

        assertTrue(f.textController!!.isEditing, "typing should start at once")
        assertEquals(StickyColors.YELLOW, f.note.state.stickyColorOf(id))
        val frame = f.textController!!.frames.framesOn(f.pageIds.first()).single { it.id == id }
        assertEquals(StickyColors.YELLOW, frame.spec.fill)
        assertEquals(100f, frame.outer.left)
        assertTrue(frame.outer.width >= STICKY_SIZE_POINTS - 0.01f)
    }

    @Test
    fun theDescriptionOfAStickyNoteCarriesItsColourAndAPlainBoxDoesNot() {
        val f = fixture()
        val sticky = f.sticky()
        f.textController!!.exit()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(300f, 300f, 400f, 340f))
        f.syncText()

        assertEquals(StickyColors.YELLOW, f.textController!!.describe(sticky, f.layout)!!.stickyColor)
        assertNull(f.textController!!.describe(box, f.layout)!!.stickyColor)
    }

    @Test
    fun recolouringThroughTheControllerRepaintsAndRelaysOut() {
        val f = fixture()
        val id = f.sticky()
        val before = f.textChanges

        f.textController!!.setStickyColor(id, StickyColors.GREEN, f.layout)

        assertEquals(StickyColors.GREEN, f.note.state.stickyColorOf(id))
        assertTrue(f.textChanges > before, "the canvas was not told to repaint")
        val frame = f.textController!!.frames.framesOn(f.pageIds.first()).single { it.id == id }
        assertEquals(StickyColors.GREEN, frame.spec.fill, "the cached layout still has the old colour")
    }

    @Test
    fun aLockedStickyNoteCannotBeRecolouredThroughTheController() {
        val f = fixture()
        val id = f.sticky()
        f.textController!!.exit()
        f.note.document.setObjectLocked(id, true)

        f.textController!!.setStickyColor(id, StickyColors.PINK, f.layout)

        assertEquals(StickyColors.YELLOW, f.note.state.stickyColorOf(id))
    }

    // ------------------------------------------------------------------ readability

    private fun CanvasInputFixture.typeInto(box: ObjectId, text: String) {
        val paragraph = note.state.paragraphIdsOf(box).single()
        note.document.setParagraph(paragraph, RichParagraph.of(text))
        textController!!.frames.invalidate()
        syncText()
    }

    private fun firstInkColour(f: CanvasInputFixture, id: ObjectId): ArgbColor =
        f.textController!!.frames.framesOn(f.pageIds.first()).single { it.id == id }
            .layout.lines.first().segments.first().style.color

    /** Pale text on a yellow square is unreadable; a filled box must not take the theme's ink. */
    @Test
    fun aStickyNoteKeepsDarkInkInADarkTheme() {
        val f = fixture()
        val sticky = f.sticky()
        f.textController!!.exit()
        val plain = f.note.document.addTextBox(f.pageIds.first(), RectPt(300f, 300f, 460f, 340f))
        f.textController!!.setDarkPaper(true) // as a dark theme does
        f.typeInto(sticky, "Milk")
        f.typeInto(plain, "Milk")

        assertEquals(ArgbColor.BLACK, firstInkColour(f, sticky), "the note's text follows the theme")
        assertEquals(PaperColors.TEXT_ON_DARK, firstInkColour(f, plain), "the plain box should follow the theme")
    }

    // ------------------------------------------------------------------ drawing

    private fun render(f: CanvasInputFixture): Bitmap {
        val page = f.layout.pages.first()
        val image = ImageBitmap(600, 600)
        CanvasDrawScope().draw(
            Density(1f), LayoutDirection.Ltr, Canvas(image), Size(600f, 600f),
        ) {
            drawRect(Color.White)
            drawTextLayer(
                page = page,
                pageViewport = Viewport(scale = 1f),
                visiblePage = RectPt(0f, 0f, 600f, 600f),
                cache = f.textController!!.frames,
                metrics = f.textController!!.metrics,
                activeFrame = null,
                selection = null,
                composing = null,
                caretVisible = false,
                selectionColor = ArgbColor.BLACK,
                boxOutlineColor = ArgbColor.BLACK,
            )
        }
        return image.asAndroidBitmap()
    }

    @Test
    fun aStickyNoteIsDrawnInItsColourWithAShadowBeneathIt() {
        val f = fixture()
        f.sticky(x = 100f, y = 100f)
        f.textController!!.exit()
        f.syncText()

        val out = render(f)
        val right = 100 + STICKY_SIZE_POINTS.toInt()
        val bottom = 100 + STICKY_SIZE_POINTS.toInt()

        assertEquals(StickyColors.YELLOW.packed, out.getPixel(right - 20, bottom - 20), "the fill")
        val shadow = out.getPixel(right + 1, bottom)
        assertNotEquals(android.graphics.Color.WHITE, shadow, "no shadow beside the note")
        assertNotEquals(StickyColors.YELLOW.packed, shadow)
        assertEquals(android.graphics.Color.WHITE, out.getPixel(right + 12, bottom + 12), "shadow too wide")
        assertEquals(android.graphics.Color.WHITE, out.getPixel(90, 90), "paint outside the note")
    }

    @Test
    fun anEmptyStickyNoteIsStillASquare() {
        val f = fixture()
        f.sticky(x = 50f, y = 50f)
        f.textController!!.exit()
        f.syncText()

        val out = render(f)

        assertEquals(StickyColors.YELLOW.packed, out.getPixel(80, 80))
    }

    @Test
    fun aPlainTextBoxIsNotFilled() {
        val f = fixture()
        f.note.document.addTextBox(f.pageIds.first(), RectPt(100f, 100f, 260f, 200f))
        f.syncText()

        val out = render(f)

        assertEquals(android.graphics.Color.WHITE, out.getPixel(180, 150))
        assertNotNull(out)
    }
}
