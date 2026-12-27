package com.example.noteapp.ui.note.image

import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.graphics.turnOf
import com.example.noteapp.graphics.turned
import com.example.noteapp.graphics.widthPx


/** A picture ready to be stored: the bytes to keep, what they are, and how big. */
class ImportedImage(
    val bytes: ByteArray,
    val extension: String,
    val widthPixels: Int,
    val heightPixels: Int,
)

/**
 * Turns the bytes of something the user picked into a picture a note can hold.
 *
 * The bytes are kept exactly as they came, with one exception: a photograph whose EXIF orientation
 * says "turn me before showing me" is turned and stored upright. Decoding ignores that tag,
 * so left alone a portrait photo from the camera would sit on the page sideways. The turned copy
 * is capped at [UPRIGHT_MAX_EDGE] on its long side, because re-encoding means decoding, and
 * decoding a 50 MP photograph at full size is how an app runs out of memory. An already-upright
 * picture - nearly every screenshot, scan and export - is stored untouched at any size.
 */
object ImageImporter {
    /** Past this the file is refused rather than copied into every autosave and sync. */
    const val MAX_BYTES: Int = 64 * 1024 * 1024
    const val UPRIGHT_MAX_EDGE: Int = 4096
    private const val UPRIGHT_QUALITY: Int = 92

    /** Null when the bytes are not a picture this device can decode, or are too big. */
    fun fromBytes(bytes: ByteArray): ImportedImage? {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        val size = pictureSize(bytes) ?: return null
        val extension = extensionOf(size.mime) ?: return null
        val turn = turnOf(bytes)
        if (turn !in 2..8) return ImportedImage(bytes, extension, size.width, size.height)
        return upright(bytes, size.width, size.height, turn)
    }

    /** A picture's size in pixels, read from its header without decoding it; null if not a picture. */
    fun pixelSize(bytes: ByteArray): Pair<Int, Int>? = pictureSize(bytes)?.let { it.width to it.height }

    private fun upright(bytes: ByteArray, width: Int, height: Int, turn: Int): ImportedImage? {
        val decoded = decodePicture(bytes, ImageLayer.sampleSizeFor(width, height, UPRIGHT_MAX_EDGE)) ?: return null
        val turned = decoded.turned(turn)
        return ImportedImage(turned.encoded(PictureFormat.JPEG, UPRIGHT_QUALITY), "jpg", turned.widthPx, turned.heightPx)
    }

    private fun extensionOf(mime: String?): String? = when (mime) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic", "image/heif" -> "heic"
        "image/bmp" -> "bmp"
        else -> null
    }
}
