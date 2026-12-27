package com.example.noteapp.ui.note.ink

import android.view.MotionEvent
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter

actual typealias CanvasEvent = MotionEvent

actual val CanvasEvent.actionMasked: Int get() = getActionMasked()
actual val CanvasEvent.actionIndex: Int get() = getActionIndex()
actual val CanvasEvent.pointerCount: Int get() = getPointerCount()
actual val CanvasEvent.eventTime: Long get() = getEventTime()
actual val CanvasEvent.buttonState: Int get() = getButtonState()
actual val CanvasEvent.historySize: Int get() = getHistorySize()

actual fun CanvasEvent.getPointerId(index: Int): Int = (this as MotionEvent).getPointerId(index)
actual fun CanvasEvent.findPointerIndex(id: Int): Int = (this as MotionEvent).findPointerIndex(id)
actual fun CanvasEvent.getToolType(index: Int): Int = (this as MotionEvent).getToolType(index)
actual fun CanvasEvent.getX(index: Int): Float = (this as MotionEvent).getX(index)
actual fun CanvasEvent.getY(index: Int): Float = (this as MotionEvent).getY(index)
actual fun CanvasEvent.getPressure(index: Int): Float = (this as MotionEvent).getPressure(index)
actual fun CanvasEvent.getOrientation(index: Int): Float = (this as MotionEvent).getOrientation(index)
actual fun CanvasEvent.getTilt(index: Int): Float = getAxisValue(MotionEvent.AXIS_TILT, index)
actual fun CanvasEvent.getHistoricalX(index: Int, position: Int): Float = (this as MotionEvent).getHistoricalX(index, position)
actual fun CanvasEvent.getHistoricalY(index: Int, position: Int): Float = (this as MotionEvent).getHistoricalY(index, position)
actual fun CanvasEvent.getHistoricalPressure(index: Int, position: Int): Float = (this as MotionEvent).getHistoricalPressure(index, position)
actual fun CanvasEvent.getHistoricalOrientation(index: Int, position: Int): Float = (this as MotionEvent).getHistoricalOrientation(index, position)
actual fun CanvasEvent.getHistoricalTilt(index: Int, position: Int): Float = getHistoricalAxisValue(MotionEvent.AXIS_TILT, index, position)
actual fun CanvasEvent.getHistoricalEventTime(position: Int): Long = (this as MotionEvent).getHistoricalEventTime(position)

@OptIn(ExperimentalComposeUiApi::class)
actual fun Modifier.canvasEvents(handle: (CanvasEvent) -> Boolean): Modifier = pointerInteropFilter { handle(it) }
