package com.example.noteapp.core.office

import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.office.SlideOutline.Step
import com.example.noteapp.core.text.BaselineShift
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.FontFamily
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ListMarkerStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.VerticalAlign
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Reads the slides of a `.pptx` file as things to draw.
 *
 * ## Where the look of a slide comes from
 *
 * A slide says little about itself. What it leaves out it takes from its layout, what that leaves out from
 * the master, and colours and fonts from the theme behind the master. Most of what is here is looking
 * things up along that way: the first that says something is right.
 *
 * Read are text, pictures, shapes, lines, groups, tables, SmartArt (of which the file keeps a drawing) and charts,
 * which [SlideChart] draws from their numbers. Nothing moves, and everything that would appear on a click is there.
 */
class PptxReader private constructor(private val file: OfficePackage, private val numbers: NumberLook) {
    private val main = file.main()
    private val relations = file.relationsOf(main)
    private val book = file.xml(main)?.takeIf { it.name == "presentation" } ?: throw OfficeException(OfficeProblem.NOT_THIS_KIND, "no presentation")
    private val tableStyles: Map<String, XmlNode> = relations.values.firstOrNull { it.type == "tableStyles" }?.let { file.xml(it.target) }?.all("tblStyle").orEmpty().associateBy { it["styleId"].orEmpty() }
    private val masters = HashMap<String, Master>()
    private val layouts = HashMap<String, Sheet>()
    private var gaps = false

    private fun read(): SlideDeck {
        val size = book.child("sldSz")
        val width = points(size?.int("cx") ?: 9_144_000)
        val height = points(size?.int("cy") ?: 6_858_000)
        val parts = book.child("sldIdLst")?.all("sldId").orEmpty().mapNotNull { id -> id.relation("id")?.let(relations::get)?.target }
        if (parts.size > MOST_SLIDES) throw OfficeException(OfficeProblem.TOO_LARGE, "${parts.size} slides")
        val slides = parts.mapIndexed { index, part -> SlideReading(part, index + 1).read() }
        return SlideDeck(width, height, slides, gaps, file)
    }

    /** The theme's colours and fonts, and how its three strengths of fill and line look. */
    private class Theme(node: XmlNode?) {
        private val elements = node?.child("themeElements")
        val colors: Map<String, ArgbColor> = elements?.child("clrScheme")?.children.orEmpty().mapNotNull { slot ->
            slot.children.firstOrNull()?.let { OfficeColors.hex(it["lastClr"] ?: it["val"]) }?.let { slot.name to it }
        }.toMap()
        private val fonts = elements?.child("fontScheme")
        val major: String? = fonts?.path("majorFont", "latin")?.get("typeface")
        val minor: String? = fonts?.path("minorFont", "latin")?.get("typeface")
        private val formats = elements?.child("fmtScheme")
        val fills = formats?.child("fillStyleLst")?.children.orEmpty()
        val lines = formats?.child("lnStyleLst")?.children.orEmpty()
        val backgrounds = formats?.child("bgFillStyleLst")?.children.orEmpty()
    }

    /** A slide, a layout or a master. */
    private open inner class Sheet(val part: String) {
        val node: XmlNode = file.xml(part) ?: throw OfficeException(OfficeProblem.DAMAGED, "$part is missing")
        val relations = file.relationsOf(part)
        val tree: XmlNode? = node.path("cSld", "spTree")
        val background: XmlNode? = node.path("cSld", "bg")
        val placeholders: List<XmlNode> by lazy { ArrayList<XmlNode>().also { list -> tree?.let { collect(it, list) } } }
        fun related(type: String): String? = relations.values.firstOrNull { it.type == type }?.target

        private fun collect(from: XmlNode, into: MutableList<XmlNode>) {
            for (child in from.children) if (child.name == "grpSp") collect(child, into) else if (placeholderOf(child) != null) into += child
        }
    }

    private inner class Master(part: String) : Sheet(part) {
        val theme = Theme(related("theme")?.let(file::xml))
        val map: Map<String, String> = node.child("clrMap")?.attributes ?: emptyMap()
        val texts: XmlNode? = node.child("txStyles")
    }

    private fun placeholderOf(shape: XmlNode): XmlNode? = shape.children.firstOrNull { it.name.startsWith("nv") }?.path("nvPr", "ph")

    /** What applies all over a drawing: which colours the names mean, and where pictures are. */
    private class Context(val theme: Theme, val map: Map<String, String>, val relations: Map<String, OfficePackage.Relation>)

    /** Moves things from the coordinates inside a group to those of the slide. */
    private class Frame(val scaleX: Float = 1f, val scaleY: Float = 1f, val moveX: Float = 0f, val moveY: Float = 0f, val turned: Float = 0f, val box: RectPt? = null, val across: Boolean = false, val down: Boolean = false, val fill: SlideFill? = null, val outer: Frame? = null)

