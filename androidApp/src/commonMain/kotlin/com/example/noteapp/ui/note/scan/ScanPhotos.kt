package com.example.noteapp.ui.note.scan

import com.example.noteapp.core.scan.ArgbImage
import com.example.noteapp.core.scan.ScanFilter
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.bitmapOfRows
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.graphics.readRow
import com.example.noteapp.graphics.turnOf
import com.example.noteapp.graphics.turned
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.ui.note.image.ImageLayer

/** A photo for the scanner: bytes to pixels the shared scanner reads, and back. */
object ScanPhotos {
    /** Photographs are brought down to this on their longer side: ample for a page, bounded in memory. */
    const val MAX_EDGE: Int = 2400

    /**
     * The photograph as pixels, turned upright by its EXIF tag and sampled down to [MAX_EDGE].
     * Null when the bytes are not a picture. The turn matters: a camera records a portrait page as
     * a landscape photo with a tag, and a scan of that would come out on its side.
     */
    fun decode(bytes: ByteArray, maxEdge: Int = MAX_EDGE): ArgbImage? {
        val size = pictureSize(bytes) ?: return null
        val bitmap = (decodePicture(bytes, ImageLayer.sampleSizeFor(size.width, size.height, maxEdge)) ?: return null).turned(turnOf(bytes))
        val width = bitmap.widthPx
        val pixels = IntArray(width * bitmap.heightPx)
        val row = IntArray(width)
        for (y in 0 until bitmap.heightPx) {
            bitmap.readRow(y, row)
            row.copyInto(pixels, y * width)
        }
        return ArgbImage(width, bitmap.heightPx, pixels)
    }

    fun toBitmap(image: ArgbImage): Bitmap = bitmapOfRows(image.width, image.height) { y, row ->
        image.pixels.copyInto(row, 0, y * image.width, (y + 1) * image.width)
    }

    /**
     * The finished scan as a file. Black and white is a PNG - it is two colours, and JPEG would put
     * ringing round every letter and make it larger; the others are photographs and are JPEG.
     */
    fun encode(image: ArgbImage, filter: ScanFilter): Pair<ByteArray, String> {
        val bitmap = toBitmap(image)
        return if (filter == ScanFilter.BLACK_AND_WHITE) bitmap.encoded(PictureFormat.PNG) to "png" else bitmap.encoded(PictureFormat.JPEG, JPEG_QUALITY) to "jpg"
    }

    private const val JPEG_QUALITY = 90
}
