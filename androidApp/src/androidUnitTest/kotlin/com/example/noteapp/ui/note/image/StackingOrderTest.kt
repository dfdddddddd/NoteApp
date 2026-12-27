package com.example.noteapp.ui.note.image

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.bringForward
import com.example.noteapp.core.doc.sendBackward
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.text.drawTextLayer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals

/**
 * A picture and a sticky note overlapping: whichever is higher in the stack is the one seen where
 * they overlap. Through the real controller and the canvas's own text-layer drawing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StackingOrderTest {
    private val red = android.graphics.Color.rgb(220, 20, 20)

    private fun redPng(): ByteArray {
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(red) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun render(f: CanvasInputFixture): Bitmap {
        f.syncText()
        val controller = f.textController!!
        val page = f.layout.pages.first()
        val image = ImageBitmap(400, 400)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(400f, 400f)) {
            drawRect(Color.White)
            drawTextLayer(
                page = page, pageViewport = Viewport(scale = 1f), visiblePage = RectPt(0f, 0f, 400f, 400f),
                cache = controller.frames, metrics = controller.metrics, activeFrame = null,
                selection = null, composing = null, caretVisible = false,
                selectionColor = ArgbColor.BLACK, boxOutlineColor = ArgbColor.BLACK,
                images = controller.images, floatingOrder = controller.floatingOrder(page.id),
            )
        }
        return image.asAndroidBitmap()
    }

    private fun setUp(): Triple<CanvasInputFixture, com.example.noteapp.core.common.ObjectId, com.example.noteapp.core.common.ObjectId> {
        val f = CanvasInputFixture(pageCount = 1, withText = true)
        val page = f.pageIds.first()
        val picture = f.note.document.addImage(page, f.note.writeAsset(redPng(), "png"), RectPt(50f, 50f, 250f, 250f))
        val sticky = f.note.document.addStickyNote(page, 150f, 150f, StickyColors.BLUE)
        return Triple(f, picture, sticky)
    }

    @Test
    fun theLaterObjectIsOnTopToBeginWith() {
        val (f, _, _) = setUp()
        render(f) // the picture decodes on the first draw
        assertEquals(StickyColors.BLUE.packed, render(f).getPixel(200, 200), "the sticky note should cover the picture")
    }

    @Test
    fun bringingThePictureForwardPutsItInFrontOfTheNote() {
        val (f, picture, _) = setUp()
        f.note.document.bringForward(picture)
        render(f)

        assertEquals(red, render(f).getPixel(200, 200), "the picture should now cover the note")
        assertEquals(StickyColors.BLUE.packed, render(f).getPixel(290, 290), "the rest of the note is still drawn")
    }

    @Test
    fun sendingTheNoteBackwardDoesTheSame() {
        val (f, _, sticky) = setUp()
        f.note.document.sendBackward(sticky)
        render(f)

        assertEquals(red, render(f).getPixel(200, 200))
    }
}
