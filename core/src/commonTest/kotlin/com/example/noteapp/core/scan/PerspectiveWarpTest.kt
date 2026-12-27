package com.example.noteapp.core.scan

import com.example.noteapp.core.scan.SyntheticPhotos.rectangle
import com.example.noteapp.core.scan.SyntheticPhotos.rgb
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PerspectiveWarpTest {

    private fun apply(h: DoubleArray, u: Double, v: Double): Pair<Double, Double> {
        val w = h[6] * u + h[7] * v + 1.0
        return ((h[0] * u + h[1] * v + h[2]) / w) to ((h[3] * u + h[4] * v + h[5]) / w)
    }

    @Test
    fun theMapTakesTheRectangleCornersToTheQuadCorners() {
        val quad = Quad(ScanPoint(30f, 20f), ScanPoint(310f, 10f), ScanPoint(350f, 270f), ScanPoint(10f, 250f))
        val h = assertNotNull(PerspectiveWarp.homography(quad, 200f, 100f))

        val expected = listOf(
            (0.0 to 0.0) to quad.topLeft, (200.0 to 0.0) to quad.topRight,
            (200.0 to 100.0) to quad.bottomRight, (0.0 to 100.0) to quad.bottomLeft,
        )
        for ((rect, corner) in expected) {
            val (x, y) = apply(h, rect.first, rect.second)
            assertEquals(corner.x.toDouble(), x, 1e-3, "x of ${rect}")
            assertEquals(corner.y.toDouble(), y, 1e-3, "y of ${rect}")
        }
    }

    @Test
    fun cornersThatDoNotFormAQuadHaveNoMap() {
        val line = Quad(ScanPoint(0f, 0f), ScanPoint(10f, 10f), ScanPoint(20f, 20f), ScanPoint(30f, 30f))
        assertNull(PerspectiveWarp.homography(line, 100f, 100f))
        assertNull(PerspectiveWarp.flatten(ArgbImage(40, 40, IntArray(1600)), line, 10, 10))
    }

    /** Cutting an upright rectangle out is a crop: the pixels come back unchanged. */
    @Test
    fun anUprightQuadIsACrop() {
        val source = IntArray(100 * 80) { rgb(it % 100 * 2, it / 100 * 3, 7) }
        val photo = ArgbImage(100, 80, source)

        val out = assertNotNull(PerspectiveWarp.flatten(photo, rectangle(20f, 10f, 70f, 50f), 50, 40))

        for ((x, y) in listOf(0 to 0, 49 to 0, 0 to 39, 49 to 39, 25 to 20)) {
            assertEquals(photo.pixels[(10 + y) * 100 + 20 + x], out.pixels[y * 50 + x], "pixel ($x,$y)")
        }
    }

    // A pattern with a different colour in each quadrant and a stripe, defined by (u, v) in 0..1.
    private fun pattern(u: Double, v: Double): Int = when {
        u in 0.46..0.54 -> rgb(20, 20, 20)
        u < 0.5 && v < 0.5 -> rgb(220, 40, 40)
        u >= 0.5 && v < 0.5 -> rgb(40, 200, 40)
        u < 0.5 -> rgb(40, 40, 220)
        else -> rgb(230, 200, 30)
    }

    private fun invert(m: DoubleArray): DoubleArray {
        val (a, b, c, d, e, f, g, h, i) = m.toList()
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        return doubleArrayOf(
            (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
            (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det,
        )
    }

    private operator fun <T> List<T>.component6() = this[5]
    private operator fun <T> List<T>.component7() = this[6]
    private operator fun <T> List<T>.component8() = this[7]
    private operator fun <T> List<T>.component9() = this[8]

    /** The pattern as a camera would see it: through the same kind of map, but built independently. */
    private fun photographed(quad: Quad, width: Int, height: Int, patternW: Int, patternH: Int): ArgbImage {
        val forward = assertNotNull(PerspectiveWarp.homography(quad, patternW.toFloat(), patternH.toFloat()))
        val back = invert(forward)
        val pixels = IntArray(width * height) { SyntheticPhotos.DESK }
        for (y in 0 until height) for (x in 0 until width) {
            val px = x + 0.5
            val py = y + 0.5
            val w = back[6] * px + back[7] * py + back[8]
            val u = (back[0] * px + back[1] * py + back[2]) / w / patternW
            val v = (back[3] * px + back[4] * py + back[5]) / w / patternH
            if (u in 0.0..1.0 && v in 0.0..1.0) pixels[y * width + x] = pattern(u, v)
        }
        return ArgbImage(width, height, pixels)
    }

    @Test
    fun aPhotographedPatternComesBackFlat() {
        val quad = Quad(ScanPoint(70f, 40f), ScanPoint(330f, 30f), ScanPoint(380f, 270f), ScanPoint(30f, 260f))
        val photo = photographed(quad, 400, 300, 300, 200)

        val flat = assertNotNull(PerspectiveWarp.flatten(photo, quad, 300, 200))

        var wrong = 0
        var checked = 0
        for (y in 4 until 196 step 3) for (x in 4 until 296 step 3) {
            val u = (x + 0.5) / 300
            val v = (y + 0.5) / 200
            // Stay clear of the boundaries, where a pixel straddles two colours.
            if (abs(u - 0.5) < 0.06 || abs(v - 0.5) < 0.04) continue
            checked += 1
            if (flat.pixels[y * 300 + x] != pattern(u, v)) wrong += 1
        }
        assertTrue(wrong * 100 <= checked, "$wrong of $checked samples differ from the pattern")
    }

    @Test
    fun theOutputSizeFollowsTheLongerEdges() {
        val quad = Quad(ScanPoint(0f, 0f), ScanPoint(300f, 0f), ScanPoint(320f, 200f), ScanPoint(0f, 190f))
        val (w, h) = PerspectiveWarp.outputSize(quad, maxEdge = 10_000)
        assertTrue(abs(w - quad.flatWidth) <= 1f, "width $w for edges up to ${quad.flatWidth}")
        assertTrue(abs(h - quad.flatHeight) <= 1f, "height $h for edges up to ${quad.flatHeight}")
    }

    @Test
    fun theOutputIsCappedAndKeepsItsShape() {
        val quad = rectangle(0f, 0f, 4000f, 3000f)
        val (w, h) = PerspectiveWarp.outputSize(quad, maxEdge = 1000)
        assertEquals(1000, w)
        assertEquals(750, h)
    }

    @Test
    fun aSmallPageIsNotBlownUp() {
        val (w, h) = PerspectiveWarp.outputSize(rectangle(0f, 0f, 200f, 100f), maxEdge = 2480)
        assertEquals(200 to 100, w to h)
    }

    @Test
    fun aQuadReachingPastTheEdgeOfThePhotoDoesNotCrash() {
        val photo = ArgbImage(50, 50, IntArray(2500) { rgb(100, 100, 100) })
        val quad = Quad(ScanPoint(-20f, -20f), ScanPoint(80f, -10f), ScanPoint(90f, 90f), ScanPoint(-10f, 70f))

        val out = assertNotNull(PerspectiveWarp.flatten(photo, quad, 40, 40))

        assertEquals(1600, out.pixels.size)
    }
}
