package com.example.noteapp.ui.note.image

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ImageContent
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.drawLine
import com.example.noteapp.graphics.drawPartOfPicture
import com.example.noteapp.graphics.drawPicture
import com.example.noteapp.graphics.drawRect
import com.example.noteapp.graphics.paintOf
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.graphics.restore
import com.example.noteapp.graphics.rotate
import com.example.noteapp.graphics.save
import com.example.noteapp.graphics.strokeWidth
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.platform.SharedMap
import com.example.noteapp.platform.SharedSet
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.ui.note.canvas.ScreenPictures
import com.example.noteapp.ui.note.ink.isLight
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

/**
 * The pictures of a note, ready to draw.
 *
 * ## Decoded off the UI thread, and only once
 *
 * A twelve-megapixel photograph takes a noticeable fraction of a second to decode, and the canvas
 * draws sixty times a second. So a picture that is not decoded yet is drawn as a pale placeholder
 * and decoded on a background dispatcher; [onReady] is called when it lands so the canvas repaints.
 * Nothing on the draw path ever waits for a file.
 *
 * ## Down-sampled
 *
 * On the canvas a picture is decoded down-sampled so its longer side is at most [MAX_EDGE_PIXELS].
 * That is sharp at ordinary zoom and bounds the memory a photograph costs - a full 12 MP bitmap is
 * 48 MB. The price is that zooming far into a big photograph shows the down-sampled version; the
 * original is untouched in the note.
 *
 * The memory is bounded by *bytes*, not by count, because pictures differ by a factor of a thousand.
 * When more pictures are on screen than fit at that size, [ScreenPictures] holds them all to a
 * smaller one. Off the canvas - a thumbnail - a picture is decoded for the size it is shown at.
 */
