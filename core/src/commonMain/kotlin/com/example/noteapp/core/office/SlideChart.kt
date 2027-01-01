package com.example.noteapp.core.office

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.office.SlideOutline.Step
import com.example.noteapp.core.text.CharacterStyle
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.StyleRun
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.VerticalAlign
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What a chart takes from the slide it is on: its theme, and how its letters are set. */
internal interface ChartLook {
    fun named(color: String): ArgbColor?

    /** The fill among the children of [node]. */
    fun fill(node: XmlNode): SlideFill?

    /** The line that an `<a:ln>` describes, or null when it says no colour. */
    fun line(node: XmlNode): SlideLine?

    /** How letters look, by these `<a:defRPr>`, nearest first. */
    fun letters(near: List<XmlNode>): CharacterStyle

    /** Text with its own formats; [near] is for what it leaves open. */
    fun words(rich: XmlNode, near: List<XmlNode>): SlideText?
}

/**
 * Draws a chart as shapes and words.
 *
 * A chart in a file is numbers with a kind, and every program draws it anew. So this cannot be the same to the point
 * as what PowerPoint shows, but bars, lines and slices are by the same numbers and on the same scale, in the same
 * colours and under the same names. What has depth in PowerPoint is flat here.
 *
 * Everything is measured from the corner of the chart's frame.
 */
internal class SlideChart private constructor(private val space: XmlNode, private val width: Float, private val height: Float, private val look: ChartLook, private val written: NumberLook) {
    private val chart = space.child("chart") ?: throw CannotDraw()
    private val plotArea = chart.child("plotArea") ?: throw CannotDraw()
    private val numbers = CellNumbers(written, from1904 = space.child("date1904").isOn())
    private val shapes = ArrayList<SlideShape>()

    /** How the letters of the whole chart look, and how large they are. */
    private val general = listOfNotNull(lettersIn(space.child("txPr")), XmlNode("defRPr", mapOf("sz" to "1000")))
    private val generalSize = general.firstNotNullOf { it.int("sz") }
    private val style = (space.child("style") ?: space.path("AlternateContent", "Fallback", "style"))?.int("val") ?: 2

    private class CannotDraw : RuntimeException()

    // ------------------------------------------------------------------------ what is in the file

    /** Numbers by their place, and the pattern they are written in. */
    private class Numbers(val at: Map<Int, Double>, val pattern: String)

    private class Key(val name: String, val fill: SlideFill?, val line: SlideLine?, val marker: Marker?)
    private class Marker(val symbol: String, val size: Float, val fill: SlideFill?, val line: SlideLine?)

    private inner class Series(val node: XmlNode, group: XmlNode, position: Int) {
        val index = node.child("idx")?.int("val") ?: position
        val values = numbersOf(node.child("val") ?: node.child("yVal"))
        val across = numbersOf(node.child("xVal"))
        val sizes = numbersOf(node.child("bubbleSize"))
        private val categories = node.child("cat") ?: node.child("xVal")
        val dates: Map<Int, Double>? = categories?.let(::numbersOf)?.at
        val names: Map<Int, String> = namesOf(categories)
        val name: String = node.child("tx")?.let { tx -> namesOf(tx)[0] ?: tx.child("v")?.text } ?: if (written == NumberLook.CZECH) "Řada ${index + 1}" else "Series ${index + 1}"
        val look = node.child("spPr")
        val points: Map<Int, XmlNode> = node.all("dPt").mapNotNull { point -> point.child("idx")?.int("val")?.let { it to point } }.toMap()
        val labels: XmlNode? = node.child("dLbls") ?: group.child("dLbls")
        val smooth = node.child("smooth").isOn()
        val last: Int = maxOf(values?.at?.keys?.maxOrNull() ?: -1, names.keys.maxOrNull() ?: -1)
    }

    private inner class Group(val node: XmlNode) {
        val kind = node.name.removeSuffix("Chart").removeSuffix("3D")
        val series = node.all("ser").mapIndexed { position, ser -> Series(ser, node, position) }.sortedBy { it.node.child("order")?.int("val") ?: 0 }
        val grouping = node.child("grouping")?.get("val") ?: if (kind == "bar") "clustered" else "standard"
        val shares = grouping == "percentStacked"
        val stacked = shares || grouping == "stacked"
        val lies = kind == "bar" && node.child("barDir")?.get("val") == "bar"
        val varied = node.child("varyColors").let { if (it == null) kind in ROUND_KINDS else it.isOn() } && (series.size == 1 || kind in ROUND_KINDS)
        private val ids = node.all("axId").mapNotNull { it["val"] }
        private val axes = ids.mapNotNull { id -> allAxes.firstOrNull { it.id == id } }

        /** The one its points are spread along, and the one that says how much they are. */
        val along: Axis by lazy {
            axes.firstOrNull { !it.isValue } ?: axes.firstOrNull { it.node.child("axPos")?.get("val") in setOf("b", "t") } ?: axes.firstOrNull() ?: Axis(XmlNode("catAx", emptyMap()))
        }
        val amount: Axis by lazy { axes.firstOrNull { it !== along } ?: Axis(XmlNode("valAx", emptyMap())) }

        /** From where to where each number reaches: on what is under it, when they are stacked. */
        val reaches: List<Map<Int, Pair<Double, Double>>> by lazy {
            val up = HashMap<Int, Double>()
            val down = HashMap<Int, Double>()
            val whole = HashMap<Int, Double>()
            if (shares) for (one in series) for ((i, v) in one.values?.at.orEmpty()) whole[i] = (whole[i] ?: 0.0) + abs(v)
            series.map { one ->
                one.values?.at.orEmpty().mapValues { (i, value) ->
                    val v = if (!shares) value else if (whole[i] == 0.0) 0.0 else value / whole.getValue(i)
                    if (!stacked) 0.0 to v else {
                        // Only bars below zero hang from it; lines and areas are simply added up.
                        val pile = if (v < 0 && kind == "bar") down else up
                        val from = pile[i] ?: 0.0
                        pile[i] = from + v
                        from to from + v
                    }
                }
            }
        }
    }

    private inner class Axis(val node: XmlNode) {
        val id = node.child("axId")?.get("val")
        val isValue = node.name == "valAx"
        val isDates = node.name == "dateAx"
        val isShown = !node.child("delete").isOn()
        val backwards = node.path("scaling", "orientation")?.get("val") == "maxMin"
        val base = node.path("scaling", "logBase")?.number()?.takeIf { it > 1.0 && it.isFinite() }
        val labels: String = if (!isShown) "none" else node.child("tickLblPos")?.get("val") ?: "nextTo"
        val near = listOfNotNull(lettersIn(node.child("txPr"))) + general
        val letters: CharacterStyle by lazy { look.letters(near) }
        val size: Float get() = letters.sizePoints ?: 10f
        val line: SlideLine? = if (isShown) lineIn(node.child("spPr"), SlideLine(GREY, 0.75f)) else null

        /** Whether it runs up the chart. */
        var isUpright = false
        var partner: Axis? = null

        // Of an axis of numbers.
        var from = 0.0
        var to = 1.0
        var ticks: List<Double> = emptyList()
        var pattern = "General"

        // Of an axis of names: where each is, in parts of its length.
        var names: List<String> = emptyList()
        var places: List<Double> = emptyList()
        var slot = 1.0
        var between = true

        private fun scaled(value: Double) = base?.let { ln(max(value, Double.MIN_VALUE)) / ln(it) } ?: value

        /** Where a number is, from 0 at its lower end to 1, and beyond. */
        fun at(value: Double): Double {
            val low = scaled(from)
            val part = (scaled(value) - low) / (scaled(to) - low)
            return turned(if (part.isFinite()) part.coerceIn(-1e6, 1e6) else 0.0)
        }

        fun turned(part: Double) = if (backwards) 1 - part else part

        /** Where on this axis the other one crosses it. */
        fun crossedBy(other: Axis): Double {
            val exact = other.node.child("crossesAt")?.number()
            return when {
                exact != null && isValue -> at(exact).coerceIn(0.0, 1.0)
                exact != null -> turned(((exact - 1) * slot).coerceIn(0.0, 1.0))
                other.node.child("crosses")?.get("val") == "max" -> turned(1.0)
                other.node.child("crosses")?.get("val") == "min" || !isValue -> turned(0.0)
                else -> at(if (base != null) from else 0.0.coerceIn(from, to))
            }
        }

        fun lengthIn(area: RectPt) = if (isUpright) area.height else area.width

        /** A point of the screen, [part] of the way along this axis. */
        fun on(area: RectPt, part: Double): Float = if (isUpright) area.bottom - area.height * part.toFloat() else area.left + area.width * part.toFloat()
        fun text(value: Double) = numbers.format(value, pattern)
    }