    private inner class SlideReading(private val part: String, private val number: Int) {
        private val slide = Sheet(part)
        private val layout: Sheet? = slide.related("slideLayout")?.let { layouts.getOrPut(it) { Sheet(it) } }
        private val master: Master? = (layout?.related("slideMaster"))?.let { masters.getOrPut(it) { Master(it) } }
        private val theme = master?.theme ?: Theme(null)

        private fun context(sheet: Sheet): Context {
            val override = sheet.node.path("clrMapOvr", "overrideClrMapping") ?: layout?.node?.path("clrMapOvr", "overrideClrMapping")
            return Context(theme, override?.attributes ?: master?.map ?: emptyMap(), sheet.relations)
        }

        fun read(): Slide {
            val shapes = ArrayList<SlideShape>()
            // What a slide inherits is drawn, but not the places it only offers for something to be put in.
            if (slide.node.flag("showMasterSp") != false) {
                if (layout?.node?.flag("showMasterSp") != false) master?.let { drawAll(it, context(it), shapes) }
                layout?.let { drawAll(it, context(it), shapes) }
            }
            slide.tree?.let { read(it.children, context(slide), Frame(), shapes, own = true) }
            val background = listOfNotNull(slide, layout, master).firstNotNullOfOrNull { sheet -> sheet.background?.let { backgroundOf(it, context(sheet)) } }
            return Slide(background, shapes)
        }

        private fun drawAll(sheet: Sheet, context: Context, into: MutableList<SlideShape>) {
            sheet.tree?.let { read(it.children, context, Frame(), into, own = false) }
        }

        private fun backgroundOf(node: XmlNode, context: Context): SlideFill? {
            node.child("bgPr")?.let { return fillOf(it, context) }
            val reference = node.child("bgRef") ?: return null
            val index = reference.int("idx") ?: return null
            val color = colorOf(reference, context)
            val style = (if (index > 1000) context.theme.backgrounds.getOrNull(index - 1001) else context.theme.fills.getOrNull(index - 1)) ?: return color?.let(SlideFill::Solid)
            // Pictures of a theme are listed with the theme and not with the slide.
            return fill(style, context, color) ?: color?.let(SlideFill::Solid)
        }

        private fun read(nodes: List<XmlNode>, context: Context, frame: Frame, into: MutableList<SlideShape>, own: Boolean, depth: Int = 0) {
            if (depth > MOST_DEPTH) return
            for (node in nodes) {
                val properties = node.children.firstOrNull { it.name.startsWith("nv") }?.child("cNvPr")
                if (properties?.flag("hidden") == true) continue
                when (node.name) {
                    "sp", "cxnSp", "pic" -> if (own || placeholderOf(node) == null) shape(node, context, frame)?.let(into::add)
                    "grpSp" -> read(node.children, context, groupOf(node, context, frame), into, own, depth + 1)
                    "graphicFrame" -> graphic(node, context, frame, into, depth)
                    // Something newer than the format, and beside it what older programs are to show. That is mostly a picture.
                    "AlternateContent" -> {
                        val old = node.child("Fallback")?.children.orEmpty()
                        read(old.ifEmpty { node.child("Choice")?.children.orEmpty() }, context, frame, into, own, depth + 1)
                    }
                }
            }
        }

        private fun groupOf(node: XmlNode, context: Context, outer: Frame): Frame {
            val properties = node.child("grpSpPr")
            val place = properties?.child("xfrm") ?: return outer
            val box = boxOf(place) ?: return outer
            val from = place.child("chOff")
            val size = place.child("chExt")
            val width = points(size?.int("cx") ?: 0).takeIf { it > 0f } ?: box.width
            val height = points(size?.int("cy") ?: 0).takeIf { it > 0f } ?: box.height
            val scaleX = if (width > 0f) box.width / width else 1f
            val scaleY = if (height > 0f) box.height / height else 1f
            return Frame(
                scaleX, scaleY, box.left - points(from?.int("x") ?: 0) * scaleX, box.top - points(from?.int("y") ?: 0) * scaleY,
                turnOf(place), box, place.flag("flipH") == true, place.flag("flipV") == true, fillOf(properties, context) ?: outer.fill, outer,
            )
        }

        private inner class Placed(val box: RectPt, val degrees: Float, val across: Boolean, val down: Boolean)

        /** Where something is on the slide, through all the groups it is in. */
        private fun placed(start: RectPt, degrees: Float, across: Boolean, down: Boolean, frame: Frame): Placed {
            var box = start
            var turned = degrees
            var flippedAcross = across
            var flippedDown = down
            var at: Frame? = frame
            while (at != null) {
                box = RectPt(box.left * at.scaleX + at.moveX, box.top * at.scaleY + at.moveY, box.right * at.scaleX + at.moveX, box.bottom * at.scaleY + at.moveY)
                val group = at.box
                if (group != null) {
                    val middleX = (group.left + group.right) / 2
                    val middleY = (group.top + group.bottom) / 2
                    var x = (box.left + box.right) / 2 - middleX
                    var y = (box.top + box.bottom) / 2 - middleY
                    if (at.across) { x = -x; flippedAcross = !flippedAcross; turned = -turned }
                    if (at.down) { y = -y; flippedDown = !flippedDown; turned = -turned }
                    val angle = at.turned / 180 * PI
                    val newX = (x * cos(angle) - y * sin(angle)).toFloat() + middleX
                    val newY = (x * sin(angle) + y * cos(angle)).toFloat() + middleY
                    turned += at.turned
                    box = RectPt(newX - box.width / 2, newY - box.height / 2, newX + box.width / 2, newY + box.height / 2)
                }
                at = at.outer
            }
            return Placed(box, turned, flippedAcross, flippedDown)
        }

        /** The same place on the layout and on the master, nearest first. */
        private fun inherited(placeholder: XmlNode?): List<XmlNode> {
            if (placeholder == null) return emptyList()
            val type = placeholder["type"] ?: "obj"
            val index = placeholder["idx"]
            val onLayout = layout?.placeholders.orEmpty().let { all ->
                all.firstOrNull { index != null && placeholderOf(it)?.get("idx") == index } ?: all.firstOrNull { kindOf(placeholderOf(it)?.get("type") ?: "obj") == kindOf(type) && (index == null || kindOf(type) != "body") }
            }
            val kind = kindOf(onLayout?.let { placeholderOf(it)?.get("type") } ?: type)
            val onMaster = master?.placeholders.orEmpty().firstOrNull { kindOf(placeholderOf(it)?.get("type") ?: "obj") == kind }
            return listOfNotNull(onLayout, onMaster)
        }

        private fun shape(node: XmlNode, context: Context, frame: Frame): SlideShape? {
            val placeholder = placeholderOf(node)
            val above = inherited(placeholder)
            val sources = listOf(node) + above
            val place = sources.firstNotNullOfOrNull { source -> source.path("spPr", "xfrm")?.takeIf { boxOf(it) != null } } ?: return null
            val at = placed(boxOf(place)!!, turnOf(place), place.flag("flipH") == true, place.flag("flipV") == true, frame)
            val properties = node.child("spPr")
            val style = node.child("style")

            val image = node.child("blipFill")?.let { pictureOf(it, context) }
            val fill = when {
                node.name == "pic" -> image?.let(SlideFill::Picture)
                properties?.child("grpFill") != null -> frame.fill
                else -> sources.firstNotNullOfOrNull { source -> source.child("spPr")?.let { own -> if (own.child("noFill") != null) NO_FILL else fillOf(own, context) } }.let { found ->
                    if (found === NO_FILL) null else found ?: style?.child("fillRef")?.let { reference -> reference.int("idx")?.takeIf { it > 0 }?.let { fill(context.theme.fills.getOrNull(it - 1), context, colorOf(reference, context)) } }
                }
            }
            if (node.name == "pic" && image == null) gaps = true
            val line = lineOf(sources.mapNotNull { it.path("spPr", "ln") }, style?.child("lnRef"), context)
            val geometry = sources.firstNotNullOfOrNull { source -> source.child("spPr")?.let { it.child("custGeom") ?: it.child("prstGeom") } }
            val connects = node.name == "cxnSp"
            val outline = when {
                geometry?.name == "custGeom" -> ownOutline(geometry, at.box.width, at.box.height)
                else -> SlideOutlines.of(geometry?.get("prst") ?: if (connects) "line" else "rect", at.box.width, at.box.height, handlesOf(geometry))
            }
            val text = node.child("txBody")?.let { textOf(it, sources, placeholder, style, context, isBox = node.path("nvSpPr", "cNvSpPr")?.flag("txBox") == true) }
                ?.within(SlideOutlines.marginsOf(geometry?.get("prst").orEmpty(), at.box.width, at.box.height, handlesOf(geometry)))
            if (fill == null && line == null && text == null) return null
            return SlideShape(at.box, at.degrees, at.across, at.down, outline, fill, line, text)
        }

        private fun graphic(node: XmlNode, context: Context, frame: Frame, into: MutableList<SlideShape>, depth: Int) {
            val data = node.path("graphic", "graphicData") ?: return
            val place = (listOf(node) + inherited(placeholderOf(node))).firstNotNullOfOrNull { source -> (source.child("xfrm") ?: source.path("spPr", "xfrm"))?.let(::boxOf) } ?: return
            val at = placed(place, 0f, across = false, down = false, frame = frame)
            data.child("tbl")?.let { into += SlideShape(at.box, at.degrees, table = tableOf(it, context)); return }

            val diagram = data.child("relIds")?.relation("dm")?.let(context.relations::get)
            if (diagram != null) {
                val drawing = file.xml(diagram.target)?.find("dataModelExt")?.get("relId")?.let(context.relations::get) ?: context.relations.values.firstOrNull { it.type == "diagramDrawing" }
                val tree = drawing?.let { file.xml(it.target) }?.child("spTree")
                if (tree != null) {
                    val inside = Context(context.theme, context.map, file.relationsOf(drawing.target))
                    read(tree.children, inside, Frame(moveX = place.left, moveY = place.top, outer = frame), into, own = true, depth = depth + 1)
                    return
                }
            }
            if (data.child("chart")?.relation("id")?.let(context.relations::get)?.let { chart(it.target, at, context, into) } == true) return
            // Something of another program, a table of Excel for one: the file has a picture of it.
            val shown = data.find("pic") ?: data.find("AlternateContent")
            if (shown != null) {
                val before = into.size
                read(listOf(shown).flatMap { if (it.name == "AlternateContent") it.child("Fallback")?.find("pic")?.let(::listOf).orEmpty() else listOf(it) }, context, frame, into, own = true, depth = depth + 1)
                if (into.size > before) return
            }
            gaps = true
            into += SlideShape(at.box, at.degrees, outline = SlideOutlines.of("rect", at.box.width, at.box.height), fill = SlideFill.Solid(ArgbColor.of(0xFF, 0xF2, 0xF2, 0xF2)), line = SlideLine(ArgbColor.of(0xFF, 0xBF, 0xBF, 0xBF), 1f, dashed = true))
        }

        /** Draws the chart kept in [part] where its frame is [at], or says that it cannot. */
        private fun chart(part: String, at: Placed, context: Context, into: MutableList<SlideShape>): Boolean {
            val node = file.xml(part) ?: return false
            val relations = file.relationsOf(part)
            // One that came from another presentation brings the colours it had there.
            val theme = relations.values.firstOrNull { it.type == "themeOverride" }?.let { file.xml(it.target) }
                ?.let { own -> Theme(XmlNode("theme", emptyMap()).apply { children += XmlNode("themeElements", emptyMap()).also { it.children += own.children } }) }
                ?.takeIf { it.colors.isNotEmpty() } ?: context.theme
            val inside = Context(theme, node.child("clrMapOvr")?.attributes?.takeIf { it.isNotEmpty() } ?: context.map, relations)
            val look = object : ChartLook {
                override fun named(color: String) = named(color, inside)
                override fun fill(node: XmlNode) = fillOf(node, inside)
                override fun line(node: XmlNode) = lineOf(listOf(node), null, inside)
                override fun letters(near: List<XmlNode>) = Look(near, emptyList(), null, false, inside, 1f).of(null)
                override fun words(rich: XmlNode, near: List<XmlNode>): SlideText? {
                    val lists = near.map { letters -> XmlNode("lstStyle", emptyMap()).apply { children += XmlNode("lvl1pPr", mapOf("algn" to "ctr")).also { it.children += letters } } }
                    return text(rich, listOfNotNull(rich.child("bodyPr")), lists, emptyList(), null, false, inside, null)
                }
            }
            val drawn = SlideChart.draw(node, at.box.width, at.box.height, look, numbers) ?: return false
            val angle = at.degrees / 180 * PI
            for (shape in drawn) {
                // From the middle of the frame, which may be in a group that is turned.
                val x = (shape.box.left + shape.box.right - at.box.width) / 2
                val y = (shape.box.top + shape.box.bottom - at.box.height) / 2
                val middleX = (at.box.left + at.box.right) / 2 + (x * cos(angle) - y * sin(angle)).toFloat()
                val middleY = (at.box.top + at.box.bottom) / 2 + (x * sin(angle) + y * cos(angle)).toFloat()
                val box = RectPt(middleX - shape.box.width / 2, middleY - shape.box.height / 2, middleX + shape.box.width / 2, middleY + shape.box.height / 2)
                into += SlideShape(box, shape.degrees + at.degrees, outline = shape.outline, fill = shape.fill, line = shape.line, text = shape.text)
            }
            return true
        }

        // ---------------------------------------------------------------- text

        private fun textOf(body: XmlNode, sources: List<XmlNode>, placeholder: XmlNode?, style: XmlNode?, context: Context, isBox: Boolean): SlideText? {
            val boxes = listOfNotNull(body.child("bodyPr")) + sources.drop(1).mapNotNull { it.path("txBody", "bodyPr") }
            val type = placeholder?.let { kindOf(it["type"] ?: "obj") }
            val lists = listOfNotNull(body.child("lstStyle")) + sources.drop(1).mapNotNull { it.path("txBody", "lstStyle") }
            val general = when (type) {
                "title" -> listOfNotNull(master?.texts?.child("titleStyle"))
                "body" -> listOfNotNull(master?.texts?.child("bodyStyle"))
                null -> listOfNotNull(book.child("defaultTextStyle"), master?.texts?.child("otherStyle"))
                else -> listOfNotNull(master?.texts?.child("otherStyle"))
            }
            val reference = style?.child("fontRef")
            return text(body, boxes, lists, general, reference?.let { colorOf(it, context) }, reference?.get("idx") == "major" || type == "title", context, if (isBox || placeholder != null) VerticalAlign.TOP else null)
        }

        /** [lists] say how each level looks, nearest first; [color] comes after them and before [general]. */
        private fun text(body: XmlNode, boxes: List<XmlNode>, lists: List<XmlNode>, general: List<XmlNode>, color: ArgbColor?, major: Boolean, context: Context, usual: VerticalAlign?): SlideText? {
            fun box(name: String): String? = boxes.firstNotNullOfOrNull { it[name] }
            fun inset(name: String, otherwise: Float) = box(name)?.toIntOrNull()?.let(::points) ?: otherwise
            val fitted = boxes.firstNotNullOfOrNull { node -> node.children.firstOrNull { it.name.endsWith("utofit") || it.name.endsWith("AutoFit") || it.name == "noAutofit" } }
            val scale = fitted?.int("fontScale")?.let { it / 100_000f } ?: 1f
            val tighter = fitted?.int("lnSpcReduction")?.let { it / 100_000f } ?: 0f

            val paragraphs = ArrayList<RichParagraph>()
            for (node in body.all("p")) {
                val own = node.child("pPr")
                val level = (own?.int("lvl") ?: 0).coerceIn(0, 8)
                val nearest = listOfNotNull(own) + lists.mapNotNull { it.child("lvl${level + 1}pPr") }
                val levels = nearest + general.mapNotNull { it.child("lvl${level + 1}pPr") }
                val characters = nearest.mapNotNull { it.child("defRPr") }
                val distant = general.mapNotNull { it.child("lvl${level + 1}pPr")?.child("defRPr") }
                val look = Look(characters, distant, color, major, context, scale)
                paragraphs += paragraphsOf(node, levels, level, look, tighter)
            }
            if (paragraphs.all { it.text.isBlank() }) return null
            // Space above the first line would only push it down in its box.
            paragraphs[0] = paragraphs[0].let { it.copy(style = it.style.copy(spaceBeforePoints = 0f)) }
            val last = paragraphs.lastIndex
            paragraphs[last] = paragraphs[last].let { it.copy(style = it.style.copy(spaceAfterPoints = 0f)) }
            return SlideText(
                paragraphs, inset("lIns", 7.2f), inset("tIns", 3.6f), inset("rIns", 7.2f), inset("bIns", 3.6f),
                when (box("anchor")) { "ctr" -> VerticalAlign.MIDDLE; "b" -> VerticalAlign.BOTTOM; "t" -> VerticalAlign.TOP; else -> usual ?: VerticalAlign.TOP },
                wraps = box("wrap") != "none",
                inMiddle = box("anchorCtr") in setOf("1", "true"),
                turned = when (box("vert")) { "vert", "eaVert" -> 90f; "vert270" -> 270f; else -> 0f },
                smallest = if (fitted?.name == "normAutofit") 0.5f else 0.8f,
            )
        }

        /** How letters look when nothing nearer says otherwise. */
        private inner class Look(private val near: List<XmlNode>, private val far: List<XmlNode>, private val color: ArgbColor?, private val major: Boolean, private val context: Context, private val scale: Float) {
            fun of(run: XmlNode?): CharacterStyle {
                val close = listOfNotNull(run) + near
                val all = close + far
                fun first(name: String) = all.firstNotNullOfOrNull { it[name] }
                val name = fontOf(all.firstNotNullOfOrNull { it.child("latin")?.get("typeface") })
                val size = (first("sz")?.toFloatOrNull() ?: 1800f) / 100f * scale * OfficeFonts.fitOf(name)
                val link = run?.child("hlinkClick")
                val shown = close.firstNotNullOfOrNull { textColor(it) } ?: (if (link != null) named("hlink", context) else null) ?: color ?: far.firstNotNullOfOrNull { textColor(it) } ?: named("tx1", context)
                return CharacterStyle(
                    bold = yes(first("b")), italic = yes(first("i")),
                    underline = (first("u")?.let { it != "none" } == true || link != null).takeIf { it },
                    strikethrough = (first("strike")?.let { it != "noStrike" } == true).takeIf { it },
                    fontFamily = OfficeFonts.familyOf(name), sizePoints = size,
                    color = shown, highlight = run?.child("highlight")?.let { colorOf(it, context) },
                    baseline = first("baseline")?.toIntOrNull()?.let { if (it > 0) BaselineShift.SUPERSCRIPT else if (it < 0) BaselineShift.SUBSCRIPT else null },
                )
            }

            fun shouts(run: XmlNode?) = (listOfNotNull(run) + near + far).firstNotNullOfOrNull { it["cap"] } == "all"

            private fun yes(value: String?): Boolean? = (value == "1" || value == "true").takeIf { it }

            private fun textColor(node: XmlNode): ArgbColor? =
                node.child("solidFill")?.let { colorOf(it, context) } ?: node.child("gradFill")?.find("gs")?.let { colorOf(it, context) }

            private fun fontOf(typeface: String?): String = when (typeface) {
                null -> if (major) context.theme.major else context.theme.minor
                "+mj-lt" -> context.theme.major
                "+mn-lt" -> context.theme.minor
                else -> typeface
            }.orEmpty()
        }

        private fun paragraphsOf(node: XmlNode, levels: List<XmlNode>, level: Int, look: Look, tighter: Float): List<RichParagraph> {
            fun first(name: String) = levels.firstNotNullOfOrNull { it[name] }
            // One part for each line that was begun by hand.
            val parts = arrayListOf(StringBuilder() to ArrayList<StyleRun>())
            fun say(text: String, run: XmlNode?) {
                val shown = (if (look.shouts(run)) text.uppercase() else text).replace('\u000B', ' ').replace('\n', ' ')
                if (shown.isEmpty()) return
                val (words, runs) = parts.last()
                val from = words.length
                words.append(shown)
                runs += StyleRun(from, words.length, look.of(run))
            }
            for (child in node.children) when (child.name) {
                "r" -> say(child.child("t")?.text.orEmpty(), child.child("rPr"))
                "fld" -> say(if (child["type"] == "slidenum") number.toString() else child.child("t")?.text.orEmpty(), child.child("rPr"))
                "br" -> parts += StringBuilder() to ArrayList()
                // Mathematics, as the letters in it.
                "m", "oMathPara", "oMath" -> say(lettersOf(child), null)
            }
            val base = look.of(node.child("endParaRPr") ?: node.child("r")?.child("rPr"))
            val largest = parts.flatMap { it.second }.maxOfOrNull { it.style.sizePoints ?: 0f } ?: base.sizePoints ?: 18f

            fun space(name: String): Float = levels.firstNotNullOfOrNull { it.child(name) }?.let { space ->
                space.child("spcPts")?.int("val")?.let { it / 100f } ?: space.child("spcPct")?.let { percent(it["val"]) * largest * 1.2f }
            } ?: 0f
            val spacing = levels.firstNotNullOfOrNull { it.child("lnSpc") }
            val height = spacing?.child("spcPts")?.int("val")?.let { it / 100f / (largest * NATURAL_LINE) } ?: (((spacing?.child("spcPct")?.let { percent(it["val"]) } ?: 1f) - tighter) * LINE)

            val bullet = levels.firstNotNullOfOrNull { source -> source.children.firstOrNull { it.name == "buNone" || it.name == "buChar" || it.name == "buAutoNum" || it.name == "buBlip" } }
            val kind = when {
                bullet == null || bullet.name == "buNone" || parts.all { it.first.isBlank() } -> ListKind.NONE
                bullet.name == "buAutoNum" -> ListKind.NUMBERED
                else -> ListKind.BULLET
            }
            val left = points(first("marL")?.toIntOrNull() ?: 0)
            val hanging = points(first("indent")?.toIntOrNull() ?: 0)
            val align = when (first("algn")) { "ctr" -> TextAlign.CENTER; "r" -> TextAlign.END; "just", "dist" -> TextAlign.JUSTIFY; else -> null }
            return parts.mapIndexed { index, (words, runs) ->
                val listed = kind != ListKind.NONE && index == 0
                val style = ParagraphStyle(
                    align = align,
                    listKind = if (listed) kind else ListKind.NONE,
                    listLevel = if (listed) level else 0,
                    listMarker = if (listed) markerOf(bullet!!) else ListMarkerStyle.AUTO,
                    listRestartAt = if (listed) bullet!!.int("startAt") else null,
                    spaceBeforePoints = if (index == 0) space("spcBef") else 0f,
                    spaceAfterPoints = if (index == parts.lastIndex) space("spcAft") else 0f,
                    // A list adds its own indent for its level; the file says where the text really starts.
                    indentPoints = if (listed) left - (level + 1) * ParagraphStyle.INDENT_STEP_POINTS else left,
                    firstLineIndentPoints = if (index == 0 && !listed) hanging.coerceAtLeast(-left) else 0f,
                    lineHeightMultiple = height,
                    character = if (runs.isEmpty()) base else runs.first().style.copy(underline = null, strikethrough = null, baseline = null, highlight = null),
                )
                RichParagraph(words.toString(), RichParagraph.normaliseRuns(runs, words.length), style)
            }
        }

        private fun lettersOf(node: XmlNode): String = if (node.name == "t") node.text else node.children.joinToString("") { lettersOf(it) }

        private fun markerOf(bullet: XmlNode): ListMarkerStyle = when (bullet.name) {
            "buAutoNum" -> bullet["type"].orEmpty().let {
                when {
                    it.startsWith("alphaLc") -> ListMarkerStyle.LOWER_ALPHA
                    it.startsWith("alphaUc") -> ListMarkerStyle.UPPER_ALPHA
                    it.startsWith("romanLc") -> ListMarkerStyle.LOWER_ROMAN
                    it.startsWith("romanUc") -> ListMarkerStyle.UPPER_ROMAN
                    else -> ListMarkerStyle.DECIMAL
                }
            }
            "buChar" -> when (bullet["char"]?.firstOrNull()) {
                '-', '–', '—', '‒' -> ListMarkerStyle.DASH
                'o', '○', '◦' -> ListMarkerStyle.CIRCLE
                '▪', '■', '§', '□' -> ListMarkerStyle.SQUARE
                else -> ListMarkerStyle.DISC
            }
            else -> ListMarkerStyle.DISC
        }

        // ---------------------------------------------------------------- tables

        private fun tableOf(node: XmlNode, context: Context): SlideTable {
            val properties = node.child("tblPr")
            val name = properties?.child("tableStyleId")?.text?.trim().orEmpty()
            val style = tableStyles[name] ?: if (name.isEmpty() || name in PLAIN_STYLES) null else USUAL_STYLE
            val columns = node.child("tblGrid")?.all("gridCol").orEmpty().map { points(it.int("w") ?: 0) }
            val rows = node.all("tr")
            fun on(what: String) = properties?.flag(what) == true
            val cells = ArrayList<SlideTableCell>()
            for ((r, row) in rows.withIndex()) for ((c, cell) in row.all("tc").withIndex()) {
                if (cell.flag("hMerge") == true || cell.flag("vMerge") == true || c >= columns.size) continue
                // The parts of the table's style that this cell is in, the most particular first.
                val parts = listOfNotNull(
                    "firstRow".takeIf { on("firstRow") && r == 0 }, "lastRow".takeIf { on("lastRow") && r == rows.lastIndex },
                    "firstCol".takeIf { on("firstCol") && c == 0 }, "lastCol".takeIf { on("lastCol") && c == columns.lastIndex },
                    (if ((r - (if (on("firstRow")) 1 else 0)) % 2 == 0) "band1H" else "band2H").takeIf { on("bandRow") && !(on("firstRow") && r == 0) },
                    (if (c % 2 == 0) "band1V" else "band2V").takeIf { on("bandCol") },
                    "wholeTbl",
                ).mapNotNull { style?.child(it) }
                val own = cell.child("tcPr")
                val fill = if (own?.child("noFill") != null) null else own?.let { fillOf(it, context) } ?: parts.firstNotNullOfOrNull { part -> part.path("tcStyle", "fill")?.let { fillOf(it, context) } }
                val rowSpan = (cell.int("rowSpan") ?: 1).coerceIn(1, rows.size - r)
                val columnSpan = (cell.int("gridSpan") ?: 1).coerceIn(1, columns.size - c)
                fun line(side: String, outer: String, inner: String, atEdge: Boolean): SlideLine? {
                    own?.child(side)?.let { return lineOf(listOf(it), null, context) }
                    return parts.firstNotNullOfOrNull { part -> part.path("tcStyle", "tcBdr", if (atEdge) outer else inner, "ln") }?.let { lineOf(listOf(it), null, context) }
                }
                val boxes = listOf(XmlNode("bodyPr", buildMap { for ((from, to) in MARGINS) own?.get(from)?.let { put(to, it) }; own?.get("anchor")?.let { put("anchor", it) } }))
                val letters = parts.mapNotNull { it.child("tcTxStyle") }
                val color = letters.firstNotNullOfOrNull { colorOf(it, context) }
                val bold = letters.firstNotNullOfOrNull { it["b"] } == "on"
                val body = cell.child("txBody")
                val text = body?.let { text(it, boxes, listOfNotNull(it.child("lstStyle")), listOfNotNull(book.child("defaultTextStyle"), master?.texts?.child("otherStyle")), color, false, context, null) }
                    ?.let { if (!bold) it else SlideText(it.paragraphs.map { p -> p.copy(runs = p.runs.map { run -> run.copy(style = run.style.copy(bold = run.style.bold ?: true)) }) }, it.left, it.top, it.right, it.bottom, it.align) }
                cells += SlideTableCell(
                    r, c, rowSpan, columnSpan, text, fill,
                    listOf(line("lnL", "left", "insideV", c == 0), line("lnT", "top", "insideH", r == 0), line("lnR", "right", "insideV", c + columnSpan == columns.size), line("lnB", "bottom", "insideH", r + rowSpan == rows.size)),
                )
            }
            return SlideTable(columns, rows.map { points(it.int("h") ?: 0) }, cells)
        }
    }

