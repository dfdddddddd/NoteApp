@file:OptIn(ExperimentalForeignApi::class, ExperimentalUnsignedTypes::class)

package com.example.noteapp.export

import androidx.compose.ui.graphics.Canvas
import com.example.noteapp.core.platform.toBytes
import com.example.noteapp.core.platform.toData
import com.example.noteapp.graphics.heightPx
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.premultiplied
import com.example.noteapp.graphics.recycle
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.graphics.widthPx
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asPath
import com.example.noteapp.ui.note.pdf.PageGeometry
import com.example.noteapp.ui.note.pdf.openDocument
import kotlin.math.sqrt
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.CGColorRenderingIntent
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGDataConsumerCreateWithCFData
import platform.CoreGraphics.CGDataConsumerRelease
import platform.CoreGraphics.CGDataProviderCreateWithCFData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreate
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGPDFContextClose
import platform.CoreGraphics.CGPDFContextCreate
import platform.CoreGraphics.CGPDFContextCreateWithURL
import platform.CoreGraphics.CGPDFDocumentCreateWithProvider
import platform.CoreGraphics.CGPDFDocumentGetNumberOfPages
import platform.CoreGraphics.CGPDFDocumentGetPage
import platform.CoreGraphics.CGPDFDocumentRef
import platform.CoreGraphics.CGPDFDocumentRelease
import platform.CoreGraphics.CGPDFPageGetBoxRect
import platform.CoreGraphics.CGContextBeginPage
import platform.CoreGraphics.CGContextEndPage
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGPDFMediaBox
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMutableData
import platform.Foundation.NSURL

/** Pages of a PDF, each with what is drawn on it as one sharp picture, for the reason in `DesktopPdfPagesWriter`. */
class ApplePdfPagesWriter : PdfPagesWriter {
    private val data = NSMutableData()
    private val context: CGContextRef

    init {
        @Suppress("UNCHECKED_CAST")
        val into = CFBridgingRetain(data) as CFMutableDataRef
        val consumer = CGDataConsumerCreateWithCFData(into)
        context = checkNotNull(CGPDFContextCreate(consumer, null, null)) { "no PDF can be made" }
        CGDataConsumerRelease(consumer)
        CFRelease(into)
    }

    override fun page(widthPoints: Int, heightPoints: Int, draw: (Canvas) -> Unit) {
        val scale = minOf(DPI / 72f, sqrt(MOST_PIXELS / (widthPoints.toFloat() * heightPoints)))
        val bitmap = checkNotNull(newBitmap((widthPoints * scale).toInt().coerceAtLeast(1), (heightPoints * scale).toInt().coerceAtLeast(1))) { "no memory for the page" }
        val box = CGRectMake(0.0, 0.0, widthPoints.toDouble(), heightPoints.toDouble())
        CGContextBeginPage(context, box)
        try {
            val canvas = Canvas(bitmap.toImageBitmap())
            canvas.scale(scale, scale)
            draw(canvas)
            val width = bitmap.widthPx
            val height = bitmap.heightPx
            @Suppress("UNCHECKED_CAST")
            val bytes = CFBridgingRetain(bitmap.premultiplied().toData()) as CFDataRef
            val provider = CGDataProviderCreateWithCFData(bytes)
            val colours = CGColorSpaceCreateDeviceRGB()
            val picture = CGImageCreate(
                width.toULong(), height.toULong(), 8u, 32u, (width * 4).toULong(), colours,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little, provider, null, true, CGColorRenderingIntent.kCGRenderingIntentDefault,
            )
            CGContextDrawImage(context, box, picture)
            CGImageRelease(picture)
            CGColorSpaceRelease(colours)
            CGDataProviderRelease(provider)
            CFRelease(bytes)
        } finally {
            CGContextEndPage(context)
            bitmap.recycle()
        }
    }

    override fun finish(): ByteArray {
        CGPDFContextClose(context)
        CGContextRelease(context)
        return data.toBytes()
    }

    private companion object {
        const val DPI = 300f
        const val MOST_PIXELS = 40_000_000f
    }
}

actual fun pdfPagesWriter(): PdfPagesWriter = ApplePdfPagesWriter()

/**
 * Lays a note's marks over the original pages of the PDFs it was made from, as `PdfOriginalMerger` does on
 * Java: text stays text and lines stay lines. What CoreGraphics leaves behind are the links of the original.
 */
object AppleOriginalsMerger : OriginalsMerger {
    override fun merge(marks: ByteArray, originals: Map<Int, OriginalPage>, output: File) {
        val sources = HashMap<File, CGPDFDocumentRef>()
        val marksDocument = open(marks)
        @Suppress("UNCHECKED_CAST")
        val address = CFBridgingRetain(NSURL.fileURLWithPath(output.asPath().toString())) as CFURLRef
        val context = CGPDFContextCreateWithURL(address, null, null)
        CFRelease(address)
        try {
            checkNotNull(context) { "the PDF cannot be written" }
            for (index in 0 until CGPDFDocumentGetNumberOfPages(marksDocument).toInt()) {
                val marksPage = checkNotNull(CGPDFDocumentGetPage(marksDocument, (index + 1).toULong())) { "no page $index" }
                val (marksWidth, marksHeight) = CGPDFPageGetBoxRect(marksPage, kCGPDFMediaBox).useContents { size.width to size.height }
                val original = originals[index]
                val page = original?.let { CGPDFDocumentGetPage(sources.getOrPut(it.file) { openDocument(it.file) }, (it.pageIndex + 1).toULong()) }
                val geometry = page?.let(PageGeometry::of)
                val left = if (geometry != null) original.spaceLeft * geometry.visibleWidth else 0.0
                val right = if (geometry != null) original.spaceRight * geometry.visibleWidth else 0.0
                val width = geometry?.let { it.visibleWidth + left + right } ?: marksWidth
                val height = geometry?.visibleHeight ?: marksHeight
                CGContextBeginPage(context, CGRectMake(0.0, 0.0, width, height))
                if (page != null && geometry != null) {
                    CGContextSaveGState(context)
                    CGContextTranslateCTM(context, left, 0.0)
                    geometry.draw(page, context)
                    CGContextRestoreGState(context)
                    if (marksWidth > 0 && marksHeight > 0) CGContextScaleCTM(context, width / marksWidth, height / marksHeight)
                }
                CGContextDrawPDFPage(context, marksPage)
                CGContextEndPage(context)
            }
        } finally {
            context?.let { CGPDFContextClose(it); CGContextRelease(it) }
            CGPDFDocumentRelease(marksDocument)
            sources.values.forEach(::CGPDFDocumentRelease)
        }
    }

    private fun open(pdf: ByteArray): CGPDFDocumentRef {
        @Suppress("UNCHECKED_CAST")
        val bytes = CFBridgingRetain(pdf.toData()) as CFDataRef
        val provider = CGDataProviderCreateWithCFData(bytes)
        CFRelease(bytes)
        return checkNotNull(CGPDFDocumentCreateWithProvider(provider).also { CGDataProviderRelease(provider) }) { "the marks are no PDF" }
    }
}
