package com.example.noteapp.core.export

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.text.BaselineShift
import com.example.noteapp.core.text.FontFamily
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ListMarkerStyle
import com.example.noteapp.core.text.ListMarkers
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.StyleRole

/**
 * The fixed parts of a `.docx` - content types, relationships, styles - and the numbering part,
 * which depends on which lists a note has.
 *
 * Kept apart from the body so the part of the format that never changes is read once, and the body
 * writer only has to be right about the body.
 */
internal object DocxParts {

    const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun contentTypes(hasImages: Boolean): String = Xml.DECLARATION +
        """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
        """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
        """<Default Extension="xml" ContentType="application/xml"/>""" +
        (if (hasImages) """<Default Extension="png" ContentType="image/png"/>""" else "") +
        """<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>""" +
        """<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>""" +
        """<Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>""" +
        """<Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>""" +
        """<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>""" +
        """<Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>""" +
        "</Types>"

    val ROOT_RELS: String = Xml.DECLARATION +
        """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
        """<Relationship Id="rId1" Type="$REL/officeDocument" Target="word/document.xml"/>""" +
        """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>""" +
        """<Relationship Id="rId3" Type="$REL/extended-properties" Target="docProps/app.xml"/>""" +
        "</Relationships>"

    fun documentRels(hyperlinks: List<Pair<String, String>>, images: List<Pair<String, String>>): String =
        Xml.DECLARATION +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rIdStyles" Type="$REL/styles" Target="styles.xml"/>""" +
            """<Relationship Id="rIdNumbering" Type="$REL/numbering" Target="numbering.xml"/>""" +
            """<Relationship Id="rIdSettings" Type="$REL/settings" Target="settings.xml"/>""" +
            hyperlinks.joinToString("") { (id, target) ->
                """<Relationship Id="$id" Type="$REL/hyperlink" Target="${Xml.escape(target)}" TargetMode="External"/>"""
            } +
            images.joinToString("") { (id, target) ->
                """<Relationship Id="$id" Type="$REL/image" Target="$target"/>"""
            } +
            "</Relationships>"

    val SETTINGS: String = Xml.DECLARATION +
        """<w:settings xmlns:w="$W"><w:defaultTabStop w:val="720"/><w:compat><w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/></w:compat></w:settings>"""

    fun coreProperties(title: String): String = Xml.DECLARATION +
        """<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">""" +
        """<dc:title>${Xml.escape(title)}</dc:title></cp:coreProperties>"""

    val APP_PROPERTIES: String = Xml.DECLARATION +
        """<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"><Application>NoteApp</Application></Properties>"""

    // ---- fonts and colours -------------------------------------------------------------------

    /** The Word font a role-named family maps to; Word substitutes where one is not installed. */
    fun fontName(family: FontFamily): String = when (family) {
        FontFamily.SERIF -> "Times New Roman"
        FontFamily.SANS_SERIF -> "Arial"
        FontFamily.MONOSPACE -> "Courier New"
        FontFamily.CURSIVE -> "Segoe Script"
    }

    /** `RRGGBB`: Word has no alpha for text, and a half-transparent colour is shown opaque. */
    fun hex(color: ArgbColor): String =
        hexByte(color.red) + hexByte(color.green) + hexByte(color.blue)

    private fun hexByte(value: Int): String =
        "0123456789ABCDEF"[(value shr 4) and 0xF].toString() + "0123456789ABCDEF"[value and 0xF]

    // ---- styles ------------------------------------------------------------------------------

    /** The Word style id each role maps to, so a heading is a heading in Word's navigation pane. */
    fun styleId(role: StyleRole): String = when (role) {
        StyleRole.BODY -> "Normal"
        StyleRole.TITLE -> "Title"
        StyleRole.HEADING_1 -> "Heading1"
        StyleRole.HEADING_2 -> "Heading2"
        StyleRole.HEADING_3 -> "Heading3"
        StyleRole.QUOTE -> "Quote"
        StyleRole.CODE -> "Code"
        StyleRole.CAPTION -> "Caption"
    }

    private fun styleName(role: StyleRole): String = when (role) {
        StyleRole.BODY -> "Normal"
        StyleRole.TITLE -> "Title"
        StyleRole.HEADING_1 -> "heading 1"
        StyleRole.HEADING_2 -> "heading 2"
        StyleRole.HEADING_3 -> "heading 3"
        StyleRole.QUOTE -> "Quote"
        StyleRole.CODE -> "Code"
        StyleRole.CAPTION -> "caption"
    }

