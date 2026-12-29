package com.example.noteapp.core.export

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.cellAt
import com.example.noteapp.core.doc.cellColumnOf
import com.example.noteapp.core.doc.cellColumnSpanOf
import com.example.noteapp.core.doc.cellIdsOf
import com.example.noteapp.core.doc.cellRowOf
import com.example.noteapp.core.doc.cellRowSpanOf
import com.example.noteapp.core.doc.cellStyleOf
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.tableSpecOf
import com.example.noteapp.core.doc.textFrameOf
import com.example.noteapp.core.format.zip.ZipWriter
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.ListCounter
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.ResolvedCharacterStyle
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.VerticalAlign
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.Units
import okio.Buffer
import kotlin.math.ceil
import kotlin.math.min
import okio.use

/**
 * What is drawn on part of a page *other than* typed text and paper - ink, pictures, PDF pages -
 * as a transparent PNG, or null when there is nothing there.
 *
 * Supplied by the platform, because drawing is: shared code decides which rectangles to ask for
 * and at what size, the platform draws them with the canvas's own painters.
 */
fun interface DocxPictureSource {
    fun render(pageId: ObjectId, source: RectPt, widthPx: Int, heightPx: Int): ByteArray?
}

/**
 * A note as an editable Word document.
 *
 * **Typed content stays typed.** Headings are Word headings, lists are Word lists (numbered lists
 * restart where they do on screen, because the numbers come from the same counter), tables are
 * Word tables with their merges, borders and fills, and links are links.
 *
 * **Everything drawn becomes a picture.** Ink, pictures and PDF pages are drawn by the canvas's
 * own painters into a transparent PNG per page. On a paged note the picture is laid over the page
 * at its true place, so handwriting beside typed text lands where it was written; an endless note
 * or a canvas has no pages, so its drawing follows the text as pictures cut to the page width.
 * Word re-flows typed text with its own fonts, so typed text and ink can drift apart on a page that
 * has both - handwriting alone, which is most of what this app makes, does not.
 *
 * Written by hand rather than with a library: Apache POI is far too heavy for a device (see
 * docs/DEPENDENCIES.md), and a `.docx` is a zip of small, well specified XML parts.
 */
object DocxExporter {

    /** Resolution of the picture of what is drawn: about what a printed page needs. */
    const val PICTURE_DPI: Int = 150

    /** Word's largest page: 22 inches. */
    private const val MAX_PAGE_POINTS = 1_584f

    /** The 20 mm margin the screen puts round a page's text, so the two agree. */
    private val SCREEN_MARGIN_POINTS: Float = Units.mmToPoints(20.0)

    fun export(
        state: DocumentState,
        title: String,
        layout: CanvasLayout,
        selection: PageSelection = PageSelection.All,
        contentBounds: RectPt? = null,
        pictures: DocxPictureSource? = null,
        deflate: Deflate = StoredOnlyDeflate,
    ): ByteArray {
        val builder = DocxBuilder(state)
        val paged = layout.mode == CanvasMode.PAGED
        val wanted = when (selection) {
            PageSelection.All -> layout.pages.indices.toSet()
            is PageSelection.Only -> selection.indices.toSet()
        }
        val pages = layout.pages.filter { it.index in wanted }

        if (paged) {
            for (page in pages) {
                val size = page.size ?: continue
                val paper = size.paper
                val shrink = min(1f, MAX_PAGE_POINTS / maxOf(paper.width, paper.height))
                val section = Section(paper.width * shrink, paper.height * shrink, shrink, size.spaceLeftPoints * shrink, size.spaceRightPoints * shrink)
                builder.beginSection(section)
                if (pictures != null && PageContent.hasDrawing(state, page.id)) {
                    val px = (section.widthPoints * PICTURE_DPI / 72f).toInt().coerceAtLeast(1)
                    val py = (section.heightPoints * PICTURE_DPI / 72f).toInt().coerceAtLeast(1)
                    pictures.render(page.id, paper, px, py)?.let {
                        builder.floatingPicture(it, section.widthPoints, section.heightPoints, "Drawing on page ${page.index + 1}")
                    }
                }
                builder.blocks(ReadingOrder.blocksOn(state, page.id))
                builder.endSection()
            }
        } else {
            val page = pages.firstOrNull()
            val a4 = PageSize.of(PaperFormat.A4)
            val section = Section(a4.widthPoints, a4.heightPoints, 1f)
            builder.beginSection(section)
            if (page != null) {
                builder.blocks(ReadingOrder.blocksOn(state, page.id))
                if (pictures != null && PageContent.hasDrawing(state, page.id)) {
                    for (sheet in ExportPlanner.plan(layout, selection, contentBounds)) {
                        builder.inlinePictures(sheet, section, pictures)
                    }
                }
            }
            builder.endSection()
        }
        return builder.finish(title, deflate)
    }

