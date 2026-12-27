package com.example.noteapp.ui.note.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * [PdfRenderer] behind [PdfPageSource].
 *
 * The renderer allows exactly one page to be open at a time and is not thread-safe, so every call
 * here is synchronized and opens and closes its own page. A password-protected or damaged file
 * fails in the constructor (`SecurityException`, `IOException`), and the caller decides what to tell
 * the person.
 */
class AndroidPdfSource(file: File) : PdfPageSource {
    private val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer: PdfRenderer = try {
        PdfRenderer(descriptor)
    } catch (e: Throwable) {
        descriptor.close()
        throw e
    }

    override val pageCount: Int get() = renderer.pageCount

    @Synchronized
    override fun size(index: Int): Pair<Float, Float> {
        val page = renderer.openPage(index)
        try {
            return page.width.toFloat() to page.height.toFloat()
        } finally {
            page.close()
        }
    }

    @Synchronized
    override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap? {
        if (index !in 0 until renderer.pageCount) return null
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        // The renderer draws onto what is there, and most PDFs assume a white sheet.
        bitmap.eraseColor(Color.WHITE)
        val page = renderer.openPage(index)
        try {
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        } finally {
            page.close()
        }
        return bitmap
    }

    @Synchronized
    override fun close() {
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }
}

actual fun openPdf(file: File): PdfPageSource = AndroidPdfSource(file)
