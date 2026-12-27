package com.example.noteapp.ui.note.pdf

import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.platform.File

/** A line of a PDF page's text, and where its characters are, as parts of the page from 0 to 1. */
class PdfTextLine(val text: String, val left: FloatArray, val right: FloatArray, val top: Float, val bottom: Float)

/** The text of an imported PDF's pages, for searching. Closing it lets go of the files. */
interface PdfTextSource : AutoCloseable {
    /** The lines of a page: none for a scan, a damaged file or one that is gone. */
    fun linesOf(ref: PdfPageRef): List<PdfTextLine>
}

/** The text of PDFs, which [fileOf] finds. */
expect fun pdfTextSource(fileOf: (String) -> File): PdfTextSource