    // -------------------------------------------------------------------- colours, fills and lines

    private fun named(name: String, context: Context): ArgbColor? = context.theme.colors[context.map[name] ?: when (name) { "tx1" -> "dk1"; "tx2" -> "dk2"; "bg1" -> "lt1"; "bg2" -> "lt2"; else -> name }]

    /** The colour written in [node], with all that is to be done to it. [own] is what the theme's styles leave open. */
    private fun colorOf(node: XmlNode, context: Context, own: ArgbColor? = null): ArgbColor? {
        for (child in node.children) {
            var color = when (child.name) {
                "srgbClr" -> OfficeColors.hex(child["val"])
                "sysClr" -> OfficeColors.hex(child["lastClr"]) ?: if (child["val"] == "window") ArgbColor.WHITE else ArgbColor.BLACK
                "schemeClr" -> if (child["val"] == "phClr") own else named(child["val"].orEmpty(), context)
                "prstClr" -> NAMED[child["val"]]?.let { ArgbColor(it or (0xFF shl 24)) }
                "scrgbClr" -> ArgbColor.of(0xFF, light(child["r"]), light(child["g"]), light(child["b"]))
                else -> continue
            } ?: return null
            for (change in child.children) {
                val by = percent(change["val"])
                color = when (change.name) {
                    "lumMod" -> OfficeColors.withLightness(color) { it * by }
                    "lumOff" -> OfficeColors.withLightness(color) { it + by }
                    "satMod" -> OfficeColors.withSaturation(color) { it * by }
                    "shade" -> OfficeColors.withLight(color) { it * by }
                    "tint" -> OfficeColors.withLight(color) { it * by + 1 - by }
                    "alpha" -> color.withAlpha((255 * by).roundToInt())
                    else -> color
                }
            }
            return color
        }
        return null
    }

