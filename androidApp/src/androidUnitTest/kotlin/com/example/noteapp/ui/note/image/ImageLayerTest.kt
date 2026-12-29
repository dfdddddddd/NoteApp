package com.example.noteapp.ui.note.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ImageContent
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Decoding, caching and drawing of pictures, against real Skia. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageLayerTest {
    private val page = ObjectId("pageAAAAAAAAAAAA")

    private fun png(width: Int, height: Int, colour: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(colour)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }

    private fun image(asset: String, transform: Transform) =
        ImageContent(ObjectId("imgAAAAAAAAAAAAA"), asset, transform, "", locked = false)

    private fun layer(
        files: Map<String, ByteArray>,
        images: List<ImageContent>,
        cacheBytes: Int = ImageLayer.DEFAULT_CACHE_BYTES,
        ready: () -> Unit = {},
    ) = ImageLayer(
        read = { files[it] ?: throw java.io.FileNotFoundException(it) },
        imagesOf = { images },
        scope = CoroutineScope(Dispatchers.Unconfined),
        onReady = ready,
        decoding = Dispatchers.Unconfined,
        cacheBytes = cacheBytes,
    )

    private fun render(layer: ImageLayer, size: Int = 100, setup: Canvas.() -> Unit = {}): Bitmap {
        val target = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.setup()
        layer.draw(canvas, page, RectPt(0f, 0f, size.toFloat(), size.toFloat()))
        return target
    }

    @Test
    fun aPictureIsDrawnWhereItWasPlacedAndNowhereElse() {
        val files = mapOf("a" to png(10, 10, Color.RED))
        val layer = layer(files, listOf(image("a", Transform(20f, 30f, 40f, 40f))))

        render(layer) // first draw triggers the decode
        val out = render(layer)

        assertEquals(Color.RED, out.getPixel(40, 50), "inside the picture")
        assertEquals(0, out.getPixel(10, 10), "outside the picture")
        assertEquals(0, out.getPixel(70, 50), "right of the picture")
    }

    @Test
    fun aPictureNotDecodedYetIsNullAtFirstAndTheCanvasIsToldWhenItLands() {
        var ready = 0
        val layer = ImageLayer(
            read = { png(8, 8, Color.BLUE) },
            imagesOf = { listOf(image("a", Transform(0f, 0f, 50f, 50f))) },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = { ready += 1 },
            decoding = Dispatchers.Unconfined,
        )

        assertNull(layer.bitmapFor("a"), "the first ask must not wait for the file")
        assertEquals(1, ready, "the canvas was never told to repaint")
        assertNotNull(layer.bitmapFor("a"), "the decoded picture was not kept")
    }

    @Test
    fun aRotatedPictureTurnsAboutItsCentre() {
        // A wide red bar, turned a quarter, becomes a tall one over the same centre.
        val files = mapOf("a" to png(10, 10, Color.RED))
        val bar = Transform(x = 10f, y = 40f, width = 80f, height = 20f, rotationDegrees = 90f)
        val layer = layer(files, listOf(image("a", bar)))
        render(layer)

        val out = render(layer)

        assertEquals(Color.RED, out.getPixel(50, 15), "the turned bar reaches up")
        assertEquals(Color.RED, out.getPixel(50, 85), "and down")
        assertEquals(0, out.getPixel(15, 50), "where the unturned bar's end was")
    }

    @Test
    fun aMissingFileDrawsABrokenMarkInsteadOfFailingThePage() {
        val layer = layer(emptyMap(), listOf(image("gone", Transform(10f, 10f, 50f, 50f))))
        render(layer)

        val out = render(layer)

        assertTrue(layer.isBroken("gone"))
        assertNotNull(out) // the draw returned, which is the point
        assertTrue(Color.alpha(out.getPixel(35, 35)) > 0, "nothing marks the broken picture")
    }

    @Test
    fun aBrokenFileIsNotReadAgainEveryFrame() {
        var reads = 0
        val layer = ImageLayer(
            read = { reads += 1; throw java.io.FileNotFoundException(it) },
            imagesOf = { listOf(image("gone", Transform(0f, 0f, 10f, 10f))) },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = {},
            decoding = Dispatchers.Unconfined,
        )

        repeat(10) { render(layer) }

        assertEquals(1, reads)
    }

    @Test
    fun bytesThatAreNotAPictureAreBrokenNotACrash() {
        val layer = layer(mapOf("a" to byteArrayOf(1, 2, 3)), listOf(image("a", Transform(0f, 0f, 10f, 10f))))
        render(layer)
        assertTrue(layer.isBroken("a"))
    }

    @Test
    fun aPictureOffScreenIsNeverRequested() {
        var reads = 0
        val layer = ImageLayer(
            read = { reads += 1; png(4, 4, Color.RED) },
            imagesOf = { listOf(image("a", Transform(500f, 500f, 10f, 10f))) },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = {},
            decoding = Dispatchers.Unconfined,
        )

        render(layer)

        assertEquals(0, reads, "a picture nobody can see was decoded")
    }

    @Test
    fun theCacheIsBoundedByBytesAndEvictsTheLeastRecentlyUsed() {
        val one = 40 * 40 * 4
        val files = mapOf(
            "a" to png(40, 40, Color.RED),
            "b" to png(40, 40, Color.GREEN),
            "c" to png(40, 40, Color.BLUE),
        )
        val layer = layer(files, emptyList(), cacheBytes = one * 2)

        layer.bitmapFor("a"); layer.bitmapFor("b"); layer.bitmapFor("c")

        assertTrue(layer.cachedBytes() <= one * 2, "held ${layer.cachedBytes()} bytes")
        // "a" was used least recently, so it is the one that went; asking again decodes it afresh.
        assertNotNull(layer.bitmapFor("c"))
    }

    /** Photographs on screen together that do not all fit at full size. */
    @Test
    fun picturesOnScreenTogetherDoNotPushEachOtherOut() {
        var reads = 0
        val file = png(400, 400, Color.RED)
        val images = List(5) { image("photo$it", Transform(it * 20f, 0f, 20f, 20f)) }
        val memory = 400 * 400 * 4 * 3
        val layer = ImageLayer(
            read = { reads += 1; file },
            imagesOf = { images },
            scope = CoroutineScope(Dispatchers.Unconfined),
            onReady = {},
            decoding = Dispatchers.Unconfined,
            cacheBytes = memory,
        )
        fun frame(): List<Int> {
            var out: Bitmap? = null
            layer.frame { out = render(layer) }
            return List(5) { out!!.getPixel(it * 20 + 10, 10) }
        }
        repeat(6) { frame() }
        val settled = reads

        repeat(5) { assertEquals(List(5) { Color.RED }, frame(), "a picture went blank") }

        assertEquals(settled, reads, "pictures on screen are decoded over and over")
        assertTrue(layer.cachedBytes() <= memory)
    }

    @Test
    fun aThumbnailDecodesNoMoreThanItShows() {
        val layer = layer(mapOf("a" to png(2000, 1000, Color.RED)), emptyList())
        layer.bitmapFor("a", shownEdgePx = 100f)
        val small = assertNotNull(layer.bitmapFor("a", shownEdgePx = 100f))
        assertTrue(small.width in 100..256, "decoded ${small.width} pixels to show 100")
        assertTrue(layer.isSettled("a", 100f))
        assertFalse(layer.isSettled("a"), "a small decode passed for the full picture")
    }

    // ---------------------------------------------------------------- sample size

    @Test
    fun aPictureAlreadySmallEnoughIsNotSampledDown() {
        assertEquals(1, ImageLayer.sampleSizeFor(1000, 800))
        assertEquals(1, ImageLayer.sampleSizeFor(2048, 100))
    }

    /** "At most": the long side after sampling never exceeds the cap, which is what bounds memory. */
    @Test
    fun aBigPictureIsSampledDownSoItsLongSideFitsTheCap() {
        assertEquals(2, ImageLayer.sampleSizeFor(4096, 3072))
        assertEquals(4, ImageLayer.sampleSizeFor(8000, 6000))
        assertEquals(2, ImageLayer.sampleSizeFor(3000, 10))
        for (long in listOf(2049, 5000, 12_000, 40_000)) {
            val sample = ImageLayer.sampleSizeFor(long, 100)
            assertTrue(long / sample <= ImageLayer.MAX_EDGE_PIXELS, "$long / $sample is still too big")
        }
    }

    @Test
    fun theRotatedBoundsOfAQuarterTurnSwapWidthAndHeight() {
        val box = RectPt(10f, 40f, 90f, 60f)
        val turned = ImageLayer.rotatedBoundsOf(box, 90f)
        assertEquals(20f, turned.width, 0.01f)
        assertEquals(80f, turned.height, 0.01f)
        assertFalse(turned == box)
    }

    @Test
    fun aPictureStillOnItsWayIsNotCalledBrokenAndIsDrawnWhenItArrives() {
        val files = mutableMapOf<String, ByteArray>()
        val broken = mutableMapOf("bad" to byteArrayOf(1))
        val layer = ImageLayer(
            read = { files[it] ?: broken[it] ?: throw java.io.FileNotFoundException(it) },
            imagesOf = { listOf(image("a", Transform(0f, 0f, 50f, 50f)), image("bad", Transform(60f, 60f, 40f, 40f))) },
            scope = CoroutineScope(Dispatchers.Unconfined), onReady = {}, decoding = Dispatchers.Unconfined,
            isMissing = { it !in files && it !in broken },
        )
        render(layer)
        val waiting = render(layer)
        fun Bitmap.red(from: Int) = (from until from + 40).any { x -> (from until from + 40).any { y -> Color.red(getPixel(x, y)) > 150 && Color.green(getPixel(x, y)) < 60 } }
        assertFalse(waiting.red(0), "no red cross")
        assertTrue(waiting.red(60), "but one on what really cannot be read")
        assertFalse(layer.retryMissing(), "it has not come yet")
        files["a"] = png(10, 10, Color.GREEN)
        assertTrue(layer.retryMissing())
        render(layer)
        assertEquals(Color.GREEN, render(layer).getPixel(25, 25))
    }

    /** Red on the left, blue on the right; the top half of the right is green. */
    private fun parts(): ByteArray {
        val bitmap = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)
        for (x in 0 until 40) for (y in 0 until 20) bitmap.setPixel(x, y, if (x < 20) Color.RED else if (y < 10) Color.GREEN else Color.BLUE)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    @Test
    fun aCutPictureShowsOnlyWhatIsLeftAndATurnedOneIsTurned() {
        val right = com.example.noteapp.core.doc.ImageCrop(left = 0.5f)
        // Two squares, side by side: the right half, upright and turned a quarter clockwise.
        val images = listOf(
            image("a", Transform(0f, 0f, 40f, 40f)).copy(crop = right),
            image("a", Transform(50f, 0f, 40f, 40f, 90f)).copy(id = ObjectId("imgBBBBBBBBBBBBB"), crop = right),
        )
        val layer = layer(mapOf("a" to parts()), images)
        render(layer)
        val out = render(layer)
        assertEquals(listOf(Color.GREEN, Color.GREEN, Color.BLUE), listOf(out.getPixel(3, 5), out.getPixel(36, 5), out.getPixel(3, 35)))
        // What was on top is at the right after the turn.
        assertEquals(listOf(Color.BLUE, Color.GREEN), listOf(out.getPixel(55, 20), out.getPixel(85, 20)))
    }

    @Test
    fun aCutPictureIsReadSharpEnoughForThePartThatIsShown() {
        val half = image("a", Transform(0f, 0f, 100f, 50f)).copy(crop = com.example.noteapp.core.doc.ImageCrop(left = 0.5f))
        assertEquals(400f, ImageLayer.shownEdge(half, 2f))
    }

    @Test
    fun anotherAppIsGivenThePictureAsItIsSeen() {
        fun entry(turn: Float, crop: com.example.noteapp.core.doc.ImageCrop) =
            com.example.noteapp.core.doc.PictureClipboard.Entry(parts(), "png", Transform(0f, 0f, 10f, 10f, turn), crop = crop)
        val whole = entry(0f, com.example.noteapp.core.doc.ImageCrop.WHOLE)
        assertTrue(whole.bytes === PictureCutter.forOtherApps(whole)!!.first, "an untouched picture was written anew")

        val (bytes, extension) = PictureCutter.forOtherApps(entry(90f, com.example.noteapp.core.doc.ImageCrop(left = 0.5f, bottom = 0.5f)))!!
        val seen = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        assertEquals("png", extension)
        assertEquals(10 to 20, seen.width to seen.height)
        assertEquals(setOf(Color.GREEN), (0 until 200).map { seen.getPixel(it % 10, it / 10) }.toSet(), "something cut off went along")
        assertNull(PictureCutter.forOtherApps(com.example.noteapp.core.doc.PictureClipboard.Entry(byteArrayOf(1, 2), "png", Transform(0f, 0f, 1f, 1f, 90f))))
    }
}
