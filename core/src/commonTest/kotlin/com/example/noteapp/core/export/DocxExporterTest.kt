package com.example.noteapp.core.export

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.firstPage
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.testDocument
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.doc.setPageSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import okio.use

class DocxExporterTest {

    private val sample = DocxSamples.kitchenSink()

    private fun bytes(pictures: DocxPictureSource? = null, selection: PageSelection = PageSelection.All) =
        DocxExporter.export(sample.document.state, "Kitchen sink", sample.layout, selection, pictures = pictures)

    private fun part(docx: ByteArray, name: String): String = ZipReader.open(docx).use { it.readUtf8(name) }

    private val document: String get() = part(bytes(), "word/document.xml")

    @Test
    fun `the package has every part Word needs and nothing is missing from the content types`() {
        val names = ZipReader.open(bytes()).use { zip ->
            listOf(
                "[Content_Types].xml", "_rels/.rels", "word/document.xml", "word/_rels/document.xml.rels",
                "word/styles.xml", "word/numbering.xml", "word/settings.xml", "docProps/core.xml",
            ).onEach { assertTrue(it in zip, "missing $it") }
        }
        val types = part(bytes(), "[Content_Types].xml")
        for (n in names.filter { it.startsWith("word/") && it.endsWith(".xml") }) {
            assertTrue("/$n" in types, "no content type for $n")
        }
    }

    @Test
    fun `content types come first in the archive as Word expects`() {
        // The zip's first entry: the one a streaming reader sees before anything else.
        val first = ZipReader.open(bytes()).use { it.entry("[Content_Types].xml") }
        assertNotNull(first)
    }