    private fun light(share: String?): Int = OfficeColors.ofLight(percent(share).toDouble())

    /** The fill among the children of [node], or null when it says nothing about one. */
    private fun fillOf(node: XmlNode, context: Context, own: ArgbColor? = null): SlideFill? = node.children.firstNotNullOfOrNull { fill(it, context, own) }

    private fun fill(node: XmlNode?, context: Context, own: ArgbColor? = null): SlideFill? = when (node?.name) {
        "solidFill" -> colorOf(node, context, own)?.let(SlideFill::Solid)
        "gradFill" -> {
            val stops = node.child("gsLst")?.all("gs").orEmpty().mapNotNull { stop -> colorOf(stop, context, own)?.let { percent(stop["pos"]) to it } }.sortedBy { it.first }
            when (stops.size) {
                0 -> null
                1 -> SlideFill.Solid(stops[0].second)
                else -> SlideFill.Gradient(stops, if (node.child("path") != null) null else (node.child("lin")?.int("ang") ?: 0) / 60_000f)
            }
        }
        // A pattern of two colours, seen from a little further off.
        "pattFill" -> (node.child("bgClr") ?: node.child("fgClr"))?.let { colorOf(it, context, own) }?.let(SlideFill::Solid)
        "blipFill" -> pictureOf(node, context)?.let(SlideFill::Picture)
        else -> null
    }

