package com.example.noteapp.ui.workspace

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.noteapp.core.workspace.SplitAxis
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlin.math.roundToInt

/**
 * Two things sharing a rectangle, with a draggable divider between them.
 *
 * Separated from the pane tree so that the one piece of arithmetic in this layout - a drag in
 * pixels becoming a fraction of the container - can be tested. The rest of the tree is recursion
 * over a model that is already tested; this is the part that could be wrong in a way only a screen
 * would show.
 *
 * The divider reports a *fraction* rather than a width, so the proportion a user chose survives a
 * rotation or a resized multi-window pane. Clamping belongs to the model
 * ([com.example.noteapp.core.workspace.WorkspacePolicy]), not here, so that a dragged divider and a
 * restored session cannot disagree about how small a pane may be.
 */
@Composable
fun SplitPaneLayout(
    axis: SplitAxis,
    fraction: Float,
    onFractionChange: (Float) -> Unit,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    /**
     * A tap on the divider: swap the two panes round.
     *
     * The divider is the only thing on screen that belongs to *both* panes, so it is where a
     * gesture about their arrangement belongs - and a tap is free, because the divider's other
     * gesture is a drag.
     */
    onSwap: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val extentPx = with(density) {
            if (axis == SplitAxis.ROW) maxWidth.toPx() else maxHeight.toPx()
        }
        // A weight of zero throws, and a fraction of zero or one is reachable by dragging the
        // divider off the end: the model clamps to something far more generous
        // (WorkspacePolicy.minFraction), but relying on a clamp two layers away to keep a layout
        // from crashing is not a thing to rely on. This refuses *only* zero; how small a pane may
        // actually be is still the model's decision.
        val safe = fraction.coerceIn(MIN_WEIGHT, 1f - MIN_WEIGHT)
        val onDrag: (Float) -> Unit = { delta ->
            if (extentPx > 0f) onFractionChange(safe + delta / extentPx)
        }
        val said = "${(safe * 100).roundToInt()} %"
        val tapToSwap = Modifier
            .semantics {
                contentDescription = appText(Res.string.panes_divider)
                stateDescription = said
                role = Role.Button
                onClick(appText(Res.string.panes_swap)) { onSwap(); true }
                progressBarRangeInfo = ProgressBarRangeInfo(safe, 0f..1f)
                setProgress { onFractionChange(it); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onSwap() })
            }

        if (axis == SplitAxis.ROW) {
            Row(modifier = Modifier.fillMaxSize()) {
                first(Modifier.weight(safe).fillMaxHeight())
                Box(
                    modifier = Modifier.zIndex(1f).fillMaxHeight().width(DIVIDER_THICKNESS).background(MaterialTheme.colorScheme.outlineVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .testTag(DIVIDER_TAG)
                            .fillMaxHeight()
                            .requiredWidth(DIVIDER_GRIP)
                            .then(tapToSwap)
                            .draggable(orientation = Orientation.Horizontal, state = rememberDraggableState(onDelta = onDrag)),
                    )
                }
                second(Modifier.weight(1f - safe).fillMaxHeight())
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                first(Modifier.weight(safe).fillMaxWidth())
                Box(
                    modifier = Modifier.zIndex(1f).fillMaxWidth().height(DIVIDER_THICKNESS).background(MaterialTheme.colorScheme.outlineVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .testTag(DIVIDER_TAG)
                            .fillMaxWidth()
                            .requiredHeight(DIVIDER_GRIP)
                            .then(tapToSwap)
                            .draggable(orientation = Orientation.Vertical, state = rememberDraggableState(onDelta = onDrag)),
                    )
                }
                second(Modifier.weight(1f - safe).fillMaxWidth())
            }
        }
    }
}

val DIVIDER_THICKNESS = 6.dp

/** How wide it is for a finger. One that comes down just beside the line would draw on the paper otherwise. */
internal val DIVIDER_GRIP = 24.dp

/** The least weight a child may have. Not a policy - just more than zero, which throws. */
private const val MIN_WEIGHT = 0.01f

internal const val DIVIDER_TAG = "pane-divider"
