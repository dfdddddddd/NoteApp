package com.example.noteapp.export

import androidx.compose.ui.graphics.Canvas
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.recycle
import com.example.noteapp.graphics.toBufferedImage
import com.example.noteapp.graphics.toImageBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory

/**
 * Pages of a PDF, each with what is drawn on it as one sharp picture.
 *
 * Android writes lines and letters into its PDFs. The Skia that comes with Compose for computers has no
 * writer of PDFs, so a page is drawn at the sharpness of a good printer and put in whole. It looks the
 * same and prints the same; typed text in it cannot be selected.
 */
class DesktopPdfPagesWriter : PdfPagesWriter {
    private val document = PDDocument(IOUtils.createTempFileOnlyStreamCache())

    override fun page(widthPoints: Int, heightPoints: Int, draw: (Canvas) -> Unit) {
        val page = PDPage(PDRectangle(widthPoints.toFloat(), heightPoints.toFloat()))
        document.addPage(page)
        val scale = minOf(DPI / 72f, sqrt(MOST_PIXELS / (widthPoints.toFloat() * heightPoints)))
        val bitmap = checkNotNull(newBitmap((widthPoints * scale).toInt().coerceAtLeast(1), (heightPoints * scale).toInt().coerceAtLeast(1))) { "no memory for the page" }
        try {
            val canvas = Canvas(bitmap.toImageBitmap())
            canvas.scale(scale, scale)
            draw(canvas)
            val picture = LosslessFactory.createFromImage(document, bitmap.toBufferedImage())
            PDPageContentStream(document, page).use { it.drawImage(picture, 0f, 0f, widthPoints.toFloat(), heightPoints.toFloat()) }
        } finally {
            bitmap.recycle()
        }
    }

    override fun finish(): ByteArray = document.use { ByteArrayOutputStream().also(it::save).toByteArray() }

    private companion object {
        const val DPI = 300f
        const val MOST_PIXELS = 40_000_000f
    }
}

actual fun pdfPagesWriter(): PdfPagesWriter = DesktopPdfPagesWriter()