class ImageLayer(
    private val read: (String) -> ByteArray,
    private val imagesOf: (ObjectId) -> List<ImageContent>,
    scope: CoroutineScope,
    onReady: () -> Unit,
    decoding: CoroutineDispatcher = ioDispatcher,
    cacheBytes: Int = DEFAULT_CACHE_BYTES,
    /** True for a file that is not here yet: the note came from another device and it has not. */
    private val isMissing: (String) -> Boolean = { false },
) {
    private val missing = SharedSet<String>()

    /** Files have arrived: what was missing is looked for again. */
    fun retryMissing(): Boolean {
        val there = missing.takeIf { !isMissing(it) }
        pictures.retry(there)
        return there.isNotEmpty()
    }

    private val pictures = ScreenPictures(cacheBytes, EDGES, scope, decoding, onReady, oneAtATime = false)

    /** The pixel size of each file read so far. */
    private val fileSizes = SharedMap<String, Pair<Int, Int>>()

    /** Draws the whole canvas once: see [ScreenPictures.frame]. */
    internal inline fun frame(draw: () -> Unit) {
        beginFrame()
        try {
            draw()
        } finally {
            endFrame()
        }
    }

    internal fun beginFrame() = pictures.beginFrame()
    internal fun endFrame() = pictures.endFrame()

    fun imagesOn(page: ObjectId): List<ImageContent> = imagesOf(page)

    /** True when at least one picture is on [page]. Cheap enough to ask every frame. */
    fun hasImagesOn(page: ObjectId): Boolean = imagesOf(page).isNotEmpty()

    /**
     * The decoded picture, or null while it is loading or if its file cannot be read.
     * [shownEdgePx] is how long its longer side is on screen, for one drawn off the canvas.
     */
    fun bitmapFor(asset: String, shownEdgePx: Float = Float.MAX_VALUE): Bitmap? = pictures.picture(
        ScreenPictures.Request(
            id = asset,
            edge = wantedEdge(asset, shownEdgePx),
            bytesAt = { edge -> bytesAt(asset, edge) },
            load = { edge -> decodeAsset(asset, edge) },
        ),
    )

    /** The smallest size with all the pixels shown; the largest on the canvas, ready for zooming in. */
    private fun wantedEdge(asset: String, shownEdgePx: Float): Int {
        val onCanvas = pictures.inFrame
        val file = fileSizes[asset]
            // Not read yet. Sampling can land at half the size asked for, so twice is safe.
            ?: return EDGES.firstOrNull { !onCanvas && it >= shownEdgePx * 2 } ?: MAX_EDGE_PIXELS
        val long = maxOf(file.first, file.second)
        fun pixelsAt(edge: Int) = long / sampleSizeFor(file.first, file.second, edge)
        val most = pixelsAt(MAX_EDGE_PIXELS)
        val needed = if (onCanvas) most.toFloat() else minOf(shownEdgePx, most.toFloat())
        return EDGES.first { pixelsAt(it) >= needed }
    }

    private fun bytesAt(asset: String, edge: Int): Long {
        val (width, height) = fileSizes[asset] ?: (edge to edge)
        val sample = sampleSizeFor(width, height, edge)
        return (width / sample).toLong() * (height / sample) * BYTES_PER_PIXEL
    }

    private val lightness = SharedMap<String, Boolean>()

    /** Whether the picture is light, as paper is; null for one that is mostly see-through, or that is not here yet. */
    fun isLight(asset: String): Boolean? = lightness[asset]

    /** The picture as it is held for the canvas, or null. Asks for none. */
    fun bitmapHeld(asset: String): Bitmap? = if (fileSizes[asset] != null) pictures.held(asset, wantedEdge(asset, FOR_TEXT_EDGE)) else null

    private fun decodeAsset(asset: String, edge: Int): Bitmap? {
        if (isMissing(asset)) { missing += asset; return null }
        val bytes = read(asset)
        sizeOf(bytes)?.let { fileSizes[asset] = it }
        return decode(bytes, edge)?.also { picture -> picture.isLight()?.let { lightness[asset] = it } }
    }

    /** True once the picture is decoded or known to be unreadable: drawing it now is final. */
    fun isSettled(asset: String, shownEdgePx: Float = Float.MAX_VALUE): Boolean =
        pictures.isReady(asset, wantedEdge(asset, shownEdgePx))

    /** True when the picture could not be read, so the canvas can draw a "broken" mark. */
    fun isBroken(asset: String): Boolean = pictures.isFailed(asset)

    /** Bytes currently held by decoded pictures. For tests and diagnostics. */
    fun cachedBytes(): Int = pictures.bytes()

    private val placeholder = paintOf(PLACEHOLDER_COLOR)
    private val brokenMark = paintOf(BROKEN_COLOR, stroke = true, smooth = false).apply { strokeWidth = 2f }

    /**
     * Draws every picture of [page] that is on screen, in page points: the canvas is already
     * translated and scaled to the page, so this and the Compose path share it unchanged.
     */
    fun draw(canvas: Canvas, page: ObjectId, visible: RectPt, pxPerPoint: Float = Float.MAX_VALUE) {
        for (image in imagesOn(page)) drawOne(canvas, image, visible, pxPerPoint)
    }

    /**
     * Draws one picture, in page points. Separate from [draw] because pictures share a stacking
     * order with text boxes and tables, so the text layer draws each where its turn comes.
     */
    fun drawOne(canvas: Canvas, image: ImageContent, visible: RectPt, pxPerPoint: Float = Float.MAX_VALUE) {
        val t = image.transform
        val bounds = t.bounds
        if (!rotatedBoundsOf(bounds, t.rotationDegrees).intersects(visible)) return

        canvas.save()
        if (t.rotationDegrees != 0f) {
            canvas.rotate(t.rotationDegrees, (bounds.left + bounds.right) / 2f, (bounds.top + bounds.bottom) / 2f)
        }
        val bitmap = bitmapFor(image.asset, shownEdge(image, pxPerPoint))
        when {
            bitmap != null && image.crop.isWhole -> canvas.drawPicture(bitmap, bounds.left, bounds.top, bounds.right, bounds.bottom)
            bitmap != null -> {
                val part = PictureCutter.pixelsOf(image.crop, bitmap.widthPx, bitmap.heightPx)
                canvas.drawPartOfPicture(bitmap, part[0], part[1], part[2], part[3], bounds.left, bounds.top, bounds.right, bounds.bottom)
            }
            image.asset in missing -> drawOnItsWay(canvas, bounds)
            isBroken(image.asset) -> {
                canvas.drawRect(bounds.left, bounds.top, bounds.right, bounds.bottom, placeholder)
                canvas.drawRect(bounds.left, bounds.top, bounds.right, bounds.bottom, brokenMark)
                canvas.drawLine(bounds.left, bounds.top, bounds.right, bounds.bottom, brokenMark)
                canvas.drawLine(bounds.right, bounds.top, bounds.left, bounds.bottom, brokenMark)
            }
            else -> canvas.drawRect(bounds.left, bounds.top, bounds.right, bounds.bottom, placeholder)
        }
        canvas.restore()
    }

    companion object {
        /** The longer side of a decoded picture, in pixels. */
        const val MAX_EDGE_PIXELS: Int = 2048

        /** How big a picture has to be to find the lines of text in it. */
        private const val FOR_TEXT_EDGE = 1024f
        private val EDGES = listOf(128, 256, 512, 1024, MAX_EDGE_PIXELS)
        private const val BYTES_PER_PIXEL = 4
        const val DEFAULT_CACHE_BYTES: Int = 64 * 1024 * 1024
        private const val PLACEHOLDER_COLOR: Int = 0x33808080
        private const val BROKEN_COLOR: Int = 0xFFB00020.toInt()

        /** How long the longer side of the whole picture is on screen, of which a cut one shows a part. */
        fun shownEdge(image: ImageContent, pxPerPoint: Float): Float =
            maxOf(image.transform.width / image.crop.width, image.transform.height / image.crop.height) * pxPerPoint

        /** The smallest power-of-two sample size that brings the longer side to at most [maxEdge]. */
        fun sampleSizeFor(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PIXELS): Int {
            var sample = 1
            // Halve until the longer side fits. "At most", not "at least": the point of sampling is
            // to bound memory, and the sharper alternative can land at nearly twice the target.
            while (maxOf(width, height) / sample > maxEdge) sample *= 2
            return sample
        }

        /** The picture's own width and height, or null when the bytes are not a picture. */
        private fun sizeOf(bytes: ByteArray): Pair<Int, Int>? = pictureSize(bytes)?.let { it.width to it.height }

        fun decode(bytes: ByteArray, maxEdge: Int = MAX_EDGE_PIXELS): Bitmap? {
            val (width, height) = sizeOf(bytes) ?: return null
            return decodePicture(bytes, sampleSizeFor(width, height, maxEdge))
        }

        /** The axis-aligned box that contains [bounds] turned by [degrees] about its centre. */
        fun rotatedBoundsOf(bounds: RectPt, degrees: Float): RectPt {
            if (degrees % 360f == 0f) return bounds
            val radians = degrees * kotlin.math.PI / 180.0
            val cos = kotlin.math.abs(kotlin.math.cos(radians)).toFloat()
            val sin = kotlin.math.abs(kotlin.math.sin(radians)).toFloat()
            val halfW = (bounds.width * cos + bounds.height * sin) / 2f
            val halfH = (bounds.width * sin + bounds.height * cos) / 2f
            val centreX = (bounds.left + bounds.right) / 2f
            val centreY = (bounds.top + bounds.bottom) / 2f
            return RectPt(centreX - halfW, centreY - halfH, centreX + halfW, centreY + halfH)
        }
    }
}

/** The Compose canvas's route to [ImageLayer.draw]: same drawing, under the page's transform. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawImageLayer(
    images: ImageLayer,
    page: ObjectId,
    pageViewport: com.example.noteapp.core.ink.Viewport,
    visiblePage: RectPt,
) {
    if (!images.hasImagesOn(page)) return
    withTransform({
        translate(pageViewport.offsetXPx, pageViewport.offsetYPx)
        scale(pageViewport.scale, pageViewport.scale, pivot = androidx.compose.ui.geometry.Offset.Zero)
    }) {
        drawIntoCanvas { images.draw(it.nativeCanvas, page, visiblePage, pageViewport.scale) }
    }
}
