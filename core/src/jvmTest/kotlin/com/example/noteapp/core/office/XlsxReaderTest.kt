package com.example.noteapp.core.office

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.export.XlsxWriter
import com.example.noteapp.core.platform.JavaDeflate
import com.example.noteapp.core.text.TextAlign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class XlsxReaderTest {
    private fun read(bytes: ByteArray) = XlsxReader.read(bytes, JavaDeflate)
    private fun one(body: String, styles: String = "", strings: List<String> = emptyList()) = read(OfficeFiles.workbook("Data" to body, styles = styles, strings = strings)).sheets.single()
    private fun OfficeSheet.at(row: Int, column: Int) = cells.firstOrNull { it.row == row && it.column == column }?.paragraphs?.joinToString("\n") { it.text }
    private fun number(at: String, value: Any) = """<c r="$at"><v>$value</v></c>"""
    private fun rows(vararg cells: String) = "<sheetData>" + cells.groupBy { cell -> Regex("""r="[A-Z]+(\d+)"""").find(cell)!!.groupValues[1].toInt() }.toSortedMap()
        .map { (row, inRow) -> """<row r="$row">${inRow.joinToString("")}</row>""" }.joinToString("") + "</sheetData>"

    @Test
    fun onlyTheFilledPartIsTaken() {
        val sheet = one(rows(number("C5", 1), number("D5", 2), number("C6", 3)))
        assertEquals(2 to 2, sheet.rowCount to sheet.columnCount)
        assertEquals(listOf("1", "2", "3", null), listOf(sheet.at(0, 0), sheet.at(0, 1), sheet.at(1, 0), sheet.at(1, 1)))
    }

    @Test
    fun colourAloneDoesNotMakeACellFilled() {
        val styles = """<fills><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FFFFFF00"/></patternFill></fill></fills>
            <cellXfs><xf fillId="0"/><xf fillId="1"/></cellXfs>"""
        val sheet = one(rows("""<c r="A1" s="1"/>""", number("B2", 1), """<c r="C2" s="1"/>""", number("D3", 1), """<c r="Z99" s="1"/>"""), styles)
        assertEquals(2 to 3, sheet.rowCount to sheet.columnCount)
        // Inside the filled part the colour is kept.
        assertEquals(ArgbColor.parse("#FFFF00"), sheet.cells.first { it.row == 0 && it.column == 1 }.fill)
    }

    @Test
    fun aFewEmptyRowsStayAndALongGapIsCutToOne() {
        assertEquals(4, one(rows(number("A1", 1), number("A4", 2))).rowCount)
        val far = one(rows(number("A1", 1), number("XFD1048576", 2)))
        assertEquals(3 to 3, far.rowCount to far.columnCount)
        assertEquals("2", far.at(2, 2))
    }

    @Test
    fun hiddenRowsColumnsAndSheetsStayOut() {
        val body = """<cols><col min="2" max="2" width="9" hidden="1"/></cols><sheetData><row r="1">${number("A1", 1)}${number("B1", 2)}${number("C1", 3)}</row>
            <row r="2" hidden="1">${number("A2", 4)}</row><row r="3">${number("A3", 5)}</row></sheetData>"""
        val book = read(OfficeFiles.workbook("Data" to body, "Secret" to rows(number("A1", 1)), sheetAttributes = mapOf("Secret" to """state="hidden"""")))
        val sheet = book.sheets.single()
        assertEquals(listOf("1", "3", "5"), sheet.cells.map { it.paragraphs.single().text })
    }

    @Test
    fun everyKindOfValue() {
        val sheet = one(
            rows(
                """<c r="A1" t="s"><v>0</v></c>""", """<c r="B1" t="inlineStr"><is><t>in the cell</t></is></c>""", """<c r="C1" t="b"><v>1</v></c>""",
                """<c r="D1" t="e"><v>#DIV/0!</v></c>""", """<c r="E1" t="str"><f>A1&amp;"x"</f><v>made x</v></c>""", """<c r="F1"><f>1+1</f><v>2</v></c>""",
                """<c r="G1"><f>SUM(A1:A2)</f><v></v></c>""", """<c r="H1" s="1"><v>0.5</v></c>""",
            ),
            styles = """<cellXfs><xf numFmtId="0"/><xf numFmtId="9"/></cellXfs>""", strings = listOf("<t>shared &amp; a_x000D_</t>"),
        )
        assertEquals(listOf("shared & a", "in the cell", "TRUE", "#DIV/0!", "made x", "2", "=SUM(A1:A2)", "50%"), sheet.cells.map { it.paragraphs.single().text.trim() })
        assertEquals(listOf(null, null, TextAlign.CENTER, TextAlign.CENTER, null, TextAlign.END), sheet.cells.take(6).map { it.paragraphs.single().style.align })
    }

    @Test
    fun cellsWithoutTheirPlaceFollowEachOther() {
        val sheet = one("<sheetData><row><c><v>1</v></c><c><v>2</v></c></row><row><c><v>3</v></c></row></sheetData>")
        assertEquals(listOf("1", "2", "3"), listOf(sheet.at(0, 0), sheet.at(0, 1), sheet.at(1, 0)))
    }

    @Test
    fun linesOfACellAreParagraphsAndTheirLookStaysOnTheRightLetters() {
        val sheet = one(
            rows("""<c r="A1" t="s"><v>0</v></c>"""),
            strings = listOf("<r><t xml:space=\"preserve\">one\n</t></r><r><rPr><b/><color rgb=\"FFFF0000\"/></rPr><t>two</t></r><rPh><t>not this</t></rPh>"),
        )
        val (one, two) = sheet.cells.single().paragraphs
        assertEquals("one" to "two", one.text to two.text)
        assertTrue(one.runs.isEmpty())
        assertEquals(true, two.styleAt(0).bold)
        assertEquals(ArgbColor.parse("#FF0000"), two.styleAt(0).color)
    }

    @Test
    fun mergedCellsAreOneAndEndWhereTheFilledPartDoes() {
        val sheet = one(rows("""<c r="A1" t="str"><v>Title</v></c>""", number("A2", 1), number("B2", 2)) + """<mergeCells><mergeCell ref="A1:H1"/></mergeCells>""")
        assertEquals(2, sheet.columnCount)
        assertEquals(1 to 2, sheet.cells.first().let { it.rowSpan to it.columnSpan })
        assertNull(sheet.cells.firstOrNull { it.row == 0 && it.column == 1 })
    }

    @Test
    fun whatTheAppExportsItReadsBack() {
        val sheet = read(XlsxWriter.write(listOf(listOf("Name", "1.50"), listOf("<Pen> & \"ink\"", "")), "Kód")).sheets.single()
        assertEquals("Kód", sheet.name)
        assertEquals(listOf("Name", "1.50", "<Pen> & \"ink\""), sheet.cells.map { it.paragraphs.single().text })
    }

    @Test
    fun anEmptySheetIsLeftOut() {
        assertEquals(listOf("Full"), read(OfficeFiles.workbook("Empty" to "<sheetData/>", "Full" to rows(number("A1", 1)), "Blank" to rows("""<c r="A1" t="str"><v>  </v></c>"""))).sheets.map { it.name })
    }

    @Test
    fun whatCannotBeReadSaysWhy() {
        fun problem(bytes: ByteArray) = assertFailsWith<OfficeException> { read(bytes) }.problem
        val ole = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte()) + ByteArray(600)
        assertEquals(OfficeProblem.OLD_FORMAT, problem(ole))
        assertEquals(OfficeProblem.PASSWORD, problem(ole + "EncryptedPackage".toByteArray(Charsets.UTF_16LE) + ByteArray(9)))
        assertEquals(OfficeProblem.NOT_THIS_KIND, problem("hello".toByteArray()))
        assertEquals(OfficeProblem.NOT_THIS_KIND, problem(OfficeFiles.zip(mapOf("a.txt" to "a"))))
        assertEquals(OfficeProblem.NOT_THIS_KIND, problem(OfficeFiles.zip(mapOf("_rels/.rels" to OfficeFiles.relations(Triple("a", "officeDocument", "ppt/presentation.xml")), "ppt/presentation.xml" to "<presentation/>"))))
        val good = OfficeFiles.workbook("Data" to rows(number("A1", 1)))
        assertEquals(OfficeProblem.DAMAGED, problem(good.copyOf(good.size / 2)))
        assertEquals(OfficeProblem.DAMAGED, problem(OfficeFiles.workbook("Data" to "<sheetData><row r='1'><c r=")))
    }

    /** Cutting a file anywhere or changing any byte ends in a sheet or in a reason, never in a crash. */
    @Test
    fun noDamageMakesItCrash() {
        val good = OfficeFiles.workbook("Data" to rows(number("A1", 1), """<c r="B2" t="s"><v>0</v></c>"""), strings = listOf("<t>a</t>"))
        val random = kotlin.random.Random(4)
        repeat(600) {
            val bad = good.copyOf()
            repeat(1 + it % 3) { bad[random.nextInt(bad.size)] = random.nextInt().toByte() }
            try { read(bad) } catch (_: OfficeException) { }
        }
    }

    @Test
    fun anEntityCannotGrowIntoGigabytes() {
        val bomb = OfficeFiles.zip(
            mapOf(
                "_rels/.rels" to OfficeFiles.relations(Triple("a", "officeDocument", "w.xml")),
                "w.xml" to """<!DOCTYPE x [<!ENTITY a "aaaa"><!ENTITY b "&a;&a;">]><workbook><sheets><sheet name="&b;"/></sheets></workbook>""",
            ),
        )
        assertEquals(0, read(bomb).sheets.size)
    }
}
