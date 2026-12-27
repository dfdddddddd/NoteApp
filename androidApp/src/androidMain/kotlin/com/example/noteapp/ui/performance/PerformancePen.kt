package com.example.noteapp.ui.performance

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import kotlin.math.sin

/**
 * A pen that writes by itself, for timing: a wavy line, a short pause, the next line. What it sends to
 * [view] is what a real one does, so everything a real one sets off is timed with it.
 */
internal class PerformancePen(private val view: View, private val widthPx: Float, private val heightPx: Float, private val pace: Float) {

    /** What each lift of the pen took until the stroke was in the note. */
    val lifting = mutableListOf<Long>()
    private var line = -1
    private var downAt = 0L
    private var isDown = false
    private var x = 0f
    private var y = 0f

    /** Where the pen is [seconds] after it began. */
    fun at(seconds: Float) {
        val lasts = (WRITING_SECONDS + PAUSE_SECONDS) * pace
        val now = (seconds / lasts).toInt()
        val done = (seconds - now * lasts) / (WRITING_SECONDS * pace)
        if (now != line || done > 1f) lift()
        if (done > 1f) return
        x = widthPx * (0.3f + 0.4f * done)
        y = heightPx * (0.25f + 0.05f * (now % 10)) + 12f * sin(done * 40f)
        if (!isDown) {
            line = now
            isDown = true
            downAt = SystemClock.uptimeMillis()
            send(MotionEvent.ACTION_DOWN)
        } else {
            send(MotionEvent.ACTION_MOVE)
        }
    }

    fun lift() {
        if (!isDown) return
        isDown = false
        val before = System.nanoTime()
        send(MotionEvent.ACTION_UP)
        lifting += System.nanoTime() - before
    }

    private fun send(action: Int) {
        val pointer = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS }
        val at = MotionEvent.PointerCoords().apply { x = this@PerformancePen.x; y = this@PerformancePen.y; pressure = 0.5f; size = 1f }
        val event = MotionEvent.obtain(
            downAt, SystemClock.uptimeMillis(), action, 1, arrayOf(pointer), arrayOf(at), 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_STYLUS, 0,
        )
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private companion object {
        const val WRITING_SECONDS = 0.45f
        const val PAUSE_SECONDS = 0.15f
    }
}
