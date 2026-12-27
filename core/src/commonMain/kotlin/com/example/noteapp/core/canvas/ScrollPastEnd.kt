package com.example.noteapp.core.canvas

import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.ink.Viewport

/**
 * Pulling past the bottom of the last page to ask for another one.
 *
 * ## Why this is a gesture rather than only a button
 *
 * In paged mode a note ends at a hard edge: the clamp refuses to pan past the last page, so a
 * reader who keeps scrolling gets nothing and has to find the add-page button instead. Scrolling
 * on and having the paper continue is what every other writing surface does, so the gesture is
 * here - the button stays, because a gesture nobody discovers is not a feature.
 *
 * ## What is measured
 *
 * Not "is the view at the bottom", which is true the whole time you are reading the last page, but
 * *how much pan the clamp had to refuse*: the distance between where the gesture asked the
 * viewport to go and where it was allowed to go. That is zero until the edge is reached and then
 * grows only while the user keeps pulling, which is exactly the intent being looked for, and it
 * cannot fire while reading because reading consumes its pan.
 *
 * Pixels rather than points, because the threshold is a finger travelling across glass: at a
 * given zoom a point is whatever the zoom says it is, and a gesture that needs four centimetres of
 * drag zoomed in and four millimetres zoomed out would be two different gestures.
 */
object ScrollPastEnd {

    /**
     * How far down a pan was refused, in pixels, or zero.
     *
     * Refused only counts at the *bottom*: at the top it means the user is pulling the first page
     * down, which is not a request for anything. A canvas shorter than the view is excluded
     * altogether - the clamp centres it, so every pan is refused and the gesture would fire from
     * a pinch rather than from an intent.
     */
    fun refusedPastBottomPx(
        requested: Viewport,
        clamped: Viewport,
        layout: CanvasLayout,
        viewHeightPx: Float,
    ): Float {
        if (layout.mode != CanvasMode.PAGED || layout.pages.isEmpty()) return 0f
        val padded = layout.bounds.inflate(layout.gapPoints)
        if (padded.height * clamped.scale <= viewHeightPx) return 0f
        // Scrolling down moves the content up, so the offset falls; the clamp holding it back
        // leaves the allowed offset *above* the one that was asked for.
        return (clamped.offsetYPx - requested.offsetYPx).coerceAtLeast(0f)
    }

    /**
     * How far past the end the user has pulled in one gesture.
     *
     * Mutable, because a gesture is: it accumulates across the pointer events of one drag and is
     * released with the pointer.
     *
     * One drag adds one page, however far it is pulled. The alternative - a page per threshold
     * crossed - makes a single long pull add a chapter, and it would depend on a recomposition
     * landing between two pointer events to stop, because it is the page already added that
     * stops the clamp refusing. A rule that can be stated in one sentence is worth more here than
     * a shortcut for adding several pages at once.
     */
    class Gesture(private val thresholdPx: Float = DEFAULT_THRESHOLD_PX) {

        private var pulledPx: Float = 0f
        private var fired: Boolean = false

        /** 0 to 1, for showing the user that something is about to happen. */
        val progress: Float get() = if (thresholdPx <= 0f) 0f else (pulledPx / thresholdPx).coerceIn(0f, 1f)

        val isPulling: Boolean get() = pulledPx > 0f && !fired

        /** Adds this event's refused distance. True once per drag, as it crosses the threshold. */
        fun pull(refusedPx: Float): Boolean {
            if (refusedPx <= 0f) {
                // A pan that the clamp allowed means the user is reading again, not asking.
                pulledPx = 0f
                return false
            }
            if (fired) return false
            pulledPx += refusedPx
            if (thresholdPx <= 0f || pulledPx < thresholdPx) return false
            pulledPx = 0f
            fired = true
            return true
        }

        /** The pointer went up, or the gesture became something else. */
        fun release() {
            pulledPx = 0f
            fired = false
        }
    }

    /**
     * How far past the end counts as asking, in pixels at mdpi.
     *
     * A little over two centimetres on a typical tablet. Short enough to find by accident in a
     * good way - you were already scrolling - and long enough that arriving at the last page at
     * speed does not silently add one.
     */
    const val DEFAULT_THRESHOLD_DP: Float = 96f
    const val DEFAULT_THRESHOLD_PX: Float = DEFAULT_THRESHOLD_DP
}