    private fun pictureOf(node: XmlNode, context: Context): SlidePicture? {
        val part = node.child("blip")?.relation("embed")?.let(context.relations::get)?.target?.takeIf { it in file } ?: return null
        val cut = node.child("srcRect")
        val room = node.path("stretch", "fillRect")
        // What is cut off, and what of the shape is left free, are one and the same thing in the other direction.
        fun sides(before: String, after: String): Pair<Float, Float> {
            val from = percent(cut?.get(before))
            val shown = 1f - from - percent(cut?.get(after))
            val start = percent(room?.get(before))
            val all = shown / (1f - start - percent(room?.get(after))).coerceAtLeast(0.01f)
            return (from - start * all).let { it to 1f - it - all }
        }
        val (left, right) = sides("l", "r")
        val (top, bottom) = sides("t", "b")
        val opacity = node.path("blip", "alphaModFix")?.let { fix -> percent(fix["amt"] ?: "100000") } ?: 1f
        val tiles = node.child("tile")?.let { tile -> percent(tile["sx"] ?: "100000") to percent(tile["sy"] ?: "100000") }
        return SlidePicture(part, left, top, right, bottom, opacity.coerceIn(0f, 1f), tiles)
    }

    /** From what is said nearest first, and then from the theme by [reference]. */
    private fun lineOf(said: List<XmlNode>, reference: XmlNode?, context: Context): SlideLine? {
        if (said.firstOrNull { it.children.any { child -> child.name.endsWith("Fill") } }?.child("noFill") != null) return null
        val color = reference?.let { colorOf(it, context) }
        val style = reference?.int("idx")?.takeIf { it > 0 }?.let { context.theme.lines.getOrNull(it - 1) }
        val fill = said.firstNotNullOfOrNull { fillOf(it, context) } ?: style?.let { fillOf(it, context, color) } ?: return null
        val shown = when (fill) {
            is SlideFill.Solid -> fill.color
            is SlideFill.Gradient -> fill.stops.first().second
            is SlideFill.Picture -> return null
        }
        val all = said + listOfNotNull(style)
        val width = all.firstNotNullOfOrNull { it.int("w") } ?: 9_525
        fun arrow(name: String) = all.firstNotNullOfOrNull { it.child(name) }?.get("type").let { it != null && it != "none" }
        return SlideLine(shown, points(width).coerceAtLeast(0.25f), all.firstNotNullOfOrNull { it.child("prstDash") ?: it.child("custDash") }.let { it != null && it["val"] != "solid" }, arrow("headEnd"), arrow("tailEnd"))
    }

