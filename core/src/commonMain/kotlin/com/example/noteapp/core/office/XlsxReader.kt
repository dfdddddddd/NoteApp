package com.example.noteapp.core.office

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.text.BaselineShift
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.FontFamily
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.VerticalAlign

/** A cell that has something in it, or a colour behind it. */
class SheetCell(
    val row: Int,
    val column: Int,
    val paragraphs: List<RichParagraph>,
    val fill: ArgbColor? = null,
    val verticalAlign: VerticalAlign = VerticalAlign.BOTTOM,
    /** Its text goes on to a new line at the edge of the cell, rather than on over the next cell. */
    val wraps: Boolean = false,
    val rowSpan: Int = 1,
    val columnSpan: Int = 1,
)

/** One sheet, cut down to the rectangle that has something in it. */
class OfficeSheet(
    val name: String,
    val columnWidthsPoints: List<Float>,
    val rowHeightsPoints: List<Float>,
    /** In reading order. */
    val cells: List<SheetCell>,
) {
    val rowCount: Int get() = rowHeightsPoints.size
    val columnCount: Int get() = columnWidthsPoints.size
}

class Workbook(
    /** Those with something in them, in their order. Hidden ones are left out. */
    val sheets: List<OfficeSheet>,
    /** Whether there were charts or pictures, which are not read. */
    val hasDrawings: Boolean,
)

/**
 * Reads what an `.xlsx` file shows: the values, not the formulas behind them.
 *
 * ## What of a sheet is taken
 *
 * Only the filled part. The rectangle goes from the first to the last row and column with a value in it;
 * a colour or a border alone does not count, for people colour whole columns. Inside it, three or more empty rows or
 * columns in a row are cut down to one, and what is hidden stays out, as it does in print.
 *
 * ## Values
 *
 * A sheet keeps numbers, dates and percentages alike as plain numbers; [CellNumbers] makes of them what
 * the sheet shows. A formula arrives as the result the program last worked out. A file written by a
 * program that works nothing out has none, and then the formula itself is shown rather than nothing.
 */
class XlsxReader private constructor(private val file: OfficePackage, private val look: NumberLook) {
    private val main = file.main()
    private val parts = file.relationsOf(main)
    private val theme = themeColors()
    private val styles = Styles(partOf("styles")?.let(file::xml), theme, look)
    private val shared: List<Rich> = sharedStrings()
    private var from1904 = false
    private var drawings = false

    private fun partOf(type: String): String? = parts.values.firstOrNull { it.type == type }?.target

    private fun read(): Workbook {
        val book = file.xml(main)?.takeIf { it.name == "workbook" } ?: throw OfficeException(OfficeProblem.NOT_THIS_KIND, "no workbook")
        from1904 = book.child("workbookPr")?.flag("date1904") == true
        val sheets = book.child("sheets")?.all("sheet").orEmpty().filter { it["state"].let { state -> state == null || state == "visible" } }.mapNotNull { sheet ->
            // A chart can be a sheet of its own.
            val part = sheet.relation("id")?.let(parts::get) ?: return@mapNotNull null
            if (part.type != "worksheet") { drawings = true; return@mapNotNull null }
            file.text(part.target)?.let { readSheet(sheet["name"].orEmpty(), it) }
        }
        return Workbook(sheets, drawings)
    }

    /** Text with the places where its look changes. */
    private class Rich(val text: String, val runs: List<StyleRun>)

    private class Found(val row: Int, val column: Int, val text: Rich, val style: Int, val align: TextAlign)

