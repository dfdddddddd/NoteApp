package com.example.noteapp.core.math.reading

import com.example.noteapp.core.recognition.InkStroke
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Signs that are a few straight lines, told by how the lines lie: +, =, a minus. The network was shown each sign
 * by itself, as large as every other, and so takes many a + for a t, and is surer of two minus signs than of an =.
 */
internal object PlainLines {
    /** A sign and how sure it is, whatever the network says. */
    class Plain(val label: String, val chance: Float)

    /** A stroke that goes from one place to another without a detour. */
    private class Line(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
        val width = abs(x1 - x0)
        val height = abs(y1 - y0)
        val length = hypot(width, height)
        val isFlat = height < width * 0.45f
        val isSteep = width < height * 0.55f
        val rises = (x1 - x0) * (y1 - y0) < 0
        val y = (y0 + y1) / 2
    }

    private fun line(stroke: InkStroke, slack: Float = 0f): Line? {
        val last = stroke.x.lastIndex
        val box = stroke.box
        // From one end to the other and not from the first point to the last: a pen often makes a tiny hook where it sets down.
        val along = if (box.width > box.height) stroke.x else stroke.y
        val (least, most) = along.indices.minBy { along[it] } to along.indices.maxBy { along[it] }
        val (from, to) = min(least, most) to max(least, most)
        val line = Line(stroke.x[from], stroke.y[from], stroke.x[to], stroke.y[to])
        if (line.length <= 0f) return null
        // By the way it went and not by its points: a pen that sets down slowly leaves many of them in one place.
        val way = way(stroke)
        if (way[from] + way[last] - way[to] > line.length * 0.35f) return null
        // How far it bends away from the straight way: a hook at the end where the pen lifted is no bend.
        var off = 0f
        for (i in 0..last) off = max(off, abs((stroke.x[i] - line.x0) * (line.y1 - line.y0) - (stroke.y[i] - line.y0) * (line.x1 - line.x0)) / line.length)
        return line.takeIf { off < max(line.length * 0.16f, slack) }
    }

    /** How far along each the two lines meet, from 0 to 1, or null when they do not. */
    private fun meeting(a: Line, b: Line): Pair<Float, Float>? {
        val (ax, ay) = a.x1 - a.x0 to a.y1 - a.y0
        val (bx, by) = b.x1 - b.x0 to b.y1 - b.y0
        val across = ax * by - ay * bx
        if (abs(across) < a.length * b.length * 0.1f) return null
        val alongA = ((b.x0 - a.x0) * by - (b.y0 - a.y0) * bx) / across
        val alongB = ((b.x0 - a.x0) * ay - (b.y0 - a.y0) * ax) / across
        return if (alongA in 0f..1f && alongB in 0f..1f) alongA to alongB else null
    }

    fun of(strokes: List<InkStroke>, size: Float): Plain? = when (strokes.size) {
        1 -> strokes[0].let { stroke ->
            val box = stroke.box
            // The network sees everything as large as everything else, and a dot of the pen then has some shape or other.
            if (max(box.width, box.height) < size * 0.09f) Plain("\\cdot", 0.95f)
            else line(stroke, size * 0.05f)?.takeIf { it.height < it.width * 0.3f && box.height < it.height + size * 0.12f }?.let { Plain("-", 0.8f) }
        }
        2 -> plus(strokes[0], strokes[1], size) ?: bars(strokes, size) ?: arrow(strokes, size) ?: compared(strokes, size)
        3 -> plusMinus(strokes, size) ?: percent(strokes) ?: strokes.map { line(it) ?: return null }.sortedBy { it.y }.takeIf { areBars(it[0], it[1]) && areBars(it[1], it[2]) }?.let { Plain("\\equiv", 0.9f) }
        else -> null
    }

    /** Also an x, which is the same but leaning. */
    private fun plus(first: InkStroke, second: InkStroke, size: Float): Plain? {
        val (a, b) = (line(first) ?: return null) to (line(second) ?: return null)
        if (max(a.length, b.length) > min(a.length, b.length) * 4f) return null
        val (alongA, alongB) = meeting(a, b) ?: return null
        val (flat, steep) = if (a.isFlat) a to b else b to a
        if (flat.isFlat && steep.isSteep) {
            val alongFlat = if (flat === a) alongA else alongB
            val along = if (steep === a) alongA else alongB
            val down = if (steep.y1 > steep.y0) along else 1 - along
            if (alongFlat !in 0.03f..0.97f || down > 0.85f) return null
            // An f, a t and a T are high, with the line across near the top.
            return Plain("+", if (steep.height > flat.width * 1.8f || steep.height > size * 0.85f) 0.3f else if (down > 0.3f) 0.92f else if (steep.height < size * 0.5f) 0.8f else 0.3f)
        }
        if (!a.isFlat && !b.isFlat && a.rises != b.rises && alongA in 0.15f..0.85f && alongB in 0.15f..0.85f) return Plain("x", 0.85f)
        return null
    }

