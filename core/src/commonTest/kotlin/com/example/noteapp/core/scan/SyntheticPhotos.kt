package com.example.noteapp.core.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Builds photographs of paper for the scanner's tests, so nothing depends on a real camera. */
object SyntheticPhotos {
    const val DESK = 0xFF282828.toInt()
    const val PAPER = 0xFFF2F2F2.toInt()
    const val INK = 0xFF202020.toInt()

    fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    /** True when ([x], [y]) is inside the convex [quad], whichever way its corners wind. */
    fun inside(quad: Quad, x: Float, y: Float): Boolean {
        var sign = 0
        val c = quad.corners
        for (i in c.indices) {
            val a = c[i]
            val b = c[(i + 1) % 4]
            val cross = (b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)
            val s = if (cross > 0f) 1 else if (cross < 0f) -1 else 0
            if (s != 0) { if (sign == 0) sign = s else if (s != sign) return false }
        }
        return true
    }

    /**
     * A desk with a page on it. [shade] scales the page's brightness by position (1 = unshaded), so
     * a shadow or a window's glare can be painted across it. [ink] is where text is, as fractions
     * of the quad's bounding box, and is painted on the page.
     */
    fun photo(
        width: Int,
        height: Int,
        page: Quad,
        shade: (Float, Float) -> Float = { _, _ -> 1f },
        ink: List<FloatArray> = emptyList(),
        paper: Int = PAPER,
        inkColour: Int = INK,
        desk: Int = DESK,
    ): ArgbImage {
        val minX = page.corners.minOf { it.x }
        val maxX = page.corners.maxOf { it.x }
        val minY = page.corners.minOf { it.y }
        val maxY = page.corners.maxOf { it.y }
        val pixels = IntArray(width * height)
        for (y in 0 until height) for (x in 0 until width) {
            val fx = x + 0.5f
            val fy = y + 0.5f
            var colour = desk
            if (inside(page, fx, fy)) {
                val u = (fx - minX) / (maxX - minX)
                val v = (fy - minY) / (maxY - minY)
                val isInk = ink.any { u >= it[0] && u <= it[2] && v >= it[1] && v <= it[3] }
                val base = if (isInk) inkColour else paper
                val k = shade(fx, fy)
                colour = rgb(
                    (((base shr 16) and 0xFF) * k).toInt().coerceIn(0, 255),
                    (((base shr 8) and 0xFF) * k).toInt().coerceIn(0, 255),
                    ((base and 0xFF) * k).toInt().coerceIn(0, 255),
                )
            }
            pixels[y * width + x] = colour
        }
        return ArgbImage(width, height, pixels)
    }

    fun rectangle(left: Float, top: Float, right: Float, bottom: Float) = Quad(
        ScanPoint(left, top), ScanPoint(right, top), ScanPoint(right, bottom), ScanPoint(left, bottom),
    )

    /** [quad] turned by [degrees] about its centre. */
    fun rotated(quad: Quad, degrees: Float): Quad {
        val cx = quad.corners.sumOf { it.x.toDouble() }.toFloat() / 4f
        val cy = quad.corners.sumOf { it.y.toDouble() }.toFloat() / 4f
        val r = degrees.toDouble() / 180.0 * PI
        fun turn(p: ScanPoint) = ScanPoint(
            cx + (p.x - cx) * cos(r).toFloat() - (p.y - cy) * sin(r).toFloat(),
            cy + (p.x - cx) * sin(r).toFloat() + (p.y - cy) * cos(r).toFloat(),
        )
        return Quad(turn(quad.topLeft), turn(quad.topRight), turn(quad.bottomRight), turn(quad.bottomLeft))
    }

    fun closeTo(a: ScanPoint, b: ScanPoint, tolerance: Float): Boolean =
        abs(a.x - b.x) <= tolerance && abs(a.y - b.y) <= tolerance
}

/**
 * Photographs closer to what a phone takes than [SyntheticPhotos.photo]: a desk with texture and
 * colour, uneven light, glare, sensor noise, soft edges, and sometimes something else bright in
 * the frame. Deterministic for a given seed, so a failure can be reproduced.
 */
object RealisticPhotos {
    enum class Desk { DARK_WOOD, LIGHT_WOOD, GREY_LAMINATE, SPECKLED_STONE, WHITE_TABLE, DARK_CLOTH }

