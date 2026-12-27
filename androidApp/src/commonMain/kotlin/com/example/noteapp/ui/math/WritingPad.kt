package com.example.noteapp.ui.math

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.recognition.InkStroke

/** What a pen, or a finger where there is no pen, has written so far without lifting. In dp. */
private class Wet {
    val x = ArrayList<Float>()
    val y = ArrayList<Float>()
    val t = ArrayList<Long>()
    fun add(at: Offset, density: Float, time: Long) { x += at.x / density; y += at.y / density; t += time }
    fun stroke(id: String) = InkStroke(id, x.toFloatArray(), y.toFloatArray(), t.toLongArray())
}

/**
 * A sheet to write one thing on. Once a pen has touched it, fingers and the hand that rests on it do
 * nothing. Times are the device's own, so the pauses between strokes are kept too.
 */
@Composable
fun WritingPad(strokes: List<InkStroke>, onStroke: (InkStroke) -> Unit, modifier: Modifier = Modifier, ink: Color) {
    var wet by remember { mutableStateOf<Wet?>(null) }
    // The same Wet grows, so its drawing has to be told.
    var points by remember { mutableStateOf(0) }
    var penSeen by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onStroke)
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val isPen = down.type == PointerType.Stylus || down.type == PointerType.Eraser
                if (isPen) penSeen = true else if (penSeen) return@awaitEachGesture
                var pointer = down.id
                var writing = Wet().apply { add(down.position, density, down.uptimeMillis) }
                var withPen = isPen
                down.consume()
                wet = writing
                points = 1
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        // The pen comes down after the hand did: what the hand did was no writing.
                        val pen = event.changes.firstOrNull { it.pressed && !it.previousPressed && it.type == PointerType.Stylus }
                        if (pen != null && !withPen) {
                            withPen = true
                            penSeen = true
                            pointer = pen.id
                            writing = Wet().apply { add(pen.position, density, pen.uptimeMillis) }
                            wet = writing
                            pen.consume()
                            continue
                        }
                        val change = event.changes.firstOrNull { it.id == pointer } ?: break
                        for (past in change.historical) writing.add(past.position, density, past.uptimeMillis)
                        if (!change.pressed) {
                            done(writing.stroke("wet"))
                            change.consume()
                            break
                        }
                        writing.add(change.position, density, change.uptimeMillis)
                        points = writing.x.size
                        change.consume()
                    }
                } finally {
                    wet = null
                }
            }
        },
    ) {
        for (stroke in strokes) drawInk(stroke.x::get, stroke.y::get, stroke.x.size, ink)
        wet?.let { if (points > 0) drawInk(it.x::get, it.y::get, it.x.size, ink) }
    }
}

private fun DrawScope.drawInk(x: (Int) -> Float, y: (Int) -> Float, size: Int, color: Color) {
    val width = 2.4.dp.toPx()
    if (size == 1) return drawCircle(color, width * 0.7f, Offset(x(0) * density, y(0) * density))
    val path = Path().apply {
        moveTo(x(0) * density, y(0) * density)
        for (i in 1 until size) lineTo(x(i) * density, y(i) * density)
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
