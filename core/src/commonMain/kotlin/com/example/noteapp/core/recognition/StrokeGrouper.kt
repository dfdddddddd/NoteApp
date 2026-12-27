package com.example.noteapp.core.recognition

import com.example.noteapp.core.doc.RectPt
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Decides which strokes belong together: the lines of writing to hand a recogniser one at a time.
 *
 * ## Lines, not paragraphs
 *
 * The recogniser this app uses reads **one line**: handed two lines at once it reads them as one,
 * and what comes back is neither. So strokes are joined only along a line - a stroke belongs with
 * another when their middles are nearly level and the gap between them is no more than a word's - and the next line down is a group of its own, however close it is.
 *
 * What a line has above and below it is added afterwards: the dot of an *i*, an accent, a comma.
 * Each is level with nothing, and goes to the nearest much larger writing.
 *
 * ## Sizes are relative, not absolute
 *
 * What counts as close is a multiple of the size of the writing itself, because the same words
 * written large on a canvas and small on a ruled page are the same distance apart relative to
 * their letters. Fixed distances would split one and merge the other.
 *
 * ## What it leaves out
 *
 * A stroke far larger than the writing around it - a diagram's long line, a frame, a big
 * underline - is a drawing, not a letter, and joining it to the text would hand the recogniser
 * something it cannot read. Such strokes are left out of every group.
 */
object StrokeGrouper {

    /** Horizontal reach, in stroke sizes: a word gap, not a new column. */
    const val HORIZONTAL_REACH = 1.6f

    /**
     * How far apart the middles of two strokes of one line can be, in heights of the taller. An *l*
     * beside a *g* - one all above the line, one hanging below it - is a little over a half; the
     * next line down is more than one.
     */
    private const val LEVEL = 0.6f

    /** A stroke whose longer side is more than this many medians is a drawing. */
    const val DRAWING_FACTOR = 12f

    /** Medians are never taken below this, so a page of dots is not grouped by a pinhead. */
    const val MIN_SCALE_POINTS = 8f

    /** Something at least this many times smaller than a line is a mark on it, not another line. */
    private const val MARK_FACTOR = 2.5f

    /** How far from a letter its mark can be, in heights of that letter. */
    private const val MARK_REACH = 1f

    /** A mark above a letter is nearer than it measures: dots and accents go on top, not underneath. */
    private const val ABOVE_BIAS = 0.7f

    fun group(strokes: List<InkStroke>): List<StrokeGroup> {
        if (strokes.isEmpty()) return emptyList()
        val boxes = strokes.map { it.bounds }
        val scale = max(MIN_SCALE_POINTS, median(boxes.map { max(it.width, it.height) }))
        val usable = strokes.indices.filter { max(boxes[it].width, boxes[it].height) <= DRAWING_FACTOR * scale }
        if (usable.isEmpty()) return emptyList()

        val sets = DisjointSets(strokes.size)
        // Sweep in x so only strokes that can possibly be close are compared.
        val byLeft = usable.sortedBy { boxes[it].left }
        val farthest = HORIZONTAL_REACH * max(scale, usable.maxOf { boxes[it].height })
        for ((n, i) in byLeft.withIndex()) {
            for (k in n + 1 until byLeft.size) {
                val j = byLeft[k]
                // Sorted by left edge, so once one is out of reach of i's right edge, all later are.
                if (boxes[j].left - boxes[i].right > farthest) break
                if (onOneLine(boxes[i], boxes[j], scale)) sets.join(i, j)
            }
        }
        attachMarks(usable, boxes, sets)

        return usable.groupBy { sets.find(it) }.values.map { members ->
            val ordered = members.sorted() // document order: the order they were written in
            StrokeGroup(ordered.map { strokes[it] }, unionOf(ordered, boxes))
        }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
    }

    private fun onOneLine(a: RectPt, b: RectPt, scale: Float): Boolean {
        val offLevel = abs((a.top + a.bottom) - (b.top + b.bottom)) / 2f
        // Dots and dashes have no height to be level with, so they get a little of the page's.
        if (offLevel > max(LEVEL * max(a.height, b.height), scale * 0.25f)) return false
        // The larger of the page's scale and the writing's own, so that a word written big on a
        // page of small writing is not taken apart letter by letter.
        return gapX(a, b) <= HORIZONTAL_REACH * max(scale, min(a.height, b.height))
    }

    /** Gives each dot, accent and comma to the line it was written on. */
    private fun attachMarks(usable: List<Int>, boxes: List<RectPt>, sets: DisjointSets) {
        val lines = usable.groupBy { sets.find(it) }.values.map { Line(it, unionOf(it, boxes)) }
        if (lines.size < 2) return
        for (mark in lines) {
            var nearest: Line? = null
            var nearestDistance = Float.MAX_VALUE
            for (line in lines) {
                if (line === mark || line.bounds.height < MARK_FACTOR * mark.bounds.height) continue
                // Nothing on this line can be in reach unless the line as a whole is.
                if (gapY(line.bounds, mark.bounds) > MARK_REACH * line.bounds.height) continue
                for (i in line.members) {
                    val letter = boxes[i]
                    val reach = MARK_REACH * letter.height
                    val dx = gapX(letter, mark.bounds)
                    val dy = gapY(letter, mark.bounds)
                    if (dx > reach || dy > reach) continue
                    // Something wide lying under or over a line is an underline or a rule.
                    if (mark.bounds.width > MARK_FACTOR * letter.height) continue
                    val above = mark.bounds.bottom <= letter.top
                    val distance = (dx + dy) * if (above) ABOVE_BIAS else 1f
                    if (distance < nearestDistance) { nearestDistance = distance; nearest = line }
                }
            }
            nearest?.let { sets.join(mark.members.first(), it.members.first()) }
        }
    }

    private class Line(val members: List<Int>, val bounds: RectPt)

    private class DisjointSets(size: Int) {
        private val parent = IntArray(size) { it }

        fun find(i: Int): Int {
            var r = i
            while (parent[r] != r) r = parent[r]
            var c = i
            while (parent[c] != r) { val next = parent[c]; parent[c] = r; c = next }
            return r
        }

        fun join(a: Int, b: Int) { parent[find(a)] = find(b) }
    }

    private fun unionOf(members: List<Int>, boxes: List<RectPt>): RectPt {
        var bounds = boxes[members.first()]
        for (i in members) bounds = bounds.union(boxes[i])
        return bounds
    }

    private fun gapX(a: RectPt, b: RectPt): Float = max(0f, max(a.left, b.left) - min(a.right, b.right))
    private fun gapY(a: RectPt, b: RectPt): Float = max(0f, max(a.top, b.top) - min(a.bottom, b.bottom))

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        return if (sorted.isEmpty()) 0f else sorted[sorted.size / 2]
    }
}