    private val allAxes: List<Axis> = plotArea.children.filter { it.name in setOf("catAx", "valAx", "dateAx", "serAx") }.map(::Axis)
    private val groups: List<Group> = plotArea.children.filter { it.name.endsWith("Chart") }.map(::Group)

    private fun numbersOf(node: XmlNode?): Numbers? {
        val kept = node?.path("numRef", "numCache") ?: node?.child("numLit") ?: return null
        return Numbers(pointsOf(kept).mapNotNull { (i, text) -> text.trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.let { i to it } }.toMap(), kept.child("formatCode")?.text ?: "General")
    }

    private fun pointsOf(kept: XmlNode): Map<Int, String> = kept.all("pt").associate { point ->
        val at = point.int("idx") ?: 0
        if (at !in 0 until MOST_POINTS) throw CannotDraw()
        at to point.child("v")?.text.orEmpty()
    }

    private fun namesOf(node: XmlNode?): Map<Int, String> {
        val kept = node?.path("strRef", "strCache") ?: node?.child("strLit") ?: node?.path("multiLvlStrRef", "multiLvlStrCache")?.child("lvl")
        if (kept != null) return pointsOf(kept)
        val counted = numbersOf(node) ?: return emptyMap()
        return counted.at.mapValues { (_, value) -> numbers.format(value, counted.pattern) }
    }

    // ------------------------------------------------------------------------ colours and lines

    /** The colour of the [index]th of [count] things that have none of their own. */
    private fun usual(index: Int, count: Int): ArgbColor {
        fun accent(number: Int) = look.named("accent$number") ?: ArgbColor(ACCENTS[number - 1] or (0xFF shl 24))
        // The older numbered styles: greys, all six colours, or shades of one.
        val kind = ((style - 1) % 8 + 8) % 8
        if (kind == 1) {
            val (part, more) = SHADES[index / 6 % SHADES.size]
            return accent(index % 6 + 1).let { color -> if (part == 1.0) color else OfficeColors.withLightness(color) { it * part + more } }
        }
        val own = if (kind == 0) ArgbColor.of(0xFF, 0x80, 0x80, 0x80) else accent(kind - 1)
        val way = if (count < 2) 0.0 else (index % count) / (count - 1.0) - 0.5
        return OfficeColors.withLightness(own) { if (way < 0) it * (1 + way) else it + (1 - it) * way }
    }

    /** [usual] when [look] says nothing, null when it says there is none. */
    private fun fillIn(said: XmlNode?, usual: SlideFill?): SlideFill? = if (said?.child("noFill") != null) null else said?.let(look::fill) ?: usual

    private fun lineIn(said: XmlNode?, usual: SlideLine?): SlideLine? {
        val own = said?.child("ln") ?: return usual
        if (own.child("noFill") != null) return null
        look.line(own)?.let { return it }
        val color = usual?.color ?: return null
        return SlideLine(color, own.int("w")?.let { it / EMU } ?: usual.widthPoints, own.child("prstDash")?.get("val").let { it != null && it != "solid" })
    }

    private fun Group.countOfColours() = if (varied) pointCount() else groups.sumOf { it.series.size }
    private fun Group.pointCount() = series.maxOfOrNull { it.last + 1 } ?: 0
    private fun Group.fillOf(one: Series, point: Int): SlideFill? {
        val usual = if (varied) SlideFill.Solid(usual(point, countOfColours())) else fillIn(one.look, SlideFill.Solid(usual(one.index, countOfColours())))
        return fillIn(one.points[point]?.child("spPr"), if (varied) fillIn(one.look, usual) else usual)
    }

    private fun Group.edgeOf(one: Series, point: Int) = lineIn(one.points[point]?.child("spPr"), lineIn(one.look, if (kind in ROUND_KINDS && kind != "doughnut") SlideLine(ArgbColor.WHITE, 0.75f) else null))

    /** The line of a series that is a line. */
    private fun Group.strokeOf(one: Series): SlideLine? = lineIn(one.look, SlideLine(usual(one.index, countOfColours()), 2.25f))

    private fun Group.markerOf(one: Series): Marker? {
        val node = one.node.child("marker")
        val said = node?.child("symbol")?.get("val")
        val symbol = when (said) {
            "none" -> return null
            null, "auto" -> if (kind == "scatter" || kind == "radar" && this.node.child("radarStyle")?.get("val") == "marker" || this.node.child("marker").isOn()) SYMBOLS[one.index.coerceAtLeast(0) % SYMBOLS.size] else return null
            else -> said
        }
        val color = one.look?.child("ln")?.let(look::line)?.color ?: usual(one.index, countOfColours())
        return Marker(symbol, (node?.child("size")?.int("val") ?: 5).coerceIn(2, 72).toFloat(), fillIn(node?.child("spPr"), SlideFill.Solid(color)), lineIn(node?.child("spPr"), SlideLine(color, 0.75f)))
    }

    // ------------------------------------------------------------------------ putting things down

    /** Puts a shape in [box], with [steps] as they are in the chart. */
    private fun put(box: RectPt, steps: List<Step>, fill: SlideFill?, line: SlideLine?) {
        if (fill == null && line == null || steps.isEmpty()) return
        fun x(value: Float) = value - box.left
        fun y(value: Float) = value - box.top
        val inside = steps.map { step ->
            when (step) {
                is Step.Move -> Step.Move(x(step.x), y(step.y))
                is Step.Line -> Step.Line(x(step.x), y(step.y))
                is Step.Curve -> Step.Curve(x(step.x1), y(step.y1), x(step.x2), y(step.y2), x(step.x), y(step.y))
                Step.Close -> Step.Close
            }
        }
        shapes += SlideShape(box, outline = listOf(SlideOutline(inside, filled = fill != null, drawn = line != null)), fill = fill, line = line)
    }

    private fun put(steps: List<Step>, fill: SlideFill?, line: SlideLine?) {
        val ends = steps.mapNotNull { step ->
            when (step) {
                is Step.Move -> step.x to step.y
                is Step.Line -> step.x to step.y
                is Step.Curve -> step.x to step.y
                Step.Close -> null
            }
        }
        if (ends.isEmpty()) return
        put(RectPt(ends.minOf { it.first }, ends.minOf { it.second }, ends.maxOf { it.first }, ends.maxOf { it.second }), steps, fill, line)
    }

    private fun rectangle(box: RectPt, fill: SlideFill?, line: SlideLine?) =
        put(box, listOf(Step.Move(box.left, box.top), Step.Line(box.right, box.top), Step.Line(box.right, box.bottom), Step.Line(box.left, box.bottom), Step.Close), fill, line)

    private fun oval(x: Float, y: Float, radius: Float, fill: SlideFill?, line: SlideLine?) =
        put(RectPt(x - radius, y - radius, x + radius, y + radius), SlideOutlines.turn(x - radius, y - radius, x + radius, y + radius, 0.0, 2 * PI) + Step.Close, fill, line)

    private fun mark(marker: Marker, x: Float, y: Float) {
        val r = marker.size / 2
        fun corners(vararg all: Pair<Float, Float>) = all.mapIndexed { i, (dx, dy) -> if (i == 0) Step.Move(x + dx * r, y + dy * r) else Step.Line(x + dx * r, y + dy * r) } + Step.Close
        fun strokes(vararg all: Pair<Float, Float>) = all.flatMap { (dx, dy) -> listOf(Step.Move(x - dx * r, y - dy * r), Step.Line(x + dx * r, y + dy * r)) }
        when (marker.symbol) {
            "square", "picture" -> put(corners(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f), marker.fill, marker.line)
            "diamond" -> put(corners(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f), marker.fill, marker.line)
            "triangle" -> put(corners(0f to -1f, 1f to 1f, -1f to 1f), marker.fill, marker.line)
            "x" -> put(strokes(1f to 1f, 1f to -1f), null, marker.line)
            "plus" -> put(strokes(1f to 0f, 0f to 1f), null, marker.line)
            "star" -> put(strokes(1f to 1f, 1f to -1f, 0f to 1f), null, marker.line)
            "dash", "dot" -> put(corners(-1f to -0.3f, 1f to -0.3f, 1f to 0.3f, -1f to 0.3f), marker.fill, marker.line)
            else -> oval(x, y, r, marker.fill, marker.line)
        }
    }

    /** About how wide a line of text is; the letters themselves are only known to the one who draws them. */
    private fun widthOf(text: String, size: Float): Float = size * 1.04f * text.sumOf { c ->
        when {
            c in "iljtfrI.,:;'|!()[] " -> 0.32
            c in "mwMW@%" -> 0.88
            c.isUpperCase() -> 0.69
            else -> 0.56
        }
    }.toFloat()

