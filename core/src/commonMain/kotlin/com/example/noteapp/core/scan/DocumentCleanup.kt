package com.example.noteapp.core.scan

import kotlin.math.roundToInt

/** What a scan looks like when it is finished. */
enum class ScanFilter {
    /** As photographed, only straightened. */
    ORIGINAL,

    /** Shadows and paper tint removed, so the paper is white and the ink keeps its colour. */
    DOCUMENT,

    /** Pure black on pure white: smallest, and the best photocopy. Loses colour and pencil. */
    BLACK_AND_WHITE,
}

/**
 * Making a photographed page look like a scan.
 *
 * ## Dividing by the paper
 *
 * A photograph of a page is the page multiplied by the light: shadows, a bright window on one side,
 * a yellow lamp. If the light on each spot can be estimated, dividing it out leaves the page. The
 * light is estimated from the paper itself - the brightest nearby value - by a morphological
 * closing (a max filter to erase the dark ink, then a blur to smooth the result) on a copy a
 * fraction of the size, which is both cheap and what makes the estimate smooth.
 *
 * The estimate is made **per colour channel**, which is what removes a yellow lamp's tint along with
 * a shadow. It does not grey out coloured ink: the closing finds the *paper* in each channel, and a
 * red pen is distinct from paper in the green and blue channels however each is divided, so it
 * stays red. (Dividing every channel by one luminance estimate leaves the paper's tint in place,
 * which a test caught.)
 */
object DocumentCleanup {
    /** Below this level of the evened-out image is ink; above it is paper. For [ScanFilter.BLACK_AND_WHITE]. */
    const val BLACK_AND_WHITE_THRESHOLD: Float = 0.62f

    /** The estimate shrinks the image until its longer side is about this. */
    private const val ESTIMATE_EDGE = 96

    /** Levels applied after dividing: paper (about 1.0) goes to white, a little noise to black. */
    private const val BLACK_POINT = 0.10f
    private const val WHITE_POINT = 0.92f

    fun apply(image: ArgbImage, filter: ScanFilter): ArgbImage = when (filter) {
        ScanFilter.ORIGINAL -> image
        ScanFilter.DOCUMENT -> evenOut(image)
        ScanFilter.BLACK_AND_WHITE -> threshold(evenOut(image))
    }

    /** The page with its lighting divided out. */
    fun evenOut(image: ArgbImage): ArgbImage {
        val red = estimateLight(image) { (it shr 16) and 0xFF }
        val green = estimateLight(image) { (it shr 8) and 0xFF }
        val blue = estimateLight(image) { it and 0xFF }
        val out = IntArray(image.pixels.size)
        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val p = image.pixels[y * image.width + x]
                fun channel(shift: Int, light: Light): Int {
                    val value = ((p shr shift) and 0xFF) / light.at(x, y).coerceAtLeast(MIN_LIGHT)
                    val levelled = ((value - BLACK_POINT) / (WHITE_POINT - BLACK_POINT)).coerceIn(0f, 1f)
                    return (levelled * 255f).roundToInt()
                }
                out[y * image.width + x] =
                    (0xFF shl 24) or (channel(16, red) shl 16) or (channel(8, green) shl 8) or channel(0, blue)
            }
        }
        return ArgbImage(image.width, image.height, out)
    }

    /** Black where the luminance is below [BLACK_AND_WHITE_THRESHOLD], white elsewhere. */
    fun threshold(image: ArgbImage): ArgbImage {
        val cut = (BLACK_AND_WHITE_THRESHOLD * 255f).roundToInt()
        val out = IntArray(image.pixels.size) {
            if (ArgbImage.luminance(image.pixels[it]) < cut) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        return ArgbImage(image.width, image.height, out)
    }

    private const val MIN_LIGHT = 16f

    /** The estimated light over the image, held small and sampled bilinearly. */
    private class Light(val width: Int, val height: Int, val values: FloatArray, val sx: Float, val sy: Float) {
        fun at(x: Int, y: Int): Float {
            val fx = ((x + 0.5f) / sx - 0.5f).coerceIn(0f, (width - 1).toFloat())
            val fy = ((y + 0.5f) / sy - 0.5f).coerceIn(0f, (height - 1).toFloat())
            val x0 = fx.toInt()
            val y0 = fy.toInt()
            val x1 = minOf(width - 1, x0 + 1)
            val y1 = minOf(height - 1, y0 + 1)
            val tx = fx - x0
            val ty = fy - y0
            val top = values[y0 * width + x0] * (1 - tx) + values[y0 * width + x1] * tx
            val bottom = values[y1 * width + x0] * (1 - tx) + values[y1 * width + x1] * tx
            return top * (1 - ty) + bottom * ty
        }
    }

    private fun estimateLight(image: ArgbImage, channel: (Int) -> Int): Light {
        val (small, factor) = image.toGray(ESTIMATE_EDGE, channel)
        val w = small.width
        val h = small.height
        // Erase the ink: a max filter wide enough to span a stroke, applied twice.
        var current = FloatArray(w * h) { (small.pixels[it].toInt() and 0xFF).toFloat() }
        repeat(2) { current = maxFilter(current, w, h) }
        // Then smooth, so the estimate follows the light and not the leftover texture.
        repeat(2) { current = meanFilter(current, w, h) }
        return Light(w, h, current, 1f / factor, 1f / factor)
    }

    private fun maxFilter(src: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            var best = 0f
            for (dy in -1..1) for (dx in -1..1) {
                val v = src[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]
                if (v > best) best = v
            }
            out[y * w + x] = best
        }
        return out
    }

    private fun meanFilter(src: FloatArray, w: Int, h: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0f
            for (dy in -1..1) for (dx in -1..1) {
                sum += src[(y + dy).coerceIn(0, h - 1) * w + (x + dx).coerceIn(0, w - 1)]
            }
            out[y * w + x] = sum / 9f
        }
        return out
    }
}

/** From a photograph and four corners to a finished page. */
object ScanPipeline {
    const val DEFAULT_MAX_EDGE: Int = 2480 // A4 at 300 dpi, on its long side

    /** Null when the corners are degenerate. */
    fun process(
        photo: ArgbImage,
        quad: Quad,
        filter: ScanFilter,
        maxEdge: Int = DEFAULT_MAX_EDGE,
    ): ArgbImage? {
        val (width, height) = PerspectiveWarp.outputSize(quad, maxEdge)
        val flat = PerspectiveWarp.flatten(photo, quad, width, height) ?: return null
        return DocumentCleanup.apply(flat, filter)
    }

    /**
     * The corners to start the crop from: the detected page, or the frame inset a little when none
     * was found. [maxEdge] bounds the detector's working copy; the result is in [photo]'s pixels.
     */
    fun initialCorners(photo: ArgbImage, maxEdge: Int = 480): Quad {
        val (gray, factor) = photo.toGray(maxEdge)
        val found = PageDetector.detect(gray)
        return found?.scaled(factor)
            ?: Quad.ofFrame(photo.width, photo.height, inset = minOf(photo.width, photo.height) * 0.05f)
    }
}
