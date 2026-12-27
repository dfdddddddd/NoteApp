package com.example.noteapp.core.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * How well a candidate outline fits a page in the image.
 *
 * Every candidate - from straight lines, from bright regions - is judged by the same measure, so
 * the finder can try many and keep the best. The measure is mostly **edge support**: walk each side,
 * and count the places where there is an edge right there, running the same way as the side. A true
 * page scores high on all four sides; an outline that cuts across the desk scores low on the side
 * that has no edge under it, and the weakest side is weighted as much as the average so one good
 * side cannot carry three bad ones. Paper being brighter than what is just outside it, and the
 * outline being large, are small extra credit - enough to prefer the sheet over a printed box on
 * it, not enough to outvote the edges.
 */
object QuadScorer {

    class Score(
        val edges: Float,
        val weakestSide: Float,
        val contrast: Float,
        val total: Float,
        /** Sides that lie on a real edge inside the photo, rather than along its frame. */
        val realSides: Int = 0,
    )

    /**
     * Within this distance of the frame, a side along it counts as mostly supported: the page runs
     * off the photo, which is common with a phone held close. Generous, because the detector's rule
     * that at least two sides lie on real edges is what keeps "the whole frame" from being a page.
     */
    private const val FRAME_MARGIN = 3f
    private const val FRAME_SUPPORT = 0.75f

    /** How far either side of an outline's side brightness is compared, in pixels. */
    private val CONTRAST_OFFSETS = floatArrayOf(6f, 11f, 16f)

    /** A step this many grey levels from paper to surroundings counts as fully convincing. */
    private const val CONTRAST_SCALE = 20f

    /** What a side along the frame contributes, having nothing outside it to compare. */
    private const val NEUTRAL_CONTRAST = 10f

    fun score(quad: Quad, edges: EdgeMap, gray: GrayImage): Score {
        val corners = quad.corners
        val cx = corners.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = corners.sumOf { it.y.toDouble() }.toFloat() / 4f
        val sides = FloatArray(4)
        val sideContrast = FloatArray(4)
        var realSides = 0
        for (s in 0 until 4) {
            val a = corners[s]
            val b = corners[(s + 1) % 4]
            val length = hypot(b.x - a.x, b.y - a.y)
            if (length < 1f) return Score(0f, 0f, 0f, 0f)
            val ux = (b.x - a.x) / length
            val uy = (b.y - a.y) / length
            // The side's normal, turned to point into the page.
            var nx = -uy
            var ny = ux
            val mx = (a.x + b.x) / 2f
            val my = (a.y + b.y) / 2f
            if ((cx - mx) * nx + (cy - my) * ny < 0f) { nx = -nx; ny = -ny }

            val samples = (length / 2f).toInt().coerceAtLeast(8)
            var frameSupport = 0f
            var counted = 0
            var alongFrame = 0
            // Support counted separately for edges facing into the outline and out of it: a real
            // side faces one way all along, so an outline whose side is stitched together from two
            // different edges - a page's and a neighbouring sheet's - gets credit for one of them.
            var facingIn = 0
            var facingOut = 0
            var contrastSum = 0f
            var contrastCount = 0
            for (k in 0 until samples) {
                // Leave out the ends, where a rounded or cut corner says nothing about the side.
                val t = 0.06f + 0.88f * (k + 0.5f) / samples
                val px = a.x + (b.x - a.x) * t
                val py = a.y + (b.y - a.y) * t
                if (!inside(px, py, edges)) continue
                counted += 1
                if (alongFrame(px, py, ux, uy, edges)) {
                    frameSupport += FRAME_SUPPORT
                    alongFrame += 1
                    continue
                }
                when (supported(px, py, nx, ny, edges)) {
                    1 -> facingIn += 1
                    -1 -> facingOut += 1
                }
                // Compared at several distances and the smallest step kept. The edge of a sheet has
                // desk beyond it at every distance; a line of text has paper again just past its
                // ink, at a distance that depends on how tall the text is - so one fixed distance
                // can land on the ink and make a text line look like the edge of the page.
                var step = Int.MAX_VALUE
                for (offset in CONTRAST_OFFSETS) {
                    val inner = sample(gray, px + nx * offset, py + ny * offset)
                    val outer = sample(gray, px - nx * offset, py - ny * offset)
                    if (inner >= 0 && outer >= 0) step = minOf(step, inner - outer)
                }
                if (step != Int.MAX_VALUE) {
                    contrastSum += step
                    contrastCount += 1
                }
            }
            // A side that is mostly off the frame has nothing to say for itself; treat as the frame.
            val realSupport = maxOf(facingIn, facingOut)
            sides[s] = if (counted < samples / 3) FRAME_SUPPORT else (frameSupport + realSupport) / counted
            if (counted >= samples / 3 && alongFrame < counted / 2 && realSupport >= (counted - alongFrame) / 2) realSides += 1
            // Likewise a side along the frame has no outside to compare with: neutral.
            sideContrast[s] = if (contrastCount < samples / 3) NEUTRAL_CONTRAST else contrastSum / contrastCount
        }
        val mean = sides.average().toFloat()
        val weakest = sides.min()
        val edgeScore = 0.5f * mean + 0.5f * weakest
        // The weakest side's step from paper to surroundings: an outline with one side on a line of
        // text, rather than on the edge of the sheet, has almost none there.
        val contrast = (sideContrast.min() / CONTRAST_SCALE).coerceIn(-1f, 1f)
        val areaFraction = (abs(quad.area) / (edges.width * edges.height)).coerceIn(0f, 1f)
        return Score(edgeScore, weakest, contrast, edgeScore + 0.3f * contrast + 0.12f * areaFraction, realSides)
    }

    /**
     * Whether an edge runs along the side within two pixels of it: 1 if its gradient points into
     * the outline (brighter inside), -1 if out of it, 0 if there is none.
     */
    private fun supported(px: Float, py: Float, nx: Float, ny: Float, edges: EdgeMap): Int {
        for (d in -2..2) {
            val x = (px + nx * d).roundToInt()
            val y = (py + ny * d).roundToInt()
            if (!edges.isEdge(x, y)) continue
            val i = y * edges.width + x
            val facing = edges.nx[i] * nx + edges.ny[i] * ny
            if (facing >= 0.8f) return 1
            if (facing <= -0.8f) return -1
        }
        return 0
    }

    private fun alongFrame(px: Float, py: Float, ux: Float, uy: Float, edges: EdgeMap): Boolean {
        val nearVertical = abs(ux) < 0.2f && (px <= FRAME_MARGIN || px >= edges.width - 1 - FRAME_MARGIN)
        val nearHorizontal = abs(uy) < 0.2f && (py <= FRAME_MARGIN || py >= edges.height - 1 - FRAME_MARGIN)
        return nearVertical || nearHorizontal
    }

    private fun inside(x: Float, y: Float, edges: EdgeMap) =
        x >= 0f && y >= 0f && x <= edges.width - 1f && y <= edges.height - 1f

    private fun sample(gray: GrayImage, x: Float, y: Float): Int {
        val ix = x.roundToInt()
        val iy = y.roundToInt()
        if (ix !in 0 until gray.width || iy !in 0 until gray.height) return -1
        return gray[ix, iy]
    }
}
