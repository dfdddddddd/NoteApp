package com.example.noteapp.core.office

import com.example.noteapp.core.office.SlideOutline.Step
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * The shapes a presentation has by name, drawn in a box of a given size.
 *
 * There are close to two hundred. These are the ones people draw with; any other becomes a rectangle, so that
 * what is written in it is still where it belongs.
 */
internal object SlideOutlines {
    /** [handles] are the numbers behind the yellow handles of a shape, by their names. */
    fun of(name: String, w: Float, h: Float, handles: Map<String, Float> = emptyMap()): List<SlideOutline> {
        // A star or an arrow without any width is only a line.
        if (w <= 0f || h <= 0f) return way(0f to 0f, w to h)
        val short = minOf(w, h)
        fun handle(index: Int, usual: Float): Float = (handles["adj$index"] ?: (if (index == 1) handles["adj"] else null) ?: usual)
        fun part(index: Int, usual: Float): Float = handle(index, usual) / 100_000f
        return when (name) {
            "roundRect", "flowChartAlternateProcess" -> round(w, h, short * part(1, 16_667f).coerceIn(0f, 0.5f))
            "flowChartTerminator" -> round(w, h, short / 2)
            "ellipse", "flowChartConnector", "flowChartOr", "flowChartSummingJunction" -> listOf(oval(0f, 0f, w, h))
            "cloud" -> cloud(w, h)
            "heart" -> listOf(
                SlideOutline(listOf(Step.Move(w / 2, h / 4), Step.Curve(w * 0.708f, -h / 3, w * 1.521f, h / 4, w / 2, h), Step.Curve(-w * 0.521f, h / 4, w * 0.292f, -h / 3, w / 2, h / 4), Step.Close)),
            )
            "plaque" -> (short * part(1, 16_667f)).coerceIn(0f, short / 2).let { r ->
                val k = r * ROUND
                listOf(
                    SlideOutline(
                        listOf(
                            Step.Move(0f, r), Step.Curve(k, r, r, k, r, 0f), Step.Line(w - r, 0f), Step.Curve(w - r, k, w - k, r, w, r), Step.Line(w, h - r),
                            Step.Curve(w - k, h - r, w - r, h - k, w - r, h), Step.Line(r, h), Step.Curve(r, h - k, k, h - r, 0f, h - r), Step.Close,
                        ),
                    ),
                )
            }
            "triangle", "flowChartExtract" -> shape(w * part(1, 50_000f) to 0f, w to h, 0f to h)
            "flowChartMerge" -> shape(0f to 0f, w to 0f, w / 2 to h)
            "rtTriangle" -> shape(0f to 0f, w to h, 0f to h)
            "diamond", "flowChartDecision" -> shape(w / 2 to 0f, w to h / 2, w / 2 to h, 0f to h / 2)
            "parallelogram" -> (short * part(1, 25_000f)).coerceIn(0f, w).let { shape(it to 0f, w to 0f, w - it to h, 0f to h) }
            "flowChartInputOutput" -> shape(w / 5 to 0f, w to 0f, w * 0.8f to h, 0f to h)
            "trapezoid" -> (short * part(1, 25_000f)).coerceIn(0f, w / 2).let { shape(it to 0f, w - it to 0f, w to h, 0f to h) }
            "pentagon" -> regular(5, w, h)
            "hexagon" -> (short * part(1, 25_000f)).coerceIn(0f, w / 2).let { shape(it to 0f, w - it to 0f, w to h / 2, w - it to h, it to h, 0f to h / 2) }
            "octagon" -> (short * part(1, 29_289f)).coerceIn(0f, short / 2).let { c -> shape(c to 0f, w - c to 0f, w to c, w to h - c, w - c to h, c to h, 0f to h - c, 0f to c) }
            "snip1Rect" -> (short * part(1, 16_667f)).let { shape(0f to 0f, w - it to 0f, w to it, w to h, 0f to h) }
            "homePlate" -> (short * part(1, 50_000f)).coerceIn(0f, w).let { shape(0f to 0f, w - it to 0f, w to h / 2, w - it to h, 0f to h) }
            "chevron" -> (short * part(1, 50_000f)).coerceIn(0f, w).let { shape(0f to 0f, w - it to 0f, w to h / 2, w - it to h, 0f to h, it to h / 2) }
            "rightArrow" -> arrow(w, h, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> x to y }
            "leftArrow" -> arrow(w, h, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> w - x to y }
            "downArrow" -> arrow(h, w, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> y to x }
            "upArrow" -> arrow(h, w, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> y to h - x }
            "leftRightArrow" -> doubleArrow(w, h, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> x to y }
            "upDownArrow" -> doubleArrow(h, w, part(1, 50_000f), short * part(2, 50_000f)) { x, y -> y to x }
            "plus", "flowChartSummingPlus" -> (short * part(1, 25_000f)).coerceIn(0f, short / 2).let { a ->
                shape(a to 0f, w - a to 0f, w - a to a, w to a, w to h - a, w - a to h - a, w - a to h, a to h, a to h - a, 0f to h - a, 0f to a, a to a)
            }
            "mathPlus" -> (short * part(1, 23_520f) / 2).let { t ->
                val x = w * 0.1325f
                val y = h * 0.1325f
                val cx = w / 2
                val cy = h / 2
                shape(cx - t to y, cx + t to y, cx + t to cy - t, w - x to cy - t, w - x to cy + t, cx + t to cy + t, cx + t to h - y, cx - t to h - y, cx - t to cy + t, x to cy + t, x to cy - t, cx - t to cy - t)
            }
            "mathMinus" -> (h * part(1, 23_520f) / 2).let { t -> shape(w * 0.1325f to h / 2 - t, w * 0.8675f to h / 2 - t, w * 0.8675f to h / 2 + t, w * 0.1325f to h / 2 + t) }
            "mathEqual" -> {
                val t = h * part(1, 23_520f)
                val gap = h * part(2, 11_760f) / 2
                listOf(h / 2 - gap - t, h / 2 + gap).flatMap { y -> shape(w * 0.1325f to y, w * 0.8675f to y, w * 0.8675f to y + t, w * 0.1325f to y + t) }
            }
            "star4" -> star(4, w, h, part(1, 12_500f) * 2)
            "star5" -> star(5, w, h, part(1, 19_098f) * 2)
            "star6" -> star(6, w, h, part(1, 28_868f) * 2)
            "star7" -> star(7, w, h, part(1, 34_601f) * 2)
            "star8", "star10", "star12", "star16", "star24", "star32" -> star(name.drop(4).toInt(), w, h, part(1, 37_500f) * 2)
            "irregularSeal1", "irregularSeal2" -> star(12, w, h, 0.66f)
            "donut" -> (short * part(1, 25_000f)).coerceIn(0f, short / 2).let { t -> listOf(SlideOutline(oval(0f, 0f, w, h).steps + oval(t, t, w - t, h - t, back = true).steps)) }
            "frame" -> (short * part(1, 12_500f)).coerceIn(0f, short / 2).let { t ->
                listOf(SlideOutline(lines(0f to 0f, w to 0f, w to h, 0f to h) + lines(t to t, t to h - t, w - t to h - t, w - t to t)))
            }
            "pie" -> listOf(SlideOutline(bow(0f, 0f, w, h, handle(1, 0f), handle(2, 16_200_000f)).let { arc -> arc + Step.Line(w / 2, h / 2) + Step.Close }))
            "chord" -> listOf(SlideOutline(bow(0f, 0f, w, h, handle(1, 2_700_000f), handle(2, 16_200_000f)) + Step.Close))
            "arc" -> listOf(SlideOutline(bow(0f, 0f, w, h, handle(1, 16_200_000f), handle(2, 0f)), filled = false))
            "can", "flowChartMagneticDisk" -> (short * part(1, 25_000f)).coerceIn(0f, h).let { t ->
                val body = bow(0f, 0f, w, t, 10_800_000f, 0f) + Step.Line(w, h - t / 2) + bow(0f, h - t, w, h, 0f, 10_800_000f).drop(1) + Step.Close
                listOf(SlideOutline(body), SlideOutline(bow(0f, 0f, w, t, 0f, 10_800_000f), filled = false))
            }
            "cube" -> (short * part(1, 25_000f)).coerceIn(0f, short).let { t ->
                shape(0f to t, t to 0f, w to 0f, w to h - t, w - t to h, 0f to h) + SlideOutline(listOf(Step.Move(0f, t), Step.Line(w - t, t), Step.Line(w, 0f), Step.Move(w - t, t), Step.Line(w - t, h)), filled = false)
            }
            "leftBrace" -> brace(w, h, short * part(1, 8_333f), h * part(2, 50_000f)) { it }
            "rightBrace" -> brace(w, h, short * part(1, 8_333f), h * part(2, 50_000f)) { w - it }
            "leftBracket" -> bracket(w, h, short * part(1, 8_333f)) { it }
            "rightBracket" -> bracket(w, h, short * part(1, 8_333f)) { w - it }
            "bracketPair" -> bracket(w / 2, h, short * part(1, 16_667f), end = short * part(1, 16_667f)) { it } + bracket(w / 2, h, short * part(1, 16_667f), end = short * part(1, 16_667f)) { w - it }
            "line", "straightConnector1" -> way(0f to 0f, w to h)
            "bentConnector2" -> way(0f to 0f, w to 0f, w to h)
            "bentConnector3", "bentConnector4", "bentConnector5" -> (w * part(1, 50_000f)).let { way(0f to 0f, it to 0f, it to h, w to h) }
            "curvedConnector2" -> listOf(SlideOutline(listOf(Step.Move(0f, 0f), Step.Curve(w / 2, 0f, w, h / 2, w, h)), filled = false))
            "curvedConnector3", "curvedConnector4", "curvedConnector5" -> (w * part(1, 50_000f)).let { x ->
                listOf(SlideOutline(listOf(Step.Move(0f, 0f), Step.Curve(x / 2, 0f, x, h / 4, x, h / 2), Step.Curve(x, h * 0.75f, (x + w) / 2, h, w, h)), filled = false))
            }
            "wedgeRectCallout", "wedgeRoundRectCallout", "wedgeEllipseCallout", "cloudCallout" -> {
                val body = when (name) {
                    "wedgeRectCallout" -> shape(0f to 0f, w to 0f, w to h, 0f to h)
                    "wedgeRoundRectCallout" -> round(w, h, short * part(3, 16_667f).coerceIn(0f, 0.5f))
                    "cloudCallout" -> cloud(w, h)
                    else -> listOf(oval(0f, 0f, w, h))
                }
                pointed(body.single(), w, h, w / 2 + w * part(1, -20_833f), h / 2 + h * part(2, 62_500f))
            }
            else -> shape(0f to 0f, w to 0f, w to h, 0f to h)
        }
    }

