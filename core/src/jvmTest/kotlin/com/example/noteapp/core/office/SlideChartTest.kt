package com.example.noteapp.core.office

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.office.SlideOutline.Step
import com.example.noteapp.core.platform.JavaDeflate
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Charts, which a file keeps as numbers with a kind, as the shapes and words they are drawn with. */
class SlideChartTest {
    private val colors = listOf("FF0000", "00FF00", "0000FF")
    private fun solid(color: String) = """<a:solidFill><a:srgbClr val="$color"/></a:solidFill>"""
    private fun texts(all: List<String>) = """<c:strRef><c:strCache><c:ptCount val="${all.size}"/>${all.withIndex().joinToString("") { (i, t) -> """<c:pt idx="$i"><c:v>$t</c:v></c:pt>""" }}</c:strCache></c:strRef>"""
    private fun numbers(all: List<Double?>, format: String = "General") =
        """<c:numRef><c:numCache><c:formatCode>$format</c:formatCode><c:ptCount val="${all.size}"/>${all.withIndex().joinToString("") { (i, v) -> if (v == null) "" else """<c:pt idx="$i"><c:v>$v</c:v></c:pt>""" }}</c:numCache></c:numRef>"""

    private fun series(index: Int, values: List<Double?>, names: List<String> = listOf("A", "B", "C"), more: String = "", look: String = solid(colors[index]), format: String = "General") =
        """<c:ser><c:idx val="$index"/><c:order val="$index"/><c:tx>${texts(listOf("Series $index"))}</c:tx><c:spPr>$look</c:spPr>$more<c:cat>${texts(names)}</c:cat><c:val>${numbers(values, format)}</c:val></c:ser>"""

    private fun axes(category: String = "", value: String = "", categorySide: String = "b", valueSide: String = "l", kind: String = "catAx") =
        """<c:$kind><c:axId val="1"/><c:axPos val="$categorySide"/>$category<c:crossAx val="2"/></c:$kind><c:valAx><c:axId val="2"/><c:axPos val="$valueSide"/>$value<c:crossAx val="1"/></c:valAx>"""

    private fun space(plot: String, more: String = "", theme: String = "") =
        """<?xml version="1.0"?><c:chartSpace xmlns:c="c" xmlns:a="a">$theme<c:chart><c:autoTitleDeleted val="1"/>$more<c:plotArea>$plot</c:plotArea></c:chart></c:chartSpace>"""

    private fun deck(chart: String, place: String = """<a:off x="1270000" y="1270000"/><a:ext cx="5080000" cy="3810000"/>""", parts: Map<String, Any> = emptyMap(), look: NumberLook = NumberLook.INTERNATIONAL): SlideDeck {
        val frame = """<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="4" name="c"/></p:nvGraphicFramePr><p:xfrm>$place</p:xfrm><a:graphic><a:graphicData uri="chart"><c:chart r:id="c1"/></a:graphicData></a:graphic></p:graphicFrame>"""
        return PptxReader.read(OfficeFiles.presentation(listOf(frame), parts = mapOf("ppt/charts/chart1.xml" to chart) + parts, relations = listOf(Triple("c1", "chart", "../charts/chart1.xml"))), JavaDeflate, look)
    }

    private fun shapes(chart: String) = deck(chart).also { assertFalse(it.hasGaps) }.slides.single().shapes
    private fun List<SlideShape>.of(color: String) = filter { (it.fill as? SlideFill.Solid)?.color?.packed?.and(0xFFFFFF) == color.toInt(16) }
    private fun List<SlideShape>.linesOf(color: String) = filter { it.line?.color?.packed?.and(0xFFFFFF) == color.toInt(16) }
    private fun List<SlideShape>.words() = mapNotNull { shape -> shape.text?.paragraphs?.joinToString("\n") { it.text } }
    private fun List<SlideShape>.saying(words: String) = single { shape -> shape.text?.paragraphs?.joinToString("\n") { it.text } == words }
    private val SlideShape.middleX get() = (box.left + box.right) / 2
    private val SlideShape.middleY get() = (box.top + box.bottom) / 2
    private fun points(shape: SlideShape) = shape.outline.flatMap { it.steps }.mapNotNull {
        when (it) {
            is Step.Move -> it.x + shape.box.left to it.y + shape.box.top
            is Step.Line -> it.x + shape.box.left to it.y + shape.box.top
            is Step.Curve -> it.x + shape.box.left to it.y + shape.box.top
            Step.Close -> null
        }
    }

