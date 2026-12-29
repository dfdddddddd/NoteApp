package com.example.noteapp.watch

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Which part of a page's picture is on the screen: the point of the picture that is in the middle, and how
 * many pixels of the screen one of the picture's takes.
 */
data class PageView(
    /** The width and height of the screen, which on a watch are the same. */
    val screenPx: Float,
    val isRound: Boolean,
    val page: WatchPage,
    val scale: Float,
    val centerX: Float,
    val centerY: Float,
) {
    val isWhole: Boolean get() = this == whole()

    /** Zooms in to what is at [x], [y] of the screen. */
    fun zoomedTo(x: Float, y: Float): PageView {
        val readable = minOf(screenPx / POINTS_ACROSS / page.pxPerPoint, MOST_ENLARGED)
        return copy(
            scale = maxOf(readable, whole().scale * 2),
            centerX = centerX + (x - screenPx / 2) / scale,
            centerY = centerY + (y - screenPx / 2) / scale,
        ).within()
    }

    /** The paper follows the finger. */
    fun moved(dx: Float, dy: Float): PageView = if (isWhole) this else copy(centerX = centerX - dx / scale, centerY = centerY - dy / scale).within()

    /**
     * The part of the picture to have in full detail: what is seen and at least half a screen around it. It stays
     * the same over small moves, so that the picture is not read again for each.
     */
    fun region(): Region {
        val seen = screenPx / scale
        fun from(center: Float) = floor((center - seen) / (seen / 2)) * (seen / 2)
        val left = from(centerX); val top = from(centerY)
        return Region(
            left.toInt().coerceIn(0, page.widthPx), top.toInt().coerceIn(0, page.heightPx),
            (left + seen * 2.5f).toInt().coerceIn(0, page.widthPx), (top + seen * 2.5f).toInt().coerceIn(0, page.heightPx),
        )
    }

    data class Region(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** Not further than to where a corner of the page is at the edge of the screen. */
    private fun within(): PageView {
        val reach = (if (isRound) screenPx / 2 / sqrt(2f) else screenPx / 2) / scale
        fun inside(center: Float, size: Int) = if (size <= reach * 2) size / 2f else center.coerceIn(reach, size - reach)
        return copy(centerX = inside(centerX, page.widthPx), centerY = inside(centerY, page.heightPx))
    }

    fun whole(): PageView = whole(screenPx, isRound, page)

    fun toScreenX(x: Float): Float = (x - centerX) * scale + screenPx / 2
    fun toScreenY(y: Float): Float = (y - centerY) * scale + screenPx / 2

    companion object {
        /** All of the page, its corners too: on a round screen it is as large as fits in the circle. */
        fun whole(screenPx: Float, isRound: Boolean, page: WatchPage): PageView {
            val width = page.widthPx.toFloat(); val height = page.heightPx.toFloat()
            val scale = if (isRound) screenPx / hypot(width, height) else minOf(screenPx / width, screenPx / height)
            return PageView(screenPx, isRound, page, scale, width / 2, height / 2)
        }

        /** Zoomed in, this many points of paper, 85 mm, go across the screen: ordinary writing is then as large as on a phone. */
        private const val POINTS_ACROSS = 240f

        /** A picture enlarged more than this only gets blurred. */
        private const val MOST_ENLARGED = 1.5f
    }
}

/** Turns the bezel, or a crown, into steps from page to page. */
class BezelSteps(/** How far it is turned for one page. */ private val stepPx: Float) {
    /** How many pages to go on for a turn by [px], or back when it is less than nothing. */
    fun turned(px: Float, atMillis: Long): Int {
        if (atMillis - last > FORGOTTEN_MILLIS || sofar.sign != px.sign) sofar = 0f
        last = atMillis
        sofar += px
        if (abs(sofar) < stepPx) return 0
        return sofar.sign.toInt().also { sofar = 0f }
    }

    private var sofar = 0f
    private var last = 0L

    private companion object { const val FORGOTTEN_MILLIS = 500 }
}
