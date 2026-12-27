package com.example.noteapp.core.canvas

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport

/**
 * The mapping between a minimap overlay and the canvas it summarises.
 *
 * Aspect ratio is preserved and the content is centred in the box, so the minimap is a scale model
 * of the note rather than a stretched one - a mind map that is wide and short has to *look* wide
 * and short, or the overview is misleading.
 */
data class MinimapProjection(
    /** The canvas rectangle the minimap covers. */
    val content: RectPt,
    val widthPx: Float,
    val heightPx: Float,
    /** Minimap pixels per canvas point. */
    val scale: Float,
    val offsetXPx: Float,
    val offsetYPx: Float,
) {
    fun toMinimapX(canvasX: Float): Float = (canvasX - content.left) * scale + offsetXPx

    fun toMinimapY(canvasY: Float): Float = (canvasY - content.top) * scale + offsetYPx

    fun toCanvasX(minimapXPx: Float): Float = (minimapXPx - offsetXPx) / scale + content.left

    fun toCanvasY(minimapYPx: Float): Float = (minimapYPx - offsetYPx) / scale + content.top

    fun toMinimapRect(rect: RectPt): RectPt = RectPt(
        left = toMinimapX(rect.left),
        top = toMinimapY(rect.top),
        right = toMinimapX(rect.right),
        bottom = toMinimapY(rect.bottom),
    )

    /**
     * Where the current view sits, as a box to draw on the minimap.
     *
     * Clamped to the minimap's own edges: panning past the content would otherwise draw the
     * indicator outside the overlay, which looks like a rendering fault rather than like being
     * off the edge of the note.
     */
    fun viewportBox(viewport: Viewport, viewWidthPx: Float, viewHeightPx: Float): RectPt {
        val visible = toMinimapRect(viewport.visiblePageRect(viewWidthPx, viewHeightPx))
        return RectPt(
            left = visible.left.coerceIn(0f, widthPx),
            top = visible.top.coerceIn(0f, heightPx),
            right = visible.right.coerceIn(0f, widthPx),
            bottom = visible.bottom.coerceIn(0f, heightPx),
        )
    }
}

/**
 * The minimap the spec asks for on the infinite canvas.
 *
 * Kept as pure geometry for the usual reason: "tap the minimap and the canvas goes there" is one
 * coordinate transform composed with its inverse, and getting it subtly wrong - off by the padding,
 * or ignoring the aspect ratio - is both easy and invisible until a user taps and lands somewhere
 * else.
 */
object Minimap {

    /** Inset inside the overlay, so the content does not touch its border. */
    const val PADDING_PX: Float = 6f

    /**
     * What the minimap should show.
     *
     * Everything written or placed, *unioned with where the user is looking*. That union is the important part: on an
     * unbounded canvas you can pan far away from everything you have drawn, and a minimap that
     * showed only the ink would put the viewport indicator off its own edge at exactly the moment
     * it is needed most.
     */
    fun coverage(
        layout: CanvasLayout,
        viewport: Viewport,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): RectPt {
        val visible = viewport.visiblePageRect(viewWidthPx, viewHeightPx)
        val content = layout.written ?: layout.bounds
        val union = content.union(visible)
        // A note with a single dot in it has no extent; give it one so the projection is finite.
        return if (union.width < 1f || union.height < 1f) union.inflate(1f) else union
    }

    fun project(
        content: RectPt,
        widthPx: Float,
        heightPx: Float,
        paddingPx: Float = PADDING_PX,
    ): MinimapProjection {
        val usableWidth = (widthPx - 2 * paddingPx).coerceAtLeast(1f)
        val usableHeight = (heightPx - 2 * paddingPx).coerceAtLeast(1f)
        val contentWidth = content.width.coerceAtLeast(1f)
        val contentHeight = content.height.coerceAtLeast(1f)
        val scale = minOf(usableWidth / contentWidth, usableHeight / contentHeight)
        return MinimapProjection(
            content = content,
            widthPx = widthPx,
            heightPx = heightPx,
            scale = scale,
            offsetXPx = (widthPx - contentWidth * scale) / 2f,
            offsetYPx = (heightPx - contentHeight * scale) / 2f,
        )
    }

    /** Where the canvas should go when the minimap is tapped at this point. */
    fun viewportForTap(
        tapXPx: Float,
        tapYPx: Float,
        projection: MinimapProjection,
        viewport: Viewport,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Viewport = viewport.centredOn(
        pageX = projection.toCanvasX(tapXPx),
        pageY = projection.toCanvasY(tapYPx),
        viewWidthPx = viewWidthPx,
        viewHeightPx = viewHeightPx,
    )

    /**
     * Whether a minimap is worth showing at all.
     *
     * Only when the note is bigger than the screen. On a paged note the thumbnail sidebar is the
     * better overview - it shows page numbers and lets a page be reordered - so the minimap is for
     * the infinite canvas, which has no pages to list.
     */
    fun isUseful(
        layout: CanvasLayout,
        viewport: Viewport,
        viewWidthPx: Float,
        viewHeightPx: Float,
    ): Boolean {
        if (layout.mode != com.example.noteapp.core.doc.CanvasMode.INFINITE_CANVAS) return false
        val content = layout.written ?: return false
        val visible = viewport.visiblePageRect(viewWidthPx, viewHeightPx)
        return content.width > visible.width || content.height > visible.height ||
            !content.intersects(visible)
    }
}
