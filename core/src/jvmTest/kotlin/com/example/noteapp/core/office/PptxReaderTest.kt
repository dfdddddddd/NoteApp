package com.example.noteapp.core.office

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.VerticalAlign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PptxReaderTest {
    private fun place(x: Int, y: Int, w: Int, h: Int, attributes: String = "") =
        """<a:xfrm $attributes><a:off x="${x * 12700}" y="${y * 12700}"/><a:ext cx="${w * 12700}" cy="${h * 12700}"/></a:xfrm>"""
    private fun shape(properties: String, text: String = "", ph: String = "", more: String = "") =
        """<p:sp><p:nvSpPr><p:cNvPr id="1" name="x"/><p:cNvSpPr/><p:nvPr>$ph</p:nvPr></p:nvSpPr><p:spPr>$properties</p:spPr>$more${if (text.isEmpty()) "" else "<p:txBody><a:bodyPr/>$text</p:txBody>"}</p:sp>"""
    private fun solid(color: String) = """<a:solidFill><a:srgbClr val="$color"/></a:solidFill>"""
    private fun words(text: String) = "<a:p><a:r><a:t>$text</a:t></a:r></a:p>"

    private fun deck(vararg slides: String, layout: String = "", master: String = "", styles: String = "", parts: Map<String, Any> = emptyMap(), relations: List<Triple<String, String, String>> = emptyList()): SlideDeck =
        PptxReader.read(OfficeFiles.presentation(slides.toList(), layout, master, styles, parts, relations), JavaDeflate)

    private fun only(deck: SlideDeck) = deck.slides.single().shapes.single()

    @Test
    fun slidesComeInTheOrderOfThePresentationAndInItsSize() {
        val deck = deck(shape(place(0, 0, 10, 10), words("one")), shape(place(0, 0, 10, 10), words("two")))
        assertEquals(960f to 540f, deck.widthPoints to deck.heightPoints)
        assertEquals(listOf("one", "two"), deck.slides.map { it.shapes.single().text!!.paragraphs.single().text })
        assertEquals(false, deck.hasGaps)
    }

    @Test
    fun whatASlideDoesNotSayComesFromItsLayoutAndMaster() {
        val deck = deck(
            shape("", words("Title"), """<p:ph type="title"/>"""),
            layout = shape("", words("Click to add"), """<p:ph type="title"/>"""),
            master = shape(place(50, 20, 800, 90), words("Click"), """<p:ph type="title"/>""") + shape(place(0, 500, 960, 40) + solid("112233")),
            styles = """<p:titleStyle><a:lvl1pPr algn="ctr"><a:defRPr sz="4400" b="1"><a:solidFill><a:schemeClr val="tx2"/></a:solidFill></a:defRPr></a:lvl1pPr></p:titleStyle>""",
        )
        // The bar of the master is there, and "Click to add" is not.
        val (bar, title) = deck.slides.single().shapes
        assertEquals(0x112233, assertIs<SlideFill.Solid>(bar.fill).color.packed and 0xFFFFFF)
        assertEquals(RectPt(50f, 20f, 850f, 110f), title.box)
        val paragraph = title.text!!.paragraphs.single()
        assertEquals("Title", paragraph.text)
        assertEquals(TextAlign.CENTER, paragraph.style.align)
        val look = paragraph.runs.single().style
        assertEquals(true, look.bold)
        assertEquals(44f, look.sizePoints!!, 4f)
        // tx2 is what the master says it is: dk2.
        assertEquals(0x1F497D, look.color!!.packed and 0xFFFFFF)
    }

    @Test
    fun aSlideCanLeaveOutTheThingsOfItsMaster() {
        val bytes = OfficeFiles.presentation(listOf(shape(place(0, 0, 9, 9) + solid("FF0000"))), master = shape(place(0, 0, 5, 5) + solid("00FF00")), slideAttributes = """showMasterSp="0"""")
        assertEquals(1, PptxReader.read(bytes, JavaDeflate).slides.single().shapes.size)
    }

    @Test
    fun coloursOfTheThemeAreMadeLighterAndDarker() {
        fun colorOf(change: String) = assertIs<SlideFill.Solid>(only(deck(shape(place(0, 0, 9, 9) + """<a:solidFill><a:schemeClr val="accent1">$change</a:schemeClr></a:solidFill>"""))).fill).color
        assertEquals(0x4F81BD, colorOf("").packed and 0xFFFFFF)
        // What PowerPoint paints the bands of its usual table in.
        colorOf("""<a:tint val="40000"/>""").let { assertEquals(listOf(0xD0, 0xD8, 0xE8), listOf(it.red, it.green, it.blue)) }
        assertEquals(128, colorOf("""<a:alpha val="50000"/>""").alpha)
        assertTrue(colorOf("""<a:lumMod val="50000"/>""").blue < 0x70)
    }

    @Test
    fun aGroupMovesScalesAndTurnsWhatIsInIt() {
        fun group(attributes: String) = """<p:grpSp><p:nvGrpSpPr><p:cNvPr id="2" name="g"/></p:nvGrpSpPr><p:grpSpPr><a:xfrm $attributes><a:off x="1270000" y="1270000"/><a:ext cx="2540000" cy="2540000"/><a:chOff x="0" y="0"/><a:chExt cx="1270000" cy="1270000"/></a:xfrm></p:grpSpPr>${shape(place(0, 0, 50, 20) + solid("FF0000"))}</p:grpSp>"""
        assertEquals(RectPt(100f, 100f, 200f, 140f), only(deck(group(""))).box)
        // A quarter turn about the middle of the group, 200, 200: what was at the left is at the top.
        val turned = only(deck(group("""rot="5400000"""")))
        assertEquals(90f, turned.degrees)
        assertEquals(280f, (turned.box.left + turned.box.right) / 2, 0.01f)
        assertEquals(150f, (turned.box.top + turned.box.bottom) / 2, 0.01f)
        val mirrored = only(deck(group("""flipH="1"""")))
        assertEquals(RectPt(200f, 100f, 300f, 140f), mirrored.box)
        assertTrue(mirrored.flippedAcross)
    }

    @Test
    fun listsLinesAndTheNumberOfTheSlide() {
        val text = """<a:p><a:pPr marL="342900" indent="-342900"><a:buChar char="•"/></a:pPr><a:r><a:t>point</a:t></a:r><a:br/><a:r><a:t>goes on</a:t></a:r></a:p>
            <a:p><a:pPr marL="342900" indent="-342900"><a:buAutoNum type="alphaLcPeriod" startAt="3"/></a:pPr><a:r><a:rPr cap="all"/><a:t>third</a:t></a:r></a:p>
            <a:p><a:fld type="slidenum"><a:t>‹#›</a:t></a:fld></a:p>"""
        val paragraphs = only(deck(shape(place(0, 0, 300, 300), text))).text!!.paragraphs
        assertEquals(listOf("point", "goes on", "THIRD", "1"), paragraphs.map { it.text })
        assertEquals(listOf(ListKind.BULLET, ListKind.NONE, ListKind.NUMBERED, ListKind.NONE), paragraphs.map { it.style.listKind })
        assertEquals(3, paragraphs[2].style.listRestartAt)
        // Both begin where the file says, 27 points in, whatever a list of the app would do.
        assertEquals(27f, paragraphs[0].style.indentPoints!! + 18f, 0.01f)
        assertEquals(27f, paragraphs[1].style.indentPoints!!, 0.01f)
    }

    @Test
    fun aPictureIsCutOffAsItWasAndMayShineThrough() {
        fun picture(fill: String) = """<p:pic><p:nvPicPr><p:cNvPr id="3" name="p"/></p:nvPicPr><p:blipFill>$fill</p:blipFill><p:spPr>${place(0, 0, 90, 90)}</p:spPr></p:pic>"""
        fun read(fill: String) = deck(picture(fill), parts = mapOf("ppt/media/a.png" to byteArrayOf(1, 2, 3)), relations = listOf(Triple("pic", "image", "../media/a.png")))
        val cut = read("""<a:blip r:embed="pic"><a:alphaModFix amt="40000"/></a:blip><a:srcRect l="25000" b="10000"/><a:stretch><a:fillRect/></a:stretch>""")
        val shown = assertIs<SlideFill.Picture>(only(cut).fill).picture
        assertEquals(listOf(0.25f, 0f, 0f, 0.1f, 0.4f), listOf(shown.left, shown.top, shown.right, shown.bottom, shown.opacity).map { (it * 1000).toInt() / 1000f })
        assertEquals(listOf<Byte>(1, 2, 3), cut.picture(shown.part)!!.toList())
        // Twice as wide as its shape, a quarter of it out at each side.
        val wide = assertIs<SlideFill.Picture>(only(read("""<a:blip r:embed="pic"/><a:stretch><a:fillRect l="-50000" r="-50000"/></a:stretch>""")).fill).picture
        assertEquals(0.25f to 0.25f, wide.left to wide.right)
        assertTrue(read("""<a:blip r:embed="gone"/>""").hasGaps)
    }

    @Test
    fun aTableHasTheColoursOfItsStyleAndItsMergedCells() {
        fun cell(text: String, attributes: String = "") = """<a:tc $attributes><a:txBody><a:bodyPr/>${words(text)}</a:txBody><a:tcPr anchor="ctr"/></a:tc>"""
        val table = """<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="4" name="t"/></p:nvGraphicFramePr><p:xfrm><a:off x="0" y="0"/><a:ext cx="2540000" cy="508000"/></p:xfrm><a:graphic><a:graphicData uri="t"><a:tbl>
            <a:tblPr firstRow="1" bandRow="1"><a:tableStyleId>{5C22544A-7EE6-4342-B048-85BDC9FD1C3A}</a:tableStyleId></a:tblPr><a:tblGrid><a:gridCol w="1270000"/><a:gridCol w="1270000"/></a:tblGrid>
            <a:tr h="254000">${cell("wide", """gridSpan="2"""")}${cell("", """hMerge="1"""")}</a:tr><a:tr h="254000">${cell("a")}${cell("b")}</a:tr></a:tbl></a:graphicData></a:graphic></p:graphicFrame>"""
        val read = assertNotNull(only(deck(table)).table)
        assertEquals(listOf(100f, 100f), read.columnWidths)
        assertEquals(listOf("wide" to 2, "a" to 1, "b" to 1), read.cells.map { it.text!!.paragraphs.single().text to it.columnSpan })
        val head = read.cells[0]
        assertEquals(0x4F81BD, assertIs<SlideFill.Solid>(head.fill).color.packed and 0xFFFFFF)
        assertEquals(VerticalAlign.MIDDLE, head.text!!.align)
        head.text!!.paragraphs.single().runs.single().style.let {
            assertEquals(true, it.bold)
            assertEquals(0xFFFFFF, it.color!!.packed and 0xFFFFFF)
        }
        assertNull(read.cells[1].text!!.paragraphs.single().runs.single().style.bold)
    }

    @Test
    fun aChartThatIsNotInTheFileLeavesAnEmptyFrameAndSaysSo() {
        val chart = """<p:graphicFrame><p:xfrm><a:off x="0" y="0"/><a:ext cx="1270000" cy="1270000"/></p:xfrm><a:graphic><a:graphicData uri="chart"><c:chart r:id="c"/></a:graphicData></a:graphic></p:graphicFrame>"""
        val deck = deck(chart)
        assertTrue(deck.hasGaps)
        assertEquals(RectPt(0f, 0f, 100f, 100f), only(deck).box)
    }

    @Test
    fun smartArtIsDrawnFromTheDrawingTheFileKeepsOfIt() {
        val art = """<p:graphicFrame><p:xfrm><a:off x="1270000" y="0"/><a:ext cx="1270000" cy="1270000"/></p:xfrm><a:graphic><a:graphicData uri="d"><dgm:relIds r:dm="d1"/></a:graphicData></a:graphic></p:graphicFrame>"""
        val deck = deck(
            art,
            parts = mapOf(
                "ppt/diagrams/data1.xml" to """<dgm:dataModel><dgm:extLst><a:ext><dsp:dataModelExt relId="d2"/></a:ext></dgm:extLst></dgm:dataModel>""",
                "ppt/diagrams/drawing1.xml" to "<dsp:drawing><dsp:spTree>${shape(place(10, 10, 20, 20) + solid("00FF00"), words("step")).replace("p:", "dsp:")}</dsp:spTree></dsp:drawing>",
            ),
            relations = listOf(Triple("d1", "diagramData", "../diagrams/data1.xml"), Triple("d2", "diagramDrawing", "../diagrams/drawing1.xml")),
        )
        assertEquals(RectPt(110f, 10f, 130f, 30f), only(deck).box)
        assertEquals("step", only(deck).text!!.paragraphs.single().text)
        assertEquals(false, deck.hasGaps)
    }

    @Test
    fun aShapeDrawnByHandKeepsItsLine() {
        val own = """<a:custGeom><a:gdLst><a:gd name="half" fmla="*/ w 1 2"/></a:gdLst><a:pathLst><a:path><a:moveTo><a:pt x="0" y="0"/></a:moveTo><a:lnTo><a:pt x="half" y="b"/></a:lnTo><a:close/></a:path></a:pathLst></a:custGeom>"""
        val steps = only(deck(shape(place(0, 0, 80, 40) + own + solid("FF0000")))).outline.single().steps
        assertEquals(listOf(SlideOutline.Step.Move(0f, 0f), SlideOutline.Step.Line(40f, 40f), SlideOutline.Step.Close), steps)
    }

    @Test
    fun everyShapeStaysInItsBox() {
        val names = listOf("ellipse", "cloud", "triangle", "diamond", "hexagon", "pentagon", "star5", "star8", "rightArrow", "upArrow", "chevron", "plus", "can", "cube", "donut", "plaque", "roundRect", "leftBrace", "arc", "whatever")
        for (name in names) for ((w, h) in listOf(100f to 60f, 30f to 200f, 0f to 50f)) for (outline in SlideOutlines.of(name, w, h)) for (step in outline.steps) {
            val (x, y) = when (step) {
                is SlideOutline.Step.Move -> step.x to step.y
                is SlideOutline.Step.Line -> step.x to step.y
                is SlideOutline.Step.Curve -> step.x to step.y
                SlideOutline.Step.Close -> continue
            }
            assertTrue(x in -0.1f..w + 0.1f && y in -0.1f..h + 0.1f, "$name $w x $h: $x, $y")
        }
    }

    @Test
    fun otherFilesAreRefused() {
        fun problem(bytes: ByteArray) = assertFailsWith<OfficeException> { PptxReader.read(bytes, JavaDeflate) }.problem
        assertEquals(OfficeProblem.NOT_THIS_KIND, problem(OfficeFiles.workbook("a" to "<sheetData/>")))
        assertEquals(OfficeProblem.NOT_THIS_KIND, problem("hello".encodeToByteArray()))
        // Cut short, at any place, it is refused and nothing else happens.
        val whole = OfficeFiles.presentation(listOf(shape(place(0, 0, 9, 9), words("x"))))
        for (length in 0 until whole.size step 97) assertFailsWith<OfficeException> { PptxReader.read(whole.copyOf(length), JavaDeflate) }
    }
}
