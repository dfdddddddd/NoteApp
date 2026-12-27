package com.example.noteapp.ui.note.ink

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.MutableSharedFlow

/** One sample of one pointer. */
class PointerAt(val x: Float, val y: Float, val pressure: Float = 1f, val tilt: Float = 0f, val orientation: Float = 0f)

/** @param samples for each moment, oldest first and the present one last, where every pointer was. */
actual class CanvasEvent(
    val action: Int,
    val index: Int,
    val time: Long,
    val ids: List<Int>,
    val tools: List<Int>,
    val samples: List<List<PointerAt>>,
    val times: List<Long> = listOf(time),
    val buttons: Int = 0,
) {
    internal val now: List<PointerAt> get() = samples.last()
}

actual val CanvasEvent.actionMasked: Int get() = action
actual val CanvasEvent.actionIndex: Int get() = index
actual val CanvasEvent.pointerCount: Int get() = ids.size
actual val CanvasEvent.eventTime: Long get() = time
actual val CanvasEvent.buttonState: Int get() = buttons
actual val CanvasEvent.historySize: Int get() = samples.size - 1
actual fun CanvasEvent.getPointerId(index: Int): Int = ids[index]
actual fun CanvasEvent.findPointerIndex(id: Int): Int = ids.indexOf(id)
actual fun CanvasEvent.getToolType(index: Int): Int = tools[index]
actual fun CanvasEvent.getX(index: Int): Float = now[index].x
actual fun CanvasEvent.getY(index: Int): Float = now[index].y
actual fun CanvasEvent.getPressure(index: Int): Float = now[index].pressure
actual fun CanvasEvent.getOrientation(index: Int): Float = now[index].orientation
actual fun CanvasEvent.getTilt(index: Int): Float = now[index].tilt
actual fun CanvasEvent.getHistoricalX(index: Int, position: Int): Float = samples[position][index].x
actual fun CanvasEvent.getHistoricalY(index: Int, position: Int): Float = samples[position][index].y
actual fun CanvasEvent.getHistoricalPressure(index: Int, position: Int): Float = samples[position][index].pressure
actual fun CanvasEvent.getHistoricalOrientation(index: Int, position: Int): Float = samples[position][index].orientation
actual fun CanvasEvent.getHistoricalTilt(index: Int, position: Int): Float = samples[position][index].tilt
actual fun CanvasEvent.getHistoricalEventTime(position: Int): Long = times[position]

/** Where whoever hears of a tap on the side of a pen, or of a squeeze, says so: by one of the numbers in [Pointers]. */
internal object PenTaps {
    val all = MutableSharedFlow<Int>(extraBufferCapacity = 16)

    /** The canvases there are, the one used last at the end. With two notes side by side a tap is meant for one. */
    private val canvases = ArrayList<Any>()

    fun usedOn(canvas: Any) {
        if (canvases.lastOrNull() === canvas) return
        canvases.remove(canvas)
        canvases += canvas
    }

    fun gone(canvas: Any) { canvases.remove(canvas) }

    /** The end of a squeeze is for everyone: the pen may have gone to the other note since. */
    fun isFor(canvas: Any, action: Int): Boolean =
        action == Pointers.ACTION_PEN_LET_GO || action == Pointers.ACTION_PEN_SQUEEZE_LOST || canvases.lastOrNull() === canvas
}

actual fun Modifier.canvasEvents(handle: (CanvasEvent) -> Boolean): Modifier = composed {
    val current by rememberUpdatedState(handle)
    val me = remember { Any() }
    DisposableEffect(me) {
        PenTaps.usedOn(me)
        onDispose { PenTaps.gone(me) }
    }
    LaunchedEffect(me) { PenTaps.all.collect { if (PenTaps.isFor(me, it)) current(CanvasEvent(it, 0, 0, emptyList(), emptyList(), listOf(emptyList()))) } }
    pointerInput(Unit) {
        val reader = PointerReader()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                PenTaps.usedOn(me)
                // The wheel, or the paper being moved: not for the canvas. Unless the system took a gesture away.
                if (event.changes.any { it.isConsumed }) { reader.lost(event)?.let(current); continue }
                for (made in reader.read(event)) if (current(made)) event.changes.forEach { it.consume() }
                event.changes.forEach { if (reader.isPalm(it.id)) it.consume() }
            }
        }
    }
}

/** Makes [CanvasEvent]s of what Compose reports, in the order and the shape Android sends them. */
internal class PointerReader {
    private var hovering = false

    /** Something is down, as far as the canvas has been told. */
    private var isDown = false

    /**
     * The hand that lies on the glass while a pen writes. Android keeps it to itself; Apple and Windows report it
     * as fingers. So as long as a pen is down, and after it for as long as they stay, fingers are not there.
     */
    private val palms = HashSet<PointerId>()

    fun isPalm(id: PointerId): Boolean = id in palms

    /** The system took the gesture for itself, or a window came over it: everything is let go of, already used up. */
    fun lost(event: PointerEvent): CanvasEvent? {
        if (!isDown || event.changes.any { it.pressed }) return null
        return cancel(event.changes, 0)
    }

