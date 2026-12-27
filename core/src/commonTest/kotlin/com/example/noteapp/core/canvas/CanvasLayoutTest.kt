package com.example.noteapp.core.canvas

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.ScrollAxis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CanvasLayoutTest {

    private val a4 = PageSize.of(PaperFormat.A4)
    private val a5 = PageSize.of(PaperFormat.A5)

    private fun descriptors(vararg sizes: PageSize) = sizes.mapIndexed { index, size ->
        PageDescriptor(ObjectId("page$index"), size, BackgroundSpec.BLANK)
    }

    @Test
    fun pagedNotesStackVerticallyWithAGapBetweenSheets() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = descriptors(a4, a4, a4),
            navigation = PageNavigation.CONTINUOUS_VERTICAL,
        )

        assertEquals(3, layout.pageCount)
        assertEquals(0f, layout.pages[0].originY)
        assertEquals(
            a4.heightPoints + CanvasLayout.PAGE_GAP_POINTS,
            layout.pages[1].originY,
            absoluteTolerance = 0.01f,
        )
        // Same width throughout, so nothing is offset sideways.
        assertTrue(layout.pages.all { it.originX == 0f })
        assertEquals(a4.widthPoints, layout.bounds.width, absoluteTolerance = 0.01f)
    }

    /** A note that mixes paper sizes should read as a centred stack, not a ragged left edge. */
    @Test
    fun narrowerPagesAreCentredOnTheWidestOne() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a5))
        val inset = (a4.widthPoints - a5.widthPoints) / 2f

        assertEquals(0f, layout.pages[0].originX, absoluteTolerance = 0.01f)
        assertEquals(inset, layout.pages[1].originX, absoluteTolerance = 0.01f)
    }

    // ------------------------------------------------- where something dragged is put down

    private fun CanvasLayout.landed(bounds: RectPt, from: Int = 0): Pair<Int, RectPt>? =
        landing(pages[from].id, bounds)?.let { landing -> pages.indexOfFirst { it.id == landing.page } to bounds.movedBy(landing.dx, landing.dy) }

    @Test
    fun whatIsPutDownOnItsOwnPageStaysWhereItIs() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        assertNull(layout.landing(ObjectId("page0"), RectPt(100f, 100f, 200f, 200f)))
        // Over an outer edge too, as a stroke may run off the paper.
        assertNull(layout.landing(ObjectId("page0"), RectPt(-50f, -20f, 100f, 200f)))
    }

    @Test
    fun whatIsPutDownOnAnotherPageIsThereInThatPagesPoints() {
        // Narrower, so its origin is further to the right as well as further down.
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a5))
        val second = layout.pages[1]
        val dropped = RectPt(200f, second.originY + 100f, 300f, second.originY + 150f)
        val (page, bounds) = assertNotNull(layout.landed(dropped))
        assertEquals(1, page)
        assertEquals(200f - second.originX, bounds.left, absoluteTolerance = 0.01f)
        assertEquals(100f, bounds.top, absoluteTolerance = 0.01f)
        val back = assertNotNull(layout.landed(bounds.movedBy(0f, -200f - CanvasLayout.PAGE_GAP_POINTS), from = 1))
        assertEquals(0, back.first)
        assertEquals(200f, back.second.left, absoluteTolerance = 0.01f)
    }

    @Test
    fun whatIsPutDownAcrossTwoPagesSlidesOntoTheOneWithMoreOfIt() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val end = a4.heightPoints
        val upper = assertNotNull(layout.landed(RectPt(10f, end - 100f, 60f, end + 60f)))
        assertEquals(0, upper.first)
        assertEquals(end, upper.second.bottom, absoluteTolerance = 0.01f)
        val lower = assertNotNull(layout.landed(RectPt(10f, end - 20f, 60f, end + 140f)))
        assertEquals(1, lower.first)
        assertEquals(0f, lower.second.top, absoluteTolerance = 0.01f)
        assertEquals(160f, lower.second.height, absoluteTolerance = 0.01f)
    }

    @Test
    fun whatIsPutDownBesideThePaperComesBackOntoIt() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val between = assertNotNull(layout.landed(RectPt(10f, a4.heightPoints + 15f, 60f, a4.heightPoints + 20f)))
        assertEquals(1 to 0f, between.first to between.second.top)
        val beside = assertNotNull(layout.landed(RectPt(-300f, 100f, -200f, 150f)))
        assertEquals(0 to 0f, beside.first to beside.second.left)
        assertEquals(100f, beside.second.top)
    }

    @Test
    fun aDrawingLongerThanThePageIsNotPushedAbout() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val (page, bounds) = assertNotNull(layout.landed(RectPt(10f, 500f, 60f, 1_600f)))
        assertEquals(1, page)
        assertEquals(500f - layout.pages[1].originY, bounds.top, absoluteTolerance = 0.01f)
    }

    @Test
    fun anEndlessNoteHasNoOtherPageToLandOn() {
        for (mode in listOf(CanvasMode.INFINITE_SCROLL, CanvasMode.INFINITE_CANVAS)) {
            val layout = CanvasLayout.of(mode, descriptors(a4))
            assertNull(layout.landing(ObjectId("page0"), RectPt(-900f, 5_000f, -800f, 5_100f)), "$mode")
        }
    }

    @Test
    fun horizontalNavigationLaysPagesOutLeftToRight() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = descriptors(a4, a4),
            navigation = PageNavigation.CONTINUOUS_HORIZONTAL,
        )

        assertTrue(layout.isHorizontal)
        assertEquals(0f, layout.pages[0].originX)
        assertEquals(
            a4.widthPoints + CanvasLayout.PAGE_GAP_POINTS,
            layout.pages[1].originX,
            absoluteTolerance = 0.01f,
        )
        assertTrue(layout.pages.all { it.originY == 0f })
    }

    @Test
    fun onePageAtATimeIsAlsoLaidOutHorizontally() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.PAGED,
            pages = descriptors(a4, a4),
            navigation = PageNavigation.ONE_PAGE_AT_A_TIME,
        )
        assertTrue(layout.isHorizontal)
        assertTrue(layout.pages[1].originX > 0f)
    }

    @Test
    fun aPointOnThePaperFindsItsPage() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val second = layout.pages[1]
        val found = layout.pageContaining(10f, second.originY + 10f)
        assertSame(second, found)
    }

    /**
     * A stroke that runs off the edge of the paper still has to land somewhere. Dropping it would
     * look exactly like the app ignoring the pen.
     */
    @Test
    fun aPointJustOffThePaperStillWritesOnTheNearestPage() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val inTheGap = layout.pages[0].rect.bottom + CanvasLayout.PAGE_GAP_POINTS / 3f

        val page = layout.pageForInput(50f, inTheGap)
        assertNotNull(page)
        assertEquals(0, page.index, "the gap below page one belongs to page one")
    }

    @Test
    fun aPointFarFromEveryPageWritesNowhere() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4))
        assertNull(layout.pageForInput(50f, a4.heightPoints + 5_000f))
    }

    @Test
    fun infiniteScrollIsFixedAcrossTheAxisAndGrowsAlongIt() {
        val ink = RectPt(10f, 10f, 200f, 4_000f)
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollAxis = ScrollAxis.VERTICAL,
            scrollWidthPoints = a4.widthPoints,
            contentBounds = ink,
        )

        val page = layout.pages.single()
        assertEquals(a4.widthPoints, page.rect.width, absoluteTolerance = 0.01f)
        assertEquals(
            4_000f + CanvasLayout.GROWTH_POINTS,
            page.rect.height,
            absoluteTolerance = 0.01f,
        )
    }

    /**
     * A fresh infinite-scroll note opens several lengths long.
     *
     * One length looked exactly like a paged note, and the first thing it did when the writing
     * reached the bottom was grow - which reads as the app changing its mind rather than as a
     * scroll that was always there.
     */
    @Test
    fun anEmptyInfiniteScrollNoteOpensSeveralPageLengthsLong() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollWidthPoints = a4.widthPoints,
            contentBounds = null,
        )
        assertEquals(
            a4.heightPoints * CanvasLayout.INITIAL_SCROLL_LENGTHS,
            layout.pages.single().rect.height,
            absoluteTolerance = 0.01f,
        )
        // Still fixed across the axis: it got longer, not wider.
        assertEquals(a4.widthPoints, layout.pages.single().rect.width, absoluteTolerance = 0.01f)
    }

    /** Growth still wins once the writing is past the length it started with. */
    @Test
    fun writingPastTheStartingLengthStillExtendsTheScroll() {
        val belowThree = a4.heightPoints * CanvasLayout.INITIAL_SCROLL_LENGTHS + 100f
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollWidthPoints = a4.widthPoints,
            contentBounds = RectPt(0f, 0f, 100f, belowThree),
        )
        assertEquals(
            belowThree + CanvasLayout.GROWTH_POINTS,
            layout.pages.single().rect.height,
            absoluteTolerance = 0.01f,
        )
    }

    // --------------------------------------------------------------- what ink is clipped to

    /**
     * A mark that runs off the sheet is drawn only as far as the sheet.
     *
     * The samples are still stored in full - see [CanvasLayout.inkClip] - but a line crossing the
     * gap onto the next page is the bug this exists to stop.
     */
    @Test
    fun pagedInkIsClippedToTheSheet() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        for (page in layout.pages) {
            assertEquals(page.rect, layout.inkClip(page))
        }
    }

    /**
     * Infinite scroll leaves one edge open: the far one, where the paper grows.
     *
     * The far edge has to be open because the paper extends past the lowest stroke only once that
     * stroke has been committed, so clipping there would cut the line off under the pen. The other
     * three are real edges. Reported from a device: the near edge was open too, so ink could be
     * drawn above the top of a downward scroll, into space that never becomes paper.
     */
    @Test
    fun aDownwardScrollIsOpenOnlyAtTheBottom() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollAxis = ScrollAxis.VERTICAL,
            scrollWidthPoints = a4.widthPoints,
        )
        val page = layout.pages.single()
        val clip = assertNotNull(layout.inkClip(page))

        assertEquals(page.rect.left, clip.left, absoluteTolerance = 0.01f)
        assertEquals(page.rect.right, clip.right, absoluteTolerance = 0.01f)
        assertEquals(page.rect.top, clip.top, absoluteTolerance = 0.01f)
        assertTrue(clip.bottom >= CanvasLayout.OPEN_EDGE_POINTS)

        // Far below the current end of the paper: still draws, because that is where it grows.
        assertTrue(clip.contains(10f, page.rect.bottom + 10_000f))
        // Above the top, off the left, off the right: all space that never becomes paper.
        assertTrue(!clip.contains(10f, page.rect.top - 1f))
        assertTrue(!clip.contains(page.rect.left - 1f, 10f))
        assertTrue(!clip.contains(page.rect.right + 1f, 10f))
    }

    @Test
    fun aSidewaysScrollIsOpenOnlyAtTheRight() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollAxis = ScrollAxis.HORIZONTAL,
            scrollWidthPoints = 400f,
        )
        val page = layout.pages.single()
        val clip = assertNotNull(layout.inkClip(page))

        assertEquals(page.rect.top, clip.top, absoluteTolerance = 0.01f)
        assertEquals(page.rect.bottom, clip.bottom, absoluteTolerance = 0.01f)
        assertEquals(page.rect.left, clip.left, absoluteTolerance = 0.01f)
        assertTrue(clip.right >= CanvasLayout.OPEN_EDGE_POINTS)

        assertTrue(clip.contains(page.rect.right + 10_000f, 10f))
        assertTrue(!clip.contains(page.rect.left - 1f, 10f))
        assertTrue(!clip.contains(10f, page.rect.top - 1f))
        assertTrue(!clip.contains(10f, page.rect.bottom + 1f))
    }

    /** There is no edge on an infinite canvas, so there is nothing to clip to. */
    @Test
    fun theInfiniteCanvasClipsNothing() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_CANVAS,
            pages = descriptors(a4),
            contentBounds = RectPt(0f, 0f, 100f, 100f),
        )
        assertNull(layout.inkClip(layout.pages.single()))
    }

    @Test
    fun horizontalInfiniteScrollFixesTheHeightInstead() {
        val layout = CanvasLayout.of(
            mode = CanvasMode.INFINITE_SCROLL,
            pages = descriptors(a4),
            scrollAxis = ScrollAxis.HORIZONTAL,
            scrollWidthPoints = 400f,
            contentBounds = RectPt(0f, 0f, 3_000f, 300f),
        )

        val page = layout.pages.single()
        assertEquals(400f, page.rect.height, absoluteTolerance = 0.01f)
        assertEquals(
            3_000f + CanvasLayout.GROWTH_POINTS,
            page.rect.width,
            absoluteTolerance = 0.01f,
        )
        assertTrue(layout.isHorizontal)
    }

    /**
     * The origin is the page's coordinate system, so it must not move when the paper grows -
     * otherwise every stroke already on the canvas would appear to shift.
     */
    @Test
    fun theInfiniteCanvasOriginStaysPutWhileThePaperGrows() {
        val near = CanvasLayout.of(
            mode = CanvasMode.INFINITE_CANVAS,
            pages = descriptors(a4),
            contentBounds = RectPt(0f, 0f, 100f, 100f),
        )
        val far = CanvasLayout.of(
            mode = CanvasMode.INFINITE_CANVAS,
            pages = descriptors(a4),
            contentBounds = RectPt(-9_000f, -9_000f, 9_000f, 9_000f),
        )

        assertEquals(0f, near.pages.single().originX)
        assertEquals(0f, far.pages.single().originX)
        assertEquals(0f, far.pages.single().originY)
        assertTrue(far.bounds.width > near.bounds.width, "the paper should have grown")
        assertTrue(far.bounds.left < 0f, "an infinite canvas extends to negative coordinates")
    }

    /** The paper was as big as the ink, so a picture or typed text could lie outside it. */
    @Test
    fun endlessPaperGrowsRoundEverythingWrittenAndNotTheInkAlone() {
        val ink = RectPt(0f, 0f, 100f, 100f)
        val all = RectPt(0f, 0f, 4_000f, 5_000f)
        val canvas = CanvasLayout.of(CanvasMode.INFINITE_CANVAS, descriptors(a4), contentBounds = ink, written = all)
        assertEquals(all.inflate(CanvasLayout.CANVAS_MARGIN_POINTS), canvas.bounds)

        val scroll = CanvasLayout.of(CanvasMode.INFINITE_SCROLL, descriptors(a4), contentBounds = ink, written = all)
        assertEquals(5_000f + CanvasLayout.GROWTH_POINTS, scroll.pages.single().rect.height, absoluteTolerance = 0.01f)
    }

    @Test
    fun theInfiniteCanvasPageIsUnboundedAndPanningIsFree() {
        val layout = CanvasLayout.of(CanvasMode.INFINITE_CANVAS, descriptors(a4))
        assertTrue(layout.pages.single().isUnbounded)
        assertTrue(layout.isUnbounded)
    }

    @Test
    fun onlyPagesThatIntersectTheViewAreVisible() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4, a4))
        val onFirstPage = RectPt(0f, 0f, 100f, 100f)

        assertEquals(listOf(0), layout.visiblePages(onFirstPage).map { it.index })
        assertEquals(3, layout.visiblePages(layout.bounds).size)
    }

    @Test
    fun thePageCounterFollowsWhicheverPageIsCentred() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4, a4))
        val overThirdPage = layout.pages[2].rect

        assertEquals(2, layout.pageNearestTo(overThirdPage)?.index)
        assertEquals(0, layout.pageNearestTo(layout.pages[0].rect)?.index)
    }

    @Test
    fun pageLocalCoordinatesRoundTripThroughCanvasSpace() {
        val layout = CanvasLayout.of(CanvasMode.PAGED, descriptors(a4, a4))
        val page = layout.pages[1]

        assertEquals(42f, page.toPageX(page.toCanvasX(42f)), absoluteTolerance = 0.001f)
        assertEquals(17f, page.toPageY(page.toCanvasY(17f)), absoluteTolerance = 0.001f)
    }
}