    private fun sizeOf(text: SlideText): Pair<Float, Float> {
        fun size(p: RichParagraph) = p.runs.maxOfOrNull { it.style.sizePoints ?: 0f }?.takeIf { it > 0f } ?: p.style.character.sizePoints ?: 10f
        return text.paragraphs.maxOf { widthOf(it.text, size(it)) } to text.paragraphs.sumOf { (size(it) * LINE).toDouble() }.toFloat()
    }

    private fun textOf(lines: List<String>, letters: CharacterStyle, align: TextAlign = TextAlign.CENTER) = SlideText(
        lines.map { RichParagraph(it, if (it.isEmpty()) emptyList() else listOf(StyleRun(0, it.length, letters)), ParagraphStyle(align = align, lineHeightMultiple = 1f, spaceBeforePoints = 0f, spaceAfterPoints = 0f, character = letters)) },
        0f, 0f, 0f, 0f, VerticalAlign.MIDDLE, wraps = false, smallest = 1f,
    )

    /**
     * Writes [text] so that the point [toX], [toY] of it - from -1, its left or top, to 1 - is at [x], [y]. Turned text is
     * turned about that point.
     */
    private fun write(text: SlideText, x: Float, y: Float, toX: Float = 0f, toY: Float = 0f, degrees: Float = 0f) {
        val (w, h) = sizeOf(text)
        val angle = degrees / 180 * PI
        val dx = -toX * w / 2
        val dy = -toY * h / 2
        val middleX = x + (dx * cos(angle) - dy * sin(angle)).toFloat()
        val middleY = y + (dx * sin(angle) + dy * cos(angle)).toFloat()
        shapes += SlideShape(RectPt(middleX - w / 2, middleY - h / 2, middleX + w / 2, middleY + h / 2), degrees, text = text)
    }

    /** Breaks [text] between words, so that no line is wider than [room] unless a single word is. */
    private fun wrapped(text: String, size: Float, room: Float): List<String> {
        val lines = ArrayList<String>()
        for (word in text.split(' ', '\n').filter { it.isNotEmpty() }) {
            val longer = lines.lastOrNull()?.let { "$it $word" }
            if (longer != null && widthOf(longer, size) <= room) lines[lines.lastIndex] = longer else lines += word
        }
        return lines.ifEmpty { listOf("") }
    }

    /** No more than [most] lines, where the last says that there was more. */
    private fun shortened(lines: List<String>, most: Int, size: Float, room: Float): List<String> =
        (if (lines.size <= most) lines else lines.take(most - 1) + lines.drop(most - 1).joinToString(" ")).map { cut(it, size, room) }

    /** As much of [text] as there is [room] for. */
    private fun cut(text: String, size: Float, room: Float): String {
        if (widthOf(text, size) <= room) return text
        var length = text.length
        while (length > 1 && widthOf(text.take(length) + "…", size) > room) length--
        return text.take(length).trimEnd() + "…"
    }

    // ------------------------------------------------------------------------ the chart around its plot

    private fun draw(): List<SlideShape> {
        if (groups.isEmpty() || groups.any { it.kind !in KINDS }) throw CannotDraw()
        if (groups.all { group -> group.series.all { it.values?.at.isNullOrEmpty() } }) throw CannotDraw()
        rectangle(RectPt(0f, 0f, width, height), space.child("spPr")?.let { fillIn(it, null) }, space.child("spPr")?.let { lineIn(it, null) })

        val edge = min(6f, min(width, height) * 0.03f)
        var area = RectPt(edge, edge, max(width - edge, edge), max(height - edge, edge))
        titleOf(chart.child("title"), 1.2f, chart)?.let { title ->
            val (w, h) = sizeOf(title)
            val place = placeOf(chart.child("title"))
            if (place?.x != null && place.y != null) write(title, place.x * width, place.y * height, -1f, -1f) else write(title, width / 2, area.top + h / 2)
            if (w > 0f && !chart.child("title")?.child("overlay").isOn()) area = RectPt(area.left, min(area.top + h + edge, area.bottom), area.right, area.bottom)
        }
        area = legend(area, edge)

        val place = placeOf(plotArea)?.takeIf { it.x != null && it.y != null && it.w != null && it.h != null && it.w > 0 && it.h > 0 }
        val given = place?.let { RectPt(it.x!! * width, it.y!! * height, min(it.x + it.w!!, 1f) * width, min(it.y + it.h!!, 1f) * height) }?.takeIf { it.width > 0 && it.height > 0 }
        when {
            groups.any { it.kind in ROUND_KINDS } -> round(groups.first { it.kind in ROUND_KINDS }, given ?: area)
            groups.any { it.kind == "radar" } -> radar(groups.filter { it.kind == "radar" }, given ?: area)
            else -> squared(given ?: area, isInner = given != null && place.inner)
        }
        return shapes
    }

    private class Place(val x: Float?, val y: Float?, val w: Float?, val h: Float?, val inner: Boolean)

    /** Where something was pushed to by hand, in parts of the chart. */
    private fun placeOf(node: XmlNode?): Place? {
        val said = node?.path("layout", "manualLayout") ?: return null
        fun part(name: String) = said.child(name)?.number()?.toFloat()?.takeIf { it in -1f..2f }
        // Anything but "edge" is how far it was pushed from where it would have been, which is not known here.
        fun start(name: String) = part(name).takeIf { said.child("${name}Mode")?.get("val") == "edge" }
        return Place(start("x"), start("y"), part("w"), part("h"), said.child("layoutTarget")?.get("val") == "inner")
    }

    /** What stands over the chart or beside an axis. [larger] is how much larger than other text it is when that is not said. */
    private fun titleOf(node: XmlNode?, larger: Float, of: XmlNode): SlideText? {
        val alone = groups.singleOrNull()?.series?.singleOrNull()
        val isChart = of === chart
        if (node == null && (!isChart || alone == null || chart.child("autoTitleDeleted").isOn())) return null
        val size = if (isChart && lettersIn(space.child("txPr")) == null) 1_800 else (generalSize * larger).toInt()
        val near = listOfNotNull(lettersIn(node?.child("txPr")), XmlNode("defRPr", mapOf("sz" to size.toString(), "b" to "1"))) + general
        val rich = node?.path("tx", "rich")
        if (rich != null) {
            val text = look.words(rich, near) ?: return null
            return SlideText(text.paragraphs, 0f, 0f, 0f, 0f, VerticalAlign.MIDDLE, wraps = false, smallest = 1f)
        }
        val words = node?.child("tx")?.let { namesOf(it)[0] } ?: (if (isChart) alone?.name else null) ?: return null
        val letters = look.letters(near)
        return textOf(wrapped(words, letters.sizePoints ?: 18f, width * 0.9f), letters)
    }

    /** Draws the legend at its side of [area], and gives back what is left of it. */
    private fun legend(area: RectPt, edge: Float): RectPt {
        val node = chart.child("legend") ?: return area
        val gone = node.all("legendEntry").filter { it.child("delete").isOn() }.mapNotNull { it.child("idx")?.int("val") }.toSet()
        val side = node.child("legendPos")?.get("val") ?: "r"
        val beside = side == "r" || side == "l" || side == "tr"
        var keys = keys().filterIndexed { index, _ -> index !in gone }
        // Beside columns that stand on each other the names do too.
        if (beside && groups.size == 1 && groups[0].let { it.stacked && !it.lies && it.kind != "line" }) keys = keys.reversed()
        if (keys.isEmpty()) return area
        val letters = look.letters(listOfNotNull(lettersIn(node.child("txPr"))) + general)
        val size = letters.sizePoints ?: 10f
        val sign = if (keys.any { it.line != null && it.fill == null }) size * 2.2f else size * 0.7f
        val space = size * 0.4f
        val place = placeOf(node)
        val overlay = node.child("overlay").isOn()

        if (beside) {
            val most = (place?.w?.times(width) ?: (area.width * 0.4f)) - sign - space
            val names = keys.map { key -> wrapped(key.name, size, most).let { shortened(it, 3, size, max(most, size)) } }
            val widest = names.maxOf { lines -> lines.maxOf { widthOf(it, size) } }
            val wide = sign + space + widest
            val gap = ((area.height - names.sumOf { it.size } * size * LINE) / names.size).coerceIn(0f, size * 0.45f)
            val tall = names.sumOf { it.size } * size * LINE + gap * names.size
            val left = place?.x?.times(width) ?: if (side == "l") area.left else area.right - wide
            var y = place?.y?.times(height) ?: if (side == "tr") area.top else max(area.top, (area.top + area.bottom - tall) / 2)
            for ((key, lines) in keys.zip(names)) {
                val high = lines.size * size * LINE + gap
                if (y + high > height + 1f) break
                sign(key, left, y + high / 2, sign, size)
                write(textOf(lines, letters, TextAlign.START), left + sign + space, y + high / 2, toX = -1f)
                y += high
            }
            if (overlay) return area
            return if (side == "l") RectPt(min(area.left + wide + edge * 2, area.right), area.top, area.right, area.bottom) else RectPt(area.left, area.top, max(area.right - wide - edge * 2, area.left), area.bottom)
        }

        val room = place?.w?.times(width)?.coerceAtLeast(size * 4) ?: area.width
        val apart = size * 1.1f
        val rows = ArrayList<ArrayList<Pair<Key, String>>>()
        var used = 0f
        for (key in keys) {
            val name = cut(key.name, size, room - sign - space)
            val wide = sign + space + widthOf(name, size) + apart
            if (rows.isEmpty() || used + wide - apart > room) { rows += ArrayList<Pair<Key, String>>(); used = 0f }
            rows.last() += key to name
            used += wide
        }
        val high = size * 1.35f
        val shown = rows.take(max(1, floor(area.height * 0.5f / high).toInt()))
        val top = place?.y?.times(height) ?: if (side == "t") area.top else area.bottom - high * shown.size
        for ((index, row) in shown.withIndex()) {
            val wide = row.sumOf { (sign + space + widthOf(it.second, size) + apart).toDouble() }.toFloat() - apart
            var x = (place?.x?.times(width) ?: area.left) + (room - wide) / 2
            for ((key, name) in row) {
                val y = top + high * (index + 0.5f)
                sign(key, x, y, sign, size)
                write(textOf(listOf(name), letters, TextAlign.START), x + sign + space, y, toX = -1f)
                x += sign + space + widthOf(name, size) + apart
            }
        }
        val taken = high * shown.size + edge
        return if (overlay) area else if (side == "t") RectPt(area.left, min(area.top + taken, area.bottom), area.right, area.bottom) else RectPt(area.left, area.top, area.right, max(area.bottom - taken, area.top))
    }