    /** What each side of a shape takes away from the room for text: left, top, right, bottom. */
    fun marginsOf(name: String, w: Float, h: Float, handles: Map<String, Float> = emptyMap()): List<Float> {
        val short = minOf(w, h)
        fun part(index: Int, usual: Float): Float = (handles["adj$index"] ?: (if (index == 1) handles["adj"] else null) ?: usual) / 100_000f
        fun sides(left: Float, top: Float, right: Float = left, bottom: Float = top) = listOf(w * left, h * top, w * right, h * bottom)
        return when (name) {
            "ellipse", "flowChartConnector", "flowChartOr", "flowChartSummingJunction", "donut", "wedgeEllipseCallout", "cloud", "cloudCallout" -> sides(0.146f, 0.146f)
            "diamond", "flowChartDecision" -> sides(0.25f, 0.25f)
            "triangle", "flowChartExtract" -> sides(0.25f, 0.5f, bottom = 0f)
            "flowChartMerge" -> sides(0.25f, 0f, bottom = 0.5f)
            "rtTriangle" -> sides(0.083f, 0.583f, 0.417f, 0.083f)
            "heart" -> sides(0.17f, 0.25f, bottom = 0.33f)
            "pentagon" -> sides(0.19f, 0.22f, bottom = 0f)
            "star5" -> sides(0.31f, 0.38f, bottom = 0.24f)
            "roundRect", "flowChartAlternateProcess", "plaque", "wedgeRoundRectCallout" -> List(4) { short * 0.05f }
            "hexagon", "octagon", "parallelogram", "trapezoid" -> sides(0.12f, 0.12f)
            "homePlate" -> listOf(0f, 0f, (short * part(1, 50_000f)).coerceIn(0f, w) / 2, 0f)
            "chevron" -> (short * part(1, 50_000f)).coerceIn(0f, w * 0.4f).let { listOf(it, 0f, it, 0f) }
            "rightArrow", "leftArrow", "leftRightArrow" -> sides(0f, ((1 - part(1, 50_000f)) / 2).coerceIn(0f, 0.5f))
            "upArrow", "downArrow", "upDownArrow" -> sides(((1 - part(1, 50_000f)) / 2).coerceIn(0f, 0.5f), 0f)
            "can", "flowChartMagneticDisk" -> listOf(0f, short * part(1, 25_000f), 0f, 0f)
            "cube" -> (short * part(1, 25_000f)).let { listOf(0f, it, it, 0f) }
            "leftBrace" -> sides(0.6f, 0f, 0f)
            "rightBrace" -> sides(0f, 0f, 0.6f)
            "arc" -> sides(0.5f, 0f, 0f, 0.5f)
            else -> if (name.startsWith("star") || name.startsWith("irregularSeal")) sides(0.2f, 0.2f) else List(4) { 0f }
        }
    }