    private fun readSheet(name: String, source: String): OfficeSheet? {
        val numbers = CellNumbers(look, from1904)
        val filled = ArrayList<Found>()
        val colored = HashMap<Long, Int>()
        val widths = ArrayList<Triple<IntRange, Float, Boolean>>()
        val heights = HashMap<Int, Float>()
        val hiddenRows = HashSet<Int>()
        val merges = ArrayList<Pair<Cell, Cell>>()
        var usualHeight = 15f
        var usualWidth = widthOf(9.14f)

        val xml = XmlScanner(source)
        var row = -1
        var column = -1
        var type = ""
        var style = 0
        var value: String? = null
        var formula: String? = null
        var inside = ""
        var inline: XmlNodeBuilder? = null
        while (true) {
            val event = xml.next()
            if (event == XmlScanner.Event.DONE) break
            val builder = inline
            if (builder != null) {
                if (!builder.take(event, xml)) inline = null
                continue
            }
            when (event) {
                XmlScanner.Event.START -> {
                    val at = xml.attributes
                    when (xml.name) {
                        "sheetFormatPr" -> {
                            at["defaultRowHeight"]?.toFloatOrNull()?.let { usualHeight = it }
                            (at["defaultColWidth"]?.toFloatOrNull() ?: at["baseColWidth"]?.toFloatOrNull()?.let { it + 1.14f })?.let { usualWidth = widthOf(it) }
                        }
                        "col" -> {
                            val from = at["min"]?.toIntOrNull()
                            val to = at["max"]?.toIntOrNull()
                            if (from != null && to != null && from <= to) widths += Triple(from - 1..to - 1, at["width"]?.toFloatOrNull()?.let(::widthOf) ?: usualWidth, at["hidden"].yes())
                        }
                        "row" -> {
                            row = at["r"]?.toIntOrNull()?.minus(1) ?: (row + 1)
                            column = -1
                            at["ht"]?.toFloatOrNull()?.let { heights[row] = it }
                            if (at["hidden"].yes()) hiddenRows += row
                        }
                        "c" -> {
                            column = at["r"]?.let(Cell::of)?.column ?: (column + 1)
                            type = at["t"] ?: "n"
                            style = at["s"]?.toIntOrNull() ?: 0
                            value = null
                            formula = null
                        }
                        "v", "f" -> inside = xml.name
                        "is" -> inline = XmlNodeBuilder("is")
                        "mergeCell" -> at["ref"]?.split(':')?.takeIf { it.size == 2 }?.let { (from, to) ->
                            val first = Cell.of(from)
                            val last = Cell.of(to)
                            if (first != null && last != null) merges += first to last
                        }
                        "drawing" -> drawings = true
                    }
                }
                XmlScanner.Event.TEXT -> when (inside) {
                    "v" -> value = value.orEmpty() + xml.text
                    "f" -> formula = formula.orEmpty() + xml.text
                }
                XmlScanner.Event.END -> when (xml.name) {
                    "v", "f" -> inside = ""
                    "c" -> {
                        val shown = if (type == "inlineStr") inlineText?.also { inlineText = null } else shown(type, value, style, numbers)
                        val text = shown?.takeIf { it.text.isNotBlank() } ?: formula?.takeIf { value.isNullOrEmpty() && it.isNotBlank() && type != "str" }?.let { Rich("=$it", emptyList()) }
                        if (row >= 0 && column >= 0) {
                            if (text != null) {
                                filled += Found(row, column, text, style, alignOf(style, type))
                                if (filled.size > MOST_CELLS) throw OfficeException(OfficeProblem.TOO_LARGE, "more than $MOST_CELLS cells")
                            } else if (styles.fill(style) != null && colored.size < MOST_CELLS) {
                                colored[key(row, column)] = style
                            }
                        }
                    }
                }
                XmlScanner.Event.DONE -> Unit
            }
        }

        fun hidden(at: Int) = widths.any { at in it.first && it.third }
        val visible = filled.filter { it.row !in hiddenRows && !hidden(it.column) }
        if (visible.isEmpty()) return null
        val rows = kept(visible.mapTo(HashSet()) { it.row }) { it in hiddenRows }
        val columns = kept(visible.mapTo(HashSet()) { it.column }, ::hidden)
        val rowAt = rows.withIndex().associate { (index, it) -> it to index }
        val columnAt = columns.withIndex().associate { (index, it) -> it to index }

        val spans = HashMap<Long, Pair<Int, Int>>()
        val covered = HashSet<Long>()
        for ((first, last) in merges) {
            // Merged further than there is anything: it ends where the filled part does.
            val down = rows.between(first.row, last.row)
            val across = columns.between(first.column, last.column)
            if (down.isEmpty() || across.isEmpty()) continue
            // The value is kept in the first cell, which may be in a hidden row; then nothing is merged.
            if (rows[down.first] != first.row || columns[across.first] != first.column) continue
            if (down.any { r -> across.any { c -> key(r, c) in covered } }) continue
            for (r in down) for (c in across) covered += key(r, c)
            spans[key(down.first, across.first)] = down.count() to across.count()
        }

        val cells = ArrayList<SheetCell>()
        fun add(row: Int, column: Int, text: Rich?, style: Int, align: TextAlign) {
            val span = spans[key(row, column)]
            if (span == null && key(row, column) in covered) return
            cells += SheetCell(
                row, column, text?.let { paragraphsOf(it, style, align) } ?: emptyList(), styles.fill(style), styles.vertical(style), styles.wraps(style),
                span?.first ?: 1, span?.second ?: 1,
            )
        }
        for (cell in visible) add(rowAt.getValue(cell.row), columnAt.getValue(cell.column), cell.text, cell.style, cell.align)
        for ((at, style) in colored) {
            val r = rowAt[(at shr 32).toInt()] ?: continue
            val c = columnAt[at.toInt()] ?: continue
            add(r, c, null, style, TextAlign.START)
        }
        cells.sortWith(compareBy({ it.row }, { it.column }))
        return OfficeSheet(
            name,
            columns.map { at -> widths.firstOrNull { at in it.first }?.second ?: usualWidth },
            rows.map { heights[it] ?: usualHeight },
            cells,
        )
    }

