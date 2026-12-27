package com.example.noteapp.ui.note.canvas

import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.CursorShape
import com.example.noteapp.core.tools.HoverTarget
import com.example.noteapp.core.tools.MouseInput
import com.example.noteapp.core.tools.Tool
import com.example.noteapp.core.tools.WheelIntent

/** Where the note is after the wheel was turned by [delta], as Compose counts it: down and right are positive. */
internal fun Viewport.turnedBy(delta: Offset, at: Offset, ctrl: Boolean, shift: Boolean): Viewport = when (MouseInput.wheel(ctrl, shift)) {
    WheelIntent.ZOOM -> zoomedAbout(at.x, at.y, MouseInput.zoomFactorFor(-delta.y))
    // Some systems have already made it sideways when Shift is held, others leave that to the app.
    WheelIntent.SCROLL_HORIZONTAL -> translatedBy(MouseInput.scrollPixelsFor(if (delta.x != 0f) delta.x else delta.y), 0f)
    WheelIntent.SCROLL_VERTICAL -> translatedBy(MouseInput.scrollPixelsFor(delta.x), MouseInput.scrollPixelsFor(delta.y))
}

/**
 * The wheel scrolls, with Ctrl it zooms where the pointer is, and dragging with the middle button moves the
 * paper. All of it is taken before the canvas sees it, so none of it can leave a mark.
 */
internal fun Modifier.mouseNavigation(state: CanvasViewportState, layout: CanvasLayout): Modifier = composed {
    val paper by rememberUpdatedState(layout)
    pointerInput(state) {
        awaitPointerEventScope {
            var dragging = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.type == PointerType.Mouse } ?: continue
                val keys = event.keyboardModifiers
                when (event.type) {
                    PointerEventType.Scroll -> state.apply(paper) { it.turnedBy(change.scrollDelta, change.position, keys.isCtrlPressed || keys.isMetaPressed, keys.isShiftPressed) }
                    PointerEventType.Press -> if (event.buttons.isTertiaryPressed) dragging = true
                }
                if (dragging) state.apply(paper) { (change.position - change.previousPosition).let { by -> it.translatedBy(by.x, by.y) } }
                if (dragging || event.type == PointerEventType.Scroll) event.changes.forEach { it.consume() }
                if (event.type == PointerEventType.Release) dragging = false
            }
        }
    }
}

/** What the pointer looks like over the canvas, so that a click holds no surprise. */
internal fun cursorOver(tool: Tool): PointerIcon = when (MouseInput.cursorFor(tool, HoverTarget.NOTHING)) {
    CursorShape.TEXT -> PointerIcon.Text
    CursorShape.CROSSHAIR -> PointerIcon.Crosshair
    CursorShape.GRAB, CursorShape.GRABBING, CursorShape.MOVE -> PointerIcon.Hand
    else -> PointerIcon.Default
}
