@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.ui.note.pdf

import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.bitmapOfRows
import com.example.noteapp.graphics.finished
import com.example.noteapp.platform.File
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.asPath
import com.example.noteapp.platform.hold

import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGAffineTransform
import platform.CoreGraphics.CGAffineTransformMake
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextClipToRect
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawPDFPage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGPDFDocumentCreateWithURL
import platform.CoreGraphics.CGPDFDocumentGetNumberOfPages
import platform.CoreGraphics.CGPDFDocumentGetPage
import platform.CoreGraphics.CGPDFDocumentIsUnlocked
import platform.CoreGraphics.CGPDFDocumentRef
import platform.CoreGraphics.CGPDFDocumentRelease
import platform.CoreGraphics.CGPDFDocumentUnlockWithPassword
import platform.CoreGraphics.CGPDFPageGetBoxRect
import platform.CoreGraphics.CGPDFPageGetRotationAngle
import platform.CoreGraphics.CGPDFPageRef
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGPDFCropBox
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSMakeRange
import platform.Foundation.NSURL
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.PDFKit.PDFDocument
import platform.PDFKit.PDFPage
import platform.PDFKit.PDFSelection
import platform.PDFKit.kPDFDisplayBoxMediaBox

/** The file cannot be read without its password. */
class PdfHasPassword : IllegalStateException("the PDF has a password")

actual fun Throwable.isForPassword(): Boolean = this is PdfHasPassword

actual fun openPdf(file: File): PdfPageSource = ApplePdfSource(file)

/** Opens it, or says why not. Whoever asks lets go of it with `CGPDFDocumentRelease`. */
internal fun openDocument(file: File): CGPDFDocumentRef {
    @Suppress("UNCHECKED_CAST")
    val address = CFBridgingRetain(NSURL.fileURLWithPath(file.asPath().toString())) as CFURLRef
    val document = try { CGPDFDocumentCreateWithURL(address) } finally { CFRelease(address) }
    checkNotNull(document) { "not a PDF" }
    // Many are encrypted against changes only, and open with no password at all.
    if (!CGPDFDocumentIsUnlocked(document) && !CGPDFDocumentUnlockWithPassword(document, "")) {
        CGPDFDocumentRelease(document)
        throw PdfHasPassword()
    }
    return document
}

/** A page as it is seen: where its crop box is, and its turn. The same as `PdfOriginalMerger.Geometry` on Java. */
internal class PageGeometry(val left: Double, val bottom: Double, val width: Double, val height: Double, val turn: Int) {
    private val onItsSide get() = turn == 90 || turn == 270
    val visibleWidth: Double get() = if (onItsSide) height else width
    val visibleHeight: Double get() = if (onItsSide) width else height

    /** From the crop box, measured from its lower left, to the page as seen. */
    private fun turned(): CValue<CGAffineTransform> = when (turn) {
        90 -> CGAffineTransformMake(0.0, -1.0, 1.0, 0.0, 0.0, width)
        180 -> CGAffineTransformMake(-1.0, 0.0, 0.0, -1.0, width, height)
        270 -> CGAffineTransformMake(0.0, 1.0, -1.0, 0.0, height, 0.0)
        else -> CGAffineTransformMake(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    }

    /** Draws [page] so that what is seen of it has its lower left at the origin. */
    fun draw(page: CGPDFPageRef, on: CGContextRef) {
        CGContextClipToRect(on, CGRectMake(0.0, 0.0, visibleWidth, visibleHeight))
        CGContextConcatCTM(on, turned())
        CGContextTranslateCTM(on, -left, -bottom)
        CGContextDrawPDFPage(on, page)
    }

    /** A box of the PDF as parts of the page as seen, from its upper left: left, top, right, bottom. */
    fun seen(x: Double, y: Double, w: Double, h: Double): FloatArray {
        val corners = listOf(x - left to y - bottom, x + w - left to y + h - bottom).map { (px, py) ->
            when (turn) {
                90 -> py to width - px
                180 -> width - px to height - py
                270 -> height - py to px
                else -> px to py
            }
        }
        val xs = corners.map { it.first }
        val ys = corners.map { it.second }
        return floatArrayOf(
            (xs.min() / visibleWidth).toFloat(), (1 - ys.max() / visibleHeight).toFloat(),
            (xs.max() / visibleWidth).toFloat(), (1 - ys.min() / visibleHeight).toFloat(),
        )
    }

    companion object {
        fun of(page: CGPDFPageRef): PageGeometry = CGPDFPageGetBoxRect(page, kCGPDFCropBox).useContents {
            PageGeometry(origin.x, origin.y, size.width, size.height, ((CGPDFPageGetRotationAngle(page) % 360) + 360) % 360 / 90 * 90)
        }
    }
}

/** CoreGraphics behind [PdfPageSource]. A document is for one thread at a time, so every call waits its turn. */
class ApplePdfSource(file: File) : PdfPageSource {
    private val guard = Guard()
    private var document: CGPDFDocumentRef? = openDocument(file)

