package com.example.noteapp.core.canvas

import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport

/**
 * Moving the viewport around a canvas: fitting, resetting, clamping, finding lost content.
 *
 * ## Why clamping belongs here and not in the gesture handler
 *
 * "Don't let the user throw the page off the screen" sounds like a UI nicety and is actually the
 * difference between a canvas that feels like paper and one that feels broken. It is also pure
 * arithmetic over a rectangle and a transform, so it is tested here rather than discovered on a
 * device - and there is no second implementation to disagree with it when iOS arrives.
 *
 * The infinite canvas is deliberately *not* clamped. Panning into empty space is how a mind map is
 * explored, and the answer to getting lost is [jumpToContent] plus the minimap, not a fence.
 */
object CanvasNavigation {

    /** Margin left around the paper when fitting, in pixels. */
    const val FIT_MARGIN_PX: Float = 16f

    /**
     * Holds the viewport so the paper cannot be panned off the screen.
     *
     * Content narrower than the view is centred rather than pinned left, because a page floating
     * in the middle of a wide tablet is what a user expects and a page jammed against the left
     * edge reads as a layout bug.
     */
    fun clamp(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport {
        if (layout.isUnbounded || layout.pages.isEmpty()) return viewport
        // The gap doubles as breathing room at the edges, so the paper is never flush against the
        // screen even at the end of a pan.
        val padded = layout.bounds.inflate(layout.gapPoints)
        return viewport.copy(
            offsetXPx = clampAxis(
                offsetPx = viewport.offsetXPx,
                scale = viewport.scale,
                contentStart = padded.left,
                contentEnd = padded.right,
                viewExtentPx = viewWidthPx,
            ),
            offsetYPx = clampAxis(
                offsetPx = viewport.offsetYPx,
                scale = viewport.scale,
                contentStart = padded.top,
                contentEnd = padded.bottom,
                viewExtentPx = viewHeightPx,
            ),
        )
    }

    private fun clampAxis(
        offsetPx: Float,
        scale: Float,
        contentStart: Float,
        contentEnd: Float,
        viewExtentPx: Float,
    ): Float {
        val extentPx = (contentEnd - contentStart) * scale
        if (extentPx <= viewExtentPx) {
            // Centre it: there is slack on both sides, and anything else looks like a mistake.
            return (viewExtentPx - extentPx) / 2f - contentStart * scale
        }
        val minimum = viewExtentPx - contentEnd * scale
        val maximum = -contentStart * scale
        return offsetPx.coerceIn(minimum, maximum)
    }

    /** Fits the width of the paper, the comfortable default for reading and writing. */
    fun fitWidth(
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
        marginPx: Float = FIT_MARGIN_PX,
    ): Viewport {
        val limits = ZoomLimits.forMode(layout.mode)
        val target = layout.pages.firstOrNull()?.rect ?: layout.bounds
        val width = target.width.coerceAtLeast(1f)
        val scale = limits.clamp(((viewWidthPx - 2 * marginPx).coerceAtLeast(1f)) / width)
        val viewport = Viewport(
            scale = scale,
            offsetXPx = marginPx - target.left * scale,
            offsetYPx = marginPx - target.top * scale,
            limits = limits,
        )
        return clamp(viewport, layout, viewWidthPx, viewHeightPx)
    }

    /** Zooms so the whole note is visible at once. */
    fun fitAll(
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
        marginPx: Float = FIT_MARGIN_PX,
    ): Viewport {
        val target = if (layout.mode == CanvasMode.INFINITE_CANVAS) {
            layout.written ?: layout.bounds
        } else {
            layout.bounds
        }
        return fitRect(target, layout, viewWidthPx, viewHeightPx, marginPx)
    }

    /** Zooms a single page to fill the view, for the thumbnail sidebar and page-at-a-time paging. */
    fun fitPage(
        layout: CanvasLayout,
        pageIndex: Int,
        viewWidthPx: Float,
        viewHeightPx: Float,
        marginPx: Float = FIT_MARGIN_PX,
    ): Viewport {
        val page = layout.pageAt(pageIndex) ?: return fitAll(layout, viewWidthPx, viewHeightPx)
        return fitRect(page.rect, layout, viewWidthPx, viewHeightPx, marginPx)
    }

    /**
     * Goes to a page: [fitPage], or with the zoom locked the top of the page at the size it has, and as far to
     * the side as the last page was looked at.
     */
    fun goToPage(viewport: Viewport, layout: CanvasLayout, pageIndex: Int, viewWidthPx: Float, viewHeightPx: Float): Viewport {
        val page = layout.pageAt(pageIndex)
        if (!viewport.zoomLocked || page == null) return fitPage(layout, pageIndex, viewWidthPx, viewHeightPx)
        val from = layout.pageNearestTo(viewport.visiblePageRect(viewWidthPx, viewHeightPx)) ?: page
        val moved = viewport.copy(
            offsetXPx = viewport.offsetXPx + (from.rect.left - page.rect.left) * viewport.scale,
            offsetYPx = FIT_MARGIN_PX - page.rect.top * viewport.scale,
        )
        return clamp(heldTo(moved, page.rect, viewWidthPx, viewHeightPx), layout, viewWidthPx, viewHeightPx)
    }

    /** Moves the view no further than it takes to have nothing but [rect] in it, or all of it in the middle. */
    private fun heldTo(viewport: Viewport, rect: RectPt, viewWidthPx: Float, viewHeightPx: Float): Viewport {
        val margin = FIT_MARGIN_PX / viewport.scale
        return viewport.copy(
            offsetXPx = clampAxis(viewport.offsetXPx, viewport.scale, rect.left - margin, rect.right + margin, viewWidthPx),
            offsetYPx = clampAxis(viewport.offsetYPx, viewport.scale, rect.top - margin, rect.bottom + margin, viewHeightPx),
        )
    }

    /**
     * Moves the view so that [rect] is comfortably in it, or returns null when it already is. The zoom
     * stays unless the rectangle would not fit. [topInsetPx] is what a bar covers at the top.
     */
    fun reveal(viewport: Viewport, rect: RectPt, layout: CanvasLayout, viewWidthPx: Float, viewHeightPx: Float, topInsetPx: Float = 0f): Viewport? {
        val margin = minOf(REVEAL_MARGIN_PX, viewWidthPx / 8f, viewHeightPx / 8f)
        val on = viewport.toScreenRect(rect)
        if (on.left >= margin && on.right <= viewWidthPx - margin && on.top >= topInsetPx + margin && on.bottom <= viewHeightPx - margin) return null
        val room = viewWidthPx - 2 * margin
        val scale = if (rect.width * viewport.scale <= room) viewport.scale else viewport.allowed(room / rect.width)
        val moved = viewport.copy(scale = scale).centredOn(
            pageX = (rect.left + rect.right) / 2f,
            pageY = (rect.top + rect.bottom) / 2f - topInsetPx / 2f / scale,
            viewWidthPx = viewWidthPx,
            viewHeightPx = viewHeightPx,
        )
        return clamp(moved, layout, viewWidthPx, viewHeightPx)
    }

    /**
     * Moves the view just far enough that [rect] is in it, or returns null when it is. For the caret, which
     * must not go behind the keyboard: unlike [reveal] it neither zooms nor puts it in the middle, so the lines stay
     * where they are read for as long as there is room.
     */
    fun keepInView(viewport: Viewport, rect: RectPt, layout: CanvasLayout, viewWidthPx: Float, viewHeightPx: Float): Viewport? {
        val on = viewport.toScreenRect(rect)
        fun shift(start: Float, end: Float, extent: Float): Float {
            val margin = minOf(REVEAL_MARGIN_PX, extent / 8f)
            return if (start < margin) margin - start else if (end > extent - margin) maxOf(extent - margin - end, margin - start) else 0f
        }
        val x = shift(on.left, on.right, viewWidthPx)
        val y = shift(on.top, on.bottom, viewHeightPx)
        if (x == 0f && y == 0f) return null
        return clamp(viewport.translatedBy(x, y), layout, viewWidthPx, viewHeightPx).takeIf { it != viewport }
    }

    /** How near the edge of the view a thing gone to may be before the view moves for it. */
    private const val REVEAL_MARGIN_PX = 48f

    /** Zooms an arbitrary canvas rectangle to fill the view. Used by "zoom to selection". */
    fun fitRect(
        rect: RectPt,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
        marginPx: Float = FIT_MARGIN_PX,
    ): Viewport {
        val limits = ZoomLimits.forMode(layout.mode)
        val width = rect.width.coerceAtLeast(1f)
        val height = rect.height.coerceAtLeast(1f)
        val usableWidth = (viewWidthPx - 2 * marginPx).coerceAtLeast(1f)
        val usableHeight = (viewHeightPx - 2 * marginPx).coerceAtLeast(1f)
        val scale = limits.clamp(minOf(usableWidth / width, usableHeight / height))
        val viewport = Viewport(scale = scale, limits = limits).centredOn(
            pageX = (rect.left + rect.right) / 2f,
            pageY = (rect.top + rect.bottom) / 2f,
            viewWidthPx = viewWidthPx,
            viewHeightPx = viewHeightPx,
        )
        return clamp(viewport, layout, viewWidthPx, viewHeightPx)
    }

    /**
     * Back to 100%, keeping whatever was in the middle of the screen in the middle of the screen.
     *
     * The spec's double-tap gesture. Anchoring on the centre rather than on the tap means a
     * double-tap to "get back to normal" does not also throw the view somewhere else.
     */
    fun resetZoom(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport = clamp(
        viewport.scaledAbout(viewWidthPx / 2f, viewHeightPx / 2f, 1f),
        layout,
        viewWidthPx,
        viewHeightPx,
    )

    /** One zoom step in or out, about the middle of the view. */
    fun zoomStep(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
        factor: Float = ZOOM_STEP,
    ): Viewport = clamp(
        viewport.zoomedAbout(viewWidthPx / 2f, viewHeightPx / 2f, factor),
        layout,
        viewWidthPx,
        viewHeightPx,
    )

    /**
     * Brings the ink back into view, or null when there is nothing to do.
     *
     * Only offered when the viewport is genuinely empty: on an unbounded canvas it is easy to pan
     * into nothing and have no idea which way to go back, and the answer has to be one tap. Null
     * rather than a no-op viewport so the UI can hide the button instead of offering a dead one.
     */
    fun jumpToContent(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport? {
        // Pages are fixed and cannot be lost, and their content is measured per page, not in the
        // canvas coordinates the viewport is in.
        if (layout.mode == CanvasMode.PAGED) return null
        // Everything written, not just the ink: a screen of typed text is not an empty screen.
        val content = layout.written ?: return null
        val visible = viewport.visiblePageRect(viewWidthPx, viewHeightPx)
        if (content.intersects(visible)) return null
        return viewport.centredOn(
            pageX = (content.left + content.right) / 2f,
            pageY = (content.top + content.bottom) / 2f,
            viewWidthPx = viewWidthPx,
            viewHeightPx = viewHeightPx,
        )
    }

    /**
     * Where a flick should settle when the note turns one page at a time.
     *
     * Null for every other navigation style, so the caller does not have to know which modes snap.
     */
    fun snapToNearestPage(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport? {
        if (layout.mode != CanvasMode.PAGED) return null
        if (layout.navigation != PageNavigation.ONE_PAGE_AT_A_TIME) return null
        val visible = viewport.visiblePageRect(viewWidthPx, viewHeightPx)
        val page = layout.pageNearestTo(visible) ?: return null
        // Locked, a page may be larger than the screen, and then any part of it is a place to rest.
        if (viewport.zoomLocked) return clamp(heldTo(viewport, page.rect, viewWidthPx, viewHeightPx), layout, viewWidthPx, viewHeightPx)
        return fitPage(layout, page.index, viewWidthPx, viewHeightPx)
    }

    /** Steps forward or back by whole pages. Null when there is no such page. */
    fun stepPage(
        viewport: Viewport,
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
        delta: Int,
    ): Viewport? {
        val visible = viewport.visiblePageRect(viewWidthPx, viewHeightPx)
        val current = layout.pageNearestTo(visible) ?: return null
        val target = current.index + delta
        if (target !in layout.pages.indices) return null
        return goToPage(viewport, layout, target, viewWidthPx, viewHeightPx)
    }

    /** A sensible viewport for a note that has just been opened. */
    fun initial(
        layout: CanvasLayout,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport = when (layout.mode) {
        // An infinite canvas has no width to fit, so it opens at 100% over the content - or over
        // the origin when there is none, which is where the first stroke will land.
        CanvasMode.INFINITE_CANVAS -> {
            val content = layout.written
            val limits = ZoomLimits.CANVAS
            if (content == null) {
                Viewport(scale = 1f, limits = limits)
                    .centredOn(0f, 0f, viewWidthPx, viewHeightPx)
            } else {
                Viewport(scale = 1f, limits = limits).centredOn(
                    pageX = (content.left + content.right) / 2f,
                    pageY = content.top + viewHeightPx / 2f,
                    viewWidthPx = viewWidthPx,
                    viewHeightPx = viewHeightPx,
                )
            }
        }

        CanvasMode.PAGED, CanvasMode.INFINITE_SCROLL ->
            fitWidth(layout, viewWidthPx, viewHeightPx)
    }

    /** One press of a zoom button, or one notch of a scroll wheel with Ctrl held. */
    const val ZOOM_STEP: Float = 1.25f
}