    private fun areBars(a: Line, b: Line): Boolean {
        if (!a.isFlat || !b.isFlat || min(a.width, b.width) < max(a.width, b.width) * 0.45f || meeting(a, b) != null) return false
        val shared = min(max(a.x0, a.x1), max(b.x0, b.x1)) - max(min(a.x0, a.x1), min(b.x0, b.x1))
        return shared > min(a.width, b.width) * 0.4f && abs(a.y - b.y) < max(a.width, b.width) * 0.9f
    }

    private fun bars(strokes: List<InkStroke>, size: Float): Plain? {
        val (a, b) = strokes.map { line(it, size * 0.08f) ?: return null }
        return if (areBars(a, b)) Plain("=", 0.95f) else null
    }

    private fun plusMinus(strokes: List<InkStroke>, size: Float): Plain? {
        val under = strokes.maxBy { it.box.y }
        val line = line(under) ?: return null
        val (a, b) = strokes.filter { it !== under }
        val cross = plus(a, b, size)?.takeIf { it.label == "+" } ?: return null
        val box = a.box + b.box
        val near = line.isFlat && line.y > box.bottom - box.height * 0.25f && line.y < box.bottom + box.height * 0.8f
        return if (near && under.box.sharesWidth(box) > 0.5f && line.width < box.width * 1.7f) Plain("\\pm", cross.chance) else null
    }

    /** A line and then its tip, as a stroke of its own that goes to the right and back once. A 3 does so twice. */
    private fun arrow(strokes: List<InkStroke>, size: Float): Plain? {
        val (shaft, tip) = strokes.sortedBy { it.box.left }
        val line = line(shaft)?.takeIf { it.height < it.width * 0.35f } ?: return null
        val (from, to) = shaft.box to tip.box
        if (to.height !in size * 0.12f..size * 0.65f || to.height > line.width * 2f || to.left - from.right !in -to.width..size * 0.2f || to.right < from.right) return null
        if (line.y !in to.top + to.height * 0.15f..to.bottom - to.height * 0.15f) return null
        val far = tip.x.indices.maxBy { tip.x[it] }
        val last = tip.x.lastIndex
        if (tip.x[far] - tip.x[0] < to.height * 0.15f || tip.x[far] - tip.x[last] < to.height * 0.15f) return null
        val slack = to.width * 0.12f
        var most = tip.x[0]
        for (i in 0..far) { if (tip.x[i] < most - slack) return null; most = max(most, tip.x[i]) }
        // Down all the way: a y goes to the right and back as well, but down, up and down again.
        val turns = (1..last).sumOf { max(0f, (tip.y[it] - tip.y[it - 1]) * (if (tip.y[last] > tip.y[0]) -1 else 1)).toDouble() }
        if (turns > to.height * 0.2f) return null
        var least = tip.x[far]
        for (i in far..last) { if (tip.x[i] > least + slack) return null; least = min(least, tip.x[i]) }
        return Plain("\\to", 0.92f)
    }

    /** A < or > with a line below it, which many write further down than the network was shown. */
    private fun compared(strokes: List<InkStroke>, size: Float): Plain? {
        val (tip, bar) = strokes.sortedBy { it.box.y }
        val line = line(bar)?.takeIf { it.height < it.width * 0.3f } ?: return null
        val (box, under) = tip.box to bar.box
        if (box.height !in size * 0.2f..size * 0.9f || box.width < box.height * 0.6f) return null
        if (line.width !in box.width * 0.45f..box.width * 1.7f || under.sharesWidth(box) < 0.6f || line.y !in box.bottom - box.height * 0.15f..box.bottom + min(box.height * 0.8f, size * 0.5f)) return null
        val last = tip.x.lastIndex
        val isMore = tip.x[0] + tip.x[last] < box.x * 2
        val at = if (isMore) tip.x.indices.maxBy { tip.x[it] } else tip.x.indices.minBy { tip.x[it] }
        // Out and back again, with the corner in the middle: that of a 7 is at the top.
        if (tip.y[at] !in box.top + box.height * 0.2f..box.bottom - box.height * 0.2f || listOf(0, last).any { abs(tip.x[it] - tip.x[at]) < box.width * 0.6f } || (tip.y[0] - tip.y[at]) * (tip.y[last] - tip.y[at]) >= 0) return null
        // A c above a fraction bar bends all the way.
        if (!isStraightOn(tip, 0, at) || !isStraightOn(tip, at, last)) return null
        return Plain(if (isMore) "\\ge" else "\\le", 0.9f)
    }

