package com.example.noteapp.ui.note.pdf

import com.example.noteapp.core.doc.MAX_PDF_IMPORT_PAGES
import com.example.noteapp.core.doc.addPdfPages
import com.example.noteapp.core.doc.addPlacedPdfPages
import com.example.noteapp.core.doc.pdfPageSize
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.platform.File
import com.example.noteapp.platform.asFile
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res

sealed interface PdfImportResult {
    /**
     * A PDF that has been stored and inspected and is ready to become pages. Not an outcome to show:
     * [PdfImporter.commit] turns it into [Imported]. A step of its own so the slow part (writing the
     * file, asking the renderer about every page) can run in the background and only the quick edit
     * to the document has to happen on the thread that draws it.
     */
    class Ready(val asset: String, val sizes: List<Pair<Float, Float>>) : PdfImportResult

    data class Imported(val pages: Int) : PdfImportResult
    data object NotAPdf : PdfImportResult
    data object PasswordProtected : PdfImportResult
    data object Unreadable : PdfImportResult
    data class TooManyPages(val count: Int) : PdfImportResult
    data object TooLarge : PdfImportResult
}

/** What to tell the person, in words that say what to do next. */
fun PdfImportResult.message(): String = when (this) {
    is PdfImportResult.Imported -> appCount(Res.plurals.pdf_imported, pages)
    PdfImportResult.NotAPdf -> appText(Res.string.pdf_not_pdf)
    PdfImportResult.PasswordProtected -> appText(Res.string.pdf_password)
    PdfImportResult.Unreadable -> appText(Res.string.pdf_unreadable)
    is PdfImportResult.TooManyPages ->
        appText(Res.string.pdf_too_many_pages, count, MAX_PDF_IMPORT_PAGES)
    PdfImportResult.TooLarge -> appText(Res.string.pdf_too_large)
    is PdfImportResult.Ready -> ""
}

/**
 * Puts a PDF into a note as pages.
 *
 * The file is stored first, then asked how many pages it has and how big each is, and only then are
 * pages created - so a PDF that turns out to be damaged or locked leaves the note exactly as it was
 * (the stored file is unreferenced and the next garbage collection removes it). [inspect] is the
 * one part that needs a real PDF engine, and is a parameter so everything else is testable.
 */
class PdfImporter(
    private val note: NoteStore.OpenNote,
    private val maxBytes: Int = MAX_BYTES,
    private val inspect: (File) -> List<Pair<Float, Float>> = ::inspectWithRenderer,
) {
    /** Stores and inspects [bytes]. Safe off the main thread: it does not touch the document. */
    fun prepare(bytes: ByteArray): PdfImportResult {
        if (bytes.size > maxBytes) return PdfImportResult.TooLarge
        if (!looksLikePdf(bytes)) return PdfImportResult.NotAPdf

        val asset = note.writeAsset(bytes, "pdf")
        val result = examine(asset)
        if (result !is PdfImportResult.Ready) note.giveUpAsset(asset)
        return result
    }

    private fun examine(asset: String): PdfImportResult {
        val sizes = try {
            inspect(note.assetPath(asset).asFile())
        } catch (failure: Exception) {
            return if (failure.isForPassword()) PdfImportResult.PasswordProtected else PdfImportResult.Unreadable
        }
        if (sizes.isEmpty() || sizes.any { (w, h) -> !(w > 0f && h > 0f) || w > MAX_PAGE_POINTS || h > MAX_PAGE_POINTS }) {
            return PdfImportResult.Unreadable
        }
        if (sizes.size > MAX_PDF_IMPORT_PAGES) return PdfImportResult.TooManyPages(sizes.size)

        return PdfImportResult.Ready(asset, sizes)
    }

    /** Creates the pages. One quick edit; call it on the thread that owns the document. */
    fun commit(ready: PdfImportResult.Ready): PdfImportResult.Imported {
        note.document.addPdfPages(ready.asset, ready.sizes.map { (w, h) -> pdfPageSize(w, h) })
        return PdfImportResult.Imported(ready.sizes.size)
    }

    /**
     * Places the pages as objects on [page], for a note with one page: an endless scroll or an
     * infinite canvas. [placementsFor] turns the PDF's page sizes into where each one goes.
     */
    fun commitPlaced(
        ready: PdfImportResult.Ready,
        page: com.example.noteapp.core.common.ObjectId,
        placementsFor: (List<Pair<Float, Float>>) -> List<com.example.noteapp.core.doc.Transform>,
    ): PdfImportResult.Imported {
        note.document.addPlacedPdfPages(page, ready.asset, placementsFor(ready.sizes))
        return PdfImportResult.Imported(ready.sizes.size)
    }

    /** Both steps, for a caller that does not care which thread does what. */
    fun import(bytes: ByteArray): PdfImportResult = when (val prepared = prepare(bytes)) {
        is PdfImportResult.Ready -> commit(prepared)
        else -> prepared
    }

    companion object {
        const val MAX_BYTES: Int = 256 * 1024 * 1024

        /** 200 inches: past this a "page" is a mistake, and the canvas has no use for it. */
        const val MAX_PAGE_POINTS: Float = 14_400f

        /** A PDF starts with `%PDF-`, though a few producers put a little before it. */
        fun looksLikePdf(bytes: ByteArray): Boolean {
            val window = minOf(bytes.size, 1024)
            val marker = "%PDF-".encodeToByteArray()
            outer@ for (start in 0..window - marker.size) {
                for (i in marker.indices) if (bytes[start + i] != marker[i]) continue@outer
                return true
            }
            return false
        }

        private fun inspectWithRenderer(file: File): List<Pair<Float, Float>> =
            openPdf(file).use { source -> (0 until source.pageCount).map(source::size) }
    }
}
