@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreImage.CIContext
import platform.CoreImage.CIFilter
import platform.CoreImage.createCGImage
import platform.CoreImage.filterWithName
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
    val picture = CIContext.contextWithOptions(null).createCGImage(image, fromRect = image.extent) ?: return null
    val dots = UByteArray(side * side * 4)
    val drawn = dots.usePinned {
        val colours = CGColorSpaceCreateDeviceRGB()
        val context = CGBitmapContextCreate(
            it.addressOf(0), side.toULong(), side.toULong(), 8u, (side * 4).toULong(), colours, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
        )
        CGColorSpaceRelease(colours)
        if (context != null) {
            CGContextDrawImage(context, CGRectMake(0.0, 0.0, side.toDouble(), side.toDouble()), picture)
            CGContextRelease(context)
        }
        context != null
    }
    CGImageRelease(picture)
    if (!drawn) return null
    return squaresIn(side) { x, y -> dots[(y * side + x) * 4] < 128u }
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
