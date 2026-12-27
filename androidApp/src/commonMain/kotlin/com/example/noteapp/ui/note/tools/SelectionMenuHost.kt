package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.ui.note.SelectionPlace
import com.example.noteapp.ui.note.canvas.CanvasInputHandler
import kotlin.math.roundToInt

/** What is selected, on the screen and in pixels. [handleTop] is where the handle that turns it sits, above it. */
internal data class SelectionOnScreen(val left: Float, val top: Float, val right: Float, val bottom: Float, val handleTop: Float)

/**
 * Where the selection's menu goes, as its top left corner: over what is selected, clear of the handle
 * that turns it, as a hand holding a pen covers what is under it. Below where there is no room above,
 * and where the handle is [far] up, as it is zoomed in. It never leaves the space between [topInset]
 * and [bottomInset], so that what is selected can be let go of wherever it has been scrolled to.
 */
internal fun placeSelectionMenu(
    at: SelectionOnScreen?, menu: IntSize, screen: IntSize,
    clearance: Float, far: Float, topInset: Float, bottomInset: Float,
): IntOffset {
    val lowest = (screen.height - bottomInset - menu.height).coerceAtLeast(topInset)
    val centre = if (at == null) screen.width / 2f else (at.left + at.right) / 2f
    val x = (centre - menu.width / 2f).coerceIn(0f, (screen.width - menu.width).coerceAtLeast(0).toFloat())
    if (at == null) return IntOffset(x.roundToInt(), topInset.roundToInt())

    val above = at.handleTop - clearance - menu.height
    val below = at.bottom + clearance
    val y = when {
        above >= topInset && (at.top - at.handleTop <= far || below > lowest) -> above
        below <= lowest -> below
        else -> topInset
    }
    return IntOffset(x.roundToInt(), y.coerceIn(topInset, lowest).roundToInt())
}

/**
 * Puts the selection's menu beside what is selected. See [placeSelectionMenu].
 *
 * The view is read as the menu is placed and not in composition, so that it follows a pan without
 * composing anything again.
 */
@Composable
internal fun SelectionMenuHost(
    place: SelectionPlace?,
    layout: CanvasLayout,
    viewportOf: () -> Viewport?,
    topInset: Dp,
    modifier: Modifier = Modifier,
    menu: @Composable () -> Unit,
) {
    Layout(menu, modifier.fillMaxSize()) { measurables, constraints ->
        val placeable = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val page = place?.let { layout.page(it.page) }
            val view = viewportOf()
            val at = if (page == null || view == null) null else page.toCanvasRect(place.bounds).let {
                SelectionOnScreen(
                    view.toScreenX(it.left), view.toScreenY(it.top), view.toScreenX(it.right), view.toScreenY(it.bottom),
                    handleTop = view.toScreenY(it.top - SelectionSession.ROTATE_HANDLE_OFFSET_POINTS),
                )
            }
            placeable.place(
                placeSelectionMenu(
                    at, IntSize(placeable.width, placeable.height), IntSize(constraints.maxWidth, constraints.maxHeight),
                    clearance = CanvasInputHandler.HANDLE_TOUCH_RADIUS_PX, far = FAR.toPx(), topInset.toPx(), BOTTOM_INSET.toPx(),
                ),
            )
        }
    }
}

private val FAR = 96.dp

/** The zoom buttons and the small map. */
private val BOTTOM_INSET = 72.dp