    private fun bars(vararg series: String, direction: String = "col", grouping: String = "clustered", more: String = "") =
        """<c:barChart><c:barDir val="$direction"/><c:grouping val="$grouping"/>${series.joinToString("")}$more<c:axId val="1"/><c:axId val="2"/></c:barChart>"""

    @Test
    fun columnsAreAsTallAsTheirNumbersAndStandOverTheirNames() {
        val all = shapes(space(bars(series(0, listOf(10.0, 5.0, 2.5))) + axes()))
        val (a, b, c) = all.of("FF0000")
        assertEquals(2f, a.box.height / b.box.height, 0.01f)
        assertEquals(4f, a.box.height / c.box.height, 0.01f)
        assertEquals(a.box.bottom, c.box.bottom, 0.01f)
        for ((bar, name) in listOf(a to "A", b to "B", c to "C")) {
            assertEquals(bar.middleX, all.saying(name).middleX, 0.5f)
            assertTrue(all.saying(name).box.top >= bar.box.bottom)
        }
        // The scale stands beside them, zero at their feet.
        assertEquals(a.box.bottom, all.saying("0").middleY, 0.5f)
        assertEquals(a.box.top, all.saying("10").middleY, 0.5f)
        // All of it stays in the frame the slide gives it.
        assertTrue(all.all { it.box.left >= 99f && it.box.top >= 99f && it.box.right <= 501f && it.box.bottom <= 401f })
    }

    @Test
    fun barsThatLieRunFromTheLeftAndTheFirstIsAtTheBottomUnlessTurnedRound() {
        fun read(order: String) = shapes(space(bars(series(0, listOf(10.0, 5.0, 2.5)), direction = "bar") + axes("""<c:scaling><c:orientation val="$order"/></c:scaling>""", categorySide = "l", valueSide = "b")))
        val usual = read("minMax")
        val (a, b, c) = usual.of("FF0000")
        assertEquals(2f, a.box.width / b.box.width, 0.01f)
        assertEquals(a.box.left, c.box.left, 0.01f)
        assertTrue(a.box.top > b.box.top && b.box.top > c.box.top)
        assertTrue(usual.saying("A").box.right <= a.box.left)
        val round = read("maxMin").of("FF0000")
        assertTrue(round[0].box.top < round[1].box.top)
    }

    @Test
    fun stackedColumnsStandOnEachOtherAndSharesAddUpToTheWhole() {
        val stacked = shapes(space(bars(series(0, listOf(10.0, 4.0, 1.0)), series(1, listOf(5.0, 4.0, 3.0)), grouping = "stacked", more = """<c:overlap val="100"/>""") + axes()))
        for ((low, high) in stacked.of("FF0000").zip(stacked.of("00FF00"))) {
            assertEquals(low.box.top, high.box.bottom, 0.01f)
            assertEquals(low.box.left, high.box.left, 0.01f)
        }
        val shares = shapes(space(bars(series(0, listOf(10.0, 4.0, 1.0)), series(1, listOf(5.0, 4.0, 3.0)), grouping = "percentStacked") + axes()))
        assertEquals(1, shares.of("00FF00").map { it.box.top }.distinctBy { (it * 10).toInt() }.size)
        assertTrue("100%" in shares.words())
    }

    @Test
    fun numbersBelowZeroHangDown() {
        val (up, down) = shapes(space(bars(series(0, listOf(10.0, -5.0), listOf("A", "B"))) + axes())).of("FF0000")
        assertEquals(up.box.bottom, down.box.top, 0.01f)
        assertEquals(2f, up.box.height / down.box.height, 0.01f)
    }

    @Test
    fun theScaleIsTheOneTheFileAsksFor() {
        val all = shapes(space(bars(series(0, listOf(1500.0, 3000.0, 9000.0))) + axes(value = """<c:scaling><c:max val="4000"/><c:min val="1000"/></c:scaling><c:numFmt formatCode="#,##0" sourceLinked="0"/><c:majorUnit val="1000"/>""")))
        assertEquals(listOf("1,000", "2,000", "3,000", "4,000"), all.words().filter { ',' in it })
        val (a, b, c) = all.of("FF0000")
        assertEquals(4f, b.box.height / a.box.height, 0.01f)
        // What is beyond the scale ends where the scale does.
        assertEquals(6f, c.box.height / a.box.height, 0.01f)
    }

    @Test
    fun numbersAreWrittenAsTheLanguageWritesThem() {
        val chart = space(bars(series(0, listOf(0.5, 1.0, 1.5))) + axes(value = """<c:numFmt formatCode="0.0" sourceLinked="0"/>"""))
        assertTrue("0.0" in deck(chart).slides.single().shapes.words())
        assertTrue("0,0" in deck(chart, look = NumberLook.CZECH).slides.single().shapes.words())
    }

