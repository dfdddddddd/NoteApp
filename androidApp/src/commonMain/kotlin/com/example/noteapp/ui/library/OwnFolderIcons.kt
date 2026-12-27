package com.example.noteapp.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.drawPicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.pictureSize
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.graphics.turnOf
import com.example.noteapp.graphics.turned
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.platform.SharedMap
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.ui.note.image.ImageImporter
import com.example.noteapp.ui.note.image.ImageLayer
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.Source

/** The pictures people add as folder icons: made from a file of theirs, and kept at hand to draw. */
class OwnFolderIcons(private val read: (String) -> ByteArray?) {
    private val drawn = SharedMap<String, ImageBitmap>()

    fun atHand(name: String): ImageBitmap? = drawn[name]

    suspend fun picture(name: String): ImageBitmap? = drawn[name] ?: withContext(ioDispatcher) {
        read(name)?.let { decodePicture(it) }?.toImageBitmap()?.also { drawn[name] = it }
    }

    companion object {
        /** Sharp at the size of a folder tile on a tablet, and small enough to read a list of. */
        const val EDGE_PX: Int = 256
        private val FORMATS = setOf("image/png", "image/jpeg", "image/webp")

        /** The types asked for in the file chooser. */
        val MIME_TYPES: List<String> = FORMATS.toList()

        /** The whole of [input], or null once it is more than a picture worth decoding. */
        fun readUpTo(input: Source, limit: Int = ImageImporter.MAX_BYTES): ByteArray? {
            val out = Buffer()
            while (input.read(out, 64 * 1024L) >= 0) if (out.size > limit) return null
            return out.readByteArray()
        }

        /**
         * [bytes] as a square PNG with the whole picture in it, upright and in its own shape, clear
         * where the picture is or does not reach. Null when it is not a PNG, JPEG or WebP.
         */
        fun iconFrom(bytes: ByteArray): ByteArray? {
            val size = pictureSize(bytes)?.takeIf { it.mime in FORMATS } ?: return null
            val picture = (decodePicture(bytes, ImageLayer.sampleSizeFor(size.width, size.height, EDGE_PX * 2)) ?: return null).turned(turnOf(bytes))
            val square = newBitmap(EDGE_PX, EDGE_PX) ?: return null
            val scale = EDGE_PX.toFloat() / maxOf(picture.widthPx, picture.heightPx)
            val left = (EDGE_PX - picture.widthPx * scale) / 2
            val top = (EDGE_PX - picture.heightPx * scale) / 2
            canvasOn(square).drawPicture(picture, left, top, EDGE_PX - left, EDGE_PX - top)
            return square.encoded(PictureFormat.PNG)
        }
    }
}

val LocalOwnFolderIcons = staticCompositionLocalOf<OwnFolderIcons?> { null }

/** The picture called [name], once it has been read; null when it is a built-in icon, or gone. */
@Composable
fun ownFolderIcon(name: String?): ImageBitmap? {
    val icons = LocalOwnFolderIcons.current
    if (icons == null || name == null || !LibraryLookStore.isOwnIcon(name)) return null
    val picture by produceState(icons.atHand(name), icons, name) { value = icons.picture(name) }
    return picture
}
