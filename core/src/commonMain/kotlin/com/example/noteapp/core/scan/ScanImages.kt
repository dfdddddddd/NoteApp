package com.example.noteapp.core.scan

import kotlin.math.hypot

/** A point in image pixels. Not the document's [com.example.noteapp.core.doc] points: those are paper. */
data class ScanPoint(val x: Float, val y: Float) {
    fun distanceTo(other: ScanPoint): Float = hypot(x - other.x, y - other.y)
}

/**
 * The four corners of a page in a photograph, in the order a reader would walk them: top-left,
 * top-right, bottom-right, bottom-left. "Top" means nearest the top of the *photo*, so a page
 * photographed upside down is still returned the right way up in the photo and is not rotated.
 */
data class Quad(
    val topLeft: ScanPoint,
    val topRight: ScanPoint,
    val bottomRight: ScanPoint,
    val bottomLeft: ScanPoint,
) {
    val corners: List<ScanPoint> get() = listOf(topLeft, topRight, bottomRight, bottomLeft)

    fun withCorner(index: Int, point: ScanPoint): Quad = when (index) {
        0 -> copy(topLeft = point)
        1 -> copy(topRight = point)
        2 -> copy(bottomRight = point)
        3 -> copy(bottomLeft = point)
        else -> throw IndexOutOfBoundsException("a quad has four corners, not $index")
    }

    fun scaled(factor: Float): Quad = Quad(
        ScanPoint(topLeft.x * factor, topLeft.y * factor),
        ScanPoint(topRight.x * factor, topRight.y * factor),
        ScanPoint(bottomRight.x * factor, bottomRight.y * factor),
        ScanPoint(bottomLeft.x * factor, bottomLeft.y * factor),
    )

    /** Shoelace area. Positive for the clockwise order this class keeps. */
    val area: Float
        get() {
            var sum = 0f
            val c = corners
            for (i in c.indices) {
                val a = c[i]
                val b = c[(i + 1) % c.size]
                sum += a.x * b.y - b.x * a.y
            }
            return sum / 2f
        }

    /** True when every turn goes the same way: no bow-tie, no dent. */
    val isConvex: Boolean
        get() {
            val c = corners
            var sign = 0
            for (i in c.indices) {
                val a = c[i]
                val b = c[(i + 1) % c.size]
                val d = c[(i + 2) % c.size]
                val cross = (b.x - a.x) * (d.y - b.y) - (b.y - a.y) * (d.x - b.x)
                val s = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
                if (s == 0) return false
                if (sign == 0) sign = s else if (s != sign) return false
            }
            return true
        }

    /** The width a flattened page should have: its longer horizontal edge. */
    val flatWidth: Float get() = maxOf(topLeft.distanceTo(topRight), bottomLeft.distanceTo(bottomRight))

    /** The height a flattened page should have: its longer vertical edge. */
    val flatHeight: Float get() = maxOf(topLeft.distanceTo(bottomLeft), topRight.distanceTo(bottomRight))

    companion object {
        /** The whole frame, which is what "no page found" falls back to. */
        fun ofFrame(width: Int, height: Int, inset: Float = 0f): Quad = Quad(
            ScanPoint(inset, inset),
            ScanPoint(width - inset, inset),
            ScanPoint(width - inset, height - inset),
            ScanPoint(inset, height - inset),
        )
    }
}

/** A grey image, one byte per pixel (0 black, 255 white). What the page finder looks at. */
class GrayImage(val width: Int, val height: Int, val pixels: ByteArray) {
    init {
        require(width > 0 && height > 0) { "an image has to have pixels" }
        require(pixels.size == width * height) { "${pixels.size} bytes for ${width}x$height" }
    }

    operator fun get(x: Int, y: Int): Int = pixels[y * width + x].toInt() and 0xFF
}

/** A colour image, one `0xAARRGGBB` int per pixel, as Android's `Bitmap.getPixels` returns. */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(width > 0 && height > 0) { "an image has to have pixels" }
        require(pixels.size == width * height) { "${pixels.size} pixels for ${width}x$height" }
    }

    /**
     * A grey copy no larger than [maxEdge] on its longer side, and the factor to multiply its
     * coordinates by to get back to this image's.
     *
     * Averaged over each block rather than sampled, so a thin dark line is dimmer in the copy
     * instead of vanishing from it: finding a page is about large areas, and sampling aliases.
     */
    fun toGray(maxEdge: Int, channel: (Int) -> Int = ::luminance): Pair<GrayImage, Float> {
        val step = maxOf(1, (maxOf(width, height) + maxEdge - 1) / maxEdge)
        val w = maxOf(1, width / step)
        val h = maxOf(1, height / step)
        val out = ByteArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0
                var count = 0
                for (dy in 0 until step) {
                    val sy = y * step + dy
                    if (sy >= height) break
                    for (dx in 0 until step) {
                        val sx = x * step + dx
                        if (sx >= width) break
                        sum += channel(pixels[sy * width + sx])
                        count += 1
                    }
                }
                out[y * w + x] = (sum / count).toByte()
            }
        }
        return GrayImage(w, h, out) to step.toFloat()
    }

    companion object {
        /** Rec. 601 luma, in integer arithmetic. */
        fun luminance(argb: Int): Int {
            val r = (argb shr 16) and 0xFF
            val g = (argb shr 8) and 0xFF
            val b = argb and 0xFF
            return (r * 299 + g * 587 + b * 114) / 1000
        }
    }
}