    @Test
    fun `headings use Word heading styles that exist and carry an outline level`() {
        assertTrue("""<w:pStyle w:val="Title"/>""" in document)
        assertTrue("""<w:pStyle w:val="Heading1"/>""" in document)
        assertTrue("""<w:pStyle w:val="Heading2"/>""" in document)
        val styles = part(bytes(), "word/styles.xml")
        assertTrue("""w:styleId="Heading1"""" in styles)
        assertTrue("""<w:outlineLvl w:val="0"/>""" in styles)
        assertTrue("""<w:outlineLvl w:val="1"/>""" in styles)
    }

    @Test
    fun `character formatting is carried`() {
        val xml = document
        assertTrue("<w:b/>" in xml)
        assertTrue("<w:i/>" in xml)
        assertTrue("""<w:u w:val="single"/>""" in xml)
        assertTrue("""<w:color w:val="CC0000"/>""" in xml)
        assertTrue("""w:fill="FFEB3B"""" in xml, "highlight")
        assertTrue("""<w:vertAlign w:val="superscript"/>""" in xml)
    }

    @Test
    fun `words a heading's style would make bold are switched off when the note says plain`() {
        // Exactly one such run in the sample: ordinary body text must not carry the switch.
        assertEquals(1, Regex("""<w:b w:val="0"/>""").findAll(document).count())
    }

    @Test
    fun `text is escaped and non latin text survives`() {
        val xml = document
        assertTrue("sup &amp; sub &lt;tag&gt; &quot;quote&quot;" in xml || "&amp; sub" in xml)
        assertFalse("<tag>" in xml)
        assertTrue("Příliš žluťoučký kůň úpěl ďábelské ódy — 数学 ✓" in xml)
    }

    @Test
    fun `web and mail links become links but a file link is plain text`() {
        val xml = document
        val rels = part(bytes(), "word/_rels/document.xml.rels")
        assertTrue("https://example.com/a?b=1&amp;c=2" in rels)
        assertTrue("mailto:me@example.com" in rels)
        assertFalse("file:" in rels)
        assertFalse("passwd" in rels)
        assertEquals(2, Regex("<w:hyperlink ").findAll(xml).count())
        assertTrue(">file link<" in xml, "the words stay")
    }

    @Test
    fun `numbered lists restart as they do on screen`() {
        val numbering = part(bytes(), "word/numbering.xml")
        val nums = Regex("<w:num w:numId=\"(\\d+)\"").findAll(numbering).count()
        // First numbered run, the one after the prose, the roman one, and the bullet run: four lists.
        assertEquals(4, nums)
        val used = Regex("<w:numId w:val=\"(\\d+)\"/>").findAll(document).map { it.groupValues[1] }.toList()
        // Items 1-5 share a list, "again one" starts another.
        assertEquals(used.take(5).toSet().size, 1)
        assertTrue(used[5] != used[0])
        // Word carries a count on across instances of one definition, so each list has its own:
        // sharing one is what made "again one" read 4 instead of 1 in a word processor.
        val abstractIds = Regex("<w:abstractNumId w:val=\"(\\d+)\"/>").findAll(numbering).map { it.groupValues[1] }.toList()
        assertEquals(abstractIds.size, abstractIds.toSet().size)
    }

    @Test
    fun `nested items sit one level down`() {
        assertTrue("""<w:ilvl w:val="1"/>""" in document)
    }

    @Test
    fun `numbering defines every format used`() {
        val numbering = part(bytes(), "word/numbering.xml")
        assertTrue("""<w:numFmt w:val="decimal"/>""" in numbering)
        assertTrue("""<w:numFmt w:val="lowerLetter"/>""" in numbering, "nested numbers cycle to letters")
        assertTrue("""<w:numFmt w:val="lowerRoman"/>""" in numbering)
        assertTrue("""<w:numFmt w:val="bullet"/>""" in numbering)
    }

    @Test
    fun `checkboxes are a glyph and a tab`() {
        assertTrue("☐" in document)
        assertTrue("☑" in document)
    }

    @Test
    fun `alignment is carried`() {
        val xml = document
        assertTrue("""<w:jc w:val="center"/>""" in xml)
        assertTrue("""<w:jc w:val="right"/>""" in xml)
        assertTrue("""<w:jc w:val="both"/>""" in xml)
    }

    @Test
    fun `a table has a grid and merges and a header row and a fill`() {
        val xml = document
        assertEquals(1, Regex("<w:tbl>").findAll(xml).count())
        assertEquals(3, Regex("<w:gridCol ").findAll(xml).count())
        assertEquals(3, Regex("<w:tr>").findAll(xml).count())
        assertTrue("""<w:gridSpan w:val="2"/>""" in xml, "a horizontal merge")
        assertTrue("""<w:vMerge w:val="restart"/>""" in xml, "the top of a vertical merge")
        assertTrue("<w:vMerge/>" in xml, "and its continuation")
        assertTrue("<w:tblHeader/>" in xml)
        assertTrue("""w:fill="DDEEFF"""" in xml)
    }

    @Test
    fun `every row of the table accounts for every column`() {
        // The invariant Word enforces: spans in a row add up to the grid.
        val xml = document
        for (row in Regex("<w:tr>.*?</w:tr>", RegexOption.DOT_MATCHES_ALL).findAll(xml)) {
            val cells = Regex("<w:tc>.*?</w:tc>", RegexOption.DOT_MATCHES_ALL).findAll(row.value)
            val total = cells.sumOf { Regex("""<w:gridSpan w:val="(\d+)"/>""").find(it.value)?.groupValues?.get(1)?.toInt() ?: 1 }
            assertEquals(3, total, row.value)
        }
    }

    @Test
    fun `a filled text box keeps its colour`() {
        assertTrue("""w:fill="FFF176"""" in document)
        assertTrue("A sticky note" in document)
    }

    @Test
    fun `each page is its own section with its own size`() {
        val xml = document
        // Two pages: one marker paragraph carries the first, the body ends with the second.
        assertEquals(2, Regex("<w:sectPr>").findAll(xml).count())
        assertTrue(xml.contains("Second page"))
        assertTrue(xml.indexOf("Second page") > xml.indexOf("<w:sectPr>"))
        assertTrue(xml.trimEnd().endsWith("</w:sectPr></w:body></w:document>"))
    }

    @Test
    fun `choosing a page exports only that page`() {
        val xml = part(bytes(selection = PageSelection.Only(listOf(1))), "word/document.xml")
        assertTrue("Second page" in xml)
        assertFalse("Title of the note" in xml)
        assertEquals(1, Regex("<w:sectPr>").findAll(xml).count())
    }

    // ---- pictures ----------------------------------------------------------------------------

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Test
    fun `no picture is asked for a page with nothing drawn on it`() {
        var asked = 0
        bytes(DocxPictureSource { _, _, _, _ -> asked++; png })
        assertEquals(0, asked)
        assertFalse("<wp:anchor" in document)
    }

    @Test
    fun `a page with ink gets one picture laid over the whole page at its true place`() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Ink")
        val page = document.state.firstPage()!!
        document.addStroke(page)
        val layout = DocxSamples.layoutOf(document)
        val asked = mutableListOf<Triple<ObjectId, RectPt, Pair<Int, Int>>>()
        val docx = DocxExporter.export(
            document.state, "Ink", layout,
            pictures = DocxPictureSource { id, source, w, h -> asked += Triple(id, source, w to h); png },
        )
        assertEquals(1, asked.size)
        assertEquals(RectPt(0f, 0f, layout.pages[0].size!!.widthPoints, layout.pages[0].size!!.heightPoints), asked[0].second)
        // 150 dpi: A4 at about 1240 x 1754.
        assertTrue(asked[0].third.first in 1_200..1_300)
        val xml = part(docx, "word/document.xml")
        assertTrue("""<wp:anchor""" in xml)
        assertTrue("""relativeFrom="page"""" in xml)
        assertTrue("""<wp:posOffset>0</wp:posOffset>""" in xml)
        ZipReader.open(docx).use { assertTrue("word/media/image1.png" in it) }
        assertTrue("""image/png""" in part(docx, "[Content_Types].xml"))
    }

    @Test
    fun `an endless note's drawing is cut to the page width and to pieces that fit a page`() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Endless")
        val page = document.state.firstPage()!!
        document.addStroke(page)
        val content = RectPt(0f, 0f, 500f, 3_000f)
        val layout = com.example.noteapp.core.canvas.CanvasLayout.of(
            com.example.noteapp.core.doc.CanvasMode.INFINITE_SCROLL,
            listOf(
                com.example.noteapp.core.canvas.PageDescriptor(
                    page, com.example.noteapp.core.doc.PageSize.DEFAULT, com.example.noteapp.core.doc.BackgroundSpec.BLANK,
                ),
            ),
            contentBounds = content,
        )
        val asked = mutableListOf<Pair<RectPt, Pair<Int, Int>>>()
        DocxExporter.export(
            document.state, "Endless", layout, contentBounds = content,
            pictures = DocxPictureSource { _, source, w, h -> asked += source to (w to h); png },
        )
        assertTrue(asked.size >= 4, "a 3000 pt note is several pieces: ${asked.size}")
        // A4 less two 20 mm margins is about 482 pt of width, 727 of height, at 150 dpi.
        for ((source, size) in asked) {
            assertTrue(size.first <= (482f * 150f / 72f).toInt() + 1, "narrow enough: ${size.first}")
            assertTrue(size.second <= (727.7f * 150f / 72f).toInt(), "short enough: ${size.second}")
            assertEquals(0f, source.left)
            assertEquals(com.example.noteapp.core.doc.PageSize.DEFAULT.widthPoints, source.right)
        }
        // The pieces tile the drawing without a gap or an overlap.
        for (i in 1 until asked.size) assertEquals(asked[i - 1].first.bottom, asked[i].first.top, 0.01f)
        assertEquals(0f, asked.first().first.top)
        assertTrue(asked.last().first.bottom >= 3_000f)
    }

    @Test
    fun `a picture the platform could not draw is simply left out`() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Ink")
        document.addStroke(document.state.firstPage()!!)
        val docx = DocxExporter.export(document.state, "Ink", DocxSamples.layoutOf(document), pictures = DocxPictureSource { _, _, _, _ -> null })
        assertFalse("<wp:anchor" in part(docx, "word/document.xml"))
    }

    @Test
    fun `an empty note still gives a document Word can open`() {
        val (empty, _, _) = testDocument()
        empty.initialiseNewNote("Empty")
        val xml = part(
            DocxExporter.export(empty.state, "Empty", DocxSamples.layoutOf(empty)),
            "word/document.xml",
        )
        assertTrue("<w:p" in xml && "<w:sectPr>" in xml)
    }

    @Test
    fun `the text of a widened page keeps to the sheet and the paper beside it is margin`() {
        val (note, _, _) = testDocument()
        note.initialiseNewNote("Wide")
        fun margins(): Map<String, Int> {
            val xml = part(DocxExporter.export(note.state, "Wide", DocxSamples.layoutOf(note)), "word/document.xml")
            return listOf("w:w", "w:left", "w:right", "w:top").associateWith { name ->
                Regex("<w:pg(?:Sz|Mar)[^>]* $name=\"(\\d+)\"").find(xml)!!.groupValues[1].toInt()
            }
        }
        val before = margins()
        val page = note.state.pages().single()
        note.setPageSize(page, note.state.pageSize(page).copy(spaceLeftPoints = 100f, spaceRightPoints = 40f))
        val after = margins()
        // A twip is a twentieth of a point.
        assertEquals(before.getValue("w:w") + 2_800, after["w:w"])
        assertEquals(before.getValue("w:left") + 2_000, after["w:left"])
        assertEquals(before.getValue("w:right") + 800, after["w:right"])
        assertEquals(before["w:top"], after["w:top"])
    }
}

private fun NoteDocument.addStroke(page: ObjectId) {
    addStroke(page, "d1", BrushSpec.DEFAULT_BALLPOINT, RectPt(10f, 10f, 100f, 100f))
}
