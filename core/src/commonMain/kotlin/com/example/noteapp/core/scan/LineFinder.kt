package com.example.noteapp.core.scan

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** A straight line in normal form: every point (x, y) on it has x cos θ + y sin θ = ρ. */
data class ScanLine(val theta: Float, val rho: Float, val votes: Float = 0f) {
    /** Where this line and [other] cross, or null when they are too near parallel to say. */
    fun intersect(other: ScanLine): ScanPoint? {
        val a1 = cos(theta)
        val b1 = sin(theta)
        val a2 = cos(other.theta)
        val b2 = sin(other.theta)
        val det = a1 * b2 - a2 * b1
        if (abs(det) < 1e-3f) return null
        return ScanPoint((rho * b2 - other.rho * b1) / det, (a1 * other.rho - a2 * rho) / det)
    }
}

/**
 * The long straight edges of an image, by a Hough transform.
 *
 * Each edge pixel votes only for lines running along its own edge - within a few degrees of
 * perpendicular to its gradient - rather than for every line through it. That is what keeps the
 * texture of a wood desk or the letters of the text from drowning out the four sides of a page:
 * their pixels point every which way and their votes scatter, while a page's side lines them up.
 */
object LineFinder {
    private const val THETA_BINS = 180
    private const val SPREAD = 3

    /**
     * The strongest lines, up to [maxLines]. Generous, because the lines of text on a page are long
     * straight edges too, and a short list fills up with them before the page's own sides.
     */
    fun lines(edges: EdgeMap, maxLines: Int = 32): List<ScanLine> {
        val w = edges.width
        val h = edges.height
        val diagonal = hypot(w.toFloat(), h.toFloat()).toInt() + 1
        val rhoBins = diagonal * 2 + 1
        val accumulator = FloatArray(THETA_BINS * rhoBins)
        val cosT = FloatArray(THETA_BINS) { cos(it * PI / THETA_BINS).toFloat() }
        val sinT = FloatArray(THETA_BINS) { sin(it * PI / THETA_BINS).toFloat() }

        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (edges.magnitude[i] < edges.threshold) continue
            // The line's normal is the gradient; fold it into [0, π).
            var angle = atan2(edges.ny[i], edges.nx[i])
            if (angle < 0f) angle += PI.toFloat()
            if (angle >= PI.toFloat()) angle -= PI.toFloat()
            val centre = (angle / PI * THETA_BINS).roundToInt()
            for (d in -SPREAD..SPREAD) {
                val t = (centre + d).mod(THETA_BINS)
                val rho = x * cosT[t] + y * sinT[t]
                accumulator[t * rhoBins + (rho.roundToInt() + diagonal)] += 1f
            }
        }

        // Peaks, strongest first, each suppressing its neighbours so one side gives one line.
        val minVotes = minOf(w, h) * 0.12f
        val found = ArrayList<ScanLine>()
        val taken = BooleanArray(accumulator.size)
        val order = accumulator.indices.filter { accumulator[it] >= minVotes }.sortedByDescending { accumulator[it] }
        for (index in order) {
            if (taken[index]) continue
            val t = index / rhoBins
            val r = index % rhoBins
            found += ScanLine((t * PI / THETA_BINS).toFloat(), (r - diagonal).toFloat(), accumulator[index])
            if (found.size >= maxLines) break
            for (dt in -6..6) for (dr in -10..10) {
                var tt = t + dt
                var rr = r + dr
                // Wrapping past θ = π flips the sign of ρ.
                if (tt < 0) { tt += THETA_BINS; rr = rhoBins - 1 - rr }
                if (tt >= THETA_BINS) { tt -= THETA_BINS; rr = rhoBins - 1 - rr }
                if (rr in 0 until rhoBins) taken[tt * rhoBins + rr] = true
            }
        }
        return found
    }

    /** The four edges of the frame, for a page that runs off it. */
    fun frameLines(width: Int, height: Int): List<ScanLine> = listOf(
        ScanLine(0f, 0f), ScanLine(0f, width.toFloat()),
        ScanLine((PI / 2).toFloat(), 0f), ScanLine((PI / 2).toFloat(), height.toFloat()),
    )

    /** The smaller angle between two lines, in degrees, from 0 (parallel) to 90. */
    fun angleBetween(a: ScanLine, b: ScanLine): Float {
        var d = abs(a.theta - b.theta) * 180f / PI.toFloat()
        d %= 180f
        return if (d > 90f) 180f - d else d
    }
}
