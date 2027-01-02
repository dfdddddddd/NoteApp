@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.filterWithName
import platform.CoreImage.kCIFormatRGBA8
import platform.CoreImage.render
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setValue

/** The system makes it, one dot for each square. */
actual fun qrCodeOf(text: String): QrSquares? {
    val data = NSString.create(string = text).dataUsingEncoding(NSUTF8StringEncoding) ?: return null
    val filter = CIFilter.filterWithName("CIQRCodeGenerator") ?: return null
    filter.setValue(data, forKey = "inputMessage")
    filter.setValue("M", forKey = "inputCorrectionLevel")
    val image = filter.outputImage ?: return null
    val side = image.extent.useContents { size.width.toInt() }
    if (side <= 0) return null
    val dots = ByteArray(side * side * 4)
    val colours = CGColorSpaceCreateDeviceRGB()
    dots.usePinned { CIContext().render(image, it.addressOf(0), (side * 4).convert(), image.extent, kCIFormatRGBA8, colours) }
    CGColorSpaceRelease(colours)
    return squaresIn(side) { x, y -> dots[(y * side + x) * 4].toInt() and 0xFF < 128 }
}

/** Without the white edge, however wide the system made it: a code has dark squares in three of its corners. */
internal fun squaresIn(side: Int, isDark: (x: Int, y: Int) -> Boolean): QrSquares? {
    val rows = (0 until side).filter { y -> (0 until side).any { isDark(it, y) } }
    val columns = (0 until side).filter { x -> (0 until side).any { isDark(x, it) } }
    if (rows.isEmpty()) return null
    val top = rows.first(); val left = columns.first()
    return QrSquares(rows.last() - top + 1) { x, y -> isDark(x + left, y + top) }
}

@Composable
actual fun rememberQrReader(onRead: (QrRead) -> Unit): (() -> Unit)? = null