    private fun isStraightOn(stroke: InkStroke, from: Int, to: Int): Boolean {
        val (dx, dy) = stroke.x[to] - stroke.x[from] to stroke.y[to] - stroke.y[from]
        val length = hypot(dx, dy)
        return (from..to).all { abs((stroke.x[it] - stroke.x[from]) * dy - (stroke.y[it] - stroke.y[from]) * dx) < length * length * 0.12f }
    }

    /** Two small rings on either side of a slash. */
    private fun percent(strokes: List<InkStroke>): Plain? {
        val slash = strokes.maxBy { it.box.height }
        val line = line(slash)?.takeIf { it.rises && !it.isFlat } ?: return null
        val rings = strokes.filter { it !== slash }.sortedBy { it.box.y }
        return if (line.height > 0f && rings.all { isRingBy(it, slash) } && rings[0].box.y < slash.box.y && rings[1].box.y > slash.box.y) Plain("\\%", 0.92f) else null
    }

    /** A flat line that lies on another flat one. */
    fun isOnLine(line: InkStroke, other: InkStroke, size: Float): Boolean {
        val (a, b) = (line(line, size * 0.05f) ?: return false) to (line(other, size * 0.05f) ?: return false)
        if (!a.isFlat || !b.isFlat || a.width > b.width) return false
        val (box, to) = line.box to other.box
        return box.sharesWidth(to) > 0.6f && abs(b.y0 + (b.y1 - b.y0) * (box.x - b.x0) / (b.x1 - b.x0) - box.y) < size * (if (box.width < to.width * 0.6f) 0.06f else 0.03f)
    }

    /** The ring at one end of a slash, as in a percent sign. */
    fun isRingBy(ring: InkStroke, slash: InkStroke): Boolean {
        val line = line(slash)?.takeIf { it.rises && !it.isFlat } ?: return false
        val (box, to) = ring.box to slash.box
        return max(box.width, box.height) < line.height * 0.6f && isRing(ring) && (box.x < to.x && box.y < to.y || box.x > to.x && box.y > to.y) && box.x in to.left - box.width..to.right + box.width && box.y in to.top - box.height * 0.6f..to.bottom + box.height * 0.6f
    }

    private fun isRing(stroke: InkStroke): Boolean {
        val across = hypot(stroke.box.width, stroke.box.height)
        return way(stroke).last() > across * 1.9f && hypot(stroke.x[0] - stroke.x.last(), stroke.y[0] - stroke.y.last()) < across * 0.6f
    }

    /** The dot of an i, a j, a semicolon or an exclamation mark, right above or below its line. */
    fun isDotOf(dot: InkStroke, stroke: InkStroke, size: Float): Boolean {
        val (box, to) = dot.box to stroke.box
        if (max(box.width, box.height) > size * 0.12f || line(stroke)?.isSteep != true) return false
        return to.top - box.bottom in 0f..size * 0.4f && abs(box.x - to.x) < size * 0.25f || box.top - to.bottom in 0f..size * 0.25f && abs(box.x - to.x) < size * 0.12f
    }

    /** Whether it goes straight and steeply: no bracket, however it is written. */
    fun isStraight(stroke: InkStroke): Boolean {
        val line = line(stroke) ?: return false
        return line.isSteep && stroke.x.indices.all { abs((stroke.x[it] - line.x0) * (line.y1 - line.y0) - (stroke.y[it] - line.y0) * (line.x1 - line.x0)) < line.length * line.length * 0.035f }
    }

    fun isUpright(stroke: InkStroke): Boolean = abs(stroke.x.last() - stroke.x[0]) < abs(stroke.y.last() - stroke.y[0]) * 0.12f

    /** The line on top of a 5, which starts where the rest does and goes on to the right. */
    fun isCapOf(cap: InkStroke, body: List<InkStroke>, size: Float): Boolean {
        val line = line(cap)?.takeIf { it.height < it.width * 0.4f } ?: return false
        val box = body.map { it.box }.together()
        val high = body.minBy { it.box.top }.let { it.x[it.y.indices.minBy { i -> it.y[i] }] }
        return line.width in size * 0.15f..size * 0.9f && abs(line.y - box.top) < size * 0.15f && abs(cap.box.left - high) < size * 0.2f && cap.box.x > box.right - size * 0.12f
    }

