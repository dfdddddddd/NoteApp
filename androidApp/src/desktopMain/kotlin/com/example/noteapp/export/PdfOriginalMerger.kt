package com.example.noteapp.export

import org.apache.pdfbox.Loader
import org.apache.pdfbox.io.IOUtils
import org.apache.pdfbox.multipdf.LayerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.util.Matrix
import java.io.File

/**
 * The same as on Android, by the PdfBox that is made for computers.
 *
 * Lays a note's marks over the *original* pages of the PDFs it was made from.
 *
 * ## Why this exists
 *
 * A PDF imported for annotation is never modified. When it is exported with its annotations, the
 * honest result is the original page - its text still selectable, its lines still vector, its
 * links still links - with the marks on top, not a photograph of the page. So this takes each marks page as a picture-less overlay and put it over the original.
 *
 * ## What it does
 *
 * [marks] is a PDF with one page per page of the note, drawn without the original beneath it.
 * For every page in [originals], the output page is the original (at its visible size, rotation
 * and crop applied) with that marks page drawn over it, scaled by the rounding between the marks
 * page's whole-point size and the original's. Where the page was widened, the original keeps its size
 * and the output page is wider by the space at its sides. Every other page is the marks page as it is.
 *
 * Sources are opened one file at a time through scratch files rather than in memory, so a 300-page
 * textbook is not read into RAM to annotate one page.
 */
object PdfOriginalMerger {

    /** A source page as it is seen: where its crop box sits, its turn, and the size that gives. */
    internal class Geometry(
        /**
         * Where the crop box's lower left sits relative to the media box's. The imported form's own
         * origin is the media box's lower left (the library shifts it there), so this is how far to
         * move the form to put the crop box at the origin.
         */
        val cropOffsetX: Float,
        val cropOffsetY: Float,
        val cropWidth: Float,
        val cropHeight: Float,
        /** 0, 90, 180 or 270, clockwise, as the page's /Rotate says. */
        val turn: Int,
    ) {
        val visibleWidth: Float get() = if (turn == 90 || turn == 270) cropHeight else cropWidth
        val visibleHeight: Float get() = if (turn == 90 || turn == 270) cropWidth else cropHeight

        /**
         * Maps a point of the crop box, measured from its lower left, to the page as seen.
         *
         * Worked out by hand and checked on rendered pages: a quarter turn clockwise takes the
         * crop box's left edge to the top, so (x, y) lands at (y, width - x).
         */
        fun turnMatrix(): Matrix = when (turn) {
            90 -> Matrix(0f, -1f, 1f, 0f, 0f, cropWidth)
            180 -> Matrix(-1f, 0f, 0f, -1f, cropWidth, cropHeight)
            270 -> Matrix(0f, 1f, -1f, 0f, cropHeight, 0f)
            else -> Matrix()
        }
    }

    internal fun geometryOf(page: PDPage): Geometry {
        val crop = page.cropBox
        val media = page.mediaBox
        return Geometry(
            cropOffsetX = crop.lowerLeftX - media.lowerLeftX,
            cropOffsetY = crop.lowerLeftY - media.lowerLeftY,
            cropWidth = crop.width,
            cropHeight = crop.height,
            turn = ((page.rotation % 360) + 360) % 360 / 90 * 90,
        )
    }

    /**
     * Writes the merged document to [output].
     *
     * @throws java.io.IOException when a source cannot be read or the result cannot be written. The
     *   caller falls back to drawing the original as a picture, so nothing is lost.
     */
    fun merge(
        marks: ByteArray,
        originals: Map<Int, OriginalPage>,
        output: File,
    ) {
        val sources = HashMap<File, PDDocument>()
        val geometries = HashMap<Pair<File, Int>, Geometry>()
        try {
            Loader.loadPDF(marks, "", null, null, IOUtils.createTempFileOnlyStreamCache()).use { marksDocument ->
                PDDocument(IOUtils.createTempFileOnlyStreamCache()).use { result ->
                    val layers = LayerUtility(result)
                    for (index in 0 until marksDocument.numberOfPages) {
                        val marksPage = marksDocument.getPage(index)
                        val marksBox = marksPage.mediaBox
                        val original = originals[index]
                        val source = original?.let {
                            sources.getOrPut(it.file) { Loader.loadPDF(it.file, IOUtils.createTempFileOnlyStreamCache()) }
                        }
                        val originalPage: PDPage? = if (original != null && source != null &&
                            original.pageIndex in 0 until source.numberOfPages
                        ) {
                            source.getPage(original.pageIndex)
                        } else {
                            null
                        }
                        val geometry = originalPage?.let { geometries.getOrPut(original!!.file to original.pageIndex) { geometryOf(it) } }

                        val left = if (geometry != null) original!!.spaceLeft * geometry.visibleWidth else 0f
                        val right = if (geometry != null) original!!.spaceRight * geometry.visibleWidth else 0f
                        val width = geometry?.let { it.visibleWidth + left + right } ?: marksBox.width
                        val height = geometry?.visibleHeight ?: marksBox.height
                        val page = PDPage(PDRectangle(width, height))
                        result.addPage(page)
                        PDPageContentStream(result, page, PDPageContentStream.AppendMode.APPEND, true, true).use { content ->
                            if (originalPage != null && geometry != null) {
                                // The turn and the crop are applied here, by the matrix above, rather
                                // than left to the library's import, so the page is imported plain:
                                // upright and uncropped.
                                originalPage.rotation = 0
                                originalPage.cropBox = originalPage.mediaBox
                                val form = layers.importPageAsForm(source, originalPage)
                                content.saveGraphicsState()
                                content.addRect(left, 0f, geometry.visibleWidth, height)
                                content.clip()
                                content.transform(Matrix.getTranslateInstance(left, 0f))
                                content.transform(geometry.turnMatrix())
                                content.transform(Matrix.getTranslateInstance(-geometry.cropOffsetX, -geometry.cropOffsetY))
                                content.drawForm(form)
                                content.restoreGraphicsState()
                            }
                            val overlay = layers.importPageAsForm(marksDocument, marksPage)
                            content.saveGraphicsState()
                            if (originalPage != null && marksBox.width > 0f && marksBox.height > 0f) {
                                content.transform(Matrix.getScaleInstance(width / marksBox.width, height / marksBox.height))
                            }
                            content.drawForm(overlay)
                            content.restoreGraphicsState()
                        }
                    }
                    result.save(output)
                }
            }
        } finally {
            sources.values.forEach { runCatching { it.close() } }
        }
    }
}
