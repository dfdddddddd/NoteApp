package com.example.noteapp.ui.note.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import com.example.noteapp.graphics.matrixFor
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageImporterTest {

    private fun encode(width: Int, height: Int, format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.GREEN)
        return ByteArrayOutputStream().also { bitmap.compress(format, 95, it) }.toByteArray()
    }

    @Test
    fun anUprightPngIsKeptByteForByte() {
        val bytes = encode(30, 20, Bitmap.CompressFormat.PNG)

        val imported = assertNotNull(ImageImporter.fromBytes(bytes))

        assertContentEquals(bytes, imported.bytes, "an upright picture should not be re-encoded")
        assertEquals("png", imported.extension)
        assertEquals(30 to 20, imported.widthPixels to imported.heightPixels)
    }

    @Test
    fun aJpegIsRecognisedByItsContentNotItsName() {
        val imported = assertNotNull(ImageImporter.fromBytes(encode(16, 16, Bitmap.CompressFormat.JPEG)))
        assertEquals("jpg", imported.extension)
    }

    @Test
    fun bytesThatAreNotAPictureAreRefused() {
        assertNull(ImageImporter.fromBytes(byteArrayOf(1, 2, 3, 4)))
        assertNull(ImageImporter.fromBytes(ByteArray(0)))
        assertNull(ImageImporter.fromBytes("%PDF-1.7 not an image".encodeToByteArray()))
    }

    @Test
    fun aFileOverTheSizeCapIsRefusedWithoutBeingDecoded() {
        assertNull(ImageImporter.fromBytes(ByteArray(ImageImporter.MAX_BYTES + 1)))
    }

    @Test
    fun everyExifOrientationThatNeedsATurnHasOne() {
        val needTurn = listOf(
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_FLIP_VERTICAL, ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE,
        )
        for (orientation in needTurn) {
            assertNotNull(matrixFor(orientation), "orientation $orientation has no turn")
        }
        assertNull(matrixFor(ExifInterface.ORIENTATION_NORMAL))
        assertNull(matrixFor(ExifInterface.ORIENTATION_UNDEFINED))
    }

    /** A portrait photo is stored on its side with a tag saying so; it must come out upright. */
    @Test
    fun aPhotoTaggedAsTurnedANinetyDegreesIsStoredUpright() {
        val jpeg = withOrientation(encode(40, 20, Bitmap.CompressFormat.JPEG), ExifInterface.ORIENTATION_ROTATE_90)

        val imported = assertNotNull(ImageImporter.fromBytes(jpeg))

        assertEquals(20 to 40, imported.widthPixels to imported.heightPixels, "width and height should swap")
        val decoded = BitmapFactory.decodeByteArray(imported.bytes, 0, imported.bytes.size)
        assertEquals(20 to 40, decoded.width to decoded.height)
        assertEquals("jpg", imported.extension)
    }

    private fun withOrientation(jpeg: ByteArray, orientation: Int): ByteArray {
        val file = java.io.File.createTempFile("exif", ".jpg")
        try {
            file.writeBytes(jpeg)
            ExifInterface(file.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }
}
