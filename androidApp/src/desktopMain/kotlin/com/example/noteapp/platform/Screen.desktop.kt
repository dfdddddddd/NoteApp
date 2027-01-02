package com.example.noteapp.platform

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import com.example.noteapp.graphics.PictureFormat
import com.example.noteapp.graphics.decodePicture
import com.example.noteapp.graphics.encoded
import com.example.noteapp.graphics.toBufferedImage
import com.example.noteapp.graphics.toPicture
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import kotlinx.coroutines.withContext

actual object Features {
    actual val systemColours: Boolean = false
    actual val handwriting: Boolean = false
    /** F11 does that here. */
    actual val playServices: Boolean = false
    actual val fullscreen: Boolean = false
    actual val recording: Boolean = false
    actual val sync: Boolean = true
    actual val mobileData: Boolean = false
    actual val browserBeside: Boolean = true
    actual val sharing: Boolean = false
    actual val mouse: Boolean = true
    actual val speedTest: Boolean = false
    actual val pencil: Boolean = false
}

@Composable
actual fun systemColours(dark: Boolean): ColorScheme? = null

@Composable
actual fun rememberIsLeaving(): () -> Boolean = { true }

@Composable
actual fun SpeedTest(onBack: () -> Unit) = Unit

private val clipboard: Clipboard get() = Toolkit.getDefaultToolkit().systemClipboard

actual fun copyText(label: String, text: String, secret: Boolean) {
    runCatching { clipboard.setContents(StringSelection(text), null) }
}

@Composable
actual fun rememberPictureBoard(): PictureBoard = ComputerPictureBoard

private object ComputerPictureBoard : PictureBoard, ClipboardOwner {
    /** What was put there from here, for as long as nobody has put something else there. */
    private var mine: String? = null
    private var count = 0

    override val hasPicture: Boolean get() = runCatching { clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor) }.getOrDefault(false)

    override val token: String? get() = mine ?: runCatching {
        val image = clipboard.getData(DataFlavor.imageFlavor) as Image
        "other-${image.getWidth(null)}x${image.getHeight(null)}"
    }.getOrNull()

    override suspend fun picture(): ByteArray? = withContext(ioDispatcher) {
        runCatching {
            val image = clipboard.getData(DataFlavor.imageFlavor) as Image
            val drawn = image as? BufferedImage ?: BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB).also {
                it.createGraphics().apply { drawImage(image, 0, 0, null); dispose() }
            }
            drawn.toPicture().encoded(PictureFormat.PNG)
        }.getOrNull()
    }

    override suspend fun offer(bytes: ByteArray, extension: String): String? {
        val image = withContext(ioDispatcher) { decodePicture(bytes)?.toBufferedImage() } ?: return null
        return runCatching {
            clipboard.setContents(CopiedPicture(image), this)
            "mine-${++count}".also { mine = it }
        }.getOrNull()
    }

    override fun lostOwnership(clipboard: Clipboard?, contents: Transferable?) { mine = null }
}

private class CopiedPicture(private val image: BufferedImage) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
    override fun isDataFlavorSupported(flavor: DataFlavor?): Boolean = flavor == DataFlavor.imageFlavor
    override fun getTransferData(flavor: DataFlavor?): Any = if (isDataFlavorSupported(flavor)) image else throw UnsupportedFlavorException(flavor)
}
