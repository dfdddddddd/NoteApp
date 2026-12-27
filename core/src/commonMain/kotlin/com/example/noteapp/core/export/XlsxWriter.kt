package com.example.noteapp.core.export

import com.example.noteapp.core.common.Crc32

/**
 * A spreadsheet, written by hand.
 *
 * ## Why not a library
 *
 * An `.xlsx` is a zip of a handful of XML parts. The usual library for it on the JVM is Apache
 * POI, which is tens of megabytes, pulls in a stack of transitive dependencies, is not
 * multiplatform, and would be carried by every user of this app to export a grid of strings. What
 * is needed here is one sheet of inline strings, and that is about a hundred lines - so this is a
 * case where hand-rolling beats depending, against the project's usual rule. (The rule earned its
 * keep elsewhere: the ink, text layout and zip *reading* all lean on real libraries.)
 *
 * ## Why the entries are stored, not deflated
 *
 * Compression would need a deflate implementation, which is the one part of a zip that genuinely
 * wants a library. The zip format has allowed stored (uncompressed) entries since it existed and
 * every reader supports them, so a stored archive is a valid `.xlsx` that Excel, LibreOffice,
 * Numbers and Google Sheets all open. A table of text costs a few kilobytes either way.
 *
 * ## Handwriting
 *
 * A cell holds text, so pen strokes cannot be cells. When a table has ink over it the caller hands
 * in a [SheetPicture] - the strokes alone, on a transparent background, exactly the table's size -
 * and it is laid over the cells at the sheet's top-left. For that to line up the sheet's columns
 * and rows have to be the table's size, which is what [SheetGeometry] is for; the two are used
 * together, and geometry on its own is also worth having because a table exported with default
 * widths looks nothing like the table.
 *
 * ## What it deliberately does not do
 *
 * No formulas, no number formats, no styling, no merged cells, no second sheet. Every cell is an
 * inline string, so what the user sees in the note is what lands in the spreadsheet, and a cell
 * that looks like a date stays the text they typed rather than becoming a number Excel has
 * reinterpreted, which is the single most common way a spreadsheet export loses data.
 */
object XlsxWriter {

    /** The cap on a sheet: Excel's own, so a refusal here is a refusal there. */
    const val MAX_ROWS: Int = 1_048_576
    const val MAX_COLUMNS: Int = 16_384