    override val pageCount: Int = CGPDFDocumentGetNumberOfPages(document).toInt()

    /** Apple counts them from one. */
    private fun page(index: Int): CGPDFPageRef? = document?.let { CGPDFDocumentGetPage(it, (index + 1).toULong()) }

    override fun size(index: Int): Pair<Float, Float> = guard.hold {
        PageGeometry.of(checkNotNull(page(index)) { "no page $index" }).let { it.visibleWidth.toFloat() to it.visibleHeight.toFloat() }
    }

    override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap? = guard.hold {
        val page = page(index) ?: return@hold null
        val geometry = PageGeometry.of(page)
        drawnOnWhite(widthPx, heightPx) { context ->
            CGContextScaleCTM(context, widthPx / geometry.visibleWidth, heightPx / geometry.visibleHeight)
            geometry.draw(page, context)
        }
    }

    override fun close() = guard.hold {
        document?.let(::CGPDFDocumentRelease)
        document = null
    }
}

/** What [draw] draws on white. The origin is the lower left, as everywhere in CoreGraphics. */
private fun drawnOnWhite(width: Int, height: Int, draw: (CGContextRef) -> Unit): Bitmap? {
    val pixels = IntArray(width * height)
    val drawn = pixels.usePinned { pinned ->
        val colours = CGColorSpaceCreateDeviceRGB()
        // In this order each pixel is one number, 0xAARRGGBB, which is how pictures are read here.
        val how = CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little
        val context = CGBitmapContextCreate(pinned.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), colours, how)
        CGColorSpaceRelease(colours)
        if (context == null) return@usePinned false
        CGContextSetRGBFillColor(context, 1.0, 1.0, 1.0, 1.0)
        CGContextFillRect(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()))
        draw(context)
        CGContextRelease(context)
        true
    }
    if (!drawn) return null
    return bitmapOfRows(width, height) { y, row -> pixels.copyInto(row, 0, y * width, (y + 1) * width) }.finished()
}

actual fun pdfTextSource(fileOf: (String) -> File): PdfTextSource = ApplePdfText(fileOf)

/** [PdfTextSource] by PDFKit. One file is kept open at a time, as on the other systems. */
class ApplePdfText(private val fileOf: (String) -> File) : PdfTextSource {
    private var asset: String? = null
    private var document: PDFDocument? = null

    override fun linesOf(ref: PdfPageRef): List<PdfTextLine> = runCatching {
        if (asset != ref.asset) {
            close()
            asset = ref.asset
            document = PDFDocument(NSURL.fileURLWithPath(fileOf(ref.asset).asPath().toString()))
        }
        val opened = document ?: return@runCatching emptyList()
        if (ref.index !in 0 until opened.pageCount.toInt()) return@runCatching emptyList()
        val page = opened.pageAtIndex(ref.index.toULong()) ?: return@runCatching emptyList()
        val geometry = PageGeometry.of(page.pageRef ?: return@runCatching emptyList())
        val whole = page.selectionForRange(NSMakeRange(0u, page.numberOfCharacters)) ?: return@runCatching emptyList()
        whole.selectionsByLine().mapNotNull { (it as? PDFSelection)?.let { line -> lineOf(line, page, geometry) } }
    }.getOrDefault(emptyList())

    private fun lineOf(line: PDFSelection, page: PDFPage, geometry: PageGeometry): PdfTextLine? {
        if (line.numberOfTextRangesOnPage(page).toInt() == 0) return null
        val text = line.string?.trimEnd('\n', '\r')?.takeIf { it.isNotBlank() } ?: return null
        val box = seen(line.boundsForPage(page), geometry)
        val first = line.rangeAtIndex(0u, page).useContents { location.toLong() }
        val left = FloatArray(text.length)
        val right = FloatArray(text.length)
        for (i in text.indices) {
            val character = seen(page.characterBoundsAtIndex(first + i), geometry)
            // Some PDFs have PDFKit count differently from its own text. Then the letters are spread along the line.
            val isInLine = character[2] > character[0] && character[0] >= box[0] - SLACK && character[2] <= box[2] + SLACK && character[1] < box[3] && character[3] > box[1]
            left[i] = if (isInLine) character[0] else box[0] + (box[2] - box[0]) * i / text.length
            right[i] = if (isInLine) character[2] else box[0] + (box[2] - box[0]) * (i + 1) / text.length
        }
        return PdfTextLine(text, left, right, box[1], box[3])
    }

    private fun seen(rect: CValue<CGRect>, geometry: PageGeometry): FloatArray = rect.useContents { geometry.seen(origin.x, origin.y, size.width, size.height) }

    override fun close() {
        document = null
        asset = null
    }

    private companion object {
        const val SLACK = 0.01f
    }
}
