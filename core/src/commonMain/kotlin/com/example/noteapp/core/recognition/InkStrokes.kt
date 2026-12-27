package com.example.noteapp.core.recognition

import com.example.noteapp.core.ink.LoadedStroke

/**
 * A loaded stroke as a recogniser wants it.
 *
 * Positions are the stroke's *drawn* ones (a moved or resized stroke is read where and how big it
 * now is). Times are the digitiser's offsets from the stroke start, or an even spread over 10 ms a
 * sample when the device reported none, so a recogniser that expects time still gets a plausible
 * pace.
 */
fun LoadedStroke.toInkStroke(): InkStroke {
    val offsets = points.timeOffsetsMillis
    val times = LongArray(points.size) { i -> offsets?.get(i)?.toLong() ?: (i * FALLBACK_STEP_MILLIS) }
    return InkStroke(id.value, points.x, points.y, times)
}

private const val FALLBACK_STEP_MILLIS = 10L

/**
 * The strokes worth reading: not the highlighter, which marks text rather than writing it.
 * Document order is kept - recognisers read in the order the pen moved.
 */
fun List<LoadedStroke>.forRecognition(): List<InkStroke> =
    filterNot { it.drawsBeneathInk || it.brush.isTape }.map { it.toInkStroke() }
