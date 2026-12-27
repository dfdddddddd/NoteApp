package com.example.noteapp.export

import android.graphics.pdf.PdfDocument
import androidx.compose.ui.graphics.Canvas

/** [PdfDocument] as a [PdfPagesWriter]: vector drawing, real fonts, one page per call. */
class AndroidPdfPagesWriter : PdfPagesWriter {
    private val document = PdfDocument()
    private var number = 0

    override fun page(widthPoints: Int, heightPoints: Int, draw: (Canvas) -> Unit) {
        val info = PdfDocument.PageInfo.Builder(widthPoints, heightPoints, ++number).create()
        val page = document.startPage(info)
        try {
            draw(Canvas(page.canvas))
        } finally {
            document.finishPage(page)
        }
    }

    override fun finish(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        document.writeTo(out)
        document.close()
        return out.toByteArray()
    }
}

actual fun pdfPagesWriter(): PdfPagesWriter = AndroidPdfPagesWriter()