    /** A Word section: the page's size and its margins, in points. */
    internal class Section(
        val widthPoints: Float,
        val heightPoints: Float,
        val shrink: Float,
        /** Paper added at the sides. Typed text keeps to the sheet between them. */
        val spaceLeftPoints: Float = 0f,
        val spaceRightPoints: Float = 0f,
    ) {
        private val sheetWidth: Float = widthPoints - spaceLeftPoints - spaceRightPoints
        val marginPoints: Float = minOf(SCREEN_MARGIN_POINTS * shrink, sheetWidth * 0.12f, heightPoints * 0.12f)
        val textWidthPoints: Float get() = sheetWidth - 2 * marginPoints
        val textHeightPoints: Float get() = heightPoints - 2 * marginPoints
    }

    /** Text-and-table emission state for one document. */
    internal class DocxBuilder(private val state: DocumentState) {
        private val body = StringBuilder()
        private val lists = mutableListOf<DocxParts.ListDefinition>()
        private val hyperlinks = mutableListOf<Pair<String, String>>()
        private val images = mutableListOf<Pair<String, String>>()
        private val media = mutableListOf<Pair<String, ByteArray>>()
        private var drawingId = 1
        private var current: Section? = null

        /** The last section closed, whose properties are written when the next begins or the body ends. */
        private var closed: Section? = null

        fun beginSection(section: Section) {
            check(current == null) { "a section is already open" }
            // Every section but the last carries its properties in a final, tiny paragraph, so the
            // boundary never depends on what the section ended with.
            closed?.let {
                body.append("""<w:p><w:pPr><w:spacing w:before="0" w:after="0" w:line="20" w:lineRule="exact"/>${sectionProperties(it)}</w:pPr></w:p>""")
            }
            closed = null
            current = section
        }

        fun endSection() {
            closed = checkNotNull(current) { "no section is open" }
            current = null
        }

        private fun sectionProperties(section: Section): String {
            val w = DocxParts.twips(section.widthPoints)
            val h = DocxParts.twips(section.heightPoints)
            val m = DocxParts.twips(section.marginPoints)
            val left = DocxParts.twips(section.marginPoints + section.spaceLeftPoints)
            val right = DocxParts.twips(section.marginPoints + section.spaceRightPoints)
            val orient = if (section.widthPoints > section.heightPoints) """ w:orient="landscape"""" else ""
            return """<w:sectPr><w:pgSz w:w="$w" w:h="$h"$orient/>""" +
                """<w:pgMar w:top="$m" w:right="$right" w:bottom="$m" w:left="$left" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr>"""
        }

        // ---- blocks --------------------------------------------------------------------------

        fun blocks(blocks: List<ReadingOrder.Block>) {
            val section = checkNotNull(current)
            for (block in blocks) {
                when (block) {
                    is ReadingOrder.Block.Text -> {
                        val fill = if (block.bounds == null) null else state.textFrameOf(block.source).fill
                        paragraphs(block.paragraphs, fill)
                    }
                    is ReadingOrder.Block.Table -> table(block.source, section.textWidthPoints)
                }
            }
        }

        private fun paragraphs(paragraphs: List<RichParagraph>, fill: ArgbColor?) {
            val counter = ListCounter()
            var list: Pair<Int, Pair<ListKind, com.example.noteapp.core.text.ListMarkerStyle>>? = null
            for (paragraph in paragraphs) {
                val item = counter.next(paragraph.style)
                var numId: Int? = null
                if (item != null && item.kind != ListKind.CHECKBOX) {
                    val key = item.kind to paragraph.style.listMarker
                    if (list == null || list.second != key) {
                        lists += DocxParts.ListDefinition(item.kind, paragraph.style.listMarker, paragraph.style.listRestartAt)
                        list = lists.size to key
                    }
                    numId = list.first
                } else {
                    list = null
                }
                body.append(paragraphXml(paragraph, item, numId, fill))
            }
        }