    /** Bulges all along an oval. */
    private fun cloud(w: Float, h: Float): List<SlideOutline> {
        val bulges = 11
        fun at(i: Int, far: Double): Pair<Float, Float> {
            val angle = 2 * PI * i / bulges
            return (w / 2 * (1 + far * cos(angle))).toFloat() to (h / 2 * (1 + far * sin(angle))).toFloat()
        }
        val steps = ArrayList<Step>()
        at(0, 0.86).let { steps += Step.Move(it.first, it.second) }
        for (i in 0 until bulges) {
            val out = at(i, 1.12)
            val back = at(i + 1, 1.12)
            val end = at(i + 1, 0.86)
            steps += Step.Curve(out.first, out.second, back.first, back.second, end.first, end.second)
        }
        return listOf(SlideOutline(steps + Step.Close))
    }

    private fun lines(vararg corners: Pair<Float, Float>): List<Step> =
        corners.mapIndexed { index, (x, y) -> if (index == 0) Step.Move(x, y) else Step.Line(x, y) } + Step.Close

    private fun shape(vararg corners: Pair<Float, Float>) = listOf(SlideOutline(lines(*corners)))
    private fun way(vararg corners: Pair<Float, Float>) = listOf(SlideOutline(lines(*corners).dropLast(1), filled = false))

