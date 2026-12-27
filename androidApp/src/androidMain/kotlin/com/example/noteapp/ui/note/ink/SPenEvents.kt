package com.example.noteapp.ui.note.ink

import android.view.MotionEvent

/**
 * Samsung's own names for a touch made while the S Pen's side button is held.
 *
 * Many Samsung devices do not report such a touch as `ACTION_DOWN`, `ACTION_MOVE` and `ACTION_UP`
 * but as four actions of their own, which Android knows nothing about. Everything that dispatches
 * by action drops them - Compose included - so holding the button made the pen do nothing at all.
 *
 * [standard] turns such an event into the ordinary one with the button marked as held, which is
 * what other devices, and other versions of Samsung's Android, send in the first place. The
 * activity does it before anybody else sees the event, so nothing past that point has to know.
 */
object SPenEvents {
    // Undocumented; the same values are in Samsung's own Chromium port (SPenSupport.java).
    const val ACTION_PEN_DOWN: Int = 211
    const val ACTION_PEN_UP: Int = 212
    const val ACTION_PEN_MOVE: Int = 213
    const val ACTION_PEN_CANCEL: Int = 214

    /** The ordinary form of a Samsung pen event, for the caller to recycle; null for any other event. */
    fun standard(event: MotionEvent): MotionEvent? {
        val action = when (event.actionMasked) {
            ACTION_PEN_DOWN -> MotionEvent.ACTION_DOWN
            ACTION_PEN_UP -> MotionEvent.ACTION_UP
            ACTION_PEN_MOVE -> MotionEvent.ACTION_MOVE
            ACTION_PEN_CANCEL -> MotionEvent.ACTION_CANCEL
            else -> return null
        }
        if (PointerMapping.isStylusButtonDown(event)) {
            return MotionEvent.obtain(event).also { it.action = action }
        }
        return withButtonHeld(event, action)
    }

    /** The button state of an event cannot be changed, so one without it is built again, history and all. */
    private fun withButtonHeld(event: MotionEvent, action: Int): MotionEvent {
        val count = event.pointerCount
        val properties = Array(count) { MotionEvent.PointerProperties().also { p -> event.getPointerProperties(it, p) } }
        fun coordsAt(position: Int) = Array(count) {
            MotionEvent.PointerCoords().also { c ->
                if (position < event.historySize) event.getHistoricalPointerCoords(it, position, c) else event.getPointerCoords(it, c)
            }
        }
        fun timeAt(position: Int) =
            if (position < event.historySize) event.getHistoricalEventTime(position) else event.eventTime

        val copy = MotionEvent.obtain(
            event.downTime, timeAt(0), action, count, properties, coordsAt(0), event.metaState,
            event.buttonState or MotionEvent.BUTTON_STYLUS_PRIMARY,
            event.xPrecision, event.yPrecision, event.deviceId, event.edgeFlags, event.source, event.flags,
        )
        for (position in 1..event.historySize) copy.addBatch(timeAt(position), coordsAt(position), event.metaState)
        return copy
    }
}