        private fun paragraphXml(paragraph: RichParagraph, item: ListCounter.Item?, numId: Int?, fill: ArgbColor?): String {
            val style = paragraph.style
            val role = style.role
            val roleMetrics = role.paragraphDefaults()
            val metrics = style.metrics()
            val properties = StringBuilder()
            if (role != StyleRole.BODY) properties.append("""<w:pStyle w:val="${DocxParts.styleId(role)}"/>""")
            if (numId != null && item != null) {
                properties.append("""<w:numPr><w:ilvl w:val="${item.level}"/><w:numId w:val="$numId"/></w:numPr>""")
            }
            if (fill != null) properties.append("""<w:shd w:val="clear" w:color="auto" w:fill="${DocxParts.hex(fill)}"/>""")

            val before = metrics.spaceBeforePoints
            val after = metrics.spaceAfterPoints
            if (before != roleMetrics.spaceBeforePoints || after != roleMetrics.spaceAfterPoints ||
                metrics.lineHeightMultiple != roleMetrics.lineHeightMultiple
            ) {
                properties.append(
                    """<w:spacing w:before="${DocxParts.twips(before)}" w:after="${DocxParts.twips(after)}" """ +
                        """w:line="${DocxParts.line(metrics.lineHeightMultiple)}" w:lineRule="auto"/>""",
                )
            }
            val isCheckbox = item?.kind == ListKind.CHECKBOX
            if (item == null && (
                    metrics.indentPoints != roleMetrics.indentPoints ||
                        metrics.indentEndPoints != roleMetrics.indentEndPoints ||
                        metrics.firstLineIndentPoints != roleMetrics.firstLineIndentPoints
                    )
            ) {
                properties.append(indent(metrics.indentPoints, metrics.indentEndPoints, metrics.firstLineIndentPoints))
            } else if (isCheckbox) {
                // A checkbox is a glyph and a tab, hung so wrapped lines align with the text.
                properties.append(
                    """<w:ind w:left="${DocxParts.twips(metrics.indentPoints)}" w:hanging="${DocxParts.twips(ParagraphStyle.INDENT_STEP_POINTS)}"/>""",
                )
            }
            when (style.resolvedAlign) {
                TextAlign.START -> Unit
                TextAlign.CENTER -> properties.append("""<w:jc w:val="center"/>""")
                TextAlign.END -> properties.append("""<w:jc w:val="right"/>""")
                TextAlign.JUSTIFY -> properties.append("""<w:jc w:val="both"/>""")
            }

            val roleBase = role.characterDefaults(ResolvedCharacterStyle.DEFAULT)
            val runs = StringBuilder()
            if (isCheckbox) {
                val glyph = if (item?.checked == true) "☑" else "☐"
                runs.append("""<w:r><w:rPr>${DocxParts.runProperties(style.resolvedCharacter(), roleBase)}</w:rPr><w:t>$glyph</w:t><w:tab/></w:r>""")
            }
            for (span in paragraph.resolvedSpans()) {
                val text = paragraph.text.substring(span.from, span.to)
                val link = span.style.linkHref?.takeIf { isSafeLink(it) }
                val properties2 = if (span.style == roleBase && link == null) {
                    ""
                } else {
                    val rStyle = if (link != null) """<w:rStyle w:val="Hyperlink"/>""" else ""
                    "<w:rPr>$rStyle${DocxParts.runProperties(span.style, roleBase)}</w:rPr>"
                }
                val run = "<w:r>$properties2${textRuns(text)}</w:r>"
                runs.append(
                    if (link == null) run else {
                        val id = "rIdLink${hyperlinks.size + 1}"
                        hyperlinks += id to link
                        """<w:hyperlink r:id="$id">$run</w:hyperlink>"""
                    },
                )
            }
            val pPr = if (properties.isEmpty()) "" else "<w:pPr>$properties</w:pPr>"
            return "<w:p>$pPr$runs</w:p>"
        }