    private fun outlineLevel(role: StyleRole): Int? = when (role) {
        StyleRole.HEADING_1 -> 0
        StyleRole.HEADING_2 -> 1
        StyleRole.HEADING_3 -> 2
        else -> null
    }

    /**
     * `<w:rPr>` content for a resolved style, in the order the schema requires.
     *
     * [inherited] is what the paragraph's Word style already gives the run: bold or italic that
     * the style turns on has to be turned *off* explicitly when this run does not have it.
     */
    fun runProperties(style: ResolvedCharacterStyle, inherited: ResolvedCharacterStyle? = null): String = buildString {
        val font = fontName(style.fontFamily)
        append("""<w:rFonts w:ascii="$font" w:hAnsi="$font" w:cs="$font"/>""")
        when {
            style.bold -> append("<w:b/><w:bCs/>")
            inherited?.bold == true -> append("""<w:b w:val="0"/><w:bCs w:val="0"/>""")
        }
        when {
            style.italic -> append("<w:i/><w:iCs/>")
            inherited?.italic == true -> append("""<w:i w:val="0"/><w:iCs w:val="0"/>""")
        }
        if (style.strikethrough) append("<w:strike/>")
        append("""<w:color w:val="${hex(style.color)}"/>""")
        val halfPoints = (style.sizePoints * 2f).toInt().coerceIn(2, 3_276)
        append("""<w:sz w:val="$halfPoints"/><w:szCs w:val="$halfPoints"/>""")
        if (style.underline) append("""<w:u w:val="single"/>""")
        style.highlight?.let { append("""<w:shd w:val="clear" w:color="auto" w:fill="${hex(it)}"/>""") }
        when (style.baseline) {
            BaselineShift.SUPERSCRIPT -> append("""<w:vertAlign w:val="superscript"/>""")
            BaselineShift.SUBSCRIPT -> append("""<w:vertAlign w:val="subscript"/>""")
            BaselineShift.NORMAL -> Unit
        }
    }

    fun styles(): String {
        val base = ResolvedCharacterStyle.DEFAULT
        val body = StringBuilder()
        for (role in StyleRole.entries) {
            val character = role.characterDefaults(base)
            val metrics = role.paragraphDefaults()
            body.append("""<w:style w:type="paragraph" w:styleId="${styleId(role)}"${if (role == StyleRole.BODY) """ w:default="1"""" else ""}>""")
            body.append("""<w:name w:val="${styleName(role)}"/>""")
            if (role != StyleRole.BODY) body.append("""<w:basedOn w:val="Normal"/><w:next w:val="Normal"/>""")
            body.append("<w:qFormat/>")
            body.append("<w:pPr>")
            if (role.isHeading) body.append("<w:keepNext/>")
            body.append(
                """<w:spacing w:before="${twips(metrics.spaceBeforePoints)}" w:after="${twips(metrics.spaceAfterPoints)}" """ +
                    """w:line="${line(metrics.lineHeightMultiple)}" w:lineRule="auto"/>""",
            )
            if (metrics.indentPoints != 0f) body.append("""<w:ind w:left="${twips(metrics.indentPoints)}"/>""")
            outlineLevel(role)?.let { body.append("""<w:outlineLvl w:val="$it"/>""") }
            body.append("</w:pPr><w:rPr>${runProperties(character)}</w:rPr></w:style>")
        }
        body.append(
            """<w:style w:type="character" w:styleId="Hyperlink"><w:name w:val="Hyperlink"/><w:basedOn w:val="DefaultParagraphFont"/>""" +
                """<w:rPr><w:color w:val="0563C1"/><w:u w:val="single"/></w:rPr></w:style>""",
        )
        body.append("""<w:style w:type="character" w:default="1" w:styleId="DefaultParagraphFont"><w:name w:val="Default Paragraph Font"/><w:uiPriority w:val="1"/><w:semiHidden/></w:style>""")
        body.append(
            """<w:style w:type="table" w:default="1" w:styleId="TableNormal"><w:name w:val="Normal Table"/><w:uiPriority w:val="99"/><w:semiHidden/>""" +
                """<w:tblPr><w:tblInd w:w="0" w:type="dxa"/><w:tblCellMar><w:top w:w="0" w:type="dxa"/><w:left w:w="108" w:type="dxa"/><w:bottom w:w="0" w:type="dxa"/><w:right w:w="108" w:type="dxa"/></w:tblCellMar></w:tblPr></w:style>""",
        )
        return Xml.DECLARATION + """<w:styles xmlns:w="$W">""" +
            """<w:docDefaults><w:rPrDefault><w:rPr>${runProperties(base)}</w:rPr></w:rPrDefault>""" +
            """<w:pPrDefault><w:pPr><w:spacing w:after="${twips(6f)}" w:line="${line(1.2f)}" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults>""" +
            body + "</w:styles>"
    }