    /** The handle of a curve that is near enough to a quarter of a circle. */
    private const val ROUND = 0.5523f

    private fun round(w: Float, h: Float, r: Float): List<SlideOutline> {
        val k = r * (1 - ROUND)
        return listOf(
            SlideOutline(
                listOf(
                    Step.Move(r, 0f), Step.Line(w - r, 0f), Step.Curve(w - k, 0f, w, k, w, r), Step.Line(w, h - r), Step.Curve(w, h - k, w - k, h, w - r, h),
                    Step.Line(r, h), Step.Curve(k, h, 0f, h - k, 0f, h - r), Step.Line(0f, r), Step.Curve(0f, k, k, 0f, r, 0f), Step.Close,
                ),
            ),
        )
    }

    private fun oval(left: Float, top: Float, right: Float, bottom: Float, back: Boolean = false): SlideOutline =
        SlideOutline((if (back) turn(left, top, right, bottom, 0.0, -2 * PI) else turn(left, top, right, bottom, 0.0, 2 * PI)) + Step.Close)

    /** Part of an oval, clockwise from one angle to the other, in sixty-thousandths of a degree. */
    private fun bow(left: Float, top: Float, right: Float, bottom: Float, from: Float, to: Float): List<Step> {
        val start = from / 60_000.0 / 180 * PI
        val sweep = (((to - from) / 60_000.0) % 360 + 360) % 360 / 180 * PI
        return turn(left, top, right, bottom, start, if (sweep == 0.0) 2 * PI else sweep)
    }

    /** An arc as curves of a quarter turn at most. */
    fun turn(left: Float, top: Float, right: Float, bottom: Float, start: Double, sweep: Double): List<Step> {
        val rx = (right - left) / 2.0
        val ry = (bottom - top) / 2.0
        val cx = left + rx
        val cy = top + ry
        val pieces = ceil(abs(sweep) / (PI / 2) - 1e-6).toInt().coerceAtLeast(1)
        val each = sweep / pieces
        val k = 4.0 / 3 * tan(each / 4)
        val steps = ArrayList<Step>()
        steps += Step.Move((cx + rx * cos(start)).toFloat(), (cy + ry * sin(start)).toFloat())
        for (i in 0 until pieces) {
            val a = start + each * i
            val b = a + each
            steps += Step.Curve(
                (cx + rx * (cos(a) - k * sin(a))).toFloat(), (cy + ry * (sin(a) + k * cos(a))).toFloat(),
                (cx + rx * (cos(b) + k * sin(b))).toFloat(), (cy + ry * (sin(b) - k * cos(b))).toFloat(),
                (cx + rx * cos(b)).toFloat(), (cy + ry * sin(b)).toFloat(),
            )
        }
        return steps
    }

