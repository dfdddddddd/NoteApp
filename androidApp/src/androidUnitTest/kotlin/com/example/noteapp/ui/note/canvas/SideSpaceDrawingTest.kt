package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.graphics.toPixelMap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PageDescriptor
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PenKind
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.setPageSize
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.text.NoteTextController
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SideSpaceDrawingTest {

    private val wide = pdfPageSize(600f, 800f).copy(spaceLeftPoints = 200f, spaceRightPoints = 200f)

    private fun fixture() = CanvasInputFixture(pageCount = 1, withText = true).apply { note.document.setPageSize(pageIds[0], wide) }

    private fun CanvasInputFixture.placed() =
        CanvasLayout.of(CanvasMode.PAGED, listOf(PageDescriptor(pageIds[0], wide, BackgroundSpec.BLANK)))

    @Test
    fun aThumbnailShowsWhatIsWrittenBesideThePage() {
        val f = fixture()
        f.committer.commitStroke(
            f.pageIds[0], StrokePoints(floatArrayOf(-180f, -20f), floatArrayOf(400f, 400f)),
            BrushSpec(PenKind.BALLPOINT, ArgbColor(0xFF000000.toInt()), sizePoints = 30f),
        )
        val page = f.placed().pages.single()
        val drawn = PageThumbnailRenderer({ f.note.state }, f.cache, { f.textController })
            .thumbnail(page, 200, page.background.resolveColors(darkTheme = false))!!.bitmap
        assertEquals(160, drawn.height)
        val pixels = drawn.toPixelMap()
        assertTrue(pixels[20, 80].red < 0.3f, "the writing at the side is missing")
        assertTrue(pixels[100, 80].red > 0.9f)
    }

    /** The ruling is measured from the page's zero, however far the paper reaches past it. */
    @Test
    fun theFrameOnTheScreenStartsAtThePagesZero() {
        val f = fixture()
        val frame = f.placed().pages.single().frameIn(Viewport(scale = 2f, offsetXPx = 30f), 1_000f, 1_000f)
        assertEquals(listOf(30f, -370f, 1_630f, 1_200f), listOf(frame.originXPx, frame.leftPx, frame.rightPx, frame.sheetWidthPx))

        // The paper of an endless canvas grows with the ink. Its grid does not slide under what is written.
        fun grid(ink: RectPt) = CanvasLayout.of(CanvasMode.INFINITE_CANVAS, listOf(PageDescriptor(f.pageIds[0], wide, BackgroundSpec.BLANK)), contentBounds = ink)
            .pages.single().frameIn(Viewport(scale = 1f), 1_000f, 1_000f)
        val small = grid(RectPt(0f, 0f, 10f, 10f))
        val large = grid(RectPt(-333f, -77f, 10f, 10f))
        assertEquals(small.originXPx to small.originYPx, large.originXPx to large.originYPx)
        assertTrue(large.leftPx < small.leftPx && large.topPx < small.topPx)
    }

    @Test
    fun typedTextKeepsToTheSheet() {
        val f = fixture()
        val controller: NoteTextController = f.textController!!
        fun left() = controller.also { it.sync(f.placed()) }.frames.framesOn(f.pageIds[0]).first().outer
        controller.enterBody(f.pageIds[0], 100f, 100f, f.placed())
        assertEquals(com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS, left().left)
        assertEquals(600f - com.example.noteapp.ui.note.text.TextFrameCache.BODY_MARGIN_POINTS, left().right)
    }
}
