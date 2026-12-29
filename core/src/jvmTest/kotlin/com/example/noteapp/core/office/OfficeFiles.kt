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

    /** A presentation of slides, each given as what is in its `<p:spTree>`, on one layout and one master. */
    fun presentation(
        slides: List<String>,
        layout: String = "",
        master: String = "",
        styles: String = "",
        parts: Map<String, Any> = emptyMap(),
        relations: List<Triple<String, String, String>> = emptyList(),
        slideAttributes: String = "",
    ): ByteArray = zip(
        buildMap {
            fun page(kind: String, shapes: String, attributes: String = "", after: String = "") = """<p:$kind xmlns:p="p" xmlns:a="a" xmlns:r="$OFFICE" $attributes><p:cSld><p:spTree>$shapes</p:spTree></p:cSld>$after</p:$kind>"""
            put("_rels/.rels", relations(Triple("rId1", "officeDocument", "ppt/presentation.xml")))
            // Named the wrong way round, for the order is that of the list.
            put("ppt/presentation.xml", """<p:presentation xmlns:r="$OFFICE"><p:sldIdLst>${slides.indices.joinToString("") { """<p:sldId id="${256 + it}" r:id="s$it"/>""" }}</p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/></p:presentation>""")
            put("ppt/_rels/presentation.xml.rels", relations(*slides.indices.map { Triple("s$it", "slide", "slides/slide${slides.size - it}.xml") }.toTypedArray()))
            slides.forEachIndexed { i, shapes ->
                put("ppt/slides/slide${slides.size - i}.xml", page("sld", shapes, slideAttributes))
                put("ppt/slides/_rels/slide${slides.size - i}.xml.rels", relations(Triple("l", "slideLayout", "../slideLayouts/l.xml"), *relations.toTypedArray()))
            }
            put("ppt/slideLayouts/l.xml", page("sldLayout", layout))
            put("ppt/slideLayouts/_rels/l.xml.rels", relations(Triple("m", "slideMaster", "../slideMasters/m.xml")))
            put("ppt/slideMasters/m.xml", page("sldMaster", master, after = """<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1"/><p:txStyles>$styles</p:txStyles>"""))
            put("ppt/slideMasters/_rels/m.xml.rels", relations(Triple("t", "theme", "../theme/t.xml")))
            put(
                "ppt/theme/t.xml",
                """<a:theme><a:themeElements><a:clrScheme><a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1><a:dk2><a:srgbClr val="1F497D"/></a:dk2><a:accent1><a:srgbClr val="4F81BD"/></a:accent1></a:clrScheme><a:fontScheme><a:majorFont><a:latin typeface="Arial"/></a:majorFont><a:minorFont><a:latin typeface="Arial"/></a:minorFont></a:fontScheme></a:themeElements></a:theme>""",
            )
            putAll(parts)
        },
    )
}