    private var inlineText: Rich? = null

    /** Puts an element together out of what the scanner says, for text that is written in the cell itself. */
    private inner class XmlNodeBuilder(name: String) {
        private val open = arrayListOf(XmlNode(name, emptyMap()))

        /** False once it is whole. */
        fun take(event: XmlScanner.Event, xml: XmlScanner): Boolean {
            when (event) {
                XmlScanner.Event.START -> XmlNode(xml.name, xml.attributes).let { open.last().children += it; open += it }
                XmlScanner.Event.TEXT -> open.last().write(xml.text)
                else -> {
                    val done = open.removeLast()
                    if (open.isEmpty()) { inlineText = richOf(done); return false }
                }
            }
            return true
        }
    }

    private fun shown(type: String, value: String?, style: Int, numbers: CellNumbers): Rich? {
        if (value.isNullOrEmpty()) return null
        return when (type) {
            "s" -> value.trim().toIntOrNull()?.let(shared::getOrNull)
            "b" -> Rich(if (value.trim() == "1") "TRUE" else "FALSE", emptyList())
            "str", "e", "d" -> Rich(unescaped(value), emptyList())
            else -> Rich(value.trim().toDoubleOrNull()?.let { numbers.format(it, styles.pattern(style)) } ?: value, emptyList())
        }
    }

    private fun alignOf(style: Int, type: String): TextAlign = styles.align(style) ?: when (type) {
        "n" -> TextAlign.END
        "b", "e" -> TextAlign.CENTER
        else -> TextAlign.START
    }

    private fun paragraphsOf(rich: Rich, style: Int, align: TextAlign): List<RichParagraph> {
        val look = ParagraphStyle(align = align.takeIf { it != TextAlign.START }, spaceAfterPoints = 0f, lineHeightMultiple = 1f, character = styles.character(style))
        // Signs are exchanged and none taken away, or the runs would be off.
        val text = rich.text.replace("\r\n", " \n").replace('\r', '\n')
        return lines(RichParagraph(text, RichParagraph.normaliseRuns(rich.runs, text.length), look))
    }

    private fun lines(whole: RichParagraph): List<RichParagraph> {
        val trimmed = whole.substring(0, whole.text.trimEnd().length)
        var from = 0
        return trimmed.text.split('\n').map { line -> trimmed.substring(from, from + line.length).also { from += line.length + 1 } }
    }

    private fun sharedStrings(): List<Rich> = partOf("sharedStrings")?.let(file::xml)?.all("si").orEmpty().map(::richOf)

    private fun richOf(node: XmlNode): Rich {
        val text = StringBuilder()
        val runs = ArrayList<StyleRun>()
        for (child in node.children) when (child.name) {
            "t" -> text.append(unescaped(child.text))
            "r" -> {
                val from = text.length
                text.append(unescaped(child.child("t")?.text.orEmpty()))
                val look = styles.runLook(child.child("rPr"))
                if (!look.isEmpty && text.length > from) runs += StyleRun(from, text.length, look)
            }
        }
        return Rich(text.toString(), runs)
    }