    // -------------------------------------------------------------------- places and outlines

    private fun boxOf(place: XmlNode): RectPt? {
        val at = place.child("off") ?: return null
        val size = place.child("ext") ?: return null
        val x = points(at.int("x") ?: 0)
        val y = points(at.int("y") ?: 0)
        return RectPt(x, y, x + points(size.int("cx") ?: 0).coerceAtLeast(0f), y + points(size.int("cy") ?: 0).coerceAtLeast(0f))
    }

    private fun turnOf(place: XmlNode): Float = (place.int("rot") ?: 0) / 60_000f

    private fun handlesOf(geometry: XmlNode?): Map<String, Float> = geometry?.child("avLst")?.all("gd").orEmpty().mapNotNull { guide ->
        val value = guide["fmla"]?.removePrefix("val ")?.toFloatOrNull() ?: return@mapNotNull null
        guide["name"].orEmpty() to value
    }.toMap()

    /** A shape drawn by hand. Its points are numbers, or names for sums that are worked out here. */
    private fun ownOutline(geometry: XmlNode, w: Float, h: Float): List<SlideOutline> {
        val guides = Guides(w * EMU, h * EMU, geometry)
        return geometry.child("pathLst")?.all("path").orEmpty().map { path ->
            val across = path.int("w")?.takeIf { it > 0 }?.let { w / it } ?: (1f / EMU)
            val down = path.int("h")?.takeIf { it > 0 }?.let { h / it } ?: (1f / EMU)
            val steps = ArrayList<Step>()
            var x = 0f
            var y = 0f
            for (command in path.children) {
                val points = command.all("pt").map { guides.of(it["x"]) * across to guides.of(it["y"]) * down }
                when (command.name) {
                    "moveTo" -> points.firstOrNull()?.let { steps += Step.Move(it.first, it.second) }
                    "lnTo" -> points.firstOrNull()?.let { steps += Step.Line(it.first, it.second) }
                    "cubicBezTo" -> if (points.size == 3) steps += Step.Curve(points[0].first, points[0].second, points[1].first, points[1].second, points[2].first, points[2].second)
                    "quadBezTo" -> if (points.size == 2) {
                        val (c, end) = points
                        steps += Step.Curve(x + (c.first - x) * 2 / 3, y + (c.second - y) * 2 / 3, end.first + (c.first - end.first) * 2 / 3, end.second + (c.second - end.second) * 2 / 3, end.first, end.second)
                    }
                    "arcTo" -> {
                        val rx = guides.of(command["wR"]) * across
                        val ry = guides.of(command["hR"]) * down
                        val start = guides.of(command["stAng"]) / 60_000.0 / 180 * PI
                        val sweep = guides.of(command["swAng"]) / 60_000.0 / 180 * PI
                        val cx = (x - rx * cos(start)).toFloat()
                        val cy = (y - ry * sin(start)).toFloat()
                        steps += SlideOutlines.turn(cx - rx, cy - ry, cx + rx, cy + ry, start, sweep).drop(1)
                    }
                    "close" -> steps += Step.Close
                }
                when (val last = steps.lastOrNull()) {
                    is Step.Move -> { x = last.x; y = last.y }
                    is Step.Line -> { x = last.x; y = last.y }
                    is Step.Curve -> { x = last.x; y = last.y }
                    else -> Unit
                }
            }
            SlideOutline(steps, filled = path["fill"] != "none", drawn = path.flag("stroke") != false)
        }
    }