    private fun sign(key: Key, left: Float, y: Float, wide: Float, size: Float) {
        if (key.fill != null) {
            val half = size * 0.33f
            return rectangle(RectPt(left + wide / 2 - half, y - half, left + wide / 2 + half, y + half), key.fill, null)
        }
        key.line?.let { put(listOf(Step.Move(left, y), Step.Line(left + wide, y)), null, it) }
        key.marker?.let { mark(it, left + wide / 2, y) }
    }

    private fun keys(): List<Key> = groups.flatMap { group ->
        val first = group.series.firstOrNull()
        when {
            first != null && group.varied && group.kind !in LINE_KINDS -> List(group.pointCount()) { i -> Key(first.names[i] ?: (i + 1).toString(), group.fillOf(first, i), null, null) }
            else -> group.series.map { one ->
                val isLine = group.kind in LINE_KINDS || group.kind == "radar" && !group.isFilled()
                Key(one.name, if (isLine) null else fillIn(one.look, SlideFill.Solid(usual(one.index, group.countOfColours()))), if (isLine) group.strokeOf(one) else null, if (isLine) group.markerOf(one) else null)
            }
        }
    }

    private fun Group.isFilled() = node.child("radarStyle")?.get("val") == "filled"

    // ------------------------------------------------------------------------ bars, lines, areas and points

    private fun squared(area: RectPt, isInner: Boolean) {
        val lies = groups.any { it.lies }
        val axes = groups.flatMap { listOf(it.along, it.amount) }.distinct()
        for (group in groups) {
            group.along.isUpright = lies
            group.amount.isUpright = !lies
            group.along.partner = group.amount
            group.amount.partner = group.along
        }
        for (axis in axes) if (axis.isValue) scale(axis, area) else spread(axis)

        val rooms = axes.associateWith { it.room(area) }
        val inner = if (isInner) area else {
            val need = FloatArray(4)
            for (axis in axes) {
                val (side, depth) = rooms.getValue(axis)
                need[side] = max(need[side], depth)
            }
            for (room in rooms.values) { need[LEFT] = max(need[LEFT], min(room.before, area.width * 0.3f)); need[RIGHT] = max(need[RIGHT], min(room.after, area.width * 0.3f)) }
            // The outermost numbers reach half of their own size over the ends.
            val over = axes.filter { it.isValue && it.labels != "none" }
            over.filter { it.isUpright }.maxOfOrNull { it.size * 0.6f }?.let { need[TOP] = max(need[TOP], it); need[BOTTOM] = max(need[BOTTOM], it) }
            over.filter { !it.isUpright }.maxOfOrNull { axis -> widthOf(axis.text(axis.ticks.lastOrNull() ?: 0.0), axis.size) / 2 }?.let { need[RIGHT] = max(need[RIGHT], it) }
            RectPt(area.left + need[LEFT], area.top + need[TOP], area.right - need[RIGHT], area.bottom - need[BOTTOM])
        }
        // Too small to be anything but names: then the plot goes before they do.
        val plot = if (inner.width > 4f && inner.height > 4f) inner else area
        if (plot.width <= 0f || plot.height <= 0f) return

        plotArea.child("spPr")?.let { rectangle(plot, fillIn(it, null), lineIn(it, null)) }
        for (axis in axes) grid(axis, plot)
        for (group in groups.sortedBy { ORDER.indexOf(it.kind) }) when (group.kind) {
            "bar" -> bars(group, plot)
            "area" -> areas(group, plot)
            "bubble" -> bubbles(group, plot)
            else -> lines(group, plot)
        }
        for (axis in axes) axis(axis, plot, rooms.getValue(axis))
    }

    /** From where to where an axis of numbers goes, and in what steps. */
    private fun scale(axis: Axis, area: RectPt) {
        val mine = groups.filter { it.amount === axis }
        val crossing = groups.filter { it.along === axis }
        val values = mine.flatMap { group -> group.reaches.flatMap { reach -> reach.values.map { it.second } } } + crossing.flatMap { group -> group.series.flatMap { it.acrossOrCount().values } }
        val shares = mine.any { it.shares }
        val first = (mine.firstNotNullOfOrNull { group -> group.series.firstNotNullOfOrNull { it.values } } ?: crossing.firstNotNullOfOrNull { group -> group.series.firstNotNullOfOrNull { it.across } })?.pattern ?: "General"
        val said = axis.node.child("numFmt")
        axis.pattern = if (said != null && !said.flag("sourceLinked").let { it == true }) said["formatCode"] ?: first else if (shares) "0%" else first

        val scaling = axis.node.child("scaling")
        var low = values.minOrNull() ?: 0.0
        var high = values.maxOrNull() ?: 1.0
        val lowest = scaling?.child("min")?.number()
        val highest = scaling?.child("max")?.number()
        axis.base?.let { base ->
            val least = values.filter { it > 0 }.minOrNull() ?: 1.0
            fun power(value: Double, up: Boolean) = (ln(value) / ln(base)).let { if (up) ceil(it - 1e-9) else floor(it + 1e-9) }
            val start = power(lowest?.takeIf { it > 0 } ?: least, up = false)
            val end = max(power(highest?.takeIf { it > 0 } ?: max(high, least), up = true), start + 1)
            axis.from = base.pow(start)
            axis.to = base.pow(end)
            axis.ticks = (0..min(end - start, 60.0).toInt()).map { base.pow(start + it) }
            return
        }
        // Lengths only compare when they begin at nothing; so do numbers that are not all close together.
        val fromZero = mine.any { it.kind == "bar" || it.kind == "area" }
        if (low > 0 && (fromZero || (high - low) / high > 1.0 / 6)) low = 0.0
        if (high < 0 && (fromZero || (high - low) / -low > 1.0 / 6)) high = 0.0
        if (low == high) { if (low > 0) low = 0.0 else if (high < 0) high = 0.0 else high = 1.0 }
        val spare = (high - low) * 0.05
        if (highest != null) high = highest else if (high != 0.0 && !shares) high += spare
        if (lowest != null) low = lowest else if (low != 0.0 && !shares) low -= spare
        if (!(high - low).isFinite()) { high /= 4; low /= 4 }
        if (high <= low) high = low + max(abs(low) * 0.1, 1.0)

        val most = (axis.lengthIn(area) / (axis.size * if (axis.isUpright) 2.2f else 4.5f)).toDouble().coerceIn(1.0, 10.0)
        val step = axis.node.child("majorUnit")?.number()?.takeIf { it > 0 && (high - low) / it <= 200 } ?: nice((high - low) / most)
        axis.from = lowest ?: (floor(low / step + 1e-9) * step)
        axis.to = highest?.takeIf { it > axis.from } ?: (ceil(high / step - 1e-9) * step)
        if (!(axis.to > axis.from)) axis.to = axis.from + step
        val count = floor((axis.to - axis.from) / step + 1e-6).coerceIn(0.0, 400.0).toInt()
        axis.ticks = (0..count).map { i -> (axis.from + step * i).let { if (abs(it) < step * 1e-9) 0.0 else it } }
    }