    private fun themeColors(): List<ArgbColor> {
        val scheme = partOf("theme")?.let(file::xml)?.path("themeElements", "clrScheme") ?: return emptyList()
        val colors = scheme.children.map { slot -> slot.children.firstOrNull()?.let { OfficeColors.hex(it["lastClr"] ?: it["val"]) } ?: ArgbColor.BLACK }
        // The file lists dark before light; the numbers in cells count light before dark.
        return if (colors.size < 4) colors else listOf(colors[1], colors[0], colors[3], colors[2]) + colors.drop(4)
    }

    private class Styles(node: XmlNode?, private val theme: List<ArgbColor>, private val look: NumberLook) {
        private val patterns = node?.child("numFmts")?.all("numFmt").orEmpty().mapNotNull { format -> format.int("numFmtId")?.let { it to format["formatCode"].orEmpty() } }.toMap()
        private val fonts = node?.child("fonts")?.all("font").orEmpty()
        private val fills = node?.child("fills")?.all("fill").orEmpty().map { fill ->
            val pattern = fill.child("patternFill")
            when {
                pattern != null && pattern["patternType"] == "solid" -> color(pattern.child("fgColor"))
                else -> fill.child("gradientFill")?.find("color")?.let(::color)
            }.takeIf { it != ArgbColor.WHITE }
        }
        private val formats = node?.child("cellXfs")?.all("xf").orEmpty()
        private val characters = fonts.map { font ->
            runLook(font).let { it.copy(fontFamily = it.fontFamily ?: FontFamily.SANS_SERIF, sizePoints = it.sizePoints ?: 11f) }
        }

        private fun format(style: Int) = formats.getOrNull(style)
        private fun alignment(style: Int) = format(style)?.child("alignment")

        fun pattern(style: Int): String {
            val id = format(style)?.int("numFmtId") ?: 0
            return patterns[id] ?: CellNumbers.builtIn(id, look) ?: "General"
        }

        fun fill(style: Int): ArgbColor? = format(style)?.int("fillId")?.let(fills::getOrNull)

        fun character(style: Int): CharacterStyle = characters.getOrNull(format(style)?.int("fontId") ?: 0) ?: CharacterStyle(fontFamily = FontFamily.SANS_SERIF, sizePoints = 11f)

        fun align(style: Int): TextAlign? = when (alignment(style)?.get("horizontal")) {
            "left", "fill" -> TextAlign.START
            "center", "centerContinuous" -> TextAlign.CENTER
            "right" -> TextAlign.END
            "justify", "distributed" -> TextAlign.JUSTIFY
            else -> null
        }

        fun vertical(style: Int): VerticalAlign = when (alignment(style)?.get("vertical")) {
            "top" -> VerticalAlign.TOP
            "center", "justify", "distributed" -> VerticalAlign.MIDDLE
            else -> VerticalAlign.BOTTOM
        }

        fun wraps(style: Int): Boolean = alignment(style)?.flag("wrapText") == true

        fun runLook(node: XmlNode?): CharacterStyle {
            if (node == null) return CharacterStyle.NONE
            fun on(name: String): Boolean? = node.child(name)?.let { it.flag("val") ?: true }?.takeIf { it }
            val name = (node.child("name") ?: node.child("rFont"))?.get("val")
            return CharacterStyle(
                bold = on("b"),
                italic = on("i"),
                underline = node.child("u")?.let { it["val"] != "none" }?.takeIf { it },
                strikethrough = on("strike"),
                fontFamily = name?.let(OfficeFonts::familyOf),
                sizePoints = node.child("sz")?.get("val")?.toFloatOrNull(),
                // Black is what text is anyway, and left unsaid it stays readable on dark paper.
                color = color(node.child("color"))?.takeIf { it != ArgbColor.BLACK },
                baseline = when (node.child("vertAlign")?.get("val")) {
                    "superscript" -> BaselineShift.SUPERSCRIPT
                    "subscript" -> BaselineShift.SUBSCRIPT
                    else -> null
                },
            )
        }