    /** The small sums a shape can be described with: `+- w 0 1` is one less than its width. */
    private class Guides(w: Float, h: Float, geometry: XmlNode) {
        private val known = HashMap<String, Float>().apply {
            put("w", w); put("h", h); put("l", 0f); put("t", 0f); put("r", w); put("b", h); put("hc", w / 2); put("vc", h / 2)
            put("ss", minOf(w, h)); put("ls", maxOf(w, h)); put("cd2", 10_800_000f); put("cd4", 5_400_000f); put("cd8", 2_700_000f); put("3cd4", 16_200_000f)
            for (part in listOf(2, 3, 4, 5, 6, 8, 10, 12, 32)) { put("wd$part", w / part); put("hd$part", h / part); put("ssd$part", minOf(w, h) / part) }
        }

        init {
            for (list in listOf("avLst", "gdLst")) for (guide in geometry.child(list)?.all("gd").orEmpty()) known[guide["name"].orEmpty()] = worked(guide["fmla"].orEmpty().trim().split(' '))
        }

        fun of(text: String?): Float = text?.let { it.toFloatOrNull() ?: known[it] } ?: 0f

        private fun worked(sum: List<String>): Float {
            val a = of(sum.getOrNull(1))
            val b = of(sum.getOrNull(2))
            val c = of(sum.getOrNull(3))
            fun angle(value: Float) = value / 60_000.0 / 180 * PI
            return when (sum[0]) {
                "val" -> a
                "*/" -> if (c == 0f) 0f else a * b / c
                "+-" -> a + b - c
                "+/" -> if (c == 0f) 0f else (a + b) / c
                "?:" -> if (a > 0) b else c
                "abs" -> kotlin.math.abs(a)
                "min" -> minOf(a, b)
                "max" -> maxOf(a, b)
                "pin" -> maxOf(a, minOf(b, c))
                "sqrt" -> kotlin.math.sqrt(a.coerceAtLeast(0f))
                "mod" -> kotlin.math.sqrt(a * a + b * b + c * c)
                "sin" -> (a * sin(angle(b))).toFloat()
                "cos" -> (a * cos(angle(b))).toFloat()
                "tan" -> (a * kotlin.math.tan(angle(b))).toFloat()
                "at2" -> (kotlin.math.atan2(b, a) / PI * 180 * 60_000).toFloat()
                else -> 0f
            }
        }
    }