    @Test
    fun aLineGoesThroughItsPointsAndStopsWhereThereIsNone() {
        fun line(values: List<Double?>, blanks: String) = shapes(
            """<c:chartSpace xmlns:c="c" xmlns:a="a"><c:chart><c:autoTitleDeleted val="1"/><c:plotArea><c:lineChart><c:grouping val="standard"/>${series(0, values, listOf("A", "B", "C", "D", "E").take(values.size), look = """<a:ln w="25400">${solid("FF0000")}</a:ln>""")}<c:axId val="1"/><c:axId val="2"/></c:lineChart>${axes()}</c:plotArea><c:dispBlanksAs val="$blanks"/></c:chart></c:chartSpace>""",
        ).linesOf("FF0000").single()
        val whole = points(line(listOf(1.0, 3.0, 2.0, 4.0), "gap"))
        assertEquals(4, whole.size)
        assertTrue(whole[1].second < whole[2].second && whole[3].second < whole[1].second)
        assertEquals(whole[1].first - whole[0].first, whole[3].first - whole[2].first, 0.01f)
        fun pieces(shape: SlideShape) = shape.outline.flatMap { it.steps }.count { it is Step.Move }
        val broken = listOf(1.0, 3.0, null, 4.0, 2.0)
        assertEquals(listOf(2, 1, 1), listOf("gap", "span", "zero").map { pieces(line(broken, it)) })
        assertEquals(listOf(4, 4, 5), listOf("gap", "span", "zero").map { points(line(broken, it)).size })
    }

    @Test
    fun aPieIsCutByShareAndNamedInItsLegend() {
        val points = colors.withIndex().joinToString("") { (i, c) -> """<c:dPt><c:idx val="$i"/><c:spPr>${solid(c)}</c:spPr></c:dPt>""" }
        val labels = """<c:dLbls><c:showVal val="0"/><c:showPercent val="1"/></c:dLbls>"""
        val all = shapes(space("""<c:pieChart><c:varyColors val="1"/>${series(0, listOf(50.0, 25.0, 25.0), more = points + labels, look = "")}</c:pieChart>""", "<c:legend><c:legendPos val=\"r\"/></c:legend>"))
        // Half of it is right of the middle, the other two are quarters left of it, one over the other.
        val (half, below, above) = colors.map { all.of(it).maxBy { shape -> shape.box.height } }
        assertEquals(half.box.height, half.box.width * 2, 0.5f)
        assertEquals(half.box.left, below.box.right, 0.5f)
        assertTrue(below.box.top > above.box.top)
        assertEquals(listOf(1, 2), listOf(all.words().count { it == "50%" }, all.words().count { it == "25%" }))
        for ((name, color) in listOf("A", "B", "C").zip(colors)) {
            val key = all.of(color).minBy { it.box.height }
            assertEquals(all.saying(name).middleY, key.middleY, 0.5f)
            assertTrue(key.box.left > half.box.right)
        }
    }

    @Test
    fun pointsOfTwoNumbersAreWhereBothSay() {
        val marker = """<c:marker><c:symbol val="circle"/><c:size val="8"/><c:spPr>${solid("00FF00")}</c:spPr></c:marker>"""
        val one = """<c:ser><c:idx val="0"/><c:spPr><a:ln><a:noFill/></a:ln></c:spPr>$marker<c:xVal>${numbers(listOf(0.0, 10.0, 5.0))}</c:xVal><c:yVal>${numbers(listOf(0.0, 10.0, 5.0))}</c:yVal></c:ser>"""
        val axes = """<c:valAx><c:axId val="1"/><c:axPos val="b"/><c:crossAx val="2"/></c:valAx><c:valAx><c:axId val="2"/><c:axPos val="l"/><c:crossAx val="1"/></c:valAx>"""
        val (a, b, c) = shapes(space("""<c:scatterChart><c:scatterStyle val="lineMarker"/>$one<c:axId val="1"/><c:axId val="2"/></c:scatterChart>$axes""")).of("00FF00")
        assertEquals(8f, a.box.width, 0.01f)
        assertEquals((a.middleX + b.middleX) / 2, c.middleX, 0.1f)
        assertEquals((a.middleY + b.middleY) / 2, c.middleY, 0.1f)
        assertTrue(b.middleX > a.middleX && b.middleY < a.middleY)
    }

