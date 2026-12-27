package com.example.noteapp.core.scan

import kotlin.math.hypot

/**
 * Where the image changes sharply, and which way: a Sobel gradient per pixel.
 *
 * The page finder's evidence. A sheet of paper on a desk is a closed outline of edges whatever the
 * colours either side of it are, which is what makes edges more dependable than brightness: on a
 * light desk, or under light that falls off across the frame, there is no single brightness that
 * separates paper from desk, but the edge between them is still there.
 */
class EdgeMap private constructor(
    val width: Int,
    val height: Int,
    /** Gradient strength. */
    val magnitude: FloatArray,
    /** Gradient direction, as a unit vector: perpendicular to the edge, pointing to the brighter side. */
    val nx: FloatArray,
    val ny: FloatArray,
    /** Above this a pixel counts as being on an edge. Chosen from the image's own statistics. */
    val threshold: Float,
) {
    fun isEdge(x: Int, y: Int): Boolean =
        x in 0 until width && y in 0 until height && magnitude[y * width + x] >= threshold

    companion object {
        /**
         * The least gradient that is ever an edge, so a flat image yields no edges at all. Low,
         * because a white sheet on a white table differs by a dozen grey levels and that edge is
         * still the one that matters; the noise-relative terms below keep texture out.
         */
        private const val FLOOR = 6f

        fun of(gray: GrayImage): EdgeMap {
            val w = gray.width
            val h = gray.height
            val smooth = PageDetector.boxBlur(gray, radius = 1)
            val magnitude = FloatArray(w * h)
            val nx = FloatArray(w * h)
            val ny = FloatArray(w * h)
            fun at(x: Int, y: Int) = smooth[x.coerceIn(0, w - 1), y.coerceIn(0, h - 1)].toFloat()
            for (y in 0 until h) for (x in 0 until w) {
                val gx = (at(x + 1, y - 1) + 2 * at(x + 1, y) + at(x + 1, y + 1)) -
                    (at(x - 1, y - 1) + 2 * at(x - 1, y) + at(x - 1, y + 1))
                val gy = (at(x - 1, y + 1) + 2 * at(x, y + 1) + at(x + 1, y + 1)) -
                    (at(x - 1, y - 1) + 2 * at(x, y - 1) + at(x + 1, y - 1))
                val m = hypot(gx, gy) / 4f
                val i = y * w + x
                magnitude[i] = m
                if (m > 0f) {
                    nx[i] = gx / (m * 4f)
                    ny[i] = gy / (m * 4f)
                }
            }
            return EdgeMap(w, h, magnitude, nx, ny, thresholdFor(magnitude))
        }

        /**
         * The edge threshold: well above the typical gradient of the image (texture, noise, grain),
         * which is estimated from its upper quantiles, and never below [FLOOR].
         */
        private fun thresholdFor(magnitude: FloatArray): Float {
            val histogram = IntArray(256)
            for (m in magnitude) histogram[m.toInt().coerceIn(0, 255)] += 1
            fun quantile(q: Float): Float {
                val target = (magnitude.size * q).toInt()
                var seen = 0
                for (i in histogram.indices) {
                    seen += histogram[i]
                    if (seen >= target) return i.toFloat()
                }
                return 255f
            }
            // The median gradient is the image's texture and noise; an edge is well above it. Not
            // taken from the strong end of the distribution: dense text puts a great many strong
            // gradients there, and a threshold pulled up by the text loses the faint edge of a white
            // sheet on a white table, which is the one edge that matters.
            val typical = quantile(0.5f)
            return maxOf(FLOOR, typical * 3f)
        }
    }
}
