package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MinimapTest {

    private val viewWidth = 1_000f
    private val viewHeight = 800f

    private fun canvas(contentBounds: RectPt?) = CanvasLayout.of(
        mode = CanvasMode.INFINITE_CANVAS,
        pages = listOf(
            PageDescriptor(ObjectId("p"), PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK),
        ),
        contentBounds = contentBounds,
    )

    /** A wide, short mind map has to look wide and short, or the overview misleads. */
    @Test
    fun theProjectionKeepsTheAspectRatio() {
        val wide = RectPt(0f, 0f, 4_000f, 1_000f)
        val projection = Minimap.project(wide, widthPx = 200f, heightPx = 200f)

        val boxWidth = projection.toMinimapX(wide.right) - projection.toMinimapX(wide.left)
        val boxHeight = projection.toMinimapY(wide.bottom) - projection.toMinimapY(wide.top)
        assertEquals(4f, boxWidth / boxHeight, absoluteTolerance = 0.01f)
        assertTrue(boxWidth <= 200f - 2 * Minimap.PADDING_PX + 0.01f)
    }

    @Test
    fun contentIsCentredInTheOverlay() {
        val tall = RectPt(0f, 0f, 500f, 2_000f)
        val projection = Minimap.project(tall, widthPx = 200f, heightPx = 200f)

        val left = projection.toMinimapX(tall.left)
        val right = projection.toMinimapX(tall.right)
        assertEquals(200f / 2f, (left + right) / 2f, absoluteTolerance = 0.01f)
    }

    @Test
    fun minimapAndCanvasCoordinatesAreInverses() {
        val projection = Minimap.project(RectPt(-500f, 200f, 1_500f, 1_200f), 180f, 140f)
        for (x in listOf(-500f, 0f, 700f, 1_500f)) {
            assertEquals(
                x,
                projection.toCanvasX(projection.toMinimapX(x)),
                absoluteTolerance = 0.05f,
            )
        }
        for (y in listOf(200f, 600f, 1_200f)) {
            assertEquals(
                y,
                projection.toCanvasY(projection.toMinimapY(y)),
                absoluteTolerance = 0.05f,
            )
        }
    }

    /**
     * The union with the viewport is the point: pan away from everything you have drawn and the
     * indicator must still be inside its own overlay, which is exactly when it is needed.
     */
    @Test
    fun coverageFollowsTheViewEvenWhenItLeavesTheInkBehind() {
        val layout = canvas(RectPt(0f, 0f, 400f, 400f))
        val wandered = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
            .centredOn(20_000f, 0f, viewWidth, viewHeight)

        val coverage = Minimap.coverage(layout, wandered, viewWidth, viewHeight)
        val projection = Minimap.project(coverage, 200f, 160f)
        val box = projection.viewportBox(wandered, viewWidth, viewHeight)

        assertTrue(coverage.right > 19_000f, "coverage should reach the view, got $coverage")
        assertTrue(box.width > 0f && box.height > 0f, "the indicator vanished: $box")
        assertTrue(box.right <= 200f + 0.01f && box.left >= -0.01f)
    }

    @Test
    fun theViewportBoxIsClampedToTheOverlay() {
        val layout = canvas(RectPt(0f, 0f, 10_000f, 10_000f))
        val viewport = Viewport(scale = 0.05f, limits = ZoomLimits.CANVAS)
            .centredOn(0f, 0f, viewWidth, viewHeight)
        val projection = Minimap.project(
            Minimap.coverage(layout, viewport, viewWidth, viewHeight),
            120f,
            120f,
        )

        val box = projection.viewportBox(viewport, viewWidth, viewHeight)
        assertTrue(box.left >= -0.01f && box.top >= -0.01f)
        assertTrue(box.right <= 120.01f && box.bottom <= 120.01f)
    }

    @Test
    fun tappingTheMinimapCentresTheCanvasThere() {
        val layout = canvas(RectPt(0f, 0f, 4_000f, 4_000f))
        val viewport = Viewport(scale = 0.5f, limits = ZoomLimits.CANVAS)
        val projection = Minimap.project(
            Minimap.coverage(layout, viewport, viewWidth, viewHeight),
            200f,
            200f,
        )
        val targetX = projection.toMinimapX(3_000f)
        val targetY = projection.toMinimapY(1_000f)

        val moved = Minimap.viewportForTap(
            targetX,
            targetY,
            projection,
            viewport,
            viewWidth,
            viewHeight,
        )

        assertEquals(3_000f, moved.toPageX(viewWidth / 2f), absoluteTolerance = 2f)
        assertEquals(1_000f, moved.toPageY(viewHeight / 2f), absoluteTolerance = 2f)
        assertEquals(viewport.scale, moved.scale, "tapping navigates, it does not zoom")
    }

    @Test
    fun theMinimapIsForTheInfiniteCanvasAndOnlyWhenItHelps() {
        val emptyCanvas = canvas(null)
        val viewport = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
        assertTrue(
            !Minimap.isUseful(emptyCanvas, viewport, viewWidth, viewHeight),
            "nothing drawn yet: nothing to summarise",
        )

        val small = canvas(RectPt(0f, 0f, 100f, 100f))
        assertTrue(
            !Minimap.isUseful(
                small,
                viewport.centredOn(50f, 50f, viewWidth, viewHeight),
                viewWidth,
                viewHeight,
            ),
            "the whole note is on screen",
        )

        val big = canvas(RectPt(0f, 0f, 20_000f, 20_000f))
        assertTrue(Minimap.isUseful(big, viewport, viewWidth, viewHeight))

        val paged = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = listOf(
                PageDescriptor(ObjectId("p"), PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK),
            ),
            contentBounds = RectPt(0f, 0f, 20_000f, 20_000f),
        )
        assertTrue(
            !Minimap.isUseful(paged, viewport, viewWidth, viewHeight),
            "paged notes get the thumbnail sidebar instead",
        )
    }
}
