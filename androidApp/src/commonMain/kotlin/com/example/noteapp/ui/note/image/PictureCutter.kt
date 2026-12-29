package com.example.noteapp.ui.note.image

import com.example.noteapp.core.doc.ImageCrop
import com.example.noteapp.core.doc.PictureClipboard
import com.example.noteapp.core.doc.quarterTurns
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.drawPartOfPicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.finished
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.graphics.turned
import com.example.noteapp.graphics.widthPx
import kotlin.math.roundToInt

/** Pictures as they are seen on the page - turned, and without what was cut off - where that is not only drawn. */
object PictureCutter {
    /** Left, top, right and bottom of what [crop] leaves, in pixels. Never nothing. */
    fun pixelsOf(crop: ImageCrop, width: Int, height: Int): IntArray {
        val left = (crop.left * width).roundToInt().coerceIn(0, width - 1)
        val top = (crop.top * height).roundToInt().coerceIn(0, height - 1)
        return intArrayOf(
            left, top,
            (crop.right * width).roundToInt().coerceIn(left + 1, width), (crop.bottom * height).roundToInt().coerceIn(top + 1, height),
        )
    }

    /** The whole of the picture, turned as it is on the page, for a screen of about [edge] pixels. Null when it cannot be read. */
    fun wholeTurned(bytes: ByteArray, quarters: Int, edge: Int): Bitmap? = ImageLayer.decode(bytes, edge)?.turnedBy(quarters)

    /**
     * The file another app is given for a copied picture, and its extension. What was cut off is not in it: whoever cuts
     * a name off a picture and pastes it into a message means the name not to be sent. Null when it cannot be read.
     */
    fun forOtherApps(entry: PictureClipboard.Entry): Pair<ByteArray, String>? {
        val quarters = entry.transform.quarterTurns
        if (entry.crop.isWhole && quarters == 0) return entry.bytes to entry.extension
        val size = pictureSize(entry.bytes) ?: return null
        val whole = decodePicture(entry.bytes, ImageLayer.sampleSizeFor(size.width, size.height, ImageImporter.UPRIGHT_MAX_EDGE)) ?: return null
        val part = pixelsOf(entry.crop, whole.widthPx, whole.heightPx)
        val (width, height) = part[2] - part[0] to part[3] - part[1]
        val cut = newBitmap(width, height) ?: return null
        canvasOn(cut).drawPartOfPicture(whole, part[0], part[1], part[2], part[3], 0f, 0f, width.toFloat(), height.toFloat())
        val seen = cut.finished().turnedBy(quarters)
        return if (entry.extension == "jpg") seen.encoded(PictureFormat.JPEG, QUALITY) to "jpg" else seen.encoded(PictureFormat.PNG) to "png"
    }

    // As a camera says it: 6 is a quarter clockwise, 3 half, 8 three quarters.
    private fun Bitmap.turnedBy(quarters: Int): Bitmap = when (quarters) {
        1 -> turned(6)
        2 -> turned(3)
        3 -> turned(8)
        else -> this
    }

    private const val QUALITY = 92
}
