package com.example.noteapp.ui.note.canvas

import android.graphics.Bitmap
import android.view.MotionEvent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addImage
import com.example.noteapp.core.doc.addTextBox
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.doc.setParagraph
import com.example.noteapp.core.text.RichParagraph
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Sidebar thumbnails show what is on each page, and are redrawn only when that page changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PageThumbnailTest {

    @get:Rule
    val compose = createComposeRule()

    private fun setUp(): Pair<CanvasInputFixture, PageThumbnailRenderer> {
        val f = CanvasInputFixture(pageCount = 2, withText = true)
        f.syncText()
        return f to PageThumbnailRenderer({ f.note.state }, f.cache, { f.textController })
    }

    private fun CanvasInputFixture.thumbnailOf(renderer: PageThumbnailRenderer, index: Int): Thumbnail {
        syncText()
        val page = layout.pages[index]
        return assertNotNull(renderer.thumbnail(page, 120, page.background.resolveColors(darkTheme = false)))
    }

    /** Pixels that are not the white paper. */
    private fun inked(bitmap: Bitmap): Int {
        var count = 0
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
            val p = bitmap.getPixel(x, y)
            if (android.graphics.Color.red(p) < 200) count += 1
        }
        return count
    }

    private fun CanvasInputFixture.drawStrokeOnFirstPage() {
        controller.stylusSeen = true
        val from = screenOf(100f, 100f)
        val to = screenOf(450f, 400f)
        straightDrag(MotionEvent.TOOL_TYPE_STYLUS, from.first, from.second, to.first, to.second)
    }

    @Test
    fun aThumbnailShowsTheInkOnItsPage() {
        val (f, renderer) = setUp()
        val blank = inked(f.thumbnailOf(renderer, 0).bitmap.asAndroidBitmap())

        f.drawStrokeOnFirstPage()

        assertEquals(1, f.strokeCountOn(f.pageIds.first()))
        assertTrue(inked(f.thumbnailOf(renderer, 0).bitmap.asAndroidBitmap()) > blank, "the stroke is not in the thumbnail")
    }

    @Test
    fun aThumbnailShowsTypedText() {
        val (f, renderer) = setUp()
        val box = f.note.document.addTextBox(f.pageIds.first(), RectPt(40f, 40f, 500f, 200f))
        val blank = inked(f.thumbnailOf(renderer, 0).bitmap.asAndroidBitmap())

        f.note.document.setParagraph(f.note.state.paragraphIdsOf(box).single(), RichParagraph.of("A heading of some length"))
        f.textController!!.frames.invalidate()

        assertTrue(inked(f.thumbnailOf(renderer, 0).bitmap.asAndroidBitmap()) > blank, "the text is not in the thumbnail")
    }

    @Test
    fun anUnchangedPageGivesTheSameThumbnailBack() {
        val (f, renderer) = setUp()
        val first = f.thumbnailOf(renderer, 0)
        assertSame(first, f.thumbnailOf(renderer, 0), "an unchanged page was drawn again")
    }

    /** The point of the fingerprint: a stroke on one page redraws that page and no other. */
    @Test
    fun aStrokeRedrawsItsPageAndLeavesTheOthersAlone() {
        val (f, renderer) = setUp()
        val firstBefore = f.thumbnailOf(renderer, 0)
        val secondBefore = f.thumbnailOf(renderer, 1)

        f.drawStrokeOnFirstPage()

        assertNotSame(firstBefore, f.thumbnailOf(renderer, 0), "the changed page kept its old thumbnail")
        assertSame(secondBefore, f.thumbnailOf(renderer, 1), "the other page was redrawn")
    }

    @Test
    fun aThumbnailDrawnWhileAPictureLoadedIsIncompleteAndIsRedrawn() {
        val (f, renderer) = setUp()
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        f.note.document.addImage(f.pageIds.first(), f.note.writeAsset(png, "png"), RectPt(50f, 50f, 300f, 300f))

        val first = f.thumbnailOf(renderer, 0)
        assertFalse(first.complete, "a thumbnail drawn before the picture arrived claimed to be complete")

        val second = f.thumbnailOf(renderer, 0)
        assertTrue(second.complete)
        assertNotSame(first, second)
    }

    // ------------------------------------------------------------------ the sidebar

    private val pages = listOf(
        PageThumbnail(ObjectId("pageAAAAAAAAAAAA"), 0, PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK),
        PageThumbnail(ObjectId("pageBBBBBBBBBBBB"), 1, PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK),
    )

    @Test
    fun theSidebarAsksAgainWhenTheNoteChanges() {
        val revision = MutableStateFlow(0)
        var asked = 0
        compose.setContent {
            PageThumbnailSidebar(
                pages = pages, currentIndex = 0, invertPaperInDarkTheme = false, onSelect = {},
                thumbnailOf = { _, _ -> asked += 1; Thumbnail(ImageBitmap(72, 100), complete = true) },
                revision = revision,
            )
        }
        compose.waitForIdle()
        val before = asked
        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertExists()

        revision.value = 1
        compose.waitForIdle()

        assertTrue(asked > before, "an edit did not ask for the thumbnails again")
    }

    /** Reading a page's ink takes a while, and the note is being written in meanwhile. */
    @Test
    fun aPageThatIsNotReadYetIsReadFirstAndShowsItsPaperUntilThen() {
        val asked = ArrayList<Int>()
        val files = kotlinx.coroutines.CompletableDeferred<Unit>()
        val here = pages.first().id
        compose.setContent {
            PageThumbnailSidebar(
                pages = pages, currentIndex = 0, invertPaperInDarkTheme = false, onSelect = {},
                thumbnailOf = { page, _ -> asked += page.index; Thumbnail(ImageBitmap(72, 100), complete = true) },
                isRead = { it == here }, read = { files.await() },
            )
        }
        compose.waitForIdle()
        assertEquals(setOf(0), asked.toSet())
        compose.onNodeWithTag(thumbnailTag(1), useUnmergedTree = true).assertDoesNotExist()
        files.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithTag(thumbnailTag(1), useUnmergedTree = true).assertExists()
    }

    @Test
    fun withoutARendererTheSidebarStillShowsThePaper() {
        compose.setContent {
            PageThumbnailSidebar(pages = pages, currentIndex = 0, invertPaperInDarkTheme = false, onSelect = {})
        }
        compose.onNodeWithTag(thumbnailTag(0), useUnmergedTree = true).assertDoesNotExist()
    }
}
