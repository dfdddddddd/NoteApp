package com.example.noteapp.watch

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PageViewTest {
    /** A round screen of 480 pixels, and an A4 page as the phone draws it. */
    private val screen = 480f
    private val a4 = WatchPage("p", "m", 1428, 2020, 2.4f)
    private val fitted = PageView.whole(screen, true, a4)

    private fun PageView.corners() = listOf(0f, page.widthPx.toFloat()).flatMap { x -> listOf(0f, page.heightPx.toFloat()).map { y -> toScreenX(x) to toScreenY(y) } }
    private fun fromMiddle(at: Pair<Float, Float>) = hypot(at.first - screen / 2, at.second - screen / 2)

    @Test
    fun aPageOpensWholeWithNoCornerCutOffByTheRoundScreen() {
        assertTrue(fitted.isWhole)
        for (corner in fitted.corners()) assertTrue(fromMiddle(corner) <= screen / 2 + 0.1f, "$corner")
        // And not smaller than it has to be.
        assertTrue(fitted.corners().all { fromMiddle(it) > screen / 2 * 0.95f })
    }

    @Test
    fun aSquareScreenIsFilledFromEdgeToEdge() {
        val square = PageView.whole(screen, false, a4)
        assertEquals(0f, square.toScreenY(0f), 0.5f)
        assertEquals(screen, square.toScreenY(2020f), 0.5f)
    }

    @Test
    fun whatIsTappedIsInTheMiddleAndLargeEnoughToRead() {
        val x = 700f; val y = 900f
        val zoomed = fitted.zoomedTo(fitted.toScreenX(x), fitted.toScreenY(y))
        assertFalse(zoomed.isWhole)
        assertEquals(x, zoomed.centerX, 1f)
        assertEquals(y, zoomed.centerY, 1f)
        // Lines 8 mm apart are 23 points; on this screen that comes to more than 3 mm.
        assertTrue(23 * a4.pxPerPoint * zoomed.scale > 40)
        assertTrue(zoomed.scale <= 1f, "no larger than it was drawn")
    }

    /** However large the paper, writing is as large. */
    @Test
    fun aLargerSheetIsZoomedInToTheSameSizeOfWriting() {
        val a3 = PageView.whole(screen, true, WatchPage("p", "m", 2020, 2857, 2.4f)).zoomedTo(240f, 240f)
        assertEquals(fitted.zoomedTo(240f, 240f).scale, a3.scale, 0.001f)
    }

    @Test
    fun aSmallNoteStillGetsLargerWhenTapped() {
        val small = PageView.whole(screen, true, WatchPage("p", "m", 576, 576, 2.4f))
        assertTrue(small.zoomedTo(240f, 240f).scale >= small.scale * 1.5f)
    }

    /** The phone could not draw it any sharper, and four pixels made of one are no easier to read. */
    @Test
    fun aVeryLargeCanvasIsNotZoomedInToMush() {
        val canvas = PageView.whole(screen, true, WatchPage("p", "m", 2800, 2800, 0.3f))
        val zoomed = canvas.zoomedTo(240f, 240f)
        assertTrue(zoomed.scale in canvas.scale * 2..2f, "${zoomed.scale}")
    }

    @Test
    fun thePageFollowsTheFinger() {
        val zoomed = fitted.zoomedTo(240f, 240f)
        val moved = zoomed.moved(-30f, 50f)
        assertEquals(zoomed.toScreenX(700f) - 30f, moved.toScreenX(700f), 0.5f)
        assertEquals(zoomed.toScreenY(900f) + 50f, moved.toScreenY(900f), 0.5f)
    }

    /** It stops where the corner of the page touches the round edge: so everything can be seen, and the page not lost. */
    @Test
    fun theCornerOfThePageCanBeDraggedIntoSightAndNoFurther() {
        val zoomed = fitted.zoomedTo(240f, 240f).moved(10_000f, 10_000f)
        val corner = zoomed.toScreenX(0f) to zoomed.toScreenY(0f)
        assertEquals(screen / 2, fromMiddle(corner), 2f)
        val opposite = zoomed.moved(-50_000f, -50_000f)
        assertEquals(screen / 2, fromMiddle(opposite.toScreenX(1428f) to opposite.toScreenY(2020f)), 2f)
        assertEquals(zoomed, zoomed.moved(1f, 1f))
    }

    @Test
    fun aTapBesideThePageZoomsInToItsNearestPart() {
        val zoomed = fitted.zoomedTo(0f, 240f)
        assertEquals(zoomed, zoomed.moved(0f, 0f))
        assertTrue(zoomed.toScreenX(0f) in 0f..screen / 2)
    }

    @Test
    fun aWholePageDoesNotMoveAndComesBackAfterZooming() {
        assertEquals(fitted, fitted.moved(40f, 40f))
        assertEquals(fitted, fitted.zoomedTo(100f, 200f).moved(5f, 9f).whole())
    }

    /** A strip two pages wide and eighty long: it opens as a thread, and can be read all the same. */
    @Test
    fun aVeryLongNoteCanBeReadFromEndToEnd() {
        val strip = PageView.whole(screen, true, WatchPage("p", "m", 700, 11_000, 1.2f))
        val top = strip.zoomedTo(240f, 0f)
        assertTrue(top.toScreenY(0f) in 0f..screen / 2)
        val bottom = top.moved(0f, -1_000_000f)
        assertTrue(bottom.toScreenY(11_000f) in screen / 2..screen)
    }

    @Test
    fun whatIsSeenIsAlwaysInThePartThatIsRead() {
        var view = fitted.zoomedTo(0f, 0f)
        val seenBefore = HashSet<PageView.Region>()
        repeat(200) {
            view = view.moved(-13f, -17f)
            val region = view.region().also(seenBefore::add)
            val half = screen / 2 / view.scale
            assertTrue(region.left <= maxOf(0f, view.centerX - half) && region.right >= minOf(1428f, view.centerX + half) - 1)
            assertTrue(region.top <= maxOf(0f, view.centerY - half) && region.bottom >= minOf(2020f, view.centerY + half) - 1)
        }
        assertTrue(seenBefore.size < 12, "read ${seenBefore.size} times over one page")
    }

    // ---- the bezel ----

    @Test
    fun aTurnGoesToTheNextPageAndTheOtherWayBack() {
        val bezel = BezelSteps(stepPx = 100f)
        assertEquals(0, bezel.turned(60f, 0))
        assertEquals(1, bezel.turned(60f, 20))
        assertEquals(0, bezel.turned(-60f, 40), "the other way begins anew")
        assertEquals(-1, bezel.turned(-60f, 60))
    }

    @Test
    fun aBriefTouchLongAgoIsForgotten() {
        val bezel = BezelSteps(stepPx = 100f)
        assertEquals(0, bezel.turned(90f, 0))
        assertEquals(0, bezel.turned(20f, 5_000))
    }

    /** A bezel moves in clicks, each reported as many pixels: one click is one page, never three. */
    @Test
    fun oneClickIsOnePage() {
        val bezel = BezelSteps(stepPx = 1f)
        assertEquals(listOf(1, 1, -1), listOf(136f to 0L, 136f to 30L, -136f to 60L).map { (px, at) -> bezel.turned(px, at) })
    }
}