        private fun color(node: XmlNode?): ArgbColor? {
            if (node == null || node.flag("auto") == true) return null
            val plain = OfficeColors.hex(node["rgb"]) ?: node.int("theme")?.let(theme::getOrNull) ?: node.int("indexed")?.let(::indexed) ?: return null
            return OfficeColors.tinted(plain, node["tint"]?.toDoubleOrNull() ?: 0.0)
        }

        /** The palette of 56 colours from before colours could be chosen freely; the first eight are there twice. */
        private fun indexed(index: Int): ArgbColor? = PALETTE.getOrNull(if (index < 8) index else index - 8)?.let { ArgbColor(it or (0xFF shl 24)) }
    }

    private class Cell(val row: Int, val column: Int) {
        companion object {
            /** `B3` is row 2, column 1. */
            fun of(name: String): Cell? {
                var column = 0
                var i = 0
                while (i < name.length && name[i].uppercaseChar() in 'A'..'Z') column = column * 26 + (name[i++].uppercaseChar() - 'A' + 1)
                val row = name.substring(i).toIntOrNull() ?: return null
                return if (column in 1..16_384 && row >= 1) Cell(row - 1, column - 1) else null
            }
        }
    }

    companion object {
        /** Read from one sheet. More than anybody writes in, and few enough to be held in memory. */
        const val MOST_CELLS: Int = 200_000

        /** More empty rows or columns than this in a row are cut down to one. */
        private const val MOST_EMPTY = 2

        fun read(bytes: ByteArray, deflate: Deflate, look: NumberLook = NumberLook.INTERNATIONAL): Workbook =
            OfficePackage.guarded { XlsxReader(OfficePackage.open(bytes, deflate), look).read() }

        private fun key(row: Int, column: Int): Long = (row.toLong() shl 32) or column.toLong()

        private fun String?.yes() = this == "1" || this == "true"

        /** From characters, seven pixels each, to points. */
        private fun widthOf(characters: Float): Float = characters * 7f * 0.75f

        /** The rows or columns to show, given which have something in them. */
        private fun kept(filled: Set<Int>, hidden: (Int) -> Boolean): List<Int> {
            val result = ArrayList<Int>()
            var last: Int? = null
            for (at in filled.sorted()) {
                last?.let { before ->
                    val empty = at - before - 1
                    if (empty > MOST_EMPTY) result += before + 1 else for (between in before + 1 until at) if (!hidden(between)) result += between
                }
                result += at
                last = at
            }
            return result
        }

        /** Where in this sorted list those from [from] to [to] are. */
        private fun List<Int>.between(from: Int, to: Int): IntRange {
            fun firstNotBelow(value: Int) = binarySearch(value).let { if (it < 0) -it - 1 else it }
            return firstNotBelow(from) until firstNotBelow(to + 1)
        }

        private val ESCAPE = Regex("_x([0-9A-Fa-f]{4})_")

        /** Signs XML cannot hold are written as `_x000D_`. */
        private fun unescaped(text: String): String = if ("_x" !in text) text else ESCAPE.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }

        private val PALETTE = intArrayOf(
            0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF, 0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080,
            0xC0C0C0, 0x808080, 0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF, 0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF,
            0x800080, 0x800000, 0x008080, 0x0000FF, 0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99, 0x3366FF, 0x33CCCC,
            0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696, 0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333,
        )
    }
}

/** Which of the app's four kinds of letters stands in for a font by its name. */
internal object OfficeFonts {
    private val SERIF = listOf("times", "cambria", "georgia", "garamond", "book antiqua", "bookman", "palatino", "century", "constantia", "serif", "didot", "baskerville", "minion", "roman")
    private val EVEN = listOf("courier", "consolas", "mono", "lucida console", "menlo", "code")

    fun familyOf(name: String): FontFamily {
        val plain = name.lowercase()
        return when {
            EVEN.any { it in plain } -> FontFamily.MONOSPACE
            "sans" in plain || "century gothic" in plain -> FontFamily.SANS_SERIF
            SERIF.any { it in plain } -> FontFamily.SERIF
            else -> FontFamily.SANS_SERIF
        }
    }
}
