package com.example.noteapp.ui.note.ink

import androidx.compose.ui.Modifier

/**
 * Something fingers, a pen or a mouse did on the canvas: Android's own event there, and one with the same
 * things in it elsewhere. By the names Android has for them, so nothing is copied on the way of the pen.
 */
expect class CanvasEvent

expect val CanvasEvent.actionMasked: Int
expect val CanvasEvent.actionIndex: Int
expect val CanvasEvent.pointerCount: Int
expect val CanvasEvent.eventTime: Long
expect val CanvasEvent.buttonState: Int

/** How many earlier samples the event brings with it, oldest first. */
expect val CanvasEvent.historySize: Int

expect fun CanvasEvent.getPointerId(index: Int): Int
expect fun CanvasEvent.findPointerIndex(id: Int): Int
expect fun CanvasEvent.getToolType(index: Int): Int
expect fun CanvasEvent.getX(index: Int): Float
expect fun CanvasEvent.getY(index: Int): Float
expect fun CanvasEvent.getPressure(index: Int): Float
expect fun CanvasEvent.getOrientation(index: Int): Float
expect fun CanvasEvent.getTilt(index: Int): Float
expect fun CanvasEvent.getHistoricalX(index: Int, position: Int): Float
expect fun CanvasEvent.getHistoricalY(index: Int, position: Int): Float
expect fun CanvasEvent.getHistoricalPressure(index: Int, position: Int): Float
expect fun CanvasEvent.getHistoricalOrientation(index: Int, position: Int): Float
expect fun CanvasEvent.getHistoricalTilt(index: Int, position: Int): Float
expect fun CanvasEvent.getHistoricalEventTime(position: Int): Long

/** Gives everything that happens on this to [handle], which says whether it took it. */
expect fun Modifier.canvasEvents(handle: (CanvasEvent) -> Boolean): Modifier

/** The numbers in an event, which are Android's. */
object Pointers {
    const val ACTION_DOWN = 0
    const val ACTION_UP = 1
    const val ACTION_MOVE = 2
    const val ACTION_CANCEL = 3
    const val ACTION_POINTER_DOWN = 5
    const val ACTION_POINTER_UP = 6
    const val ACTION_HOVER_MOVE = 7
    const val ACTION_HOVER_ENTER = 9
    const val ACTION_HOVER_EXIT = 10
    const val ACTION_BUTTON_PRESS = 11
    const val ACTION_BUTTON_RELEASE = 12

    // The numbers that are not Android's. An Apple Pencil was tapped twice on its side.
    const val ACTION_PEN_TAPPED = 200

    /** It is squeezed from now on. */
    const val ACTION_PEN_SQUEEZED = 201

    /** It was let go. */
    const val ACTION_PEN_LET_GO = 202

    /** The squeeze came to nothing, or the app was left during it. */
    const val ACTION_PEN_SQUEEZE_LOST = 203

    const val TOOL_TYPE_FINGER = 1
    const val TOOL_TYPE_STYLUS = 2
    const val TOOL_TYPE_MOUSE = 3
    const val TOOL_TYPE_ERASER = 4

    /** Reported from Android 13; no older release sends it. */
    const val TOOL_TYPE_PALM = 5

    const val BUTTON_STYLUS_PRIMARY = 1 shl 5
    const val BUTTON_STYLUS_SECONDARY = 1 shl 6
}