        private fun indent(left: Float, right: Float, firstLine: Float): String {
            val first = if (firstLine < 0f) {
                """ w:hanging="${DocxParts.twips(-firstLine)}""""
            } else {
                """ w:firstLine="${DocxParts.twips(firstLine)}""""
            }
            return """<w:ind w:left="${DocxParts.twips(left)}" w:right="${DocxParts.twips(right)}"$first/>"""
        }

        /** Only links that are safe to follow from a document: web and mail, never a file or a script. */
        private fun isSafeLink(href: String): Boolean {
            val lower = href.trim().lowercase()
            return lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")
        }

        private fun textRuns(text: String): String = buildString {
            val piece = StringBuilder()
            fun flush() {
                if (piece.isNotEmpty()) {
                    append("""<w:t xml:space="preserve">${Xml.escape(piece.toString())}</w:t>""")
                    piece.clear()
                }
            }
            for (character in text) {
                when (character) {
                    '\t' -> { flush(); append("<w:tab/>") }
                    '\n' -> { flush(); append("<w:br/>") }
                    else -> piece.append(character)
                }
            }
            flush()
        }

        // ---- tables --------------------------------------------------------------------------

        private fun table(table: ObjectId, availableWidthPoints: Float) {
            val spec = state.tableSpecOf(table)
            val columns = spec.columnCount
            if (columns == 0 || spec.rowCount == 0) return
            val total = spec.totalWidthPoints
            val scale = if (total > availableWidthPoints && total > 0f) availableWidthPoints / total else 1f
            val widths = spec.columnWidthsPoints.map { DocxParts.twips(it * scale) }

            // Who covers each position: the origin cell, for every spanned position but the origin.
            val spans = state.cellIdsOf(table).associateBy { state.cellRowOf(it) to state.cellColumnOf(it) }
            val coveredBy = HashMap<Pair<Int, Int>, Pair<Int, Int>>()
            for ((origin, cell) in spans) {
                val rowSpan = state.cellRowSpanOf(cell)
                val columnSpan = state.cellColumnSpanOf(cell)
                for (r in origin.first until origin.first + rowSpan) {
                    for (c in origin.second until origin.second + columnSpan) {
                        if (r to c != origin) coveredBy[r to c] = origin
                    }
                }
            }

            fun border(name: String, on: Boolean): String = if (on) {
                """<w:$name w:val="single" w:sz="${(spec.borderWidthPoints * 8f).toInt().coerceIn(2, 96)}" w:space="0" w:color="${DocxParts.hex(spec.borderColor)}"/>"""
            } else {
                """<w:$name w:val="nil"/>"""
            }
            val inner = spec.innerBorders
            body.append("<w:tbl><w:tblPr>")
            body.append("""<w:tblW w:w="${widths.sum()}" w:type="dxa"/><w:tblLayout w:type="fixed"/>""")
            body.append(
                "<w:tblBorders>" + border("top", spec.borders.top) + border("left", spec.borders.left) +
                    border("bottom", spec.borders.bottom) + border("right", spec.borders.right) +
                    border("insideH", inner) + border("insideV", inner) + "</w:tblBorders>",
            )
            body.append("""<w:tblCellMar><w:top w:w="40" w:type="dxa"/><w:left w:w="100" w:type="dxa"/><w:bottom w:w="40" w:type="dxa"/><w:right w:w="100" w:type="dxa"/></w:tblCellMar>""")
            body.append("</w:tblPr><w:tblGrid>")
            widths.forEach { body.append("""<w:gridCol w:w="$it"/>""") }
            body.append("</w:tblGrid>")

            for (row in 0 until spec.rowCount) {
                body.append("<w:tr>")
                if (spec.headerRow && row == 0) body.append("<w:trPr><w:tblHeader/></w:trPr>")
                var column = 0
                while (column < columns) {
                    val owner = coveredBy[row to column]
                    val originPosition = owner ?: (row to column)
                    val cell = state.cellAt(table, originPosition.first, originPosition.second)
                    val columnSpan = (cell?.let { state.cellColumnSpanOf(it) } ?: 1).coerceAtMost(columns - column)
                    val rowSpan = cell?.let { state.cellRowSpanOf(it) } ?: 1
                    // A position covered by a span that began further left in this row is never
                    // visited: the loop steps over it by the origin's gridSpan.
                    val style = cell?.let { state.cellStyleOf(it) }
                    val fill = style?.fill ?: if (spec.headerRow && row == 0) spec.headerFill else null
                    val verticalAlign = style?.verticalAlign ?: spec.cellFrame.verticalAlign
                    val width = (column until column + columnSpan).sumOf { widths.getOrElse(it) { 0 } }
                    body.append("<w:tc><w:tcPr>")
                    body.append("""<w:tcW w:w="$width" w:type="dxa"/>""")
                    if (columnSpan > 1) body.append("""<w:gridSpan w:val="$columnSpan"/>""")
                    when {
                        owner != null -> body.append("<w:vMerge/>")
                        rowSpan > 1 -> body.append("""<w:vMerge w:val="restart"/>""")
                    }
                    style?.borders?.let {
                        body.append(
                            "<w:tcBorders>" + border("top", it.top) + border("left", it.left) +
                                border("bottom", it.bottom) + border("right", it.right) + "</w:tcBorders>",
                        )
                    }
                    if (fill != null) body.append("""<w:shd w:val="clear" w:color="auto" w:fill="${DocxParts.hex(fill)}"/>""")
                    when (verticalAlign) {
                        VerticalAlign.TOP -> Unit
                        VerticalAlign.MIDDLE -> body.append("""<w:vAlign w:val="center"/>""")
                        VerticalAlign.BOTTOM -> body.append("""<w:vAlign w:val="bottom"/>""")
                    }
                    body.append("</w:tcPr>")
                    val content = if (owner != null || cell == null) emptyList() else state.richParagraphsOf(cell)
                    if (content.isEmpty()) {
                        body.append("<w:p/>")
                    } else {
                        paragraphs(content, null)
                    }
                    body.append("</w:tc>")
                    column += columnSpan
                }
                body.append("</w:tr>")
            }
            body.append("</w:tbl>")
            // Word wants a paragraph after a table so two tables never merge into one.
            body.append("""<w:p><w:pPr><w:spacing w:before="0" w:after="0"/></w:pPr></w:p>""")
        }