    @Test
    fun aSecondScaleStandsAtTheOtherSide() {
        val line = """<c:lineChart><c:grouping val="standard"/>${series(1, listOf(0.1, 0.2, 0.3), look = """<a:ln w="25400">${solid("00FF00")}</a:ln>""", format = "0%")}<c:axId val="3"/><c:axId val="4"/></c:lineChart>"""
        val second = """<c:catAx><c:axId val="3"/><c:delete val="1"/><c:axPos val="b"/><c:crossAx val="4"/></c:catAx><c:valAx><c:axId val="4"/><c:axPos val="r"/><c:crossAx val="3"/><c:crosses val="max"/></c:valAx>"""
        val all = shapes(space(bars(series(0, listOf(100.0, 200.0, 300.0))) + line + axes() + second))
        val bars = all.of("FF0000")
        assertTrue(all.saying("100").box.right < bars.first().box.left)
        assertTrue(all.saying("10%").box.left > bars.last().box.right)
        // Each by its own scale: both end near the top.
        assertTrue(points(all.linesOf("00FF00").single()).last().second < bars.last().box.top + bars.last().box.height / 2)
    }

    @Test
    fun theOtherKindsAreDrawnToo() {
        val grouping = """<c:grouping val="standard"/>"""
        val two = series(0, listOf(3.0, 4.0, 5.0)) + series(1, listOf(2.0, 1.0, 3.0))
        val ids = """<c:axId val="1"/><c:axId val="2"/>"""
        for (kind in listOf("areaChart" to grouping, "area3DChart" to grouping, "bar3DChart" to """<c:barDir val="col"/>""", "doughnutChart" to "", "pie3DChart" to "", "ofPieChart" to "", "radarChart" to """<c:radarStyle val="filled"/>""")) {
            val all = shapes(space("<c:${kind.first}>${kind.second}$two$ids</c:${kind.first}>${axes()}"))
            assertTrue(all.any { it.fill != null && it.box.width > 5f && it.box.height > 5f }, kind.first)
        }
        val bubbles = """<c:ser><c:idx val="0"/><c:spPr>${solid("FF0000")}</c:spPr><c:xVal>${numbers(listOf(1.0, 2.0))}</c:xVal><c:yVal>${numbers(listOf(1.0, 2.0))}</c:yVal><c:bubbleSize>${numbers(listOf(1.0, 4.0))}</c:bubbleSize></c:ser>"""
        val (small, large) = shapes(space("<c:bubbleChart>$bubbles$ids</c:bubbleChart>${axes(kind = "valAx")}")).of("FF0000")
        // Four times the area.
        assertEquals(2f, large.box.width / small.box.width, 0.01f)
    }

    @Test
    fun datesStandAsFarApartAsTheyAre() {
        fun day(number: Double) = number
        val dated = """<c:ser><c:idx val="0"/><c:spPr>${solid("FF0000")}</c:spPr><c:cat>${numbers(listOf(day(45_000.0), day(45_001.0), day(45_004.0)), "d\\.m\\.")}</c:cat><c:val>${numbers(listOf(1.0, 2.0, 3.0))}</c:val></c:ser>"""
        val all = shapes(space(bars(dated) + axes(kind = "dateAx")))
        val (a, b, c) = all.of("FF0000")
        assertEquals(3f, (c.middleX - b.middleX) / (b.middleX - a.middleX), 0.01f)
        assertTrue("15.3." in all.words())
    }

    @Test
    fun titlesAreWrittenAndALoneSeriesGivesItsNameToTheChart() {
        fun title(text: String) = """<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>$text</a:t></a:r></a:p></c:rich></c:tx></c:title>"""
        val all = shapes(space(bars(series(0, listOf(10.0, 5.0, 2.5))) + axes(title("Plants"), title("Weight")), title("Harvest")))
        val bar = all.of("FF0000").first()
        assertTrue(all.saying("Harvest").box.bottom <= bar.box.top)
        assertTrue(all.saying("Plants").box.top > all.saying("A").middleY)
        assertEquals(-90f, all.saying("Weight").degrees)
        assertTrue(all.saying("Weight").middleX < all.saying("10").box.left)
        val own = space(bars(series(0, listOf(10.0, 5.0, 2.5))) + axes()).replace("""<c:autoTitleDeleted val="1"/>""", "")
        assertTrue("Series 0" in shapes(own).words())
        val both = space(bars(series(0, listOf(10.0)), series(1, listOf(5.0))) + axes()).replace("""<c:autoTitleDeleted val="1"/>""", "")
        assertFalse("Series 0" in shapes(both).words())
    }