    private fun Series.acrossOrCount(): Map<Int, Double> = across?.at ?: values?.at?.keys?.associateWith { it + 1.0 }.orEmpty()

    /** The next of 1, 2, 5, 10, 20 … */
    private fun nice(value: Double): Double {
        val power = 10.0.pow(floor(log10(value)))
        val part = value / power
        return (if (part <= 1.0001) 1.0 else if (part <= 2.0001) 2.0 else if (part <= 5.0001) 5.0 else 10.0) * power
    }

    /** Where the names of an axis are. Dates are as far apart as they are from each other. */
    private fun spread(axis: Axis) {
        val mine = groups.filter { it.along === axis }
        val count = mine.maxOfOrNull { it.pointCount() } ?: 0
        val named = mine.flatMap { it.series }.firstOrNull { it.names.isNotEmpty() }
        axis.names = List(count) { i -> named?.names?.get(i) ?: if (named == null) (i + 1).toString() else "" }
        val crosses = axis.partner?.node?.child("crossBetween")?.get("val")
        axis.between = mine.any { it.kind == "bar" } || (if (crosses == null) mine.any { it.kind != "area" } else crosses == "between")

        val said = axis.node.child("numFmt")
        val dates = mine.flatMap { it.series }.firstNotNullOfOrNull { it.dates }?.takeIf { axis.isDates && it.isNotEmpty() && count > 1 && (0 until count).all(it::containsKey) }
        if (dates != null) {
            if (said != null && said.flag("sourceLinked") != true) said["formatCode"]?.let { pattern -> axis.names = List(count) { numbers.format(dates.getValue(it), pattern) } }
            val sorted = dates.values.distinct().sorted()
            val unit = sorted.zipWithNext { a, b -> b - a }.minOrNull()
            if (unit != null && unit > 0) {
                val steps = (sorted.last() - sorted.first()) / unit
                axis.slot = 1 / (if (axis.between) steps + 1 else steps)
                axis.places = List(count) { ((dates.getValue(it) - sorted.first()) / unit + if (axis.between) 0.5 else 0.0) * axis.slot }
                return
            }
        }
        axis.slot = 1.0 / max(1, if (axis.between) count else count - 1)
        axis.places = List(count) { i -> if (!axis.between && count == 1) 0.5 else (i + if (axis.between) 0.5 else 0.0) * axis.slot }
    }

    /** [before] and [after] are how far the first and the last name reach out over the ends of the plot. */
    private class Room(val side: Int, val depth: Float, val degrees: Float, val labels: Float, val before: Float = 0f, val after: Float = 0f) {
        operator fun component1() = side
        operator fun component2() = depth
    }

    /** At which end of the axis that crosses this one its labels are. */
    private fun Axis.labelsAt(): Double {
        val other = partner ?: return 0.0
        return when (labels) {
            "low" -> other.turned(0.0)
            "high" -> other.turned(1.0)
            else -> other.crossedBy(this)
        }
    }

    /** How much room the labels and the title of an axis take, and at which side of the plot. */
    private fun Axis.room(area: RectPt): Room {
        val at = labelsAt()
        val far = at > 0.999
        val side = if (isUpright) if (far) RIGHT else LEFT else if (far) TOP else BOTTOM
        val title = titleOf(node.child("title"), 1f, node)?.takeIf { isShown }?.let { sizeOf(it).second + 4f } ?: 0f
        if (labels == "none") return Room(side, title, 0f, 0f)
        val shown = if (isValue) ticks.map(::text) else names
        val widest = shown.maxOfOrNull { widthOf(it, size) } ?: 0f
        var degrees = 0f
        var before = 0f
        var after = 0f
        val deep = when {
            isUpright && isValue -> widest
            isUpright -> min(widest, area.width * 0.35f)
            else -> {
                val said = node.path("txPr", "bodyPr")?.int("rot")?.takeIf { it in -5_400_000..5_400_000 && it != 0 }?.let { it / 60_000f }
                val each = (area.width * 0.9f * slot).toFloat()
                val fits = isValue || shown.all { name -> wrapped(name, size, each).let { lines -> lines.size <= 3 && lines.all { widthOf(it, size) <= each } } }
                // Dates and numbers in order can be left out; names are turned first.
                degrees = said ?: if (fits || isDates || shown.all { it.toDoubleOrNull() != null }) 0f else if (each > size * 1.6f) -45f else -90f
                val angle = abs(degrees) / 180 * PI
                if (!isValue && names.isNotEmpty()) {
                    val free = if (between) each / 2 else 0f
                    val ends = listOf(names.first(), names.last()).let { if (backwards) it.reversed() else it }.map { name -> if (fits) wrapped(name, size, each).maxOf { widthOf(it, size) } else widthOf(name, size) }
                    if (degrees == 0f) { before = ends[0] / 2 - free; after = ends[1] / 2 - free }
                    else (ends[if (degrees < 0) 0 else 1] * cos(angle)).toFloat().let { if (degrees < 0) before = it - free else after = it - free }
                }
                if (degrees == 0f) (if (isValue || !fits) 1 else shown.maxOfOrNull { wrapped(it, size, each).size } ?: 1) * size * LINE
                else min((widest * sin(angle) + size * LINE * cos(angle)).toFloat(), area.height * 0.45f)
            }
        } + GAP
        // Labels that stand inside of the plot need only what of them looks out.
        val inside = (if (far) 0.0 else at).toFloat() * (if (isUpright) area.width else area.height)
        return Room(side, max(0f, deep - inside) + title, degrees, deep - GAP, before, after)
    }

    private fun grid(axis: Axis, plot: RectPt) {
        fun across(part: Double): List<Step> {
            val at = axis.on(plot, part)
            return if (axis.isUpright) listOf(Step.Move(plot.left, at), Step.Line(plot.right, at)) else listOf(Step.Move(at, plot.top), Step.Line(at, plot.bottom))
        }
        val node = axis.node.child("majorGridlines") ?: return
        val parts = if (axis.isValue) axis.ticks.map(axis::at) else axis.slotEnds()
        lineIn(node.child("spPr"), SlideLine(GREY, 0.75f))?.let { put(parts.flatMap(::across), null, it) }
    }

    private fun Axis.slotEnds(): List<Double> = if (slot * MOST_MARKS < 1) emptyList() else (0..(1 / slot + 1e-6).toInt()).map { turned(it * slot) }

    private fun axis(axis: Axis, plot: RectPt, room: Room) {
        val other = axis.partner ?: return
        val line = other.on(plot, other.crossedBy(axis))
        fun toward(far: Boolean) = if (axis.isUpright == far) 1f else -1f
        val outward = toward(room.side == RIGHT || room.side == TOP)
        axis.line?.let { stroke ->
            val steps = ArrayList<Step>()
            fun point(along: Float, aside: Float) = if (axis.isUpright) aside to along else along to aside
            fun add(from: Pair<Float, Float>, to: Pair<Float, Float>) { steps += Step.Move(from.first, from.second); steps += Step.Line(to.first, to.second) }
            add(point(axis.on(plot, 0.0), line), point(axis.on(plot, 1.0), line))
            if (axis.node.child("majorTickMark")?.get("val") in setOf(null, "out", "cross")) {
                for (part in if (axis.isValue) axis.ticks.map(axis::at) else if (axis.between) axis.slotEnds() else axis.places.map(axis::turned)) axis.on(plot, part).let { add(point(it, line), point(it, line + outward * 3.5f)) }
            }
            put(steps, null, stroke)
        }
        val from = other.on(plot, axis.labelsAt()) + outward * GAP
        if (axis.labels != "none") labels(axis, plot, room, from, outward)

        val title = axis.node.child("title")?.takeIf { axis.isShown } ?: return
        val text = titleOf(title, 1f, axis.node) ?: return
        val place = placeOf(title)
        val deep = sizeOf(text).second
        val lying = title.path("tx", "rich", "bodyPr")?.let { it.int("rot") == 0 && it["vert"] in setOf(null, "horz") } == true
        val outside = (if (axis.isUpright) (if (outward < 0) plot.left else plot.right) else (if (outward > 0) plot.bottom else plot.top)) + outward * (room.depth - deep / 2)
        when {
            place?.x != null && place.y != null && (lying || !axis.isUpright) -> write(text, place.x * width, place.y * height, -1f, -1f)
            axis.isUpright -> write(text, outside, (plot.top + plot.bottom) / 2, degrees = if (lying) 0f else -90f)
            else -> write(text, (plot.left + plot.right) / 2, outside)
        }
    }