        // ---- pictures ------------------------------------------------------------------------

        fun floatingPicture(png: ByteArray, widthPoints: Float, heightPoints: Float, description: String) {
            val id = addMedia(png)
            val cx = (widthPoints * 12_700f).toLong()
            val cy = (heightPoints * 12_700f).toLong()
            body.append(
                """<w:p><w:pPr><w:spacing w:before="0" w:after="0" w:line="20" w:lineRule="exact"/></w:pPr><w:r><w:rPr><w:sz w:val="2"/></w:rPr>""" +
                    """<w:drawing><wp:anchor distT="0" distB="0" distL="0" distR="0" simplePos="0" relativeHeight="1" behindDoc="0" locked="0" layoutInCell="1" allowOverlap="1">""" +
                    """<wp:simplePos x="0" y="0"/>""" +
                    """<wp:positionH relativeFrom="page"><wp:posOffset>0</wp:posOffset></wp:positionH>""" +
                    """<wp:positionV relativeFrom="page"><wp:posOffset>0</wp:posOffset></wp:positionV>""" +
                    """<wp:extent cx="$cx" cy="$cy"/><wp:effectExtent l="0" t="0" r="0" b="0"/><wp:wrapNone/>""" +
                    graphic(id, cx, cy, description) + "</wp:anchor></w:drawing></w:r></w:p>",
            )
        }

