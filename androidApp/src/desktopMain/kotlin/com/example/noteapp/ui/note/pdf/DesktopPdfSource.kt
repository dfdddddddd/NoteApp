package com.example.noteapp.ui.note.pdf

import com.example.noteapp.export.PdfOriginalMerger
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.finished
import com.example.noteapp.graphics.toPicture
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.rendering.RenderDestination

/** PdfBox behind [PdfPageSource]. A document is for one thread at a time, so every call waits its turn. */
class DesktopPdfSource(file: File) : PdfPageSource {
    private val document = Loader.loadPDF(file, IOUtils.createTempFileOnlyStreamCache())
    private val renderer = PDFRenderer(document).apply { isSubsamplingAllowed = true }

    override val pageCount: Int get() = document.numberOfPages

    @Synchronized
    override fun size(index: Int): Pair<Float, Float> = PdfOriginalMerger.geometryOf(document.getPage(index)).let { it.visibleWidth to it.visibleHeight }

    @Synchronized
    override fun render(index: Int, widthPx: Int, heightPx: Int): Bitmap? {
        if (index !in 0 until document.numberOfPages) return null
        val (width, height) = size(index)
        val image = BufferedImage(widthPx, heightPx, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        try {
            graphics.background = Color.WHITE
            graphics.clearRect(0, 0, widthPx, heightPx)
            renderer.renderPageToGraphics(index, graphics, widthPx / width, heightPx / height, RenderDestination.VIEW)
        } finally {
            graphics.dispose()
        }
        return image.toPicture().finished()
    }

    @Synchronized
    override fun close() { runCatching { document.close() } }
}

actual fun openPdf(file: File): PdfPageSource = DesktopPdfSource(file)
