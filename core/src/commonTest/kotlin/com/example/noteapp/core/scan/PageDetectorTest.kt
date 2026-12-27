package com.example.noteapp.core.scan

import com.example.noteapp.core.scan.SyntheticPhotos.closeTo
import com.example.noteapp.core.scan.SyntheticPhotos.rectangle
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageDetectorTest {

    private fun detect(photo: ArgbImage): Quad? = PageDetector.detect(photo.toGray(maxEdge = 400).first)

    private fun assertCorners(expected: Quad, actual: Quad?, tolerance: Float) {
        assertNotNull(actual, "no page was found")
        for (i in 0 until 4) {
            assertTrue(
                closeTo(expected.corners[i], actual.corners[i], tolerance),
                "corner $i: expected ${expected.corners[i]} but found ${actual.corners[i]}",
            )
        }
    }

    @Test
    fun anUprightPageOnADarkDeskIsFound() {
        val page = rectangle(60f, 40f, 340f, 260f)

        assertCorners(page, detect(SyntheticPhotos.photo(400, 300, page)), tolerance = 4f)
    }

    @Test
    fun aPageSeenInPerspectiveIsFound() {
        val page = Quad(ScanPoint(90f, 50f), ScanPoint(310f, 40f), ScanPoint(360f, 260f), ScanPoint(40f, 250f))

        assertCorners(page, detect(SyntheticPhotos.photo(400, 300, page)), tolerance = 5f)
    }

    @Test
    fun aTurnedPageIsFoundAndStillReturnedInReadingOrder() {
        val page = SyntheticPhotos.rotated(rectangle(100f, 70f, 300f, 230f), 30f)

        val found = detect(SyntheticPhotos.photo(400, 300, page))

        assertNotNull(found)
        assertTrue(found.isConvex)
        // Reading order: the top-left corner has the smallest x + y.
        val sums = found.corners.map { it.x + it.y }
        assertEquals(sums.min(), sums.first(), 0.01f, "the first corner is not the top-left one")
        // And the corners are the page's, wherever the order starts.
        for (corner in page.corners) {
            assertTrue(found.corners.any { closeTo(it, corner, 6f) }, "missed the corner at $corner")
        }
    }

    /** Ink makes holes in the region, and holes must not move the corners. */
    @Test
    fun textOnThePageDoesNotMoveTheCorners() {
        val page = rectangle(60f, 40f, 340f, 260f)
        val lines = (0 until 8).map { floatArrayOf(0.08f, 0.1f + it * 0.1f, 0.92f, 0.14f + it * 0.1f) }

        assertCorners(page, detect(SyntheticPhotos.photo(400, 300, page, ink = lines)), tolerance = 4f)
    }

    @Test
    fun aShadowAcrossThePageDoesNotLoseIt() {
        val page = rectangle(60f, 40f, 340f, 260f)
        // Brightness falls from full on the left to 70% on the right: still far brighter than the desk.
        val shaded = SyntheticPhotos.photo(400, 300, page, shade = { x, _ -> 1f - 0.3f * (x - 60f) / 280f })

        assertCorners(page, detect(shaded), tolerance = 5f)
    }

    @Test
    fun aDeskWithNoPageGivesNull() {
        val empty = ArgbImage(400, 300, IntArray(400 * 300) { SyntheticPhotos.DESK })
        assertNull(detect(empty))
    }

    @Test
    fun aSmallBrightPatchIsNotAPage() {
        val patch = rectangle(20f, 20f, 100f, 80f) // about 4% of the frame
        assertNull(detect(SyntheticPhotos.photo(400, 300, patch)))
    }

    @Test
    fun aFrameFullOfPaperHasNoEdgeToFind() {
        val paper = ArgbImage(400, 300, IntArray(400 * 300) { SyntheticPhotos.PAPER })
        assertNull(detect(paper))
    }

    @Test
    fun aSliverIsNotAPage() {
        val sliver = rectangle(10f, 140f, 390f, 160f) // wide, but a sliver: under the area floor
        assertNull(detect(SyntheticPhotos.photo(400, 300, sliver)))
    }

    // ------------------------------------------------------------------ the pieces

    @Test
    fun otsuSplitsTwoSeparatedLevels() {
        val pixels = ByteArray(1000) { if (it < 500) 40 else 220.toByte() }
        val threshold = PageDetector.otsu(GrayImage(100, 10, pixels))
        assertTrue(threshold in 40 until 220, "threshold $threshold is not between the levels")
    }

    @Test
    fun theHullOfASquareWithPointsInsideIsTheSquare() {
        val points = listOf(
            ScanPoint(0f, 0f), ScanPoint(10f, 0f), ScanPoint(10f, 10f), ScanPoint(0f, 10f),
            ScanPoint(5f, 5f), ScanPoint(3f, 7f), ScanPoint(5f, 0f),
        )
        val hull = PageDetector.convexHull(points)
        assertEquals(4, hull.size, "collinear and interior points should not be corners: $hull")
    }

    /** A square with one corner nipped off by a tiny chamfer: five points that are really four. */
    @Test
    fun theFourCornersAreTheOutermostPoints() {
        val hull = listOf(
            ScanPoint(0f, 0f), ScanPoint(10f, 0f), ScanPoint(10f, 9f), ScanPoint(9f, 10f), ScanPoint(0f, 10f),
        )

        val four = PageDetector.reduceTo(hull, 4)

        assertEquals(4, four.size)
        assertTrue(ScanPoint(0f, 0f) in four && ScanPoint(10f, 0f) in four && ScanPoint(0f, 10f) in four)
        assertTrue(ScanPoint(10f, 9f) in four || ScanPoint(9f, 10f) in four, "the nipped corner was lost: $four")
    }

    /** The case a "drop the cheapest vertex" rule got wrong: a staircase beside the true corner. */
    @Test
    fun aStaircaseBesideACornerDoesNotHideIt() {
        val hull = listOf(
            ScanPoint(41f, 244f), ScanPoint(89f, 52f), ScanPoint(91f, 50f), ScanPoint(101f, 49f),
            ScanPoint(299f, 40f), ScanPoint(309f, 40f), ScanPoint(311f, 42f), ScanPoint(314f, 55f),
            ScanPoint(359f, 253f), ScanPoint(359f, 259f), ScanPoint(358f, 260f), ScanPoint(344f, 260f),
            ScanPoint(56f, 251f), ScanPoint(42f, 250f), ScanPoint(41f, 249f),
        )

        val four = PageDetector.reduceTo(hull, 4)

        assertTrue(four.any { it.y >= 259f && it.x >= 344f }, "the bottom-right corner was lost: $four")
    }

    @Test
    fun aHugeHullIsStillReducedToFourDistinctCorners() {
        // 600 points on an ellipse: more than the search is willing to look at without thinning.
        val hull = List(600) {
            val a = 2.0 * PI * it / 600
            ScanPoint((200 + 150 * kotlin.math.cos(a)).toFloat(), (150 + 100 * kotlin.math.sin(a)).toFloat())
        }

        val four = PageDetector.reduceTo(hull, 4)

        assertEquals(4, four.distinct().size)
    }

    @Test
    fun orderingDoesNotDependOnTheOrderGiven() {
        val expected = Quad(ScanPoint(10f, 10f), ScanPoint(90f, 20f), ScanPoint(80f, 90f), ScanPoint(5f, 80f))
        val shuffled = listOf(expected.bottomRight, expected.topLeft, expected.bottomLeft, expected.topRight)

        assertEquals(expected, PageDetector.ordered(shuffled))
    }

    @Test
    fun aBowTieIsNotAPage() {
        val bowTie = Quad(ScanPoint(0f, 0f), ScanPoint(100f, 100f), ScanPoint(100f, 0f), ScanPoint(0f, 100f))
        assertFalse(PageDetector.isPlausiblePage(bowTie, 100f * 100f))
    }

    @Test
    fun aVeryAcuteShapeIsNotAPage() {
        val skew = Quad(ScanPoint(0f, 0f), ScanPoint(100f, 0f), ScanPoint(160f, 20f), ScanPoint(60f, 20f))
        assertFalse(PageDetector.isPlausiblePage(skew, 200f * 30f))
    }
}