        fun inlinePictures(sheet: ExportSheet, section: Section, pictures: DocxPictureSource) {
            val source = sheet.source
            if (source.width <= 0f || source.height <= 0f) return
            val fit = min(1f, section.textWidthPoints / source.width)
            val sliceHeight = (section.textHeightPoints * 0.95f) / fit
            val slices = ceil(source.height / sliceHeight).toInt().coerceAtLeast(1)
            for (index in 0 until slices) {
                val top = source.top + index * sliceHeight
                val bottom = min(source.bottom, top + sliceHeight)
                val rect = RectPt(source.left, top, source.right, bottom)
                val widthPoints = rect.width * fit
                val heightPoints = rect.height * fit
                val px = (widthPoints * PICTURE_DPI / 72f).toInt().coerceAtLeast(1)
                val py = (heightPoints * PICTURE_DPI / 72f).toInt().coerceAtLeast(1)
                val png = pictures.render(sheet.pageId, rect, px, py) ?: continue
                val id = addMedia(png)
                val cx = (widthPoints * 12_700f).toLong()
                val cy = (heightPoints * 12_700f).toLong()
                body.append(
                    """<w:p><w:pPr><w:spacing w:before="0" w:after="0"/></w:pPr><w:r><w:drawing>""" +
                        """<wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="$cx" cy="$cy"/>""" +
                        """<wp:effectExtent l="0" t="0" r="0" b="0"/>""" +
                        graphic(id, cx, cy, "Drawing ${index + 1}") + "</wp:inline></w:drawing></w:r></w:p>",
                )
            }
        }

        private fun addMedia(png: ByteArray): String {
            val n = media.size + 1
            val id = "rIdImage$n"
            media += "word/media/image$n.png" to png
            images += id to "media/image$n.png"
            return id
        }

        private fun graphic(relationshipId: String, cx: Long, cy: Long, description: String): String {
            val id = drawingId++
            val name = Xml.escape(description)
            return """<wp:docPr id="$id" name="Picture $id" descr="$name"/>""" +
                """<wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect="1"/></wp:cNvGraphicFramePr>""" +
                """<a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">""" +
                """<pic:pic><pic:nvPicPr><pic:cNvPr id="$id" name="Picture $id"/><pic:cNvPicPr/></pic:nvPicPr>""" +
                """<pic:blipFill><a:blip r:embed="$relationshipId"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>""" +
                """<pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>""" +
                "</pic:pic></a:graphicData></a:graphic>"
        }

        // ---- the package ---------------------------------------------------------------------

        fun finish(title: String, deflate: Deflate): ByteArray {
            val documentBody = StringBuilder(body)
            // The last section's properties close the body, as the format requires.
            val closing = sectionProperties(closed ?: Section(595f, 842f, 1f))
            if (documentBody.isEmpty() || !documentBody.endsWith("</w:p>") && !documentBody.endsWith("</w:tbl>")) {
                documentBody.append("<w:p/>")
            }
            val document = Xml.DECLARATION +
                """<w:document xmlns:w="${DocxParts.W}" xmlns:r="${DocxParts.R}" """ +
                """xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" """ +
                """xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" """ +
                """xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$documentBody$closing</w:body></w:document>"""

            val output = Buffer()
            ZipWriter(output, deflate).use { zip ->
                zip.addFile("[Content_Types].xml", DocxParts.contentTypes(media.isNotEmpty()).encodeToByteArray())
                zip.addFile("_rels/.rels", DocxParts.ROOT_RELS.encodeToByteArray())
                zip.addFile("word/document.xml", document.encodeToByteArray())
                zip.addFile("word/_rels/document.xml.rels", DocxParts.documentRels(hyperlinks, images).encodeToByteArray())
                zip.addFile("word/styles.xml", DocxParts.styles().encodeToByteArray())
                zip.addFile("word/numbering.xml", DocxParts.numbering(lists).encodeToByteArray())
                zip.addFile("word/settings.xml", DocxParts.SETTINGS.encodeToByteArray())
                zip.addFile("docProps/core.xml", DocxParts.coreProperties(title).encodeToByteArray())
                zip.addFile("docProps/app.xml", DocxParts.APP_PROPERTIES.encodeToByteArray())
                for ((name, bytes) in media) zip.addFile(name, bytes)
            }
            return output.readByteArray()
        }
    }
}

/** What is on a page besides typed text, for deciding whether a picture of it is worth making. */
object PageContent {
    fun hasDrawing(state: DocumentState, page: ObjectId): Boolean = state.children(page).any {
        when (state.typeOf(it)) {
            ObjectTypes.STROKE, ObjectTypes.IMAGE, ObjectTypes.GRAPH, ObjectTypes.PDF_PAGE -> true
            else -> false
        }
    }
}
