package com.example.noteapp.core.format

import com.example.noteapp.core.doc.RectPt

/**
 * The raw input a pen reported for one stroke, stored columnar.
 *
 * ## Raw input, not a rendered shape
 *
 * The spec is explicit that strokes persist as input points plus brush parameters, never as a
 * pre-rendered path, and that matters more than it sounds. A rendered path bakes in one engine's
 * idea of how pressure becomes width and how corners are joined. Keeping the samples means the
 * same file re-renders correctly on `androidx.ink` today, on PencilKit or a Metal renderer on iOS,
 * and on whatever replaces them - and it is also what makes "convert to text", audio replay and
 * pressure-curve editing possible after the fact.
 *
 * ## Columnar
 *
 * Parallel arrays rather than an array of point objects: a 10 000-stroke note holds millions of
 * samples, and on Android an array of objects would mean millions of allocations to walk during a
 * pan. Columnar also delta-encodes far better, since consecutive values in one channel are close
 * together.
 *
 * Optional channels are null when the hardware did not report them. A finger reports no tilt; an
 * S Pen does. Storing null rather than zeros keeps a file honest about what was measured.
 */
class StrokePoints(
    /** X in points, page- or tile-relative. */
    val x: FloatArray,
    /** Y in points. */
    val y: FloatArray,
    /** 0..1, or null if unreported. */
    val pressure: FloatArray? = null,
    /** Angle from the surface normal in radians, 0..PI/2, or null. */
    val tilt: FloatArray? = null,
    /** Barrel rotation / orientation in radians, -PI..PI, or null. */
    val orientation: FloatArray? = null,
    /** Milliseconds since [startTimeMillis]. Null if unreported. */
    val timeOffsetsMillis: IntArray? = null,
    /**
     * Wall-clock start of the stroke.
     *
     * Kept so milestone 8 can place a stroke inside an audio recording without a second index:
     * "tap a word to jump the audio there" is a lookup against this plus the offsets.
     */
    val startTimeMillis: Long = 0L,
) {
    val size: Int get() = x.size

    init {
        require(x.size == y.size) { "x and y must be the same length (${x.size} vs ${y.size})" }
        pressure?.let { require(it.size == x.size) { "pressure channel length mismatch" } }
        tilt?.let { require(it.size == x.size) { "tilt channel length mismatch" } }
        orientation?.let { require(it.size == x.size) { "orientation channel length mismatch" } }
        timeOffsetsMillis?.let { require(it.size == x.size) { "timestamp channel length mismatch" } }
    }

    val hasPressure: Boolean get() = pressure != null
    val hasTilt: Boolean get() = tilt != null
    val hasOrientation: Boolean get() = orientation != null
    val hasTimestamps: Boolean get() = timeOffsetsMillis != null

    /** Tight bounds of the samples. Cached on the stroke object so hit-tests avoid decoding. */
    fun bounds(): RectPt = RectPt.ofPoints(x, y)

    /** Duration in milliseconds, or 0 when the stroke carries no timing. */
    fun durationMillis(): Int = timeOffsetsMillis?.lastOrNull() ?: 0

    override fun toString(): String = "StrokePoints(size=$size, channels=" +
        listOfNotNull(
            "xy",
            if (hasPressure) "pressure" else null,
            if (hasTilt) "tilt" else null,
            if (hasOrientation) "orientation" else null,
            if (hasTimestamps) "time" else null,
        ).joinToString("+") + ")"
}
