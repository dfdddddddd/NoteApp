package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CanvasNavigationTest {

    @Test
    fun aThingGoneToIsBroughtIntoViewAndOneInViewIsLeftAlone() {
        val layout = CanvasLayout.of(
            CanvasMode.PAGED,
            List(4) { PageDescriptor(com.example.noteapp.core.common.ObjectId("p$it"), PageSize.DEFAULT, com.example.noteapp.core.doc.BackgroundSpec.BLANK) },
        )
        val start = CanvasNavigation.fitWidth(layout, 1_000f, 1_000f)
        fun reveal(rect: RectPt, from: com.example.noteapp.core.ink.Viewport = start) = CanvasNavigation.reveal(from, rect, layout, 1_000f, 1_000f, topInsetPx = 100f)

        assertEquals(null, reveal(RectPt(200f, 200f, 260f, 215f)))
        // Under the bar at the top is not in view, and the top of the note can go no lower.
        val far = RectPt(200f, 2_000f, 260f, 2_015f)
        val there = reveal(far)!!
        assertEquals(start.scale, there.scale)
        val on = there.toScreenRect(far)
        assertEquals(550f, (on.top + on.bottom) / 2f, 1f, "it is in the middle of what the bar leaves")
        assertEquals(null, reveal(far, there))
        val underTheBar = there.copy(offsetYPx = there.offsetYPx - on.top + 60f)
        assertTrue(reveal(far, underTheBar) != null)

        // Zoomed in too far for the line to fit, the view comes out until it does.
        val close = CanvasNavigation.clamp(start.copy(scale = 6f), layout, 1_000f, 1_000f)
        val wide = RectPt(50f, 2_000f, 550f, 2_020f)
        val fitted = reveal(wide, close)!!
        assertTrue(fitted.scale < 2f && fitted.toScreenRect(wide).let { it.left >= 40f && it.right <= 960f })
    }

    @Test
    fun theCaretIsKeptInViewByMovingNoMoreThanIsNeeded() {
        val layout = pagedLayout()
        val start = CanvasNavigation.fitWidth(layout, 1_000f, 1_000f)
        fun keep(caret: RectPt, height: Float, from: com.example.noteapp.core.ink.Viewport = start) = CanvasNavigation.keepInView(from, caret, layout, 1_000f, height)
        val caret = RectPt(200f, 400f, 201f, 415f)
        assertEquals(null, keep(caret, 1_000f))
        // The keyboard comes up: the line stands just above it.
        val moved = keep(caret, 500f)!!
        assertEquals(start.scale, moved.scale)
        assertEquals(start.offsetXPx, moved.offsetXPx)
        assertEquals(452f, moved.toScreenRect(caret).bottom, 1f)
        assertEquals(null, keep(caret, 500f, moved))
        // Scrolled past it, it comes back at the top.
        val past = CanvasNavigation.clamp(start.copy(offsetYPx = -2_000f), layout, 1_000f, 500f)
        assertEquals(48f, keep(caret, 500f, past)!!.toScreenRect(caret).top, 1f)
    }

    private val a4 = PageSize.of(PaperFormat.A4)
    private val viewWidth = 1_200f
    private val viewHeight = 1_600f

    private fun pagedLayout(
        pageCount: Int = 3,
        navigation: PageNavigation = PageNavigation.CONTINUOUS_VERTICAL,
        contentBounds: RectPt? = null,
    ) = CanvasLayout.of(
        mode = CanvasMode.PAGED,
        pages = (0 until pageCount).map {
            PageDescriptor(ObjectId("page$it"), a4, BackgroundSpec.BLANK)
        },
        navigation = navigation,
        contentBounds = contentBounds,
    )

    private fun canvasLayout(contentBounds: RectPt?) = CanvasLayout.of(
        mode = CanvasMode.INFINITE_CANVAS,
        pages = listOf(PageDescriptor(ObjectId("p"), a4, BackgroundSpec.BLANK)),
        contentBounds = contentBounds,
    )

    @Test
    fun fitWidthFillsTheViewWithOnePage() {
        val layout = pagedLayout()
        val viewport = CanvasNavigation.fitWidth(layout, viewWidth, viewHeight)

        val pageLeft = viewport.toScreenX(0f)
        val pageRight = viewport.toScreenX(a4.widthPoints)
        assertEquals(CanvasNavigation.FIT_MARGIN_PX, pageLeft, absoluteTolerance = 0.5f)
        assertEquals(
            viewWidth - CanvasNavigation.FIT_MARGIN_PX,
            pageRight,
            absoluteTolerance = 0.5f,
        )
    }

    /** Content narrower than the view belongs in the middle; pinned left looks like a bug. */
    @Test
    fun contentNarrowerThanTheViewIsCentred() {
        val layout = pagedLayout(pageCount = 1)
        val zoomedOut = Viewport(scale = 0.25f, offsetXPx = -4_000f, offsetYPx = -4_000f)
        val clamped = CanvasNavigation.clamp(zoomedOut, layout, viewWidth, viewHeight)

        val centreX = (clamped.toScreenX(0f) + clamped.toScreenX(a4.widthPoints)) / 2f
        assertEquals(viewWidth / 2f, centreX, absoluteTolerance = 0.5f)
    }

    @Test
    fun thePaperCannotBePannedOffTheScreen() {
        val layout = pagedLayout(pageCount = 10)
        val zoomedIn = Viewport(scale = 2f)

        // The clamp allows the layout gap as breathing room past each end, so the paper is never
        // jammed flush against the screen edge at the limit of a pan.
        val breathingRoomPx = layout.gapPoints * zoomedIn.scale

        val pannedFarDown = CanvasNavigation.clamp(
            zoomedIn.translatedBy(0f, -500_000f),
            layout,
            viewWidth,
            viewHeight,
        )
        // The bottom of the note must still reach the bottom of the view.
        assertTrue(
            pannedFarDown.toScreenY(layout.bounds.bottom) >= viewHeight - breathingRoomPx - 1f,
            "panned past the end of the note",
        )

        val pannedFarUp = CanvasNavigation.clamp(
            zoomedIn.translatedBy(0f, 500_000f),
            layout,
            viewWidth,
            viewHeight,
        )
        assertTrue(
            pannedFarUp.toScreenY(layout.bounds.top) <= breathingRoomPx + 1f,
            "panned past the start of the note",
        )
    }

    /** Panning into empty space is how a mind map is explored, so the canvas is not fenced in. */
    @Test
    fun theInfiniteCanvasIsNotClamped() {
        val layout = canvasLayout(RectPt(0f, 0f, 100f, 100f))
        val wandered = Viewport(scale = 1f, offsetXPx = -90_000f, offsetYPx = 40_000f)

        assertEquals(wandered, CanvasNavigation.clamp(wandered, layout, viewWidth, viewHeight))
    }

    @Test
    fun resetZoomGoesTo100PercentWithoutMovingTheCentre() {
        val layout = pagedLayout()
        val zoomed = CanvasNavigation.clamp(
            Viewport(scale = 4f).centredOn(300f, 900f, viewWidth, viewHeight),
            layout,
            viewWidth,
            viewHeight,
        )
        val centreBefore = zoomed.toPageY(viewHeight / 2f)

        val reset = CanvasNavigation.resetZoom(zoomed, layout, viewWidth, viewHeight)

        assertEquals(1f, reset.scale, absoluteTolerance = 0.001f)
        assertEquals(centreBefore, reset.toPageY(viewHeight / 2f), absoluteTolerance = 1f)
    }

    @Test
    fun zoomStepsStayInsideTheModeLimits() {
        val pages = pagedLayout()
        var viewport = CanvasNavigation.fitWidth(pages, viewWidth, viewHeight)
        repeat(30) {
            viewport = CanvasNavigation.zoomStep(viewport, pages, viewWidth, viewHeight, 2f)
        }
        assertEquals(ZoomLimits.PAGES.max, viewport.scale, absoluteTolerance = 0.001f)

        val canvas = canvasLayout(RectPt(0f, 0f, 500f, 500f))
        var canvasViewport = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
        repeat(40) {
            canvasViewport =
                CanvasNavigation.zoomStep(canvasViewport, canvas, viewWidth, viewHeight, 2f)
        }
        assertEquals(ZoomLimits.CANVAS.max, canvasViewport.scale, absoluteTolerance = 0.001f)
    }

    @Test
    fun jumpToContentDoesNothingWhileTheInkIsOnScreen() {
        val layout = canvasLayout(RectPt(0f, 0f, 300f, 300f))
        val lookingAtIt = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
            .centredOn(150f, 150f, viewWidth, viewHeight)

        assertNull(CanvasNavigation.jumpToContent(lookingAtIt, layout, viewWidth, viewHeight))
    }

    @Test
    fun jumpToContentBringsLostInkBack() {
        val layout = canvasLayout(RectPt(0f, 0f, 300f, 300f))
        val lost = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
            .centredOn(80_000f, 80_000f, viewWidth, viewHeight)

        val found = CanvasNavigation.jumpToContent(lost, layout, viewWidth, viewHeight)
        assertNotNull(found)
        val visible = found.visiblePageRect(viewWidth, viewHeight)
        assertTrue(
            visible.contains(150f, 150f),
            "the ink should be on screen again, saw $visible",
        )
    }

    @Test
    fun typedTextOnScreenIsContentEvenWithNoInkInView() {
        // The ink is far away; the person is looking at text they typed.
        val layout = CanvasLayout.of(
            CanvasMode.INFINITE_CANVAS,
            listOf(PageDescriptor(ObjectId("p"), PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK)),
            contentBounds = RectPt(50_000f, 50_000f, 50_300f, 50_300f),
            written = RectPt(50_000f, 50_000f, 50_300f, 50_300f).union(RectPt(100f, 100f, 400f, 200f)),
        )
        val lookingAtText = Viewport(scale = 1f, limits = ZoomLimits.CANVAS)
            .centredOn(250f, 150f, viewWidth, viewHeight)
        assertNull(CanvasNavigation.jumpToContent(lookingAtText, layout, viewWidth, viewHeight))
    }

    @Test
    fun withTextAwayFromTheInkTheButtonStillAppearsWhenNeitherIsInView() {
        val layout = CanvasLayout.of(
            CanvasMode.INFINITE_CANVAS,
            listOf(PageDescriptor(ObjectId("p"), PageSize.of(PaperFormat.A4), BackgroundSpec.BLANK)),
            contentBounds = RectPt(0f, 0f, 300f, 300f),
            written = RectPt(0f, 0f, 300f, 300f),
        )
        val lost = Viewport(scale = 1f, limits = ZoomLimits.CANVAS).centredOn(80_000f, 80_000f, viewWidth, viewHeight)
        assertNotNull(CanvasNavigation.jumpToContent(lost, layout, viewWidth, viewHeight))
    }

    @Test
    fun aPagedNoteNeverOffersIt() {
        val layout = pagedLayout(navigation = PageNavigation.CONTINUOUS_VERTICAL)
            .copy(written = RectPt(0f, 0f, 10f, 10f))
        val elsewhere = Viewport(scale = 1f, limits = ZoomLimits.PAGES).centredOn(5_000f, 5_000f, viewWidth, viewHeight)
        assertNull(CanvasNavigation.jumpToContent(elsewhere, layout, viewWidth, viewHeight))
    }

    @Test
    fun thereIsNothingToJumpToInAnEmptyNote() {
        assertNull(
            CanvasNavigation.jumpToContent(
                Viewport(scale = 1f, limits = ZoomLimits.CANVAS),
                canvasLayout(null),
                viewWidth,
                viewHeight,
            ),
        )
    }

    @Test
    fun onlyOnePageAtATimeNotesSnap() {
        val continuous = pagedLayout(navigation = PageNavigation.CONTINUOUS_VERTICAL)
        val viewport = CanvasNavigation.fitWidth(continuous, viewWidth, viewHeight)
        assertNull(
            CanvasNavigation.snapToNearestPage(viewport, continuous, viewWidth, viewHeight),
        )

        val paging = pagedLayout(navigation = PageNavigation.ONE_PAGE_AT_A_TIME)
        val snapped = CanvasNavigation.snapToNearestPage(
            CanvasNavigation.fitPage(paging, 1, viewWidth, viewHeight)
                .translatedBy(-30f, 0f),
            paging,
            viewWidth,
            viewHeight,
        )
        assertNotNull(snapped)
        // Back to page two, squarely.
        val expected = CanvasNavigation.fitPage(paging, 1, viewWidth, viewHeight)
        assertEquals(expected.offsetXPx, snapped.offsetXPx, absoluteTolerance = 0.5f)
    }

    @Test
    fun steppingPagesStopsAtTheEnds() {
        val layout = pagedLayout(pageCount = 3)
        val onFirst = CanvasNavigation.fitPage(layout, 0, viewWidth, viewHeight)

        assertNull(CanvasNavigation.stepPage(onFirst, layout, viewWidth, viewHeight, -1))
        val second = CanvasNavigation.stepPage(onFirst, layout, viewWidth, viewHeight, 1)
        assertNotNull(second)
        assertEquals(
            1,
            layout.pageNearestTo(second.visiblePageRect(viewWidth, viewHeight))?.index,
        )
    }

    @Test
    fun aPagedNoteOpensFittedToTheWidthAndACanvasOpensAt100Percent() {
        val paged = CanvasNavigation.initial(pagedLayout(), viewWidth, viewHeight)
        assertTrue(paged.scale > 1.5f, "A4 at 1200 px wide should be magnified, was ${paged.scale}")

        val canvas = CanvasNavigation.initial(canvasLayout(null), viewWidth, viewHeight)
        assertEquals(1f, canvas.scale, absoluteTolerance = 0.001f)
        assertEquals(ZoomLimits.CANVAS, canvas.limits)
    }

    @Test
    fun fitAllShowsTheWholeNote() {
        val layout = pagedLayout(pageCount = 4)
        val viewport = CanvasNavigation.fitAll(layout, viewWidth, viewHeight)
        val visible = viewport.visiblePageRect(viewWidth, viewHeight)

        assertTrue(visible.top <= layout.bounds.top + 1f)
        assertTrue(visible.bottom >= layout.bounds.bottom - 1f)
    }

    // ----------------------------------------------------------------- with the zoom locked

    private fun pages(navigation: PageNavigation) =
        CanvasLayout.of(CanvasMode.PAGED, List(4) { PageDescriptor(ObjectId("p$it"), PageSize.DEFAULT, BackgroundSpec.BLANK) }, navigation = navigation)

    @Test
    fun aLockedZoomStaysWhateverAsksForAnother() {
        val layout = pages(PageNavigation.CONTINUOUS_VERTICAL)
        val locked = CanvasNavigation.fitWidth(layout, 1_000f, 1_000f).copy(scale = 3f, zoomLocked = true)
        assertEquals(locked, locked.zoomedAbout(200f, 300f, 2f))
        assertEquals(locked, locked.scaledAbout(200f, 300f, 1f))
        assertEquals(locked, locked.withScale(1f))
        assertEquals(3f, CanvasNavigation.zoomStep(locked, layout, 1_000f, 1_000f).scale)
        assertEquals(3f, CanvasNavigation.resetZoom(locked, layout, 1_000f, 1_000f).scale)
        // A word found, wider than the screen: it is gone to, and not made to fit.
        val wide = RectPt(50f, 2_000f, 550f, 2_020f)
        val found = CanvasNavigation.reveal(locked, wide, layout, 1_000f, 1_000f)!!
        assertEquals(3f, found.scale)
        assertTrue(found.visiblePageRect(1_000f, 1_000f).intersects(wide))
        // It still moves.
        assertEquals(locked.offsetXPx + 5f, locked.translatedBy(5f, 7f).offsetXPx)
    }

    @Test
    fun withTheZoomLockedAPageIsGoneToAtItsTopAndAsFarToTheSide() {
        for (navigation in PageNavigation.entries) {
            val layout = pages(navigation)
            val start = CanvasNavigation.goToPage(Viewport(3f, -400f, 0f, zoomLocked = true), layout, 0, 1_000f, 1_000f)
            val second = CanvasNavigation.stepPage(start, layout, 1_000f, 1_000f, 1)!!
            val page = layout.pageAt(1)!!
            assertEquals(3f, second.scale)
            assertTrue(second.zoomLocked)
            assertEquals(page, layout.pageNearestTo(second.visiblePageRect(1_000f, 1_000f)), "$navigation")
            assertEquals(CanvasNavigation.FIT_MARGIN_PX, second.toScreenY(page.rect.top), 1f, "$navigation")
            assertEquals(start.toScreenX(layout.pageAt(0)!!.rect.left), second.toScreenX(page.rect.left), 1f, "$navigation")
            assertEquals(layout.pageAt(0), layout.pageNearestTo(CanvasNavigation.stepPage(second, layout, 1_000f, 1_000f, -1)!!.visiblePageRect(1_000f, 1_000f)))
        }
    }

    /** One page at a time settles on a page after every drag. Locked, that must not take a large one out of the hand. */
    @Test
    fun withTheZoomLockedAnyPartOfALargePageCanBeRestedOn() {
        val layout = pages(PageNavigation.ONE_PAGE_AT_A_TIME)
        val page = layout.pageAt(1)!!
        val corner = CanvasNavigation.goToPage(Viewport(3f, zoomLocked = true), layout, 1, 1_000f, 1_000f).translatedBy(-120f, -700f)
        val within = corner.visiblePageRect(1_000f, 1_000f)
        assertTrue(within.top > page.rect.top && within.bottom < page.rect.bottom, "the fixture is off the page")
        val rested = CanvasNavigation.snapToNearestPage(corner, layout, 1_000f, 1_000f)!!
        assertEquals(corner.offsetXPx, rested.offsetXPx, 0.01f)
        assertEquals(corner.offsetYPx, rested.offsetYPx, 0.01f)
        // Half over the edge, it goes back to it.
        val over = corner.copy(offsetYPx = 200f - page.rect.top * 3f)
        assertEquals(CanvasNavigation.FIT_MARGIN_PX, CanvasNavigation.snapToNearestPage(over, layout, 1_000f, 1_000f)!!.toScreenY(page.rect.top), 1f)
    }
}
