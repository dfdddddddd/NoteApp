package com.example.noteapp.ui.note.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveBy
import androidx.compose.ui.test.up
import com.example.noteapp.core.scan.ScanFilter
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScanFlowTest {

    @get:Rule
    val compose = createComposeRule()

    /** A 600x400 photograph: a pale page, slightly in from the edges, on a dark desk. */
    private fun photoBytes(format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray {
        val bitmap = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(40, 40, 40))
        val paper = Paint().apply { color = Color.rgb(242, 242, 242); isAntiAlias = true }
        val page = Path().apply {
            moveTo(90f, 50f); lineTo(520f, 40f); lineTo(560f, 360f); lineTo(50f, 350f); close()
        }
        canvas.drawPath(page, paper)
        val ink = Paint().apply { color = Color.rgb(30, 30, 30) }
        for (i in 0 until 6) canvas.drawRect(150f, 110f + i * 40f, 450f, 125f + i * 40f, ink)
        return ByteArrayOutputStream().also { bitmap.compress(format, 95, it) }.toByteArray()
    }

    private var inserted: Pair<ByteArray, String>? = null
    private var cancelled = 0

    private fun flow(photo: ByteArray) {
        compose.setContent {
            ScanFlow(
                photo = photo,
                onInsert = { bytes, extension -> inserted = bytes to extension },
                onCancel = { cancelled += 1 },
            )
        }
    }

    private fun waitFor(tag: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForInsert() {
        compose.waitUntil(timeoutMillis = 15_000) { inserted != null }
    }

    // ------------------------------------------------------------------ decoding

    @Test
    fun aPhotographIsDecodedUprightAndWithinTheCap() {
        val decoded = assertNotNull(ScanPhotos.decode(photoBytes()))
        assertEquals(600 to 400, decoded.width to decoded.height)
    }

    @Test
    fun aHugePhotographIsSampledDown() {
        val wide = Bitmap.createBitmap(5000, 100, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { wide.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

        val decoded = assertNotNull(ScanPhotos.decode(bytes))

        assertTrue(decoded.width <= ScanPhotos.MAX_EDGE, "width ${decoded.width}")
    }

    /** A portrait page is recorded sideways with a tag; the scan must not come out on its side. */
    @Test
    fun theCamerasOrientationTagIsHonoured() {
        val file = java.io.File.createTempFile("scan", ".jpg")
        try {
            file.writeBytes(photoBytes(Bitmap.CompressFormat.JPEG))
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }

            val decoded = assertNotNull(ScanPhotos.decode(file.readBytes()))

            assertEquals(400 to 600, decoded.width to decoded.height, "width and height should swap")
        } finally {
            file.delete()
        }
    }

    @Test
    fun bytesThatAreNotAPhotographDecodeToNull() {
        assertNull(ScanPhotos.decode(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun blackAndWhiteIsEncodedAsPngAndTheRestAsJpeg() {
        val image = assertNotNull(ScanPhotos.decode(photoBytes()))
        assertEquals("png", ScanPhotos.encode(image, ScanFilter.BLACK_AND_WHITE).second)
        assertEquals("jpg", ScanPhotos.encode(image, ScanFilter.DOCUMENT).second)
        assertEquals("jpg", ScanPhotos.encode(image, ScanFilter.ORIGINAL).second)
    }

    // ------------------------------------------------------------------ the flow

    @Test
    fun anUnreadablePhotographSaysSoAndCanBeClosed() {
        flow(byteArrayOf(9, 9, 9))
        waitFor(SCAN_ERROR_TAG)

        compose.onNodeWithTag(SCAN_CANCEL_TAG).performClick()

        assertEquals(1, cancelled)
    }

    @Test
    fun cancellingFromTheCropStepLeavesWithNothingInserted() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)

        compose.onNodeWithTag(SCAN_CANCEL_TAG).performClick()

        assertEquals(1, cancelled)
        assertNull(inserted)
    }

    @Test
    fun cropNextFilterInsertDeliversAFlatPageWithTheDeskCroppedOut() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_INSERT_TAG)
        compose.onNodeWithTag(SCAN_INSERT_TAG).performClick()
        waitForInsert()

        val (bytes, extension) = inserted!!
        assertEquals("jpg", extension)
        val page = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        // The page was found: the output is about the page's size, not the photo's 600x400.
        assertTrue(page.width in 420..560 && page.height in 290..330, "scan is ${page.width}x${page.height}")
        // And the desk is out of it: the corners are paper.
        for ((x, y) in listOf(3 to 3, page.width - 4 to 3, 3 to page.height - 4, page.width - 4 to page.height - 4)) {
            assertTrue(Color.red(page.getPixel(x, y)) > 150, "($x,$y) is dark: the desk is in the scan")
        }
    }

    @Test
    fun theBlackAndWhiteFilterGivesAPng() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_INSERT_TAG)
        compose.onNodeWithTag(scanFilterTag(ScanFilter.BLACK_AND_WHITE)).performClick()
        compose.onNodeWithTag(SCAN_INSERT_TAG).performClick()
        waitForInsert()

        assertEquals("png", inserted!!.second)
    }

    @Test
    fun backFromTheResultReturnsToTheCrop() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_BACK_TAG)

        compose.onNodeWithTag(SCAN_BACK_TAG).performClick()

        compose.onNodeWithTag(SCAN_CROP_TAG).assertExists()
        compose.onNodeWithTag(SCAN_NEXT_TAG).assertIsEnabled()
    }

    /**
     * Two corners dragged: with the page's bottom corners pulled up, the page is shorter, and what
     * is delivered must be too. That is the whole of the crop handles' job.
     */
    @Test
    fun draggingTheBottomCornersUpMakesTheScanShorter() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_FULL_PHOTO_TAG).performClick()

        val size = compose.onNodeWithTag(SCAN_CROP_TAG).fetchSemanticsNode().size
        val scale = min(size.width / 600f, size.height / 400f)
        val left = (size.width - 600f * scale) / 2f
        val top = (size.height - 400f * scale) / 2f
        fun screen(x: Float, y: Float) = Offset(left + x * scale, top + y * scale)
        val up = -100f * scale

        for (x in listOf(598f, 2f)) {
            val start = screen(x, 398f)
            compose.onNodeWithTag(SCAN_CROP_TAG).performTouchInput {
                // Small steps, as a finger moves: the drag starts where touch slop is crossed, and
                // one big first jump would start it beyond the corner's reach.
                down(start)
                repeat(20) { moveBy(Offset(0f, up / 20f)) }
                up()
            }
        }
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_INSERT_TAG)
        compose.onNodeWithTag(SCAN_INSERT_TAG).performClick()
        waitForInsert()

        val page = BitmapFactory.decodeByteArray(inserted!!.first, 0, inserted!!.first.size)
        assertEquals(600, page.width, "the width should be unchanged")
        assertTrue(page.height in 290..310, "the height should be about 300, was ${page.height}")
    }

    @Test
    fun theWholePhotoButtonResetsTheOutline() {
        flow(photoBytes())
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_FULL_PHOTO_TAG).performClick()
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_INSERT_TAG)
        compose.onNodeWithTag(SCAN_INSERT_TAG).performClick()
        waitForInsert()

        val page = BitmapFactory.decodeByteArray(inserted!!.first, 0, inserted!!.first.size)
        assertEquals(600 to 400, page.width to page.height)
    }

    @Test
    fun thePageCanBeInsertedAndTheNextAskedFor() {
        var next: ByteArray? = null
        compose.setContent { ScanFlow(photoBytes(), onInsert = { bytes, extension -> inserted = bytes to extension }, onCancel = {}, onInsertAndNext = { bytes, _ -> next = bytes }) }
        waitFor(SCAN_NEXT_TAG)
        compose.onNodeWithTag(SCAN_NEXT_TAG).performClick()
        waitFor(SCAN_AND_NEXT_TAG)
        compose.onNodeWithTag(SCAN_AND_NEXT_TAG).performClick()
        compose.waitUntil(timeoutMillis = 15_000) { next != null }
        assertNotNull(ScanPhotos.decode(next!!))
        assertNull(inserted)
    }
}
