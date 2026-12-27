package com.example.noteapp.core.ink

/**
 * One sample as the digitiser reported it, in page points.
 *
 * Pressure, tilt and orientation are nullable because hardware honestly differs: a finger reports
 * none of them, a mouse reports none, an S Pen reports all three. Substituting zeros would make a
 * stored stroke claim a measurement that was never taken, and the renderer could no longer tell
 * "pressed lightly" from "pressure unknown".
 */
data class InkSample(
    val x: Float,
    val y: Float,
    /** 0..1, or null when unreported. */
    val pressure: Float? = null,
    /** Radians from the surface normal, 0..PI/2, or null. */
    val tilt: Float? = null,
    /** Radians, -PI..PI, or null. */
    val orientation: Float? = null,
    /** Milliseconds, in the same base as the stroke's start time. */
    val timeMillis: Long = 0L,
)

/**
 * A stroke prepared for drawing: a centre line with a width, and optionally an alpha, per point.
 *
 * This is the hand-off between shared code and a platform renderer. The shared side decides *what
 * shape the ink is* - jitter removed, pressure and tilt turned into widths - and the platform side
 * decides only how to put that on a screen. Keeping the decision here is what makes the same stroke
 * look the same on Android, iOS and the desktop, and it is why the pen feel can be tuned and tested
 * without a device.
 */
class RenderStroke(
    val x: FloatArray,
    val y: FloatArray,
    /** Full stroke width in points at each point, pressure and tilt already applied. */
    val widthPoints: FloatArray,
    /** 0..1 per point. Null means use the brush's own opacity uniformly. */
    val alpha: FloatArray? = null,
) {
    val size: Int get() = x.size

    init {
        require(x.size == y.size && x.size == widthPoints.size) {
            "RenderStroke channels must be the same length"
        }
        alpha?.let { require(it.size == x.size) { "alpha channel length mismatch" } }
    }

    val isEmpty: Boolean get() = x.isEmpty()

    companion object {
        val EMPTY = RenderStroke(FloatArray(0), FloatArray(0), FloatArray(0))
    }
}