    @Test
    fun aSeriesWithoutAColourHasOneOfTheTheme() {
        assertEquals(3, shapes(space(bars(series(0, listOf(1.0, 2.0, 3.0), look = "")) + axes())).of("4F81BD").size)
        // A chart that was brought along from another presentation keeps the colours it had there.
        val override = """<a:themeOverride><a:clrScheme><a:accent1><a:srgbClr val="123456"/></a:accent1></a:clrScheme></a:themeOverride>"""
        val brought = deck(
            space(bars(series(0, listOf(1.0, 2.0, 3.0), look = "")) + axes()),
            parts = mapOf("ppt/theme/o.xml" to override, "ppt/charts/_rels/chart1.xml.rels" to OfficeFiles.relations(Triple("t", "themeOverride", "../theme/o.xml"))),
        )
        assertEquals(3, brought.slides.single().shapes.of("123456").size)
    }

    @Test
    fun namesThatHaveNoRoomSideBySideAreTurnedOrLeftOut() {
        val many = List(60) { "Name number $it" }
        val all = shapes(space(bars(series(0, List(60) { it + 1.0 }, many)) + axes()))
        val names = all.filter { it.text?.paragraphs?.first()?.text?.startsWith("Name") == true }
        assertTrue(names.size in 5..59)
        assertTrue(names.all { it.degrees != 0f })
        assertTrue(names.zipWithNext().all { (a, b) -> b.middleX - a.middleX >= 9f })
    }

    @Test
    fun longNamesStayInTheFrameAndOffTheLegend() {
        val long = List(8) { "Strawberries under net number $it" }
        val all = shapes(space(bars(series(0, List(8) { 3.0 }, long)) + axes(), "<c:legend><c:legendPos val=\"b\"/></c:legend>"))
        val legend = all.saying("Series 0").box.top
        val names = all.filter { it.degrees == -45f }
        assertEquals(8, names.size)
        for (name in names) {
            val half = (name.box.width + name.box.height) / 2 * 0.7072f
            assertTrue(name.middleX - half >= 99f, "out at the left")
            assertTrue(name.middleY + half <= legend + 1f, "over the legend")
        }
    }

    @Test
    fun namesBesideBarsAreWholeOrSayThatTheyAreNot() {
        fun names(count: Int) = shapes(space(bars(series(0, List(count) { 3.0 }, List(count) { "Tomatoes in the greenhouse" }), direction = "bar") + axes(categorySide = "l", valueSide = "b"))).words().filter { it.startsWith("Tom") }
        assertEquals(List(3) { "Tomatoes in the greenhouse" }, names(3).map { it.replace('\n', ' ') })
        assertTrue(names(24).all { it.replace('\n', ' ') == "Tomatoes in the greenhouse" || it.endsWith("…") })
    }

    @Test
    fun aChartNobodyCanDrawLeavesAnEmptyFrameAndSaysSo() {
        val frame = RectPt(100f, 100f, 500f, 400f)
        val odd = listOf(
            space("<c:surfaceChart>${series(0, listOf(1.0))}</c:surfaceChart>"),
            space(bars() + axes()),
            space(bars("""<c:ser><c:idx val="0"/><c:val><c:numRef><c:f>Sheet1!A1</c:f></c:numRef></c:val></c:ser>""") + axes()),
            "<c:chartSpace/>",
            // A file that claims more points than any chart has.
            space(bars("""<c:ser><c:val><c:numRef><c:numCache><c:pt idx="2000000000"><c:v>1</c:v></c:pt></c:numCache></c:numRef></c:val></c:ser>""") + axes()),
        )
        for (chart in odd) {
            val deck = deck(chart)
            assertTrue(deck.hasGaps, chart)
            assertEquals(frame, deck.slides.single().shapes.single().box)
        }
    }

    @Test
    fun strangeNumbersDoNotStopTheImport() {
        fun read(values: List<Double?>, value: String = "") = shapes(space(bars(series(0, values)) + axes(value = value)))
        read(listOf(0.0, 0.0, 0.0))
        read(listOf(1e300, -1e300, 1e-300))
        read(listOf(7.0, 7.0, 7.0), """<c:scaling><c:min val="9"/><c:max val="3"/></c:scaling><c:majorUnit val="0.0000001"/>""")
        read(listOf(1.0, 1000.0, -5.0), """<c:scaling><c:logBase val="10"/></c:scaling>""")
        for (shape in read(listOf(1.0, null, 3.0))) assertTrue(listOf(shape.box.left, shape.box.top, shape.box.right, shape.box.bottom).all { it.isFinite() && abs(it) < 5_000f })
        assertNotNull(deck(space(bars(series(0, listOf(1.0))) + axes()), place = """<a:off x="0" y="0"/><a:ext cx="12700" cy="12700"/>"""))
    }
}
