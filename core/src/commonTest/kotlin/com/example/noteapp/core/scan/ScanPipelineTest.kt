package com.example.noteapp.core.scan

import com.example.noteapp.core.scan.SyntheticPhotos.closeTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScanPipelineTest {

    private val page = Quad(ScanPoint(80f, 50f), ScanPoint(320f, 40f), ScanPoint(370f, 270f), ScanPoint(30f, 260f))

    private fun photo(): ArgbImage {
        val lines = (0 until 6).map { floatArrayOf(0.25f, 0.2f + it * 0.12f, 0.75f, 0.26f + it * 0.12f) }
        return SyntheticPhotos.photo(
            400, 300, page, ink = lines,
            shade = { x, _ -> 1f - 0.35f * x / 400f },
        )
    }

    @Test
    fun theCornersStartWhereThePageIs() {
        val found = ScanPipeline.initialCorners(photo())

        for (corner in page.corners) {
            assertTrue(found.corners.any { closeTo(it, corner, 6f) }, "no corner near $corner in ${found.corners}")
        }
    }

    @Test
    fun withNoPageTheFrameIsOfferedForTheUserToAdjust() {
        val empty = ArgbImage(400, 300, IntArray(400 * 300) { SyntheticPhotos.DESK })

        val found = ScanPipeline.initialCorners(empty)

        assertEquals(Quad.ofFrame(400, 300, inset = 15f), found)
    }

    @Test
    fun aFinishedScanIsPaperToTheEdgeWithTheDeskCroppedOut() {
        val photo = photo()
        val corners = ScanPipeline.initialCorners(photo)

        val scan = assertNotNull(ScanPipeline.process(photo, corners, ScanFilter.DOCUMENT))

        // The outer ring is paper, not desk: allow a few stray pixels from the cut.
        var edgePixels = 0
        var dark = 0
        for (x in 0 until scan.width) for (y in listOf(2, scan.height - 3)) {
            edgePixels += 1; if (((scan.pixels[y * scan.width + x] shr 16) and 0xFF) < 128) dark += 1
        }
        for (y in 0 until scan.height) for (x in listOf(2, scan.width - 3)) {
            edgePixels += 1; if (((scan.pixels[y * scan.width + x] shr 16) and 0xFF) < 128) dark += 1
        }
        assertTrue(dark * 20 <= edgePixels, "$dark of $edgePixels border pixels are dark: the desk is in the scan")
    }

    @Test
    fun theFinishedScanHasThePagesAspectNotThePhotos() {
        val corners = ScanPipeline.initialCorners(photo())
        val scan = assertNotNull(ScanPipeline.process(photo(), corners, ScanFilter.ORIGINAL))
        val aspect = scan.width.toFloat() / scan.height
        // Edges are about 340 wide and 220 tall.
        assertTrue(aspect in 1.4f..1.7f, "aspect $aspect")
    }

    @Test
    fun degenerateCornersGiveNoScan() {
        val line = Quad(ScanPoint(0f, 0f), ScanPoint(10f, 10f), ScanPoint(20f, 20f), ScanPoint(30f, 30f))
        assertNull(ScanPipeline.process(photo(), line, ScanFilter.DOCUMENT))
    }

    @Test
    fun aLargePhotoIsHeldToTheCap() {
        val big = ArgbImage(1200, 900, IntArray(1200 * 900) { SyntheticPhotos.PAPER })
        val scan = assertNotNull(
            ScanPipeline.process(big, Quad.ofFrame(1200, 900), ScanFilter.ORIGINAL, maxEdge = 600),
        )
        assertEquals(600 to 450, scan.width to scan.height)
    }
}