    class Scene(
        val page: Quad,
        val desk: Desk,
        val seed: Int = 1,
        /** Light falling off from one side, as a fraction lost at the far edge. */
        val falloff: Float = 0.25f,
        val noise: Float = 6f,
        val glare: Boolean = false,
        /** A bright object - a phone, a mug, another sheet - partly in the frame. */
        val distractor: Quad? = null,
        val textLines: Int = 8,
        val paper: Int = SyntheticPhotos.rgb(238, 236, 228),
    )

    private fun deskColour(desk: Desk, x: Float, y: Float, random: kotlin.random.Random): Triple<Float, Float, Float> {
        fun grain(base: Triple<Float, Float, Float>, amount: Float): Triple<Float, Float, Float> {
            val g = (kotlin.math.sin(y * 0.09f + kotlin.math.sin(x * 0.013f) * 4f) * 0.5f + 0.5f) * amount
            return Triple(base.first - g, base.second - g * 0.8f, base.third - g * 0.6f)
        }
        return when (desk) {
            Desk.DARK_WOOD -> grain(Triple(110f, 72f, 45f), 30f)
            Desk.LIGHT_WOOD -> grain(Triple(205f, 165f, 120f), 35f)
            Desk.GREY_LAMINATE -> Triple(180f, 180f, 176f)
            Desk.SPECKLED_STONE -> {
                val v = if (random.nextFloat() < 0.18f) 80f + random.nextFloat() * 60f else 150f + random.nextFloat() * 40f
                Triple(v, v, v * 0.97f)
            }
            Desk.WHITE_TABLE -> Triple(222f, 222f, 224f)
            Desk.DARK_CLOTH -> Triple(40f, 46f, 60f)
        }
    }

    /** The inverse of a 3x3 matrix in row order. */
    private fun invert(m: DoubleArray): DoubleArray {
        val (a, b, c) = Triple(m[0], m[1], m[2])
        val (d, e, f) = Triple(m[3], m[4], m[5])
        val (g, h, i) = Triple(m[6], m[7], m[8])
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        return doubleArrayOf(
            (e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
            (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det,
        )
    }

    fun render(scene: Scene, width: Int = 480, height: Int = 360): ArgbImage {
        val random = kotlin.random.Random(scene.seed)
        val pixels = IntArray(width * height)
        // Text is laid out on the page and goes through the same perspective as the paper, with
        // margins - as on a real sheet - so it never crosses the sheet's own edge.
        val toPage = invert(PerspectiveWarp.homography(scene.page, 1f, 1f)!!)
        val glareX = width * 0.65f
        val glareY = height * 0.35f
        for (y in 0 until height) for (x in 0 until width) {
            // Soft edges: four samples per pixel.
            var r = 0f
            var g = 0f
            var b = 0f
            for (sy in 0..1) for (sx in 0..1) {
                val fx = x + 0.25f + sx * 0.5f
                val fy = y + 0.25f + sy * 0.5f
                val colour = when {
                    SyntheticPhotos.inside(scene.page, fx, fy) -> {
                        val w = toPage[6] * fx + toPage[7] * fy + toPage[8]
                        val u = ((toPage[0] * fx + toPage[1] * fy + toPage[2]) / w).toFloat()
                        val v = ((toPage[3] * fx + toPage[4] * fy + toPage[5]) / w).toFloat()
                        val line = (0 until scene.textLines).any { i ->
                            val top = 0.12f + i * 0.09f
                            v in top..(top + 0.025f) && u in 0.12f..(0.88f - (i % 3) * 0.12f) &&
                                ((u * 60f).toInt() % 5 != 0)
                        }
                        if (line) Triple(40f, 40f, 48f) else Triple(
                            ((scene.paper shr 16) and 0xFF).toFloat(),
                            ((scene.paper shr 8) and 0xFF).toFloat(),
                            (scene.paper and 0xFF).toFloat(),
                        )
                    }
                    scene.distractor != null && SyntheticPhotos.inside(scene.distractor, fx, fy) -> Triple(245f, 245f, 245f)
                    else -> deskColour(scene.desk, fx, fy, random)
                }
                r += colour.first; g += colour.second; b += colour.third
            }
            r /= 4f; g /= 4f; b /= 4f
            var light = 1f - scene.falloff * (x.toFloat() / width)
            if (scene.glare) {
                val d = kotlin.math.hypot(x - glareX, y - glareY) / (width * 0.18f)
                light += 0.35f * kotlin.math.exp(-d * d)
            }
            fun channel(v: Float): Int = (v * light + (random.nextFloat() - 0.5f) * 2f * scene.noise).toInt().coerceIn(0, 255)
            pixels[y * width + x] = SyntheticPhotos.rgb(channel(r), channel(g), channel(b))
        }
        return ArgbImage(width, height, pixels)
    }
}