    private fun labels(axis: Axis, plot: RectPt, room: Room, from: Float, outward: Float) {
        val size = axis.size
        val all = if (axis.isValue) axis.ticks.map { axis.at(it) to axis.text(it) } else axis.places.map(axis::turned).zip(axis.names)
        val each = (plot.width * axis.slot).toFloat()
        val skip = axis.node.child("tickLblSkip")?.int("val")?.coerceAtLeast(1) ?: 1
        var last: Pair<Float, Float>? = null
        for ((index, entry) in all.withIndex()) {
            if (index % skip != 0) continue
            val (part, words) = entry
            if (words.isEmpty() || part !in -0.001..1.001) continue
            val at = axis.on(plot, part)
            val lines = when {
                axis.isUpright -> if (axis.isValue) listOf(words) else shortened(wrapped(words, size, room.labels + 0.5f), floor(plot.height * axis.slot / (size * LINE)).coerceIn(1.0, 4.0).toInt(), size, room.labels + 0.5f)
                room.degrees != 0f -> {
                    val angle = abs(room.degrees) / 180 * PI
                    val down = (room.labels - size * LINE * cos(angle)) / sin(angle)
                    // Nor may it leave the frame at the side it leans to.
                    val aside = (if (room.degrees < 0) at else width - at) / cos(angle).coerceAtLeast(0.01)
                    listOf(cut(words, size, min(down, aside).toFloat()))
                }
                axis.isValue -> listOf(words)
                else -> wrapped(words, size, each).takeIf { lines -> lines.size <= 3 && lines.all { widthOf(it, size) <= each } } ?: listOf(words)
            }
            // One that would run into the one before is left out.
            val half = if (axis.isUpright || room.degrees != 0f) lines.size * size * 0.55f else lines.maxOf { widthOf(it, size) } / 2 + size * 0.1f
            if (last?.let { (before, its) -> abs(at - before) < half + its } == true) continue
            last = at to half
            val text = textOf(lines, axis.letters, if (!axis.isUpright) TextAlign.CENTER else if (outward < 0) TextAlign.END else TextAlign.START)
            when {
                axis.isUpright -> write(text, from, at, toX = -outward)
                room.degrees == 0f -> write(text, at, from, toY = -outward)
                else -> write(text, at, from + outward * size * 0.3f, toX = if ((room.degrees < 0) == (outward > 0)) 1f else -1f, degrees = room.degrees)
            }
        }
    }

    private fun bars(group: Group, plot: RectPt) {
        val along = group.along
        val amount = group.amount
        val count = if (group.stacked) 1 else max(1, group.series.size)
        val gap = (group.node.child("gapWidth")?.int("val") ?: 150).coerceIn(0, 500) / 100.0
        val over = if (group.stacked) 0.0 else (group.node.child("overlap")?.int("val") ?: 0).coerceIn(-100, 100) / 100.0
        // In widths of one bar: all of them as far as they do not cover each other, and the gap.
        val slot = along.slotOr(plot)
        val wide = slot / (count - (count - 1) * over + gap)
        val nothing = amount.crossedByZero()
        for ((s, one) in group.series.withIndex()) {
            val offset = -slot / 2 + wide * (gap / 2 + (if (group.stacked) 0 else s) * (1 - over))
            for ((i, reach) in group.reaches[s]) {
                val middle = along.places.getOrNull(i) ?: continue
                val a = along.on(plot, along.turned(middle + offset))
                val b = along.on(plot, along.turned(middle + offset + wide))
                val start = (if (group.stacked && amount.base == null) amount.at(reach.first) else nothing).coerceIn(0.0, 1.0)
                val end = amount.at(reach.second).coerceIn(0.0, 1.0)
                val c = amount.on(plot, start)
                val d = amount.on(plot, end)
                val box = if (group.lies) RectPt(min(c, d), min(a, b), max(c, d), max(a, b)) else RectPt(min(a, b), min(c, d), max(a, b), max(c, d))
                rectangle(box, group.fillOf(one, i), group.edgeOf(one, i))
                val where = one.labelPlace(i) ?: if (group.stacked) "ctr" else "outEnd"
                val value = one.values?.at?.get(i) ?: continue
                label(group, one, i, value, null) { text ->
                    val forward = if (end >= start) 1f else -1f
                    // How far along the bar, and which way from there.
                    val (part, way) = when (where) { "ctr" -> 0.5f to 0f; "inEnd" -> 1f to -1f; "inBase" -> 0f to 1f; else -> 1f to 1f }
                    val tip = c + (d - c) * part
                    if (group.lies) write(text, tip + way * forward * 3f, (a + b) / 2, toX = -way * forward) else write(text, (a + b) / 2, tip - way * forward * 2f, toY = way * forward)
                }
            }
        }
    }

    private fun Axis.slotOr(plot: RectPt): Double = if (isValue) 1.0 / max(1f, plot.width / 10f) else slot
    private fun Axis.crossedByZero(): Double = at(if (base != null) from else 0.0.coerceIn(from, to))

    /** Where the points of a series are; null for one that is not there. */
    private fun Group.track(s: Int, plot: RectPt): List<Pair<Int, Pair<Float, Float>?>> {
        val one = series[s]
        if (along.isValue) {
            val across = one.acrossOrCount()
            return one.values?.at.orEmpty().entries.sortedBy { it.key }.map { (i, y) -> i to across[i]?.let { along.on(plot, along.at(it)) to amount.on(plot, amount.at(y)) } }
        }
        val blanks = chart.child("dispBlanksAs")?.get("val") ?: "zero"
        val order = along.places.indices.sortedBy { along.places[it] }
        return order.mapNotNull { i ->
            val value = reaches[s][i]?.second ?: if (blanks == "zero" && i < pointCount()) 0.0 else null
            if (value == null && blanks == "span") null else i to value?.let { along.on(plot, along.turned(along.places[i])) to amount.on(plot, amount.at(it)) }
        }
    }

    private fun lines(group: Group, plot: RectPt) {
        between(group, plot)
        for ((s, one) in group.series.withIndex()) {
            val track = group.track(s, plot)
            val stroke = group.strokeOf(one)?.takeIf { group.kind != "scatter" || group.node.child("scatterStyle")?.get("val") !in setOf("marker", "none") }
            if (stroke != null) put(through(track.map { it.second }, one.smooth, plot), null, stroke)
            val marker = group.markerOf(one)
            for ((i, point) in track) {
                if (point == null || point.first !in plot.left - 1f..plot.right + 1f || point.second !in plot.top - 1f..plot.bottom + 1f) continue
                val (x, y) = point
                if (marker != null) {
                    val own = one.points[i]?.child("marker")
                    mark(if (own == null) marker else Marker(own.child("symbol")?.get("val") ?: marker.symbol, own.child("size")?.int("val")?.coerceIn(2, 72)?.toFloat() ?: marker.size, fillIn(own.child("spPr"), marker.fill), lineIn(own.child("spPr"), marker.line)), x, y)
                }
                val value = one.values?.at?.get(i) ?: continue
                label(group, one, i, value, null) { beside(it, x, y, (marker?.size ?: 0f) / 2 + 3f, one.labelPlace(i) ?: "r") }
            }
        }
    }

    private fun beside(text: SlideText, x: Float, y: Float, off: Float, where: String) = when (where) {
        "t" -> write(text, x, y - off, toY = 1f)
        "b" -> write(text, x, y + off, toY = -1f)
        "l" -> write(text, x - off, y, toX = 1f)
        "ctr" -> write(text, x, y)
        else -> write(text, x + off, y, toX = -1f)
    }

    /** What stands between the lines of a chart of prices: a stroke from the highest to the lowest, a box from the first to the last. */
    private fun between(group: Group, plot: RectPt) {
        if (group.along.isValue) return
        val high = group.node.child("hiLowLines")?.let { lineIn(it.child("spPr"), SlideLine(named("tx1"), 0.75f)) }
        val boxes = group.node.child("upDownBars")
        if (high == null && boxes == null) return
        for (i in group.along.places.indices) {
            val values = group.reaches.mapNotNull { it[i]?.second }
            if (values.isEmpty()) continue
            val x = group.along.on(plot, group.along.turned(group.along.places[i]))
            fun y(value: Double) = group.amount.on(plot, group.amount.at(value).coerceIn(0.0, 1.0))
            high?.let { put(listOf(Step.Move(x, y(values.max())), Step.Line(x, y(values.min()))), null, it) }
            val first = group.reaches.first()[i]?.second
            val last = group.reaches.last()[i]?.second
            if (boxes != null && first != null && last != null) {
                val gap = (boxes.child("gapWidth")?.int("val") ?: 150).coerceIn(0, 500) / 100f
                val half = (plot.width * group.along.slot).toFloat() / (1 + gap) / 2
                val said = boxes.child(if (last >= first) "upBars" else "downBars")?.child("spPr")
                rectangle(RectPt(x - half, min(y(first), y(last)), x + half, max(y(first), y(last))), fillIn(said, SlideFill.Solid(if (last >= first) ArgbColor.WHITE else named("tx1"))), lineIn(said, SlideLine(named("tx1"), 0.75f)))
            }
        }
    }