    fun twips(points: Float): Int = (points * 20f).toInt()

    /** Word's line spacing in 240ths of a line for `lineRule="auto"`. */
    fun line(multiple: Float): Int = (multiple * 240f).toInt().coerceIn(120, 1_920)

    // ---- numbering ---------------------------------------------------------------------------

    /** One list definition: a kind, and the marker style of each level it will be asked for. */
    data class ListDefinition(val kind: ListKind, val style: ListMarkerStyle, val restartAt: Int?)

    /**
     * `numbering.xml`: one list definition *per list in the note*, each with its own numbered
     * instance.
     *
     * Two lists must not share a definition. Word counts on across numbered instances of one
     * definition unless each is told to start over, so a list that starts again at 1 on screen
     * would carry on at 4 in Word. A definition each is the simple way to be sure.
     */
    fun numbering(definitions: List<ListDefinition>): String {
        val out = StringBuilder(Xml.DECLARATION).append("""<w:numbering xmlns:w="$W">""")
        for ((index, definition) in definitions.withIndex()) {
            out.append("""<w:abstractNum w:abstractNumId="${index + 1}"><w:multiLevelType w:val="multilevel"/>""")
            for (level in 0..ParagraphStyle.MAX_LIST_LEVEL) {
                val resolved = ListMarkers.resolve(definition.kind, definition.style, level)
                val (format, text) = levelFormat(resolved, level)
                val left = twips((level + 1) * ParagraphStyle.INDENT_STEP_POINTS)
                val start = if (level == 0) definition.restartAt ?: 1 else 1
                out.append(
                    """<w:lvl w:ilvl="$level"><w:start w:val="$start"/><w:numFmt w:val="$format"/><w:lvlText w:val="${Xml.escape(text)}"/>""" +
                        """<w:lvlJc w:val="left"/><w:pPr><w:ind w:left="$left" w:hanging="${twips(ParagraphStyle.INDENT_STEP_POINTS)}"/></w:pPr>""" +
                        """<w:rPr><w:rFonts w:ascii="Arial" w:hAnsi="Arial" w:cs="Arial" w:hint="default"/></w:rPr></w:lvl>""",
                )
            }
            out.append("</w:abstractNum>")
        }
        for (index in definitions.indices) {
            out.append("""<w:num w:numId="${index + 1}"><w:abstractNumId w:val="${index + 1}"/></w:num>""")
        }
        return out.append("</w:numbering>").toString()
    }

    /** Word's number format and level text for a marker style at a level (`%1.` is "the number"). */
    private fun levelFormat(style: ListMarkerStyle, level: Int): Pair<String, String> = when (style) {
        ListMarkerStyle.DISC -> "bullet" to "•"
        ListMarkerStyle.CIRCLE -> "bullet" to "◦"
        ListMarkerStyle.SQUARE -> "bullet" to "▪"
        ListMarkerStyle.DASH -> "bullet" to "–"
        ListMarkerStyle.DECIMAL -> "decimal" to "%${level + 1}."
        ListMarkerStyle.LOWER_ALPHA -> "lowerLetter" to "%${level + 1}."
        ListMarkerStyle.UPPER_ALPHA -> "upperLetter" to "%${level + 1}."
        ListMarkerStyle.LOWER_ROMAN -> "lowerRoman" to "%${level + 1}."
        ListMarkerStyle.UPPER_ROMAN -> "upperRoman" to "%${level + 1}."
        ListMarkerStyle.CIRCLED_DECIMAL -> "decimalEnclosedCircle" to "%${level + 1}"
        ListMarkerStyle.AUTO -> "bullet" to "•"
    }
}
