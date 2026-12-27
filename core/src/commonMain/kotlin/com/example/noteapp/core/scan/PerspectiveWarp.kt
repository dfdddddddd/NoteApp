package com.example.noteapp.core.scan

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Turns a photographed page back into a flat rectangle.
 *
 * Each output pixel is traced back through a homography - the eight-number map that takes a
 * rectangle to any four-sided shape seen in perspective - to a position in the photo, and the photo
 * is sampled there with bilinear filtering. Sampling *backwards* is what leaves no holes.
 */
object PerspectiveWarp {

    /**
     * The 3x3 map (with its last entry fixed at 1) taking the rectangle `(0,0)..(width,height)` onto
     * [quad], or null when the corners are degenerate and no such map exists.
     */
    fun homography(quad: Quad, width: Float, height: Float): DoubleArray? {
        val dst = listOf(
            0.0 to 0.0, width.toDouble() to 0.0, width.toDouble() to height.toDouble(), 0.0 to height.toDouble(),
        )
        val src = quad.corners
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val (u, v) = dst[i]
            val x = src[i].x.toDouble()
            val y = src[i].y.toDouble()
            a[2 * i] = doubleArrayOf(u, v, 1.0, 0.0, 0.0, 0.0, -u * x, -v * x, x)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, u, v, 1.0, -u * y, -v * y, y)
        }
        val solution = solve(a) ?: return null
        return doubleArrayOf(
            solution[0], solution[1], solution[2],
            solution[3], solution[4], solution[5],
            solution[6], solution[7], 1.0,
        )
    }

    /** Gaussian elimination with partial pivoting on an augmented 8x9 matrix. */
    private fun solve(m: Array<DoubleArray>): DoubleArray? {
        val n = m.size
        for (column in 0 until n) {
            var pivot = column
            for (row in column + 1 until n) if (abs(m[row][column]) > abs(m[pivot][column])) pivot = row
            if (abs(m[pivot][column]) < 1e-10) return null
            val swap = m[column]; m[column] = m[pivot]; m[pivot] = swap
            for (row in column + 1 until n) {
                val factor = m[row][column] / m[column][column]
                for (k in column until n + 1) m[row][k] -= factor * m[column][k]
            }
        }
        val x = DoubleArray(n)
        for (row in n - 1 downTo 0) {
            var sum = m[row][n]
            for (k in row + 1 until n) sum -= m[row][k] * x[k]
            x[row] = sum / m[row][row]
        }
        return x
    }

    /**
     * The page inside [quad], flattened to [outWidth] x [outHeight] pixels. Null when the corners
     * are degenerate.
     */
    fun flatten(source: ArgbImage, quad: Quad, outWidth: Int, outHeight: Int): ArgbImage? {
        require(outWidth > 0 && outHeight > 0) { "an output has to have pixels" }
        val h = homography(quad, outWidth.toFloat(), outHeight.toFloat()) ?: return null
        val out = IntArray(outWidth * outHeight)
        for (j in 0 until outHeight) {
            val v = j + 0.5
            for (i in 0 until outWidth) {
                val u = i + 0.5
                val w = h[6] * u + h[7] * v + 1.0
                val x = (h[0] * u + h[1] * v + h[2]) / w - 0.5
                val y = (h[3] * u + h[4] * v + h[5]) / w - 0.5
                out[j * outWidth + i] = sample(source, x, y)
            }
        }
        return ArgbImage(outWidth, outHeight, out)
    }

    /** The size a flattened page should be: the quad's own edge lengths, capped at [maxEdge]. */
    fun outputSize(quad: Quad, maxEdge: Int): Pair<Int, Int> {
        val width = quad.flatWidth.coerceAtLeast(1f)
        val height = quad.flatHeight.coerceAtLeast(1f)
        val scale = minOf(1f, maxEdge / maxOf(width, height))
        return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
    }

    private fun sample(image: ArgbImage, x: Double, y: Double): Int {
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = (x - x0).toFloat()
        val fy = (y - y0).toFloat()
        fun at(px: Int, py: Int): Int =
            image.pixels[py.coerceIn(0, image.height - 1) * image.width + px.coerceIn(0, image.width - 1)]
        val p00 = at(x0, y0)
        val p10 = at(x0 + 1, y0)
        val p01 = at(x0, y0 + 1)
        val p11 = at(x0 + 1, y0 + 1)
        fun channel(shift: Int): Int {
            val a = (p00 shr shift) and 0xFF
            val b = (p10 shr shift) and 0xFF
            val c = (p01 shr shift) and 0xFF
            val d = (p11 shr shift) and 0xFF
            val top = a + (b - a) * fx
            val bottom = c + (d - c) * fx
            return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}