    private fun cancel(changes: List<PointerInputChange>, buttons: Int): CanvasEvent {
        isDown = false
        palms.clear()
        return of(Pointers.ACTION_CANCEL, 0, changes, buttons, null)
    }

    fun read(event: PointerEvent): List<CanvasEvent> {
        val out = ArrayList<CanvasEvent>()
        val fingers = event.changes.filter { it.type == PointerType.Touch }
        if (event.changes.any { it.type != PointerType.Touch && it.type != PointerType.Mouse && (it.pressed || it.previousPressed) }) {
            val before = fingers.filter { it.previousPressed && it.id !in palms }
            if (before.isNotEmpty() && isDown) out += cancel(before, 0)
            palms += fingers.map { it.id }
        }
        val changes = event.changes.filter { it.id !in palms }
        palms -= fingers.filter { !it.pressed }.map { it.id }.toSet()
        if (changes.isEmpty()) return out
        val samples = event.penSamples()
        // The middle button or the right one, held or pressed for a stroke, is the button on the side of a pen.
        val buttons = if (event.buttons.isTertiaryPressed || event.buttons.isSecondaryPressed) Pointers.BUTTON_STYLUS_PRIMARY else 0
        val down = changes.filter { it.pressed || it.previousPressed }
        if (down.isEmpty()) {
            val action = when {
                event.type == PointerEventType.Exit -> Pointers.ACTION_HOVER_EXIT.also { hovering = false }
                event.type != PointerEventType.Move && event.type != PointerEventType.Enter -> return out
                hovering -> Pointers.ACTION_HOVER_MOVE
                else -> Pointers.ACTION_HOVER_ENTER.also { hovering = true }
            }
            return out + of(action, 0, changes.take(1), buttons, samples?.takeLast(1))
        }
        if (hovering) {
            hovering = false
            out += of(Pointers.ACTION_HOVER_EXIT, 0, down.take(1), buttons, null)
        }
        val before = down.filter { it.previousPressed }
        val came = down.filter { it.pressed && !it.previousPressed }
        val left = down.filter { !it.pressed && it.previousPressed }
        if (before.isNotEmpty() && came.isEmpty() && left.isEmpty()) return out + of(Pointers.ACTION_MOVE, 0, down, buttons, samples, history = true)
        val here = before.toMutableList()
        for (change in came) {
            here += change
            out += of(if (here.size == 1) Pointers.ACTION_DOWN else Pointers.ACTION_POINTER_DOWN, here.size - 1, here.toList(), buttons, samples?.takeLast(1))
            isDown = true
        }
        for (change in left) {
            out += of(if (here.size == 1) Pointers.ACTION_UP else Pointers.ACTION_POINTER_UP, here.indexOf(change), here.toList(), buttons, samples?.takeLast(1))
            if (here.size == 1) isDown = false
            here -= change
        }
        return out
    }

    /** @param pen what is known of the only pointer beyond what Compose says, when that is a pen. */
    private fun of(action: Int, index: Int, changes: List<PointerInputChange>, buttons: Int, pen: List<PenSample>?, history: Boolean = false): CanvasEvent {
        val only = changes.singleOrNull()
        if (only != null && only.type == PointerType.Stylus && !pen.isNullOrEmpty()) return CanvasEvent(
            action = action, index = index, time = only.uptimeMillis,
            ids = listOf(only.id.value.toInt()), tools = listOf(Pointers.TOOL_TYPE_STYLUS),
            samples = pen.map { listOf(PointerAt(only.position.x + it.dx, only.position.y + it.dy, it.pressure, it.tilt, it.orientation)) },
            times = pen.map { only.uptimeMillis - it.before }, buttons = buttons,
        )
        val now = changes.map { PointerAt(it.position.x, it.position.y, it.pressure) }
        // Only one pointer's earlier samples are kept apart: with two on the glass nothing is written.
        val earlier = if (history && changes.size == 1) changes[0].historical else emptyList()
        return CanvasEvent(
            action = action, index = index, time = changes[0].uptimeMillis,
            ids = changes.map { it.id.value.toInt() }, tools = changes.map { toolOf(it.type) },
            samples = earlier.map { listOf(PointerAt(it.position.x, it.position.y, changes[0].pressure)) } + listOf(now),
            times = earlier.map { it.uptimeMillis } + changes[0].uptimeMillis,
            buttons = buttons,
        )
    }

    private fun toolOf(type: PointerType): Int = when (type) {
        PointerType.Touch -> Pointers.TOOL_TYPE_FINGER
        PointerType.Stylus -> Pointers.TOOL_TYPE_STYLUS
        PointerType.Eraser -> Pointers.TOOL_TYPE_ERASER
        PointerType.Mouse -> Pointers.TOOL_TYPE_MOUSE
        else -> 0
    }
}

/** Where a pen was, measured from where it is now and in the canvas's own pixels, and how it was held. */
internal class PenSample(val dx: Float, val dy: Float, val pressure: Float, val tilt: Float, val orientation: Float, /** Milliseconds ago. */ val before: Long)

/** What the system knows of the pen in this event and Compose does not hand on, oldest first. Null when that is nothing. */
internal expect fun PointerEvent.penSamples(): List<PenSample>?
