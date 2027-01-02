package com.example.noteapp.platform

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import com.example.noteapp.core.platform.toBytes
import com.example.noteapp.core.platform.toData
import platform.Foundation.NSDate
import platform.Foundation.dateByAddingTimeInterval
import platform.UIKit.UIDevice
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIPasteboard
import platform.UIKit.UIPasteboardOptionExpirationDate
import platform.UIKit.UIPasteboardOptionLocalOnly
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.UIKit.UIUserInterfaceIdiomPad

/** Whether the app was built with something that reads handwriting. Known before the first screen is made. */
internal var handwritingIsRead: Boolean = false

actual object Features {
    actual val systemColours: Boolean = false
    actual val handwriting: Boolean get() = handwritingIsRead
    actual val playServices: Boolean = false
    actual val fullscreen: Boolean = false
    actual val recording: Boolean = true
    actual val sync: Boolean = true
    actual val mobileData: Boolean = true
    actual val browserBeside: Boolean = false
    actual val sharing: Boolean = true
    actual val mouse: Boolean = false
    actual val speedTest: Boolean = false
    actual val pencil: Boolean = UIDevice.currentDevice.userInterfaceIdiom == UIUserInterfaceIdiomPad
}

@Composable
actual fun systemColours(dark: Boolean): ColorScheme? = null

@Composable
actual fun rememberIsLeaving(): () -> Boolean = { true }

@Composable
actual fun SpeedTest(onBack: () -> Unit) = Unit

private const val PLAIN_TEXT = "public.utf8-plain-text"
private const val SECRET_SECONDS = 120.0

/** A secret stays on this device, and is gone from the clipboard after two minutes. */
actual fun copyText(label: String, text: String, secret: Boolean) {
    val board = UIPasteboard.generalPasteboard
    if (!secret) board.string = text
    else board.setItems(listOf(mapOf(PLAIN_TEXT to text)), mapOf(UIPasteboardOptionLocalOnly to true, UIPasteboardOptionExpirationDate to NSDate().dateByAddingTimeInterval(SECRET_SECONDS)))
}

@Composable
actual fun rememberPictureBoard(): PictureBoard = ApplePictureBoard

/** iOS counts what is put on the clipboard, and says how often without asking the person whether the app may look. */
private object ApplePictureBoard : PictureBoard {
    private val board get() = UIPasteboard.generalPasteboard

    override val hasPicture: Boolean get() = board.hasImages
    override val token: String? get() = board.changeCount.toString()

    override suspend fun picture(): ByteArray? {
        for (kind in listOf("public.png", "public.jpeg")) board.dataForPasteboardType(kind)?.let { return it.toBytes() }
        val picture = board.image ?: return null
        return withContext(ioDispatcher) { (UIImageJPEGRepresentation(picture, 0.92) ?: UIImagePNGRepresentation(picture))?.toBytes() }
    }

    override suspend fun offer(bytes: ByteArray, extension: String): String? = withContext(Dispatchers.Main) {
        val data = bytes.toData()
        when (extension) {
            "png" -> board.setData(data, "public.png")
            "jpg", "jpeg" -> board.setData(data, "public.jpeg")
            // Not every app can paste the others.
            else -> board.image = UIImage.imageWithData(data) ?: return@withContext null
        }
        token
    }
}