    private fun regular(corners: Int, w: Float, h: Float) = star(corners * 2, w, h, 1f, everyOther = true)

    private fun star(points: Int, w: Float, h: Float, inner: Float, everyOther: Boolean = false): List<SlideOutline> {
        val count = if (everyOther) points / 2 else points * 2
        val corners = (0 until count).map { i ->
            val angle = -PI / 2 + 2 * PI * i / count
            val far = if (!everyOther && i % 2 == 1) inner.coerceIn(0f, 1f).toDouble() else 1.0
            (w / 2 * (1 + far * cos(angle))).toFloat() to (h / 2 * (1 + far * sin(angle))).toFloat()
        }
        // An odd star does not reach the bottom of its box by itself; it is stretched to fill it.
        val right = corners.maxOf { it.first }
        val left = corners.minOf { it.first }
        val bottom = corners.maxOf { it.second }
        return shape(*corners.map { (x, y) -> (x - left) * w / (right - left) to y * h / bottom }.toTypedArray())
    }

    private fun arrow(length: Float, across: Float, thick: Float, head: Float, at: (Float, Float) -> Pair<Float, Float>): List<SlideOutline> {
        val neck = length - head.coerceIn(0f, length)
        val top = across * (1 - thick.coerceIn(0f, 1f)) / 2
        return shape(at(0f, top), at(neck, top), at(neck, 0f), at(length, across / 2), at(neck, across), at(neck, across - top), at(0f, across - top))
    }

    private fun doubleArrow(length: Float, across: Float, thick: Float, head: Float, at: (Float, Float) -> Pair<Float, Float>): List<SlideOutline> {
        val from = head.coerceIn(0f, length / 2)
        val to = length - from
        val top = across * (1 - thick.coerceIn(0f, 1f)) / 2
        return shape(at(0f, across / 2), at(from, 0f), at(from, top), at(to, top), at(to, 0f), at(length, across / 2), at(to, across), at(to, across - top), at(from, across - top), at(from, across))
    }

    private fun brace(w: Float, h: Float, r: Float, middle: Float, x: (Float) -> Float): List<SlideOutline> {
        val half = w / 2
        val y = minOf(r, h / 4)
        val m = middle.coerceIn(2 * y, h - 2 * y)
        return listOf(
            SlideOutline(
                listOf(
                    Step.Move(x(w), 0f), Step.Curve(x(half), 0f, x(half), 0f, x(half), y), Step.Line(x(half), m - y), Step.Curve(x(half), m, x(half), m, x(0f), m),
                    Step.Curve(x(half), m, x(half), m, x(half), m + y), Step.Line(x(half), h - y), Step.Curve(x(half), h, x(half), h, x(w), h),
                ),
                filled = false,
            ),
        )
    }

    private fun bracket(w: Float, h: Float, r: Float, end: Float = w, x: (Float) -> Float): List<SlideOutline> {
        val y = minOf(r, h / 2)
        val wide = minOf(end, w)
        return listOf(SlideOutline(listOf(Step.Move(x(wide), 0f), Step.Curve(x(0f), 0f, x(0f), 0f, x(0f), y), Step.Line(x(0f), h - y), Step.Curve(x(0f), h, x(0f), h, x(wide), h)), filled = false))
    }

    /** A speech bubble: the body, and a wedge from its middle to the tip. */
    private fun pointed(body: SlideOutline, w: Float, h: Float, tipX: Float, tipY: Float): List<SlideOutline> {
        val dx = tipX - w / 2
        val dy = tipY - h / 2
        val far = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.01f)
        val half = minOf(w, h) / 8
        val sideX = -dy / far * half
        val sideY = dx / far * half
        // The wedge under the body, so that the line between them does not show.
        return listOf(SlideOutline(lines(w / 2 + sideX to h / 2 + sideY, tipX to tipY, w / 2 - sideX to h / 2 - sideY)), body)
    }
}
