package com.example.noteapp.core.export

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.format.zip.ZipReader
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The Word writer's output, as real parsers see it: every part is well-formed XML, and the files
 * are written out where `scripts/verify-exports.sh` can open them with python-docx and LibreOffice.
 */
class DocxFilesTest {

    private val outputDirectory = File("build/export-samples").apply { mkdirs() }

    private fun png(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.color = Color(200, 0, 0, 220)
        g.setStroke(java.awt.BasicStroke(width / 60f))
        g.drawLine(width / 10, height / 2, width * 9 / 10, height / 3)
        g.drawOval(width / 3, height / 2, width / 3, height / 5)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    private fun assertWellFormed(docx: ByteArray) {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        ZipReader.open(docx, com.example.noteapp.core.platform.JavaDeflate).use { zip ->
            val xmlParts = listOf(
                "[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/_rels/document.xml.rels",
                "word/styles.xml", "word/numbering.xml", "word/settings.xml", "docProps/core.xml", "docProps/app.xml",
            )
            for (name in xmlParts) {
                factory.newDocumentBuilder().parse(ByteArrayInputStream(zip.read(name)))
            }
        }
    }

    @Test
    fun `every part of the kitchen sink is well formed xml and the file is written for the readers`() {
        val sample = DocxSamples.kitchenSink()
        val page = sample.document.state.firstPage()!!
        sample.document.addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt(10f, 10f, 100f, 100f))
        val docx = DocxExporter.export(
            sample.document.state, "Kitchen sink", sample.layout,
            pictures = DocxPictureSource { _, _, w, h -> png(w, h) },
            deflate = com.example.noteapp.core.platform.JavaDeflate,
        )
        assertWellFormed(docx)
        File(outputDirectory, "kitchen-sink.docx").writeBytes(docx)
        assertTrue(docx.size > 1_000)
    }

    @Test
    fun `an endless note writes its drawing as pictures after the text`() {
        val sample = DocxSamples.kitchenSink()
        sample.document.addStroke(sample.document.state.firstPage()!!, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt(10f, 10f, 100f, 100f))
        var requests = 0
        val docx = DocxExporter.export(
            sample.document.state, "Endless", DocxSamples.layoutOf(sample.document, com.example.noteapp.core.doc.CanvasMode.INFINITE_SCROLL).let {
                // One page, as an endless note has: reuse the first descriptor.
                com.example.noteapp.core.canvas.CanvasLayout.of(
                    com.example.noteapp.core.doc.CanvasMode.INFINITE_SCROLL,
                    listOf(com.example.noteapp.core.canvas.PageDescriptor(it.pages[0].id, com.example.noteapp.core.doc.PageSize.DEFAULT, com.example.noteapp.core.doc.BackgroundSpec.BLANK)),
                    contentBounds = RectPt(0f, 0f, 500f, 2_300f),
                )
            },
            contentBounds = RectPt(0f, 0f, 500f, 2_300f),
            pictures = DocxPictureSource { _, _, w, h -> requests++; png(w, h) },
        )
        assertWellFormed(docx)
        // 2 336 pt of drawing on a page whose text area is about 700 pt tall: several slices.
        assertTrue(requests >= 3, "slices: $requests")
        File(outputDirectory, "endless.docx").writeBytes(docx)
    }
}