    private fun named(color: String) = look.named(color) ?: ArgbColor.BLACK

    /** A line through points, with a gap for each that is not there, and only as far as the plot goes. */
    private fun through(points: List<Pair<Float, Float>?>, smooth: Boolean, plot: RectPt): List<Step> {
        fun isIn(p: Pair<Float, Float>) = p.first in plot.left - 1f..plot.right + 1f && p.second in plot.top - 1f..plot.bottom + 1f
        val steps = ArrayList<Step>()
        var end: Pair<Float, Float>? = null
        for (i in points.indices) {
            val b = points[i]
            val a = points.getOrNull(i - 1)
            if (b == null || a == null) {
                // One point alone is nothing but its marker.
                end = null
                continue
            }
            val (from, to) = if (isIn(a) && isIn(b)) a to b else clipped(a, b, plot) ?: continue
            if (end != from) steps += Step.Move(from.first, from.second)
            if (smooth && from == a && to == b) {
                val before = points.getOrNull(i - 2) ?: a
                val after = points.getOrNull(i + 1) ?: b
                steps += Step.Curve(a.first + (b.first - before.first) / 6, a.second + (b.second - before.second) / 6, b.first - (after.first - a.first) / 6, b.second - (after.second - a.second) / 6, b.first, b.second)
            } else steps += Step.Line(to.first, to.second)
            end = to
        }
        return steps
    }

    /** The part of a stroke that is inside of [plot]. */
    private fun clipped(a: Pair<Float, Float>, b: Pair<Float, Float>, plot: RectPt): Pair<Pair<Float, Float>, Pair<Float, Float>>? {
        val dx = b.first - a.first
        val dy = b.second - a.second
        var from = 0f
        var to = 1f
        for ((step, room) in listOf(-dx to a.first - plot.left, dx to plot.right - a.first, -dy to a.second - plot.top, dy to plot.bottom - a.second)) {
            if (step == 0f) { if (room < 0f) return null } else if (step < 0f) from = max(from, room / step) else to = min(to, room / step)
        }
        if (from > to) return null
        return (a.first + dx * from to a.second + dy * from) to (a.first + dx * to to a.second + dy * to)
    }

    private fun areas(group: Group, plot: RectPt) {
        val places = group.along.places
        val order = places.indices.sortedBy { places[it] }
        if (order.isEmpty()) return
        // The first is in front, unless they stand on each other.
        for (s in if (group.stacked) group.series.indices.toList() else group.series.indices.reversed()) {
            val one = group.series[s]
            fun edge(i: Int, value: Double) = group.along.on(plot, group.along.turned(places[i])) to group.amount.on(plot, group.amount.at(value).coerceIn(0.0, 1.0))
            fun under(i: Int): Double = if (!group.stacked) 0.0 else group.reaches[s][i]?.first ?: group.reaches.take(s).mapNotNull { it[i]?.second }.lastOrNull() ?: 0.0
            val top = order.map { i -> edge(i, group.reaches[s][i]?.second ?: under(i)) }
            val bottom = order.reversed().map { i -> if (group.stacked) edge(i, under(i)) else group.along.on(plot, group.along.turned(places[i])) to group.amount.on(plot, group.amount.crossedByZero()) }
            val steps = (top + bottom).mapIndexed { i, (x, y) -> if (i == 0) Step.Move(x, y) else Step.Line(x, y) } + Step.Close
            put(steps, group.fillOf(one, -1), group.edgeOf(one, -1))
        }
        for (one in group.series) for ((i, value) in one.values?.at.orEmpty()) {
            val reach = group.reaches[group.series.indexOf(one)].getValue(i)
            val x = group.along.on(plot, group.along.turned(places.getOrNull(i) ?: continue))
            val y = (group.amount.on(plot, group.amount.at(reach.first).coerceIn(0.0, 1.0)) + group.amount.on(plot, group.amount.at(reach.second).coerceIn(0.0, 1.0))) / 2
            label(group, one, i, value, null) { write(it, x, y) }
        }
    }

    private fun bubbles(group: Group, plot: RectPt) {
        val largest = group.series.flatMap { it.sizes?.at?.values.orEmpty() }.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val scale = (group.node.child("bubbleScale")?.int("val") ?: 100).coerceIn(0, 300) / 100f
        val radius = min(plot.width, plot.height) * 0.125f * scale
        val byWidth = group.node.child("sizeRepresents")?.get("val") == "w"
        for ((s, one) in group.series.withIndex()) for ((i, point) in group.track(s, plot)) {
            val (x, y) = point ?: continue
            val part = ((one.sizes?.at?.get(i) ?: largest) / largest).takeIf { it > 0 } ?: continue
            if (x !in plot.left..plot.right || y !in plot.top..plot.bottom) continue
            val r = radius * (if (byWidth) part else sqrt(part)).toFloat()
            oval(x, y, r, group.fillOf(one, i), group.edgeOf(one, i))
            val value = one.values?.at?.get(i) ?: continue
            label(group, one, i, value, null) { beside(it, x, y, if (one.labelPlace(i) == "ctr") 0f else r + 2f, one.labelPlace(i) ?: "r") }
        }
    }

    // ------------------------------------------------------------------------ what a point says

    private fun Series.labelNode(point: Int): XmlNode? = labels?.all("dLbl")?.firstOrNull { it.child("idx")?.int("val") == point }
    private fun Series.labelPlace(point: Int): String? = (labelNode(point)?.child("dLblPos") ?: labels?.child("dLblPos"))?.get("val")

    /** Has [place] put down what is written at a point, if anything is. [share] is how much of the whole it is. */
    private fun label(group: Group, one: Series, point: Int, value: Double, share: Double?, place: (SlideText) -> Unit) {
        val all = one.labels ?: return
        val own = one.labelNode(point)
        if (own?.child("delete").isOn() || own == null && all.child("delete").isOn()) return
        fun said(name: String): XmlNode? = own?.child(name) ?: all.child(name)
        fun shows(name: String) = (if (own?.child(name) != null) own.child(name) else all.child(name)).isOn()
        val near = listOfNotNull(lettersIn(own?.child("txPr")), lettersIn(all.child("txPr"))) + general
        // Words of its own, unless they only stand for a number that is to be put in.
        own?.path("tx", "rich")?.takeIf { it.find("fld") == null }?.let { rich ->
            look.words(rich, near)?.let { place(SlideText(it.paragraphs, 0f, 0f, 0f, 0f, VerticalAlign.MIDDLE, wraps = false, smallest = 1f)) }
            return
        }
        val format = said("numFmt")
        val pattern = format?.takeIf { it.flag("sourceLinked") != true }?.get("formatCode")
        val parts = listOfNotNull(
            one.name.takeIf { shows("showSerName") },
            (one.names[point] ?: (point + 1).toString()).takeIf { shows("showCatName") },
            (if (group.kind == "bubble" && !shows("showVal") && shows("showBubbleSize")) one.sizes?.at?.get(point) else value.takeIf { shows("showVal") })?.let { numbers.format(it, pattern ?: one.values?.pattern ?: "General") },
            share?.takeIf { shows("showPercent") }?.let { numbers.format(it, pattern?.takeIf { '%' in it } ?: "0%") },
        )
        if (parts.isEmpty()) return
        place(textOf(parts.joinToString(said("separator")?.text ?: ", ").split('\n'), look.letters(near)))
    }

    // ------------------------------------------------------------------------ round ones

