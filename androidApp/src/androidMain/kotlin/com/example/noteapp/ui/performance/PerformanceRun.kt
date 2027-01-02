package com.example.noteapp.ui.performance

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.Viewport
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** One frame as the system timed it, in nanoseconds. */
data class Frame(
    /** From when it was to begin until it was done, waiting included. */
    val total: Long,
    /** What the system gave it, which can be more than one frame of the display; 0 if it does not say. */
    val allowed: Long = 0,
    /** When it was to begin. */
    val at: Long = 0,
    /** Working out what to draw, on the app's own thread. */
    val app: Long = 0,
    /** Handing the drawing over to the graphics chip. */
    val drawing: Long = 0,
    /** The graphics chip drawing it; 0 if the system does not say. */
    val chip: Long = 0,
)

/** How long frames took, in milliseconds. */
data class FrameTimes(
    val frames: Int, val typical: Float, val slow: Float, val longest: Float, val lateShare: Float,
    /** Frames a second, by when they were to begin. */
    val rate: Float, val app: Float, val drawing: Float, val chip: Float,
) {
    companion object {
        /** @param frameNanos what the display gives a frame, where the system does not say. */
        fun of(reported: List<Frame>, frameNanos: Long): FrameTimes? {
            if (reported.isEmpty()) return null
            val frames = reported.eachOnce()
            fun List<Long>.at(share: Double) = sorted()[((size - 1) * share).toInt()] / 1e6f
            val totals = frames.map { it.total }
            val lasted = frames.maxOf { it.at } - frames.minOf { it.at }
            return FrameTimes(
                frames.size, totals.at(0.5), totals.at(0.95), totals.at(1.0),
                lateShare = frames.count { it.total > if (it.allowed > 0) it.allowed else frameNanos }.toFloat() / frames.size,
                rate = if (lasted > 0) (frames.size - 1) * 1e9f / lasted else 0f,
                app = frames.map { it.app }.at(0.5), drawing = frames.map { it.drawing }.at(0.5), chip = frames.map { it.chip }.at(0.5),
            )
        }
    }
}

/**
 * Some devices report a frame twice, which made twice as many a second of them. Two that were to begin at the same
 * moment are one picture on the display, there when the longer one was done. Google's JankStats leaves out the second too.
 */
private fun List<Frame>.eachOnce(): List<Frame> {
    val (timed, untimed) = partition { it.at > 0 }
    return timed.groupBy { it.at }.values.map { same -> same.maxBy { it.total } } + untimed
}

/** The middle and the longest of some times, in milliseconds. */
data class Durations(val typical: Float, val longest: Float) {
    companion object {
        fun of(nanos: List<Long>): Durations? =
            if (nanos.isEmpty()) null else nanos.sorted().let { Durations(it[it.size / 2] / 1e6f, it.last() / 1e6f) }
    }
}

/** What is done with the huge note while it is being timed. */
enum class PerformanceStep(val seconds: Float) {
    /** All of it on the screen, moved about. */
    MOVE_ALL(3f),
    /** From all of it to a reading size and back, twice. */
    ZOOM(4f),
    /** At a reading size, along the lines and down. */
    READ(3f),
    /** All of it on the screen, and written on with the pen. */
    WRITE(6f),
    ;

    /** Where the canvas is looked at from, [done] of the way (0 to 1) through this. */
    fun viewportAt(done: Float, ink: RectPt, widthPx: Float, heightPx: Float): Viewport {
        val all = minOf(widthPx / ink.width, heightPx / ink.height) * 0.96f
        val turn = done * 2 * PI.toFloat()
        val scale = when (this) {
            MOVE_ALL, WRITE -> all
            ZOOM -> all * (READING_SCALE / all).pow((1 - cos(turn * 2)) / 2)
            READ -> READING_SCALE
        }
        val centreX = ink.left + ink.width * (if (this == READ) 0.5f + 0.2f * sin(turn) else 0.5f)
        val centreY = ink.top + ink.height * (if (this == READ) 0.3f + 0.4f * done else 0.5f)
        val swing = if (this == MOVE_ALL) widthPx * 0.08f else 0f
        return Viewport(
            scale,
            widthPx / 2 - centreX * scale + swing * sin(turn),
            heightPx / 2 - centreY * scale + swing * sin(turn * 2) / 2,
        )
    }

    private companion object {
        const val READING_SCALE = 2f
    }
}

/** One step measured, drawing every stroke or from pictures. */
class PerformanceResult(
    val step: PerformanceStep, val fromPictures: Boolean, val frames: FrameTimes?,
    /** Timed in the note of an ordinary size and not in the huge one. */
    val isOrdinary: Boolean,
    /** From lifting the pen until the stroke is in the note. */
    val lifting: Durations? = null,
)

/** The part of the infinite canvas the note's ink takes up. */
internal fun CanvasLayout.inkOr(fallback: RectPt): RectPt = written?.takeIf { it.width > 0 && it.height > 0 } ?: fallback
