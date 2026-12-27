package com.example.noteapp.core.export

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The hand-written `.xlsx`, read back by the JVM's own zip reader.
 *
 * A JVM test rather than a common one on purpose: the point is to be checked by code that is not
 * mine. A hand-written reader in the test could share a misunderstanding with the writer and both
 * would agree; `java.util.zip` either opens the archive or does not, and that is the same question
 * Excel asks.
 */
class XlsxWriterTest {

    private fun parts(bytes: ByteArray): Map<String, String> {
        val parts = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = zip.readBytes().decodeToString()
            }
        }
        return parts
    }

    @Test
    fun theArchiveHoldsThePartsASpreadsheetReaderLooksFor() {
        val parts = parts(XlsxWriter.write(listOf(listOf("a"))))

        assertEquals(
            setOf(
                "[Content_Types].xml",
                "_rels/.rels",
                "xl/workbook.xml",
                "xl/_rels/workbook.xml.rels",
                "xl/worksheets/sheet1.xml",
            ),
            parts.keys,
        )
    }

    @Test
    fun everyCellIsWhereItsRowAndColumnSayItIs() {
        val sheet = parts(
            XlsxWriter.write(
                listOf(
                    listOf("Name", "Qty"),
                    listOf("Pencils", "12"),
                ),
            ),
        ).getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("""<c r="A1" t="inlineStr"><is><t xml:space="preserve">Name</t></is></c>"""), sheet)
        assertTrue(sheet.contains("""<c r="B1" t="inlineStr"><is><t xml:space="preserve">Qty</t></is></c>"""), sheet)
        assertTrue(sheet.contains("""<c r="A2" t="inlineStr"><is><t xml:space="preserve">Pencils</t></is></c>"""), sheet)
        assertTrue(sheet.contains("""<c r="B2" t="inlineStr"><is><t xml:space="preserve">12</t></is></c>"""), sheet)
    }

    /** A number typed in a note stays the text that was typed, not a value Excel has guessed at. */
    @Test
    fun whatLooksLikeADateStaysText() {
        val sheet = parts(XlsxWriter.write(listOf(listOf("3/4", "007", "=SUM(A1)"))))
            .getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains(">3/4<"), sheet)
        assertTrue(sheet.contains(">007<"), sheet)
        // A leading equals sign is text too: an export must not invent a formula.
        assertTrue(sheet.contains("=SUM(A1)"), sheet)
        assertTrue(!sheet.contains("<f>"), "a formula was written: $sheet")
    }

    @Test
    fun theSheetIsNamedAfterTheNote() {
        val workbook = parts(XlsxWriter.write(listOf(listOf("a")), sheetName = "Lecture 3"))
            .getValue("xl/workbook.xml")

        assertTrue(workbook.contains("""name="Lecture 3""""), workbook)
    }

    /**
     * A sheet name has rules of its own, and breaking them makes the file unopenable.
     *
     * At most 31 characters, and none of `\ / * ? : [ ]`. A note title is free text, so every one
     * of those is reachable by typing it.
     */
    @Test
    fun aSheetNameIsCutDownToWhatASpreadsheetAllows() {
        val workbook = parts(
            XlsxWriter.write(listOf(listOf("a")), sheetName = "Costs: 2026/27 [draft] ".repeat(3)),
        ).getValue("xl/workbook.xml")

        val name = Regex("""name="([^"]*)"""").find(workbook)!!.groupValues[1]
        assertEquals(31, name.length, name)
        assertTrue(name.none { it in """\/*?:[]""" }, name)
    }

    @Test
    fun markupInACellDoesNotBreakTheFile() {
        val parts = parts(
            XlsxWriter.write(listOf(listOf("""a & b <c> "d" 'e'""", "tab\there"))),
        )
        val sheet = parts.getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("&amp;"), sheet)
        assertTrue(sheet.contains("&lt;c&gt;"), sheet)
        assertTrue(sheet.contains("&quot;d&quot;"), sheet)
        assertTrue(sheet.contains("tab\there"), "a tab is legal XML and should survive")
    }

    /** XML 1.0 cannot carry a control character even as an entity, so it is dropped. */
    @Test
    fun aControlCharacterIsDroppedRatherThanWrittenUnopenably() {
        val sheet = parts(XlsxWriter.write(listOf(listOf("bell\u0007here"))))
            .getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("bellhere"), sheet)
        assertTrue(!sheet.contains("\u0007"))
    }

    @Test
    fun anEmptyCellIsStillACellSoTheColumnsLineUp() {
        val sheet = parts(XlsxWriter.write(listOf(listOf("a", "", "c"))))
            .getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("""<c r="B1"/>"""), sheet)
        assertTrue(sheet.contains(""" r="C1""""), sheet)
    }

    @Test
    fun aRaggedTableWritesEachRowAtTheLengthItHas() {
        val sheet = parts(XlsxWriter.write(listOf(listOf("a", "b"), listOf("c"))))
            .getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("""<row r="2"><c r="A2" """), sheet)
        assertTrue(!sheet.contains(""" r="B2""""), "row 2 should have one cell: $sheet")
    }

    @Test
    fun anEmptyTableIsStillAValidWorkbook() {
        val parts = parts(XlsxWriter.write(emptyList()))

        assertTrue(parts.getValue("xl/worksheets/sheet1.xml").contains("<sheetData></sheetData>"))
    }

    /** Base 26 with no zero digit. The obvious implementation gets column 26 wrong. */
    @Test
    fun columnNamesCountTheWayASpreadsheetDoes() {
        assertEquals("A", XlsxWriter.columnName(0))
        assertEquals("Z", XlsxWriter.columnName(25))
        assertEquals("AA", XlsxWriter.columnName(26))
        assertEquals("AB", XlsxWriter.columnName(27))
        assertEquals("AZ", XlsxWriter.columnName(51))
        assertEquals("BA", XlsxWriter.columnName(52))
        assertEquals("ZZ", XlsxWriter.columnName(701))
        assertEquals("AAA", XlsxWriter.columnName(702))
    }

    /** Two exports of the same table are byte-identical, which keeps a diff of them honest. */
    @Test
    fun theSameTableWritesTheSameBytesTwice() {
        val rows = listOf(listOf("a", "b"), listOf("c", "d"))

        assertTrue(XlsxWriter.write(rows).contentEquals(XlsxWriter.write(rows)))
    }

    @Test
    fun aLargeTableIsStillReadable() {
        val rows = (1..500).map { row -> (1..20).map { column -> "r${row}c$column" } }

        val parts = parts(XlsxWriter.write(rows))

        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains(">r500c20<"), "the last cell is missing")
    }

    // ------------------------------------------------------------------ geometry and a picture

    private val picturePng = ByteArray(300) { (it * 7).toByte() } // not a real PNG; only carried

    private fun withPicture(): ByteArray = XlsxWriter.write(
        rows = listOf(listOf("a", "b"), listOf("c", "d")),
        geometry = XlsxWriter.SheetGeometry(listOf(100f, 60f), listOf(30f, 45f)),
        picture = XlsxWriter.SheetPicture(picturePng, widthPoints = 160f, heightPoints = 75f),
    )

    private fun rawParts(bytes: ByteArray): Map<String, ByteArray> {
        val parts = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = zip.readBytes()
            }
        }
        return parts
    }

    /** Every XML part parses. A reader refuses the whole file for one malformed part. */
    @Test
    fun everyXmlPartOfAPackageWithAPictureIsWellFormed() {
        val parts = rawParts(withPicture())
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }

        for ((name, bytes) in parts) {
            if (name.endsWith(".xml") || name.endsWith(".rels")) {
                runCatching { factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes)) }
                    .onFailure { throw AssertionError("$name is not well-formed XML: ${it.message}") }
            }
        }
    }

    /**
     * Every relationship points at a part that exists.
     *
     * The commonest way a hand-written package is refused: a target that is one directory off. So
     * each `Target` is resolved against the folder of the part that declares it and checked
     * against the real entries in the archive.
     */
    @Test
    fun everyRelationshipTargetIsAPartThatExists() {
        val parts = rawParts(withPicture())
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }

        for ((name, bytes) in parts.filter { it.key.endsWith(".rels") }) {
            val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
            val relationships = document.getElementsByTagName("Relationship")
            // `_rels/.rels` belongs to the package root; `a/_rels/b.xml.rels` to `a/`.
            val folder = name.substringBeforeLast("_rels/", "").trimEnd('/')
            for (index in 0 until relationships.length) {
                val target = relationships.item(index).attributes.getNamedItem("Target").nodeValue
                val resolved = java.net.URI("/" + (if (folder.isEmpty()) "" else "$folder/") + target)
                    .normalize().path.removePrefix("/")
                assertTrue(resolved in parts, "$name -> $target resolves to $resolved, which is missing")
            }
        }
    }

    @Test
    fun theSheetDeclaresItsDrawingAndTheRelationshipsNamespace() {
        val sheet = parts(withPicture()).getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships""""), sheet)
        assertTrue(sheet.contains("""<drawing r:id="rId1"/>"""), sheet)
        // After the data, which is where the schema puts it: a drawing before sheetData is refused.
        assertTrue(sheet.indexOf("</sheetData>") < sheet.indexOf("<drawing"), sheet)
    }

    @Test
    fun thePictureIsCarriedByteForByteAndTypedAsAPng() {
        val parts = rawParts(withPicture())

        assertTrue(parts.getValue("xl/media/image1.png").contentEquals(picturePng), "the image changed")
        val types = String(parts.getValue("[Content_Types].xml"))
        assertTrue(types.contains("""Extension="png" ContentType="image/png""""), types)
        assertTrue(types.contains("/xl/drawings/drawing1.xml"), types)
    }

    /** 160 x 75 points at 12 700 EMU to the point. */
    @Test
    fun thePictureIsSizedInEnglishMetricUnits() {
        val drawing = parts(withPicture()).getValue("xl/drawings/drawing1.xml")

        assertTrue(drawing.contains("""cx="2032000" cy="952500""""), drawing)
        assertTrue(drawing.contains("<xdr:col>0</xdr:col>") && drawing.contains("<xdr:row>0</xdr:row>"))
        assertTrue(drawing.contains("""r:embed="rId1""""), drawing)
    }

    /** Without a picture the package is the plain one every reader has opened, and nothing more. */
    @Test
    fun withoutAPictureThereAreNoDrawingParts() {
        val parts = rawParts(XlsxWriter.write(listOf(listOf("a"))))

        assertTrue(parts.keys.none { "drawing" in it || "media" in it }, parts.keys.toString())
        val sheet = String(parts.getValue("xl/worksheets/sheet1.xml"))
        assertTrue(!sheet.contains("xmlns:r") && !sheet.contains("<drawing"), sheet)
        assertTrue(!String(parts.getValue("[Content_Types].xml")).contains("png"))
    }

    // ------------------------------------------------------------------ geometry

    @Test
    fun theColumnsAndRowsTakeTheTablesSize() {
        val sheet = parts(withPicture()).getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("""<col min="1" max="1" width="""), sheet)
        assertTrue(sheet.contains("""customWidth="1""""), sheet)
        assertTrue(sheet.contains("""<row r="1" ht="30.0" customHeight="1">"""), sheet)
        assertTrue(sheet.contains("""<row r="2" ht="45.0" customHeight="1">"""), sheet)
        // <cols> comes before <sheetData>, as the schema orders them.
        assertTrue(sheet.indexOf("<cols>") < sheet.indexOf("<sheetData>"), sheet)
    }

    /** 100 points is 133.3 pixels at 96 dpi; less five of padding over seven a digit is 18.3. */
    @Test
    fun aColumnWidthIsConvertedToSpreadsheetUnits() {
        assertEquals(18.33f, XlsxWriter.columnWidthUnits(100f), absoluteTolerance = 0.01f)
        assertEquals(8.43f, XlsxWriter.columnWidthUnits(48f), absoluteTolerance = 0.1f, message = "Excel's default is about 8.43")
    }

    @Test
    fun aColumnIsNeverGivenNoWidth() {
        assertEquals(1f, XlsxWriter.columnWidthUnits(1f))
        assertEquals(1f, XlsxWriter.columnWidthUnits(0f))
    }

    @Test
    fun aTableWithoutGeometryKeepsTheDefaultColumns() {
        val sheet = parts(XlsxWriter.write(listOf(listOf("a", "b")))).getValue("xl/worksheets/sheet1.xml")

        assertTrue(!sheet.contains("<cols>") && !sheet.contains("customHeight"), sheet)
    }

    @Test
    fun geometryWithoutAPictureIsStillApplied() {
        val sheet = parts(
            XlsxWriter.write(
                listOf(listOf("a")),
                geometry = XlsxWriter.SheetGeometry(listOf(100f), listOf(30f)),
            ),
        ).getValue("xl/worksheets/sheet1.xml")

        assertTrue(sheet.contains("<cols>"), sheet)
        assertTrue(!sheet.contains("<drawing"), sheet)
    }
}