    const val MIME_TYPE: String =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /**
     * One sheet of [rows], as the bytes of an `.xlsx` file.
     *
     * Ragged input is fine: each row is written at the length it has, which is what a table with
     * merged cells produces.
     */
    fun write(
        rows: List<List<String>>,
        sheetName: String = "Sheet1",
        geometry: SheetGeometry? = null,
        picture: SheetPicture? = null,
    ): ByteArray {
        require(rows.size <= MAX_ROWS) { "a sheet cannot hold ${rows.size} rows" }
        require(rows.all { it.size <= MAX_COLUMNS }) { "a sheet cannot hold that many columns" }
        val zip = Zip()
        zip.add("[Content_Types].xml", contentTypes(withPicture = picture != null))
        zip.add("_rels/.rels", ROOT_RELS)
        zip.add("xl/workbook.xml", workbook(sheetName))
        zip.add("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
        zip.add("xl/worksheets/sheet1.xml", sheet(rows, geometry, withPicture = picture != null))
        if (picture != null) {
            zip.add("xl/worksheets/_rels/sheet1.xml.rels", SHEET_RELS)
            zip.add("xl/drawings/drawing1.xml", drawing(picture))
            zip.add("xl/drawings/_rels/drawing1.xml.rels", DRAWING_RELS)
            zip.addBytes("xl/media/image1.png", picture.png)
        }
        return zip.finish()
    }

    /**
     * The size a table's columns and rows should have in the sheet, in points.
     *
     * A spreadsheet column is measured in characters and a row in points, so a column's width is
     * converted: Excel's own rule is `(pixels - 5) / 7` for its default font at 96 dpi, which is
     * what [columnWidthUnits] applies. It is exact to within a pixel or two of rounding - enough
     * for a picture to sit on its cells, not enough to promise a pixel-perfect overlay.
     */
    class SheetGeometry(
        val columnWidthsPoints: List<Float>,
        val rowHeightsPoints: List<Float>,
    )

    /**
     * A picture laid over the sheet's top-left cell, [widthPoints] by [heightPoints].
     *
     * A PNG: the format a spreadsheet reads, and the one the app already produces.
     */
    class SheetPicture(
        val png: ByteArray,
        val widthPoints: Float,
        val heightPoints: Float,
        val description: String = "Handwriting over the table",
    )

    /**
     * A column width in a spreadsheet's units - characters of its default font - for [points].
     *
     * Excel stores width as `(pixels - 5) / 7`, so the inverse is `points * 96/72`, less the five
     * pixels of padding, over the seven pixels of a digit. Floored at one character: a column of no
     * width cannot be selected, let alone dragged back.
     */
    fun columnWidthUnits(points: Float): Float {
        val pixels = points * 96f / 72f
        return ((pixels - 5f) / 7f).coerceAtLeast(1f)
    }

    /**
     * A column's spreadsheet name: 0 is A, 25 is Z, 26 is AA.
     *
     * Base 26 with no zero digit, which is the detail that makes this worth its own function and
     * its own test - the obvious implementation gets column 26 wrong.
     */
    fun columnName(index: Int): String {
        require(index >= 0) { "column $index" }
        var remaining = index
        val name = StringBuilder()
        while (true) {
            name.append(('A' + remaining % 26))
            remaining = remaining / 26 - 1
            if (remaining < 0) break
        }
        return name.reverse().toString()
    }

    private fun workbook(sheetName: String): String {
        val safe = escape(sheetName.ifBlank { "Sheet1" }.take(31).replace(SHEET_NAME_ILLEGAL, "_"))
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="$safe" sheetId="1" r:id="rId1"/></sheets></workbook>"""
    }

    private fun sheet(
        rows: List<List<String>>,
        geometry: SheetGeometry?,
        withPicture: Boolean,
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"""")
        // The relationships namespace is only declared when something uses it: the plain sheet is
        // the one every reader has opened, and it stays exactly that.
        if (withPicture) {
            append(""" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"""")
        }
        append(">")
        if (geometry != null && geometry.columnWidthsPoints.isNotEmpty()) {
            append("<cols>")
            geometry.columnWidthsPoints.forEachIndexed { index, points ->
                val width = columnWidthUnits(points)
                append("""<col min="${index + 1}" max="${index + 1}" width="$width" customWidth="1"/>""")
            }
            append("</cols>")
        }
        append("<sheetData>")
        rows.forEachIndexed { rowIndex, row ->
            val height = geometry?.rowHeightsPoints?.getOrNull(rowIndex)
            if (height != null) {
                append("""<row r="${rowIndex + 1}" ht="$height" customHeight="1">""")
            } else {
                append("""<row r="${rowIndex + 1}">""")
            }
            row.forEachIndexed { columnIndex, value ->
                val reference = "${columnName(columnIndex)}${rowIndex + 1}"
                if (value.isEmpty()) {
                    append("""<c r="$reference"/>""")
                } else {
                    // t="inlineStr" keeps the text as text: no shared-strings table to keep in
                    // step, and nothing for a reader to reinterpret as a number or a date.
                    append("""<c r="$reference" t="inlineStr"><is><t xml:space="preserve">""")
                    append(escape(value))
                    append("""</t></is></c>""")
                }
            }
            append("</row>")
        }
        append("</sheetData>")
        if (withPicture) append("""<drawing r:id="rId1"/>""")
        append("</worksheet>")
    }

    /**
     * The drawing part: one picture, anchored at the top-left cell, at its own size.
     *
     * A one-cell anchor with an explicit extent rather than a two-cell one: the picture is *as
     * big as the table*, so it keeps that size whatever a reader does to the column widths, which
     * is the right failure - drifting off its cells is better than being squashed.
     */
    private fun drawing(picture: SheetPicture): String {
        val width = (picture.widthPoints * EMU_PER_POINT).toLong()
        val height = (picture.heightPoints * EMU_PER_POINT).toLong()
        val description = escape(picture.description)
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<xdr:wsDr xmlns:xdr="http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><xdr:oneCellAnchor><xdr:from><xdr:col>0</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>0</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:from><xdr:ext cx="$width" cy="$height"/><xdr:pic><xdr:nvPicPr><xdr:cNvPr id="2" name="Handwriting" descr="$description"/><xdr:cNvPicPr><a:picLocks noChangeAspect="1"/></xdr:cNvPicPr></xdr:nvPicPr><xdr:blipFill><a:blip xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" r:embed="rId1"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill><xdr:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$width" cy="$height"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic><xdr:clientData/></xdr:oneCellAnchor></xdr:wsDr>"""
    }

    private fun contentTypes(withPicture: Boolean): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("\n")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        if (withPicture) append("""<Default Extension="png" ContentType="image/png"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        if (withPicture) {
            append("""<Override PartName="/xl/drawings/drawing1.xml" ContentType="application/vnd.openxmlformats-officedocument.drawing+xml"/>""")
        }
        append("</Types>")
    }

    /** 12 700 English Metric Units to the point: the unit a spreadsheet's drawings are sized in. */
    private const val EMU_PER_POINT: Float = 12_700f

    /**
     * XML escaping, including the characters XML 1.0 cannot carry at all.
     *
     * A note is free text and can hold anything a keyboard produces. Control characters below
     * 0x20 are not representable in XML 1.0 even as entities, so they are dropped rather than
     * written - an unopenable file would be a worse answer than a missing bell character.
     */
    internal fun escape(value: String): String = buildString(value.length) {
        for (character in value) {
            when {
                character == '&' -> append("&amp;")
                character == '<' -> append("&lt;")
                character == '>' -> append("&gt;")
                character == '"' -> append("&quot;")
                character == '\'' -> append("&apos;")
                character == '\t' || character == '\n' -> append(character)
                character.code < 0x20 -> Unit
                else -> append(character)
            }
        }
    }

    private val SHEET_NAME_ILLEGAL = Regex("""[\\/*?:\[\]]""")

    private const val ROOT_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    private const val SHEET_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing" Target="../drawings/drawing1.xml"/></Relationships>"""

    private const val DRAWING_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>"""

    private const val WORKBOOK_RELS = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""
}

/**
 * The smallest zip writer that produces an archive every reader accepts.
 *
 * Stored entries only, so there is no deflate here; see [XlsxWriter] for why that is a deliberate
 * trade rather than a shortcut. Local headers, then a central directory, then the end record -
 * written in that order into one buffer, because an `.xlsx` is small enough to build in memory
 * and a streaming writer would need the offsets kept anyway.
 */
private class Zip {

    private class Entry(val name: ByteArray, val crc: Int, val size: Int, val offset: Int)

    private val output = ArrayList<Byte>(8 * 1024)
    private val entries = mutableListOf<Entry>()

    fun add(name: String, content: String) = addBytes(name, content.encodeToByteArray())

    fun addBytes(name: String, bytes: ByteArray) {
        val nameBytes = name.encodeToByteArray()
        val offset = output.size
        writeInt(LOCAL_HEADER)
        writeShort(VERSION_NEEDED)
        writeShort(0) // flags
        writeShort(0) // stored
        writeShort(0) // modification time: zero, so two exports of the same table are identical
        writeShort(0) // modification date
        val crc = Crc32.compute(bytes)
        writeInt(crc)
        writeInt(bytes.size)
        writeInt(bytes.size)
        writeShort(nameBytes.size)
        writeShort(0) // extra field
        writeBytes(nameBytes)
        writeBytes(bytes)
        entries += Entry(nameBytes, crc, bytes.size, offset)
    }

    fun finish(): ByteArray {
        val directoryStart = output.size
        for (entry in entries) {
            writeInt(CENTRAL_HEADER)
            writeShort(VERSION_MADE_BY)
            writeShort(VERSION_NEEDED)
            writeShort(0) // flags
            writeShort(0) // stored
            writeShort(0)
            writeShort(0)
            writeInt(entry.crc)
            writeInt(entry.size)
            writeInt(entry.size)
            writeShort(entry.name.size)
            writeShort(0) // extra
            writeShort(0) // comment
            writeShort(0) // disk number
            writeShort(0) // internal attributes
            writeInt(0) // external attributes
            writeInt(entry.offset)
            writeBytes(entry.name)
        }
        val directorySize = output.size - directoryStart
        writeInt(END_RECORD)
        writeShort(0) // this disk
        writeShort(0) // disk with the directory
        writeShort(entries.size)
        writeShort(entries.size)
        writeInt(directorySize)
        writeInt(directoryStart)
        writeShort(0) // comment length
        return output.toByteArray()
    }

    private fun writeBytes(bytes: ByteArray) {
        for (byte in bytes) output.add(byte)
    }

    /** Little-endian, which is what every field in a zip is. */
    private fun writeShort(value: Int) {
        output.add((value and 0xFF).toByte())
        output.add(((value ushr 8) and 0xFF).toByte())
    }

    private fun writeInt(value: Int) {
        output.add((value and 0xFF).toByte())
        output.add(((value ushr 8) and 0xFF).toByte())
        output.add(((value ushr 16) and 0xFF).toByte())
        output.add(((value ushr 24) and 0xFF).toByte())
    }

    private companion object {
        const val LOCAL_HEADER = 0x04034b50
        const val CENTRAL_HEADER = 0x02014b50
        const val END_RECORD = 0x06054b50
        const val VERSION_NEEDED = 20
        const val VERSION_MADE_BY = 20
    }
}