    private fun round(group: Group, area: RectPt) {
        // A pie has one series; more of them are rings around each other.
        val rings = if (group.kind == "doughnut") group.series.filter { it.values != null } else group.series.filter { it.values != null }.take(1)
        if (rings.isEmpty()) return
        fun explosion(one: Series, point: Int) = ((one.points[point]?.child("explosion") ?: one.node.child("explosion"))?.int("val") ?: 0).coerceIn(0, 400) / 100f
        val pushed = rings.maxOf { one -> one.values!!.at.keys.maxOfOrNull { explosion(one, it) } ?: 0f }
        // Words around it need their room.
        var aside = 0f
        for (one in rings) for ((i, value) in one.values!!.at) label(group, one, i, value, 0.5) { if (group.kind != "doughnut" && (one.labelPlace(i) ?: "bestFit") in setOf("outEnd", "bestFit")) aside = max(aside, sizeOf(it).second * 1.3f) }
        val outer = ((min(area.width, area.height) / 2 - aside) / (1 + pushed)).coerceAtLeast(1f)
        val middleX = (area.left + area.right) / 2
        val middleY = (area.top + area.bottom) / 2
        val hole = if (group.kind == "doughnut") (group.node.child("holeSize")?.int("val") ?: 50).coerceIn(1, 90) / 100f else 0f
        val begins = ((group.node.child("firstSliceAng")?.int("val") ?: 0) - 90) / 180.0 * PI

        for ((ring, one) in rings.withIndex()) {
            val inner = outer * (hole + (1 - hole) * ring / rings.size)
            val edge = outer * (hole + (1 - hole) * (ring + 1) / rings.size)
            val values = one.values!!.at.mapValues { abs(it.value) }.entries.sortedBy { it.key }
            val whole = values.sumOf { it.value }.takeIf { it > 0 && it.isFinite() } ?: continue
            var angle = begins
            for ((i, value) in values) {
                val sweep = value / whole * 2 * PI
                val middle = angle + sweep / 2
                val off = edge * explosion(one, i)
                val x = middleX + (off * cos(middle)).toFloat()
                val y = middleY + (off * sin(middle)).toFloat()
                if (sweep > 0) put(slice(x, y, inner, edge, angle, sweep), group.fillOf(one, i), group.edgeOf(one, i))
                label(group, one, i, one.values.at.getValue(i), value / whole) { text ->
                    val (w, h) = sizeOf(text)
                    val where = one.labelPlace(i) ?: "bestFit"
                    val isRoomy = min(sweep, PI) * edge * 0.65 > max(w, h) * 1.1 && w < edge * 0.8f
                    val outside = group.kind != "doughnut" && (where == "outEnd" || where == "bestFit" && !isRoomy)
                    val far = when { group.kind == "doughnut" -> (inner + edge) / 2; outside -> edge + 3f; where == "inEnd" -> edge - h * 0.8f; where == "ctr" -> edge * 0.5f; else -> edge * 0.65f }
                    val dx = cos(middle).toFloat()
                    val dy = sin(middle).toFloat()
                    if (outside) write(text, x + dx * far, y + dy * far, toX = -dx, toY = -dy) else write(text, x + dx * far, y + dy * far)
                }
                angle += sweep
            }
        }
    }

    private fun slice(x: Float, y: Float, inner: Float, outer: Float, start: Double, sweep: Double): List<Step> {
        fun arc(r: Float, from: Double, by: Double) = SlideOutlines.turn(x - r, y - r, x + r, y + r, from, by)
        fun onward(steps: List<Step>) = steps.map { if (it is Step.Move) Step.Line(it.x, it.y) else it }
        // One slice that is all of it has no cut.
        if (sweep > 2 * PI - 1e-6) return arc(outer, start, 2 * PI) + Step.Close + if (inner > 0f) arc(inner, start, -2 * PI) + Step.Close else emptyList()
        return if (inner > 0f) arc(outer, start, sweep) + onward(arc(inner, start + sweep, -sweep)) + Step.Close else listOf(Step.Move(x, y)) + onward(arc(outer, start, sweep)) + Step.Close
    }

    private fun radar(all: List<Group>, area: RectPt) {
        val along = all[0].along
        val amount = all[0].amount
        amount.isUpright = true
        scale(amount, RectPt(0f, 0f, area.width / 2, area.height / 2))
        val count = all.maxOf { it.pointCount() }
        if (count < 1) return
        val names = all.flatMap { it.series }.firstOrNull { it.names.isNotEmpty() }?.names.orEmpty()
        val isNamed = along.labels != "none"
        val aside = if (isNamed) along.size * 2f else 0f
        val radius = min(area.height / 2 - aside, area.width / 2 - aside * 2).coerceAtLeast(1f)
        val middleX = (area.left + area.right) / 2
        val middleY = (area.top + area.bottom) / 2
        fun point(i: Int, part: Double): Pair<Float, Float> {
            val angle = 2 * PI * i / count - PI / 2
            return middleX + (radius * part * cos(angle)).toFloat() to middleY + (radius * part * sin(angle)).toFloat()
        }
        fun ring(part: (Int) -> Double) = List(count) { i -> point(i, part(i)).let { (x, y) -> if (i == 0) Step.Move(x, y) else Step.Line(x, y) } } + Step.Close
        amount.node.child("majorGridlines")?.let { node -> lineIn(node.child("spPr"), SlideLine(GREY, 0.75f)) }?.let { line ->
            put(amount.ticks.drop(1).flatMap { tick -> ring { amount.at(tick) } }, null, line)
            if (count <= MOST_MARKS) put(List(count) { point(it, 1.0) }.flatMap { (x, y) -> listOf(Step.Move(middleX, middleY), Step.Line(x, y)) }, null, line)
        }
        for (group in all) for ((s, one) in group.series.withIndex()) {
            val steps = ring { i -> amount.at(group.reaches[s][i]?.second ?: amount.from).coerceIn(0.0, 1.0) }
            if (group.isFilled()) put(steps, group.fillOf(one, -1), group.edgeOf(one, -1)) else {
                put(steps, null, group.strokeOf(one))
                group.markerOf(one)?.let { marker -> for ((i, reach) in group.reaches[s]) point(i, amount.at(reach.second).coerceIn(0.0, 1.0)).let { (x, y) -> mark(marker, x, y) } }
            }
            for ((i, value) in one.values?.at.orEmpty()) point(i, amount.at(value).coerceIn(0.0, 1.0)).let { (x, y) -> label(group, one, i, value, null) { beside(it, x, y, 4f, one.labelPlace(i) ?: "t") } }
        }
        if (amount.labels != "none") for (tick in amount.ticks) write(textOf(listOf(amount.text(tick)), amount.letters, TextAlign.END), middleX - 4f, middleY - radius * amount.at(tick).toFloat(), toX = 1f)
        if (isNamed && count <= MOST_MARKS) for (i in 0 until count) {
            val (x, y) = point(i, 1.0)
            val dx = (x - middleX) / radius
            val dy = (y - middleY) / radius
            write(textOf(listOf(cut(names[i] ?: (i + 1).toString(), along.size, area.width / 3)), along.letters), x + dx * 4f, y + dy * (if (dy < 0) 4f + amount.size * 0.5f else 4f), toX = -dx, toY = -dy)
        }
    }

    companion object {
        /** In one series. Nobody can tell so many apart on a slide. */
        private const val MOST_POINTS = 20_000

        /** Small strokes at an axis, and names around a radar. */
        private const val MOST_MARKS = 400
        private const val EMU = 12_700f

        /** How tall a line of text is, for letters of one point. */
        private const val LINE = 1.25f

        /** Between an axis and its labels. */
        private const val GAP = 5f
        private const val LEFT = 0
        private const val TOP = 1
        private const val RIGHT = 2
        private const val BOTTOM = 3
        private val GREY = ArgbColor.of(0xFF, 0x86, 0x86, 0x86)
        private val ROUND_KINDS = setOf("pie", "ofPie", "doughnut")
        private val LINE_KINDS = setOf("line", "scatter", "stock")

        /** From the back to the front. */
        private val ORDER = listOf("area", "bar", "stock", "line", "scatter", "bubble")
        private val KINDS = ROUND_KINDS + ORDER + "radar"
        private val SYMBOLS = listOf("diamond", "square", "triangle", "x", "star", "circle", "plus", "dot", "dash")
        private val ACCENTS = listOf(0x4472C4, 0xED7D31, 0xA5A5A5, 0xFFC000, 0x5B9BD5, 0x70AD47)

        /** What the six colours of a theme become when they are needed again: times so much, and so much more. */
        private val SHADES = listOf(1.0 to 0.0, 0.6 to 0.0, 0.8 to 0.2, 0.8 to 0.0, 0.6 to 0.4, 0.5 to 0.0, 0.7 to 0.3, 0.7 to 0.0, 0.5 to 0.5)

        /** The chart in a part of the file, drawn [width] by [height], or null when it is of a kind, or a size, that cannot be. */
        fun draw(space: XmlNode, width: Float, height: Float, look: ChartLook, numbers: NumberLook): List<SlideShape>? =
            if (width <= 0f || height <= 0f) null else try {
                SlideChart(space, width, height, look, numbers).draw()
            } catch (_: CannotDraw) {
                null
            }

        private fun lettersIn(text: XmlNode?): XmlNode? = text?.child("p")?.path("pPr", "defRPr")

        /** An element that is there without a value means yes. */
        private fun XmlNode?.isOn(): Boolean = this != null && flag("val") != false
        private fun XmlNode.number(): Double? = this["val"]?.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
