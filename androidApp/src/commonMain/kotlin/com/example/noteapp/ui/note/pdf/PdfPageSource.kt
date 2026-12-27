package com.example.noteapp.ui.note.pdf

import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.platform.File


/**
 * The pages of one PDF file, as something that can be asked for their size and a picture.
 *
 * An interface because every platform has a reader of its own, and because Android's is a native
 * framework class that the JVM test runtime cannot run: everything above this - the cache, the choice of resolution, the drawing, the import - is
 * tested against a fake, and the real renderer is the one thin adapter below that is not.
 */
interface PdfPageSource : AutoCloseable {
    val pageCount: Int

    /** The size of page [index] in points (1/72 inch). */
    fun size(index: Int): Pair<Float, Float>

    /** Page [index] drawn on white at [widthPx] x [heightPx], or null if it cannot be rendered. */
    fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap?
}

/** Opens a PDF. Throws when it is damaged, or has a password: see [isForPassword]. */
expect fun openPdf(file: File): PdfPageSource

/** Whether that is why [openPdf] threw it. */
expect fun Throwable.isForPassword(): Boolean
