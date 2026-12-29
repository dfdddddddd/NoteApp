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
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StickyColors
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addStickyNote
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.export.ExportLayers
import com.example.noteapp.export.PageSheetRenderer
import com.example.noteapp.ui.note.canvas.CanvasInputFixture
import com.example.noteapp.ui.note.canvas.LowLatencyCanvasRenderer
import com.example.noteapp.ui.note.canvas.PageThumbnailRenderer
import com.example.noteapp.ui.note.canvas.drawCanvas
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** A drawing sent to the back is behind a picture and a note wherever a page is drawn, and not only in the order of the ink. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkBehindTest {
    private val red = android.graphics.Color.rgb(220, 20, 20)
    private val black = android.graphics.Color.BLACK
    private val sticky = StickyColors.BLUE.packed

    private val f = CanvasInputFixture(pageCount = 1, withText = true)
    private val page = f.pageIds.first()

    /** Across the picture, the bare paper and the note, thick enough to be sure of a pixel in the middle. */
    private val line: ObjectId = assertNotNull(
        f.committer.commitStroke(
            page,
            StrokePoints(FloatArray(41) { 60f + it * 10f }, FloatArray(41) { 100f }, FloatArray(41) { 0.5f }, timeOffsetsMillis = IntArray(41) { it * 8 }, startTimeMillis = 1),
            BrushSpec(PenKind.BALLPOINT, ArgbColor(black), sizePoints = 20f, smoothing = 0f),
        ),
    )

    private fun onScreen(): Bitmap {
        val image = ImageBitmap(600, 400)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(600f, 400f)) {
            drawCanvas(
                layout = f.layout, viewport = f.viewport, controller = f.controller, selection = f.selection, activePageId = null,
                colorsOf = { it.background.resolveColors(darkTheme = false) }, canvasBackground = Color.Gray, simplifyDistantInk = false,
                text = f.textBinding!!.layerState(false, ArgbColor.BLACK),
            )
        }
        return image.asAndroidBitmap()
    }

    private fun onTheFastSurface(): Bitmap {
        val bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val renderer = LowLatencyCanvasRenderer(f.controller, f.selection).apply { activePageOf = { null }; viewportOf = { f.viewport } }
        renderer.update(
            layout = f.layout, ruler = f.ruler, accentColor = Color.Blue, backgroundColor = Color.Gray, simplifyDistantInk = false,
            colorsOf = { it.background.resolveColors(darkTheme = false) }, text = f.textBinding!!.layerState(false, ArgbColor.BLACK),
        )
        renderer.drawPage(android.graphics.Canvas(bitmap), 600, 400)
        return bitmap
    }

    private fun exported(): Bitmap = PageSheetRenderer({ f.note.state }, f.cache, { f.textController })
        .bitmap(f.layout, ExportSheet(page, 0, 0, 1, RectPt(0f, 0f, 600f, 400f)), 600, 400, ExportLayers.EVERYTHING)

    private fun small(): Bitmap {
        val placed = f.layout.pages.first()
        return PageThumbnailRenderer({ f.note.state }, f.cache) { f.textController }
            .thumbnail(placed, 595, placed.background.resolveColors(darkTheme = false))!!.bitmap.asAndroidBitmap()
    }

    /** What is seen on the picture, on the paper and on the note, where the line crosses each. */
    private fun assertSeen(onPicture: Int, onPaper: Int, onNote: Int, what: String) {
        f.syncText()
        val offsetX = f.viewport.toScreenX(f.layout.pages.first().rect.left).toInt()
        val offsetY = f.viewport.toScreenY(f.layout.pages.first().rect.top).toInt()
        onScreen() // the picture decodes on the first draw
        for ((name, draw) in listOf<Pair<String, () -> Bitmap>>("canvas" to ::onScreen, "fast canvas" to ::onTheFastSurface, "export" to ::exported, "thumbnail" to ::small)) {
            val moved = name.endsWith("canvas")
            val bitmap = draw()
            fun at(x: Int) = bitmap.getPixel(x + if (moved) offsetX else 0, 100 + if (moved) offsetY else 0)
            assertEquals(listOf(onPicture, onPaper, onNote).map(Integer::toHexString), listOf(at(100), at(250), at(400)).map(Integer::toHexString), "$name, $what")
        }
    }

    @Test
    fun aDrawingSentToTheBackIsBehindPicturesAndNotes() {
        val png = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(red) }
            .let { b -> ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
        f.note.document.addImage(page, f.note.writeAsset(png, "png"), RectPt(50f, 50f, 200f, 200f))
        f.note.document.addStickyNote(page, 330f, 50f, StickyColors.BLUE)
        assertSeen(black, black, black, "as it was drawn")

        f.selection.selectStrokes(page, listOf(line))
        f.selection.sendToBack()
        assertSeen(red, black, sticky, "sent to the back")

        f.selection.bringToFront()
        assertSeen(black, black, black, "brought to the front")
    }

    @Test
    fun withNothingElseOnThePageItIsStillDrawn() {
        f.selection.selectStrokes(page, listOf(line))
        f.selection.sendToBack()
        assertSeen(black, black, black, "alone")
    }
}