    companion object {
        /** As many as one import makes pages of. */
        const val MOST_SLIDES: Int = 1_000
        private const val MOST_DEPTH = 40

        /** The file measures in units of which a point has this many. */
        private const val EMU = 12_700f

        /** How far apart lines are, in the letters of most presentations, for letters of one point. */
        private const val NATURAL_LINE = 1.2f

        /** Those letters are made a little smaller here, and stay as far apart. */
        private const val LINE = 1.08f

        private val NO_FILL = SlideFill.Solid(ArgbColor(0))

        private val MARGINS = listOf("marL" to "lIns", "marT" to "tIns", "marR" to "rIns", "marB" to "bIns")

        /** [numbers] is how those at a chart are written, where the file leaves it open. */
        fun read(bytes: ByteArray, deflate: Deflate, numbers: NumberLook = NumberLook.INTERNATIONAL): SlideDeck = OfficePackage.guarded { PptxReader(OfficePackage.open(bytes, deflate), numbers).read() }

        private fun points(units: Int): Float = units / EMU

        /** `50000` and `50%` are both a half. */
        private fun percent(text: String?): Float = if (text == null) 0f else if (text.endsWith("%")) (text.dropLast(1).toFloatOrNull() ?: 0f) / 100f else (text.toFloatOrNull() ?: 0f) / 100_000f

        private fun kindOf(type: String): String = when (type) {
            "title", "ctrTitle" -> "title"
            "body", "subTitle", "obj", "half", "chart", "tbl", "clipArt", "dgm", "media", "pic" -> "body"
            else -> type
        }

        private val NAMED = mapOf(
            "black" to 0x000000, "white" to 0xFFFFFF, "red" to 0xFF0000, "green" to 0x008000, "lime" to 0x00FF00, "blue" to 0x0000FF, "yellow" to 0xFFFF00,
            "orange" to 0xFFA500, "purple" to 0x800080, "gray" to 0x808080, "grey" to 0x808080, "ltGray" to 0xD3D3D3, "dkGray" to 0xA9A9A9, "cyan" to 0x00FFFF,
            "magenta" to 0xFF00FF, "brown" to 0xA52A2A, "pink" to 0xFFC0CB, "navy" to 0x000080, "teal" to 0x008080, "maroon" to 0x800000, "silver" to 0xC0C0C0,
        )

        /** "No Style": with no lines, and with a grid, which its cells then say themselves. */
        private val PLAIN_STYLES = setOf("{2D5ABB26-0587-4C30-8999-92F81FD0307C}")

        /** What PowerPoint gives a table unless told otherwise, "Medium Style 2 - Accent 1". Files refer to it without saying what it looks like. */
        private val USUAL_STYLE: XmlNode by lazy {
            fun edge(side: String) = "<$side><ln w=\"12700\"><solidFill><schemeClr val=\"lt1\"/></solidFill></ln></$side>"
            val edges = listOf("left", "right", "top", "bottom", "insideH", "insideV").joinToString("") { edge(it) }
            fun accent(tint: Int?) = "<fill><solidFill><schemeClr val=\"accent1\">" + (tint?.let { "<tint val=\"$it\"/>" } ?: "") + "</schemeClr></solidFill></fill>"
            val strong = "<tcTxStyle b=\"on\"><schemeClr val=\"lt1\"/></tcTxStyle><tcStyle>${accent(null)}</tcStyle>"
            XmlNode.parse(
                "<s><wholeTbl><tcTxStyle><schemeClr val=\"dk1\"/></tcTxStyle><tcStyle><tcBdr>$edges</tcBdr>${accent(20_000)}</tcStyle></wholeTbl>" +
                    "<band1H><tcStyle>${accent(40_000)}</tcStyle></band1H><firstRow>$strong</firstRow><lastRow>$strong</lastRow><firstCol>$strong</firstCol><lastCol>$strong</lastCol></s>",
            )
        }
    }
}
