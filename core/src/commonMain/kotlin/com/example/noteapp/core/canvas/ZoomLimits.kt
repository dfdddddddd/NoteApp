package com.example.noteapp.core.canvas

import com.example.noteapp.core.doc.CanvasMode

/**
 * How far in and out a given canvas mode may be zoomed.
 *
 * The spec sets two different ranges, and the difference is not arbitrary. A page has a true
 * physical size, so zooming out past a quarter of it means ruling finer than a pixel and type too
 * small to be anything but grey - there is nothing useful below 25%. An infinite canvas has no
 * natural size at all: zooming out is how you find your way around a mind map, so it goes to 5%,
 * and zooming in to 2000% is how you write a label small enough to fit beside one.
 *
 * Expressed as a value rather than as constants because it travels with the viewport: a note
 * converted from paged to infinite canvas has to gain the wider range at the same moment, and a
 * zoom control has to know what to grey out.
 */
data class ZoomLimits(val min: Float, val max: Float) {
    init {
        require(min > 0f) { "minimum zoom must be positive, was $min" }
        require(max >= min) { "maximum zoom ($max) must not be below the minimum ($min)" }
    }

    fun clamp(scale: Float): Float = scale.coerceIn(min, max)

    fun allows(scale: Float): Boolean = scale in min..max

    /** The zoom percentages a control should offer, inside these limits. */
    fun presets(): List<Float> = PRESET_PERCENTAGES
        .map { it / 100f }
        .filter { allows(it) }

    companion object {
        /** Section 3: 25%-800% for paged and infinite-scroll notes. */
        val PAGES = ZoomLimits(0.25f, 8f)

        /** Section 3: 5%-2000% for the infinite canvas. */
        val CANVAS = ZoomLimits(0.05f, 20f)

        private val PRESET_PERCENTAGES =
            listOf(5f, 10f, 25f, 50f, 75f, 100f, 150f, 200f, 400f, 800f, 1_600f, 2_000f)

        fun forMode(mode: CanvasMode): ZoomLimits = when (mode) {
            CanvasMode.PAGED, CanvasMode.INFINITE_SCROLL -> PAGES
            CanvasMode.INFINITE_CANVAS -> CANVAS
        }
    }
}
