package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.ink.InkSample
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.tools.PointerTool

/**
 * Reads a [CanvasEvent] the way an ink app has to.
 *
 * ## Historical samples are not optional
 *
 * Android batches pointer samples: one `ACTION_MOVE` can carry a dozen positions in its history,
 * and a digitiser reporting at 240 Hz on a 120 Hz display means roughly half of every stroke lives
 * there. Reading only the current position throws that away, and the result is visibly faceted
 * handwriting. [inkSamplesFrom] returns the history and the current sample together, in order.
 *
 * ## Tilt and orientation come from axes, not from the basics
 *
 * Pressure has a first-class getter; tilt and orientation have to be read as axes, and only a real
 * stylus reports them. They are returned as null when absent rather than as zero, so a stored
 * stroke never claims a measurement that was never taken.
 */
object PointerMapping {

    fun toolTypeOf(event: CanvasEvent, pointerIndex: Int): PointerTool =
        when (event.getToolType(pointerIndex)) {
            Pointers.TOOL_TYPE_STYLUS -> PointerTool.STYLUS
            Pointers.TOOL_TYPE_ERASER -> PointerTool.ERASER_TIP
            Pointers.TOOL_TYPE_FINGER -> PointerTool.FINGER
            Pointers.TOOL_TYPE_MOUSE -> PointerTool.MOUSE
            Pointers.TOOL_TYPE_PALM -> PointerTool.PALM
            else -> PointerTool.UNKNOWN
        }

    /** True while the S Pen's side button is held. Works on any stylus reporting a barrel button. */
    fun isStylusButtonDown(event: CanvasEvent): Boolean =
        event.buttonState and
            (Pointers.BUTTON_STYLUS_PRIMARY or Pointers.BUTTON_STYLUS_SECONDARY) != 0

    /**
     * Every sample this event carries for one pointer, oldest first, in page points.
     *
     * The batched history comes first and the current position last, which is the order they were
     * measured in.
     */
    fun inkSamplesFrom(
        event: CanvasEvent,
        pointerIndex: Int,
        viewport: Viewport,
        reportsStylusAxes: Boolean,
    ): List<InkSample> {
        val samples = ArrayList<InkSample>(event.historySize + 1)
        for (position in 0 until event.historySize) {
            samples += InkSample(
                x = viewport.toPageX(event.getHistoricalX(pointerIndex, position)),
                y = viewport.toPageY(event.getHistoricalY(pointerIndex, position)),
                pressure = event.getHistoricalPressure(pointerIndex, position)
                    .takeIf { reportsStylusAxes },
                tilt = if (reportsStylusAxes) {
                    event.getHistoricalTilt(pointerIndex, position)
                } else {
                    null
                },
                orientation = if (reportsStylusAxes) {
                    event.getHistoricalOrientation(pointerIndex, position)
                } else {
                    null
                },
                timeMillis = event.getHistoricalEventTime(position),
            )
        }
        samples += currentSample(event, pointerIndex, viewport, reportsStylusAxes)
        return samples
    }

    fun currentSample(
        event: CanvasEvent,
        pointerIndex: Int,
        viewport: Viewport,
        reportsStylusAxes: Boolean,
    ): InkSample = InkSample(
        x = viewport.toPageX(event.getX(pointerIndex)),
        y = viewport.toPageY(event.getY(pointerIndex)),
        pressure = event.getPressure(pointerIndex).takeIf { reportsStylusAxes },
        tilt = if (reportsStylusAxes) {
            event.getTilt(pointerIndex)
        } else {
            null
        },
        orientation = if (reportsStylusAxes) event.getOrientation(pointerIndex) else null,
        timeMillis = event.eventTime,
    )

    /**
     * Whether this pointer's pressure and tilt are worth storing.
     *
     * A finger reports a constant 1.0 "pressure" that means nothing, and a mouse reports 1.0 while
     * a button is down. Recording either as a measurement would make a finger-drawn stroke
     * indistinguishable from one drawn with a pen pressed flat.
     */
    fun reportsStylusAxes(tool: PointerTool): Boolean =
        tool == PointerTool.STYLUS || tool == PointerTool.ERASER_TIP

    /** Index of the pointer that went down or up in this event. */
    fun actionPointerIndex(event: CanvasEvent): Int = event.actionIndex

    /** Whether the gesture should be abandoned rather than committed. */
    fun isCancel(event: CanvasEvent): Boolean = event.actionMasked == Pointers.ACTION_CANCEL
}
