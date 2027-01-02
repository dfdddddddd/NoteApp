package com.example.noteapp.ui.note.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.CanvasNavigation
import com.example.noteapp.core.canvas.ZoomLimits
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.workspace.ViewAnchor
import androidx.compose.ui.unit.IntSize

/**
 * Where the note is being looked at, hoisted out of the canvas.
 *
 * The canvas is not the only thing that needs this. The minimap draws the viewport as a box and
 * moves it when tapped, the zoom controls read the percentage and change it, the thumbnail
 * sidebar jumps to a page, and the page counter in the title bar follows it. Keeping it inside the
 * canvas would mean each of those reaching back in through a callback.
 *
 * Observable, unlike [com.example.noteapp.ui.note.ink.InkController] - a pan is a handful of
 * events per second rather than hundreds, so recomposition is affordable here and the cost of the
 * alternative (a second invalidation channel) is not worth paying.
 */
class CanvasViewportState {

    var viewport by mutableStateOf<Viewport?>(null)
        private set

    /** The canvas's pixel size, known only after a layout pass. */
    var sizePx by mutableStateOf(IntSize.Zero)
        private set

    val isReady: Boolean get() = viewport != null && sizePx.width > 0

    val widthPx: Float get() = sizePx.width.toFloat()
    val heightPx: Float get() = sizePx.height.toFloat()

    fun set(viewport: Viewport) {
        this.viewport = held(viewport)
    }

    /** Whether the zoom stays as it is. It is the view's own, so it goes with the view when that is kept or left. */
    val isZoomLocked: Boolean get() = viewport?.zoomLocked == true

    fun lockZoom(locked: Boolean) {
        viewport = viewport?.copy(zoomLocked = locked)
    }

    /**
     * What [next] comes to with the zoom locked: every change of the view goes through here, and one that is a
     * change of size, such as fitting the page to the screen, is refused.
     */
    private fun held(next: Viewport): Viewport {
        val now = viewport?.takeIf { it.zoomLocked } ?: return next
        return if (next.scale == now.scale) next.copy(zoomLocked = true) else now
    }

    /** Puts back a view that was kept, with its lock. */
    fun restore(anchor: ViewAnchor, layout: CanvasLayout) {
        val current = viewport ?: return
        val kept = Viewport(scale = anchor.scale, limits = current.limits, zoomLocked = anchor.zoomLocked).centredOn(anchor.centreX, anchor.centreY, widthPx, heightPx)
        viewport = CanvasNavigation.clamp(kept, layout, widthPx, heightPx)
    }

    /**
     * Records the laid-out size, and settles the view the first time one is known.
     *
     * The first viewport cannot be computed at composition time, because fitting a page to the
     * width needs the width - and milestone 2 learned that the hard way, with a surface that
     * dropped every pointer event because its viewport had been computed before the first layout
     * pass. So nothing is assumed: the view appears, reports its size, and only then is there a
     * transform.
     */
    fun onSized(size: IntSize, layout: CanvasLayout) {
        if (size.width <= 0 || size.height <= 0) return
        val changed = size != sizePx
        sizePx = size
        val current = viewport
        if (current == null) {
            viewport = CanvasNavigation.initial(layout, widthPx, heightPx)
        } else if (changed) {
            viewport = CanvasNavigation.clamp(current, layout, widthPx, heightPx)
        }
    }

    /**
     * Keeps the view legal as the note changes under it, and gives it one if it has none.
     *
     * Clamped rather than re-fitted: a note grows while it is being written in, and re-fitting the
     * page every time a stroke extended it would move the paper under the pen.
     *
     * The second half is what makes a tab switch work. [onSized] is the only other place a first
     * viewport is computed, and Compose calls `onSizeChanged` when the size *changes* - so a
     * surface that keeps its size while the note under it changes is never told anything. Before
     * tabs that could not happen: a different note meant a new screen and therefore a first layout
     * pass. With two tabs in one pane the canvas stays exactly where it is, [reset] leaves it with
     * no transform, no size change follows, and the result is a blank page that cannot be drawn on
     * - which is what a device found. A note's layout always arrives after [reset], so this is the
     * event that can put it right.
     */
    fun reconcile(layout: CanvasLayout) {
        if (sizePx.width <= 0 || sizePx.height <= 0) return
        val current = viewport
        if (current == null) {
            viewport = CanvasNavigation.initial(layout, widthPx, heightPx)
            return
        }
        val limited = current.withLimits(ZoomLimits.forMode(layout.mode))
        viewport = CanvasNavigation.clamp(limited, layout, widthPx, heightPx)
    }

    /**
     * Starts again from scratch, for a different note.
     *
     * The size is kept: it is a property of the surface rather than of the note, and throwing it
     * away would mean nothing could compute a viewport until the surface happened to be measured
     * again. See [reconcile].
     */
    fun reset() {
        viewport = null
    }

    fun apply(layout: CanvasLayout, transform: (Viewport) -> Viewport?) {
        val current = viewport ?: return
        val next = transform(current) ?: return
        viewport = CanvasNavigation.clamp(held(next), layout, widthPx, heightPx)
    }
}
