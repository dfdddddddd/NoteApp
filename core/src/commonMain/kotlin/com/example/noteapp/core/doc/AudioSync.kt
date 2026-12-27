package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId

/** A stroke and the moment in a recording it was written. */
data class TimedStroke(val stroke: ObjectId, val atMillis: Long)

/**
 * The questions audio sync asks of a track's marks, as arithmetic.
 *
 * Pure so the behaviour a person feels - tapping writing jumps to the right second, replay draws
 * things in the order they were written - is tested without a recording or a screen.
 */
object AudioSync {

    /** Strokes written during [track], in the order they were written. */
    fun timeline(strokes: List<Pair<ObjectId, AudioMark?>>, track: ObjectId): List<TimedStroke> =
        strokes.mapNotNull { (id, mark) -> if (mark != null && mark.track == track) TimedStroke(id, mark.atMillis) else null }
            .sortedBy { it.atMillis }

    /** The strokes already written by [positionMillis]: what a replay shows at that moment. */
    fun writtenBy(timeline: List<TimedStroke>, positionMillis: Long): List<ObjectId> =
        timeline.filter { it.atMillis <= positionMillis }.map { it.stroke }

    /** The strokes not yet written by [positionMillis]: what a replay hides at that moment. */
    fun notYetWritten(timeline: List<TimedStroke>, positionMillis: Long): Set<ObjectId> =
        timeline.filter { it.atMillis > positionMillis }.map { it.stroke }.toSet()

    /**
     * Where to put the playhead when [stroke] is tapped: a moment before it was written, so the
     * words are heard as they begin rather than half-way through. Null for a stroke with no mark.
     */
    fun seekFor(mark: AudioMark?, lead: Long = LEAD_IN_MILLIS): Long? =
        mark?.let { (it.atMillis - lead).coerceAtLeast(0L) }

    /** How far ahead of a stroke the audio is started when it is tapped. */
    const val LEAD_IN_MILLIS: Long = 1_000L

    /**
     * Of the points of a tap and the polylines of the strokes, which stroke the tap is on: the
     * nearest within [radius], or null. Used when a tap lands on writing and the audio should jump.
     */
    fun strokeNear(
        strokes: List<Pair<ObjectId, Polyline>>,
        x: Float,
        y: Float,
        radius: Float,
    ): ObjectId? {
        var best: ObjectId? = null
        var bestDistance = radius
        for ((id, line) in strokes) {
            val d = line.distanceTo(x, y)
            if (d <= bestDistance) {
                bestDistance = d
                best = id
            }
        }
        return best
    }

    /** A stroke's centre line. */
    class Polyline(private val x: FloatArray, private val y: FloatArray) {
        fun distanceTo(px: Float, py: Float): Float {
            if (x.isEmpty()) return Float.MAX_VALUE
            if (x.size == 1) return hypot(px - x[0], py - y[0])
            var best = Float.MAX_VALUE
            for (i in 0 until x.size - 1) best = minOf(best, segmentDistance(px, py, x[i], y[i], x[i + 1], y[i + 1]))
            return best
        }

        private fun hypot(a: Float, b: Float) = kotlin.math.sqrt(a * a + b * b)

        private fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
            val dx = bx - ax
            val dy = by - ay
            val lengthSquared = dx * dx + dy * dy
            val t = if (lengthSquared == 0f) 0f else (((px - ax) * dx + (py - ay) * dy) / lengthSquared).coerceIn(0f, 1f)
            return hypot(px - (ax + t * dx), py - (ay + t * dy))
        }
    }
}
