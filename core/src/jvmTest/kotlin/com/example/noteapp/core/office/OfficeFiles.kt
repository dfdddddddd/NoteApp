package com.example.noteapp.core.office

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Puts files of Office together from the XML in them. Zipped by Java, not by the app's own code. */
object OfficeFiles {
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun zip(parts: Map<String, Any>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, content) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content as? ByteArray ?: (content as String).toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    /** Each relation as id, type and target. */
    fun relations(vararg all: Triple<String, String, String>): String =
        """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            all.joinToString("") { (id, type, target) -> """<Relationship Id="$id" Type="$OFFICE/$type" Target="$target"/>""" } + "</Relationships>"

    /** A workbook of sheets, each given as what is inside its `<worksheet>`. */
    fun workbook(
        vararg sheets: Pair<String, String>,
        styles: String = "",
        strings: List<String> = emptyList(),
        properties: String = "",
        sheetAttributes: Map<String, String> = emptyMap(),
    ): ByteArray = zip(
        buildMap {
            put("_rels/.rels", relations(Triple("rId1", "officeDocument", "xl/workbook.xml")))
            put(
                "xl/workbook.xml",
                """<workbook xmlns:r="$OFFICE">$properties<sheets>""" +
                    sheets.withIndex().joinToString("") { (i, it) -> """<sheet name="${it.first}" sheetId="${i + 1}" ${sheetAttributes[it.first].orEmpty()} r:id="s$i"/>""" } + "</sheets></workbook>",
            )
            put(
                "xl/_rels/workbook.xml.rels",
                relations(*sheets.indices.map { Triple("s$it", "worksheet", "worksheets/sheet$it.xml") }.toTypedArray(), Triple("st", "styles", "styles.xml"), Triple("ss", "sharedStrings", "/xl/sharedStrings.xml")),
            )
            sheets.forEachIndexed { i, (_, body) -> put("xl/worksheets/sheet$i.xml", """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="m" xmlns:r="$OFFICE">$body</worksheet>""") }
            put("xl/styles.xml", "<styleSheet>$styles</styleSheet>")
            put("xl/sharedStrings.xml", "<sst>${strings.joinToString("") { "<si>$it</si>" }}</sst>")
        },
    )
}
