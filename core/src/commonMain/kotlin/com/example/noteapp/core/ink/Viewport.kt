package com.example.noteapp.core.ink

import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.doc.RectPt

/**
 * The mapping between canvas points and screen pixels.
 *
 * Kept in shared code, and kept as a value, for two reasons. Pointer coordinates have to be
 * converted to page points before anything touches the document - a stroke stored in pixels would
 * be the wrong size on the next device - and the inverse conversion decides what is worth drawing.
 * Getting that transform wrong is the kind of bug that is obvious on a device and invisible in a
 * unit test, so it is worth having a tested implementation of it.
 *
 * ## Points, not pages
 *
 * Milestone 2 had one of these per page, because each page was an independent fit-to-width view.
 * Milestone 3 has one for the whole note: pages are placed into a shared canvas space by
 * [com.example.noteapp.core.canvas.CanvasLayout], and this transform maps that space to the
 * screen. The arithmetic did not change, but "page point" now means "canvas point", and a stroke's
 * page-local coordinates are reached by subtracting its page's origin.
 */
data class Viewport(
    /** Pixels per point. 1.0 means one point occupies one pixel. */
    val scale: Float,
    /** Pixel position of the canvas origin. */
    val offsetXPx: Float = 0f,
    val offsetYPx: Float = 0f,
    /**
     * How far this viewport may zoom.
     *
     * Carried on the viewport rather than applied by callers so that no code path can reach a
     * scale the mode does not allow - including the pinch handler, which is the one place where an
     * unclamped multiply would be easy to write and hard to notice.
     */
    val limits: ZoomLimits = ZoomLimits.PAGES,
    /** The zoom stays as it is, whatever asks for another. What only moves the paper still does. */
    val zoomLocked: Boolean = false,
) {
    init {
        require(scale > 0f) { "scale must be positive, was $scale" }
    }

    /** Zoom as the percentage a control shows. */
    val percent: Int get() = (scale * 100f + 0.5f).toInt()

    fun toScreenX(pageX: Float): Float = pageX * scale + offsetXPx

    fun toScreenY(pageY: Float): Float = pageY * scale + offsetYPx

    fun toPageX(screenXPx: Float): Float = (screenXPx - offsetXPx) / scale

    fun toPageY(screenYPx: Float): Float = (screenYPx - offsetYPx) / scale

    /** Canvas-space rectangle currently visible in a view of the given pixel size. */
    fun visiblePageRect(viewWidthPx: Float, viewHeightPx: Float): RectPt = RectPt(
        left = toPageX(0f),
        top = toPageY(0f),
        right = toPageX(viewWidthPx),
        bottom = toPageY(viewHeightPx),
    )

    /** Screen rectangle a canvas-space rectangle occupies. */
    fun toScreenRect(rect: RectPt): RectPt = RectPt(
        left = toScreenX(rect.left),
        top = toScreenY(rect.top),
        right = toScreenX(rect.right),
        bottom = toScreenY(rect.bottom),
    )

    fun withLimits(limits: ZoomLimits): Viewport =
        copy(scale = limits.clamp(scale), limits = limits)

    fun withScale(newScale: Float): Viewport = copy(scale = allowed(newScale))

    /** The nearest to [wanted] that this may be zoomed to. */
    fun allowed(wanted: Float): Float = if (zoomLocked) scale else limits.clamp(wanted)

    fun translatedBy(dxPx: Float, dyPx: Float): Viewport =
        copy(offsetXPx = offsetXPx + dxPx, offsetYPx = offsetYPx + dyPx)

    /**
     * Zooms about a fixed screen point, so the page does not slide under a pinch.
     *
     * Keeping the pinch focus stationary is what makes zooming feel like moving paper rather than
     * like scrubbing a slider.
     */
    fun zoomedAbout(focusXPx: Float, focusYPx: Float, factor: Float): Viewport {
        val target = allowed(scale * factor)
        val applied = target / scale
        return copy(
            scale = target,
            offsetXPx = focusXPx - (focusXPx - offsetXPx) * applied,
            offsetYPx = focusYPx - (focusYPx - offsetYPx) * applied,
        )
    }

    /** Zooms to an absolute scale about a screen point. Used by the zoom buttons and `Ctrl+0`. */
    fun scaledAbout(focusXPx: Float, focusYPx: Float, newScale: Float): Viewport =
        zoomedAbout(focusXPx, focusYPx, limits.clamp(newScale) / scale)

    /** Places a canvas point at a screen position without changing the zoom. */
    fun centredOn(pageX: Float, pageY: Float, viewWidthPx: Float, viewHeightPx: Float): Viewport =
        copy(
            offsetXPx = viewWidthPx / 2f - pageX * scale,
            offsetYPx = viewHeightPx / 2f - pageY * scale,
        )

    companion object {
        /**
         * Limits from section 3 of the spec: 25%-800% for pages. Kept as constants because they
         * are the default range, and because the clamping tests name them.
         */
        const val MIN_SCALE: Float = 0.25f
        const val MAX_SCALE: Float = 8f

        /** Scales the content to the view width, leaving [marginPx] on each side. */
        fun fitWidth(
            pageWidthPoints: Float,
            viewWidthPx: Float,
            marginPx: Float = 0f,
            limits: ZoomLimits = ZoomLimits.PAGES,
        ): Viewport {
            val usable = (viewWidthPx - 2 * marginPx).coerceAtLeast(1f)
            return Viewport(
                scale = limits.clamp(usable / pageWidthPoints),
                offsetXPx = marginPx,
                offsetYPx = 0f,
                limits = limits,
            )
        }

        /** Scales so the whole page fits, centred. */
        fun fitPage(
            pageWidthPoints: Float,
            pageHeightPoints: Float,
            viewWidthPx: Float,
            viewHeightPx: Float,
            marginPx: Float = 0f,
            limits: ZoomLimits = ZoomLimits.PAGES,
        ): Viewport {
            val usableWidth = (viewWidthPx - 2 * marginPx).coerceAtLeast(1f)
            val usableHeight = (viewHeightPx - 2 * marginPx).coerceAtLeast(1f)
            val scale = limits.clamp(
                minOf(usableWidth / pageWidthPoints, usableHeight / pageHeightPoints),
            )
            return Viewport(
                scale = scale,
                offsetXPx = (viewWidthPx - pageWidthPoints * scale) / 2f,
                offsetYPx = (viewHeightPx - pageHeightPoints * scale) / 2f,
                limits = limits,
            )
        }
    }
}