    /** The upright line of a 4 beside its angle: it begins within the height of the angle and ends below it. */
    fun isStemOfFour(angle: InkStroke, stem: InkStroke, size: Float): Boolean {
        val line = line(stem)?.takeIf { it.isSteep } ?: return false
        val (box, to) = angle.box to stem.box
        val last = angle.x.lastIndex
        // It goes down to the left first: a 1 with its flag does not.
        val least = angle.x.indices.minBy { angle.x[it] }
        if (least < last * 0.2f || angle.x[0] < box.left + box.width * 0.25f || box.width < box.height * 0.3f) return false
        return angle.y[0] < box.y && angle.x[last] > box.left + box.width * 0.6f && angle.y[last] > box.y && line.height > box.height * 0.45f &&
            to.top < box.top + box.height * 0.75f && to.bottom > box.bottom + box.height * 0.15f && to.x > box.x && to.left - box.right < size * 0.12f
    }

    /** The line in the middle of an ∈, which starts at the curve and not before it as that of a t does. */
    fun isInsideOf(curve: InkStroke, bar: InkStroke, size: Float): Boolean {
        val (box, to) = curve.box to bar.box
        if (line(bar)?.isFlat != true || to.width !in box.height * 0.15f..box.height * 0.9f || to.y !in box.top + box.height * 0.3f..box.bottom - box.height * 0.25f) return false
        val at = curve.x[curve.y.indices.minBy { abs(curve.y[it] - to.y) }]
        return to.left > at - size * 0.06f && to.left < at + size * 0.12f && to.x > box.x - box.width * 0.2f
    }

    /** What makes the roof of a root longer. */
    fun isMoreRoof(root: InkStroke, more: InkStroke, size: Float): Boolean {
        val (box, to) = root.box to more.box
        val end = root.x.lastIndex
        return hypot(more.x[0] - root.x[end], more.y[0] - root.y[end]) < size * 0.3f && root.x[end] > box.right - size * 0.2f && root.y[end] < box.top + box.height * 0.3f &&
            to.width > size * 0.2f && to.right > box.right && to.height < box.height * 0.5f && to.y < box.top + box.height * 0.35f
    }

    /** Whether the two cross somewhere in the middle of both, so that one belongs to the other. */
    fun cross(a: InkStroke, b: InkStroke, size: Float): Boolean {
        val (boxA, boxB) = a.box to b.box
        if (boxA.right < boxB.left || boxB.right < boxA.left || boxA.bottom < boxB.top || boxB.bottom < boxA.top) return false
        // The line in an E or an ∈ only comes near.
        fun isIn(small: InkStroke, small1: Box, large: Box) = line(small)?.isFlat == true && small1.width < size * 0.7f && large.height > small1.height * 2 && small1.x in large.left..large.right && small1.y in large.top + large.height * 0.25f..large.bottom - large.height * 0.25f && small1.right < large.right + large.width * 0.6f
        if (isIn(a, boxA, boxB) || isIn(b, boxB, boxA)) return true
        val (wayA, wayB) = way(a) to way(b)
        for (i in 1..a.x.lastIndex) for (j in 1..b.x.lastIndex) {
            val one = Line(a.x[i - 1], a.y[i - 1], a.x[i], a.y[i])
            val two = Line(b.x[j - 1], b.y[j - 1], b.x[j], b.y[j])
            if (max(one.x0, one.x1) < min(two.x0, two.x1) || max(two.x0, two.x1) < min(one.x0, one.x1) || max(one.y0, one.y1) < min(two.y0, two.y1) || max(two.y0, two.y1) < min(one.y0, one.y1)) continue
            val (dx, dy) = one.x1 - one.x0 to one.y1 - one.y0
            val across = dx * (two.y1 - two.y0) - dy * (two.x1 - two.x0)
            if (across == 0f) continue
            val s = ((two.x0 - one.x0) * (two.y1 - two.y0) - (two.y0 - one.y0) * (two.x1 - two.x0)) / across
            val t = ((two.x0 - one.x0) * dy - (two.y0 - one.y0) * dx) / across
            if (s in 0f..1f && t in 0f..1f && wayA[i] / wayA.last() in 0.12f..0.88f && wayB[j] / wayB.last() in 0.12f..0.88f) return true
        }
        return false
    }

    private fun way(stroke: InkStroke) = FloatArray(stroke.x.size).also { for (i in 1..it.lastIndex) it[i] = it[i - 1] + hypot(stroke.x[i] - stroke.x[i - 1], stroke.y[i] - stroke.y[i - 1]) }
}
