package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.tools.ToolbarPosition
import com.example.noteapp.core.tools.ToolbarSettings
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.MenuRow
import kotlin.math.min
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.stringResource

const val TOOLBAR_HANDLE_TAG: String = "toolbar-handle"
const val TOOLBAR_TAG: String = "toolbar"

/**
 * A page with its toolbar at the edge the user chose, or over it anywhere: a bar that is always at the bottom
 * is always under the hand on a phone, and far from it on a tablet.
 *
 * One layout for all of it, so that moving the bar measures the canvas anew and does not make another one, which
 * would lose the place in the note.
 */
@Composable
fun ToolbarDock(
    settings: ToolbarSettings,
    onChange: (ToolbarSettings) -> Unit,
    /** The bar, taken by its handle. Null while there is another one elsewhere, and the page has all the room. */
    bar: (@Composable (handle: @Composable () -> Unit, shape: Shape) -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    /** Where the finger is that is moving it. */
    var finger by remember { mutableStateOf<Offset?>(null) }
    val now by rememberUpdatedState(settings)
    val change by rememberUpdatedState(onChange)
    val dock = remember { Holder<LayoutCoordinates>() }
    val grip = remember { Holder<LayoutCoordinates>() }
    val isLoose = finger != null || settings.position == ToolbarPosition.FLOATING
    val highlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)

    val handle: @Composable () -> Unit = {
        var isOpen by remember { mutableStateOf(false) }
        val name = stringResource(Res.string.toolbar_move)
        val colour = MaterialTheme.colorScheme.onSurfaceVariant
        Box(
            Modifier.size(48.dp).onGloballyPositioned { grip.value = it }
                .pointerInput(Unit) {
                    // The handle goes along with the finger, so how far it moved on the handle says nothing.
                    fun inDock(at: Offset) = grip.value?.let { dock.value?.localPositionOf(it, at) }
                    detectDragGestures(
                        onDragStart = { finger = inDock(it) },
                        onDragCancel = { finger = null },
                        onDragEnd = {
                            val at = finger; val room = dock.value?.size
                            finger = null
                            if (at != null && room != null) change(now.droppedAt(at.x, at.y, room.width.toFloat(), room.height.toFloat(), SNAP.toPx()))
                        },
                    ) { event, _ -> event.consume(); finger = inDock(event.position) }
                }
                .clickable(role = Role.Button) { isOpen = true }
                .semantics { contentDescription = name }
                .testTag(TOOLBAR_HANDLE_TAG),
            Alignment.Center,
        ) {
            Canvas(Modifier.size(18.dp)) {
                for (x in 0..1) for (y in 0..2) drawCircle(colour, 1.6.dp.toPx(), Offset(size.width * (0.3f + 0.4f * x), size.height * (0.15f + 0.35f * y)))
            }
            // Without dragging, which not every hand can.
            AppMenu(isOpen, { isOpen = false }) {
                for ((position, label) in PLACES) MenuRow(
                    stringResource(label), { isOpen = false; onChange(settings.at(position)) },
                    trailing = if (position == settings.position) Res.drawable.ic_check else null,
                )
            }
        }
    }

    Layout(
        content = {
            Box { content() }
            Box(if (bar == null) Modifier else Modifier.testTag(TOOLBAR_TAG), propagateMinConstraints = true) { bar?.invoke(handle, if (isLoose) RoundedCornerShape(16.dp) else RectangleShape) }
        },
        modifier = modifier.onGloballyPositioned { dock.value = it }.drawWithContent {
            drawContent()
            // Where it would go if it were let go now.
            val at = finger ?: return@drawWithContent
            val edge = ToolbarSettings.edgeNear(at.x, at.y, size.width, size.height, SNAP.toPx()) ?: return@drawWithContent
            val thick = TOOLBAR_THICKNESS.toPx()
            when (edge) {
                ToolbarPosition.TOP -> drawRect(highlight, Offset.Zero, Size(size.width, thick))
                ToolbarPosition.LEFT -> drawRect(highlight, Offset.Zero, Size(thick, size.height))
                ToolbarPosition.RIGHT -> drawRect(highlight, Offset(size.width - thick, 0f), Size(thick, size.height))
                else -> drawRect(highlight, Offset(0f, size.height - thick), Size(size.width, thick))
            }
        },
    ) { (page, tools), room ->
        val width = room.maxWidth; val height = room.maxHeight
        val gap = 8.dp.roundToPx()
        val isUpright = settings.isUpright
        val longest = (if (min(width, height) < LARGE.roundToPx()) LOOSE_LENGTH else LOOSE_LENGTH_LARGE).roundToPx()
        val barPlaceable = tools.measure(
            when {
                isLoose && isUpright -> Constraints(maxWidth = width, maxHeight = min(longest, (height - 2 * gap).coerceAtLeast(0)))
                isLoose -> Constraints(maxWidth = min(longest, (width - 2 * gap).coerceAtLeast(0)), maxHeight = height)
                isUpright -> Constraints(maxWidth = width, minHeight = height, maxHeight = height)
                else -> Constraints(minWidth = width, maxWidth = width, maxHeight = height)
            },
        )
        val takenX = if (bar == null) 0 else if (settings.position == ToolbarPosition.LEFT || settings.position == ToolbarPosition.RIGHT) TOOLBAR_THICKNESS.roundToPx() else 0
        val takenY = if (bar == null) 0 else if (settings.position == ToolbarPosition.TOP || settings.position == ToolbarPosition.BOTTOM) TOOLBAR_THICKNESS.roundToPx() else 0
        // It keeps the room it had until it is let go: the page is not to be laid out at every step of the finger.
        val pagePlaceable = page.measure(Constraints.fixed((width - takenX).coerceAtLeast(0), (height - takenY).coerceAtLeast(0)))
        // A standing one that is let go stays above the zoom bar, which it would cover the middle of.
        val kept = if (isLoose && isUpright && finger == null) ZOOM_BAR_ROOM.roundToPx() else 0
        val spareX = (width - barPlaceable.width).coerceAtLeast(0); val spareY = (height - barPlaceable.height - kept).coerceAtLeast(0)
        layout(width, height) {
            pagePlaceable.place(if (settings.position == ToolbarPosition.LEFT) takenX else 0, if (settings.position == ToolbarPosition.TOP) takenY else 0)
            val at = finger ?: Offset(settings.x * width, settings.y * height)
            val half = 24.dp.toPx()
            val x = when {
                isLoose -> (at.x - half).roundToInt().coerceIn(0, spareX)
                settings.position == ToolbarPosition.RIGHT -> spareX
                else -> 0
            }
            val y = when {
                isLoose -> (at.y - half).roundToInt().coerceIn(0, spareY)
                settings.position == ToolbarPosition.BOTTOM -> spareY
                else -> 0
            }
            barPlaceable.place(x, y)
        }
    }
}

private class Holder<T> { var value: T? = null }

private val PLACES = listOf(
    ToolbarPosition.BOTTOM to Res.string.toolbar_bottom, ToolbarPosition.TOP to Res.string.toolbar_top,
    ToolbarPosition.LEFT to Res.string.toolbar_left, ToolbarPosition.RIGHT to Res.string.toolbar_right,
    ToolbarPosition.FLOATING to Res.string.toolbar_floating,
)

/** How near to an edge the finger lets go of it for the edge to take it. */
private val SNAP = 52.dp

/** A floating one is this long at most, so that there is paper left to move it over. */
private val LOOSE_LENGTH = 268.dp
private val LOOSE_LENGTH_LARGE = 520.dp
private val LARGE = 560.dp

/** The zoom bar at the bottom of the page, with its margins. */
private val ZOOM_BAR_ROOM = 76.dp
