package com.example.noteapp.export

import androidx.compose.ui.graphics.Canvas

/**
 * Pages of a PDF being drawn, behind an interface.
 *
 * `android.graphics.pdf.PdfDocument` needs a real device's graphics stack; the JVM test runtime
 * has no working one. Everything that decides *what* goes on which page - which layers, which pages
 * have an original beneath them, what to do when merging fails - is tested against a fake, and this
 * thin adapter is the one part that is not run here.
 */
interface PdfPagesWriter {
    /** Starts a page [widthPoints] by [heightPoints] (whole points, 1/72 inch) and draws it. */
    fun page(widthPoints: Int, heightPoints: Int, draw: (Canvas) -> Unit)

    /** The finished PDF. */
    fun finish(): ByteArray
}

expect fun pdfPagesWriter(): PdfPagesWriter
