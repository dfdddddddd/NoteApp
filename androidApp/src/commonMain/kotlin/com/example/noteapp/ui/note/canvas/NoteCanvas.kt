package com.example.noteapp.ui.note.canvas

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.ink.InkPictures
import com.example.noteapp.ui.note.text.NoteTextBinding

const val NOTE_CANVAS_TAG: String = "note-canvas"

/**
 * The note's canvas, drawn by whichever surface is available.
 *
 * Two implementations, chosen at runtime:
 *
 * * `LowLatencyCanvasSurface` renders in-progress ink straight into a front buffer, skipping most
 *   of the display pipeline. This is the mechanism behind the spec's pen-latency target.
 * * [CanvasSurface] draws through the ordinary Compose pipeline. Higher latency, works everywhere.
 *
 * Switching between them is safe because **both draw from the same shared geometry code and take
 * input through the same handler** - the same smoother, outline builder, page painter and
 * [CanvasInputHandler]. A stroke is pixel-identical and a gesture behaves identically either way,
 * so the choice is purely about latency. That property is the reason this approach was taken
 * rather than delegating in-progress ink to a second library's renderer, and it is why the input
 * logic was unified in milestone 3: duplicated input code was where several of milestone 2's bugs
 * lived.
 *
 * If the low-latency surface cannot be created - an emulator, a device without the required buffer
 * support - the failure is caught once and the Compose path takes over for the rest of the
 * session. Drawing keeps working; it is just slower to appear.
 */
@Composable
fun NoteCanvas(
    layout: CanvasLayout,
    controller: InkController,
    selection: SelectionSession,
    viewportState: CanvasViewportState,
    ruler: RulerState,
    onRulerChange: (RulerState) -> Unit,
    settings: AppSettings,
    lowLatency: Boolean,
    onMultiFingerTap: (fingers: Int) -> Unit,
    onStylusCommand: (StylusButtonAction) -> Unit,
    onGestureActive: (Boolean) -> Unit,
    /**
     * The user pulled past the bottom of the last page, asking for another one.
     *
     * Paged mode only; see `ScrollPastEnd` for when this fires and the several ways it stays
     * quiet. Passed down to both surfaces, because both take input through the same handler.
     */
    onPullPastEnd: () -> Unit = {},
    /** Reported once if the low-latency surface is unavailable, so the user can be told why. */
    onLowLatencyUnavailable: (Throwable) -> Unit,
    /** The typed-text layer, or null for a note with no text objects. */
    text: NoteTextBinding? = null,
    /**
     * Bumped on every change to the text. The canvas's only way of hearing about one.
     *
     * The text controller is deliberately not observable - a keystroke must not go through
     * recomposition - so nothing about typing reaches Compose by itself. Without this parameter
     * both surfaces are *skipped* on a keystroke: every argument they take is unchanged, so the
     * letters do not appear until something unrelated recomposes. Which is exactly how it
     * behaved: text showed up the moment any toolbar button was toggled, either way.
     */
    textRevision: Int = 0,
    /** The document's revision, so an edit from another pane repaints this one. */
    documentRevision: Int = 0,
    modifier: Modifier = Modifier,
) {
    // Remembered per controller rather than per composition: if the surface is unsupported on
    // this device, it is unsupported for the whole session, and retrying would mean a failed
    // allocation every time the note changed.
    var lowLatencyFailed by remember(controller) { mutableStateOf(false) }

    // Only as it is switched on: afterwards it is where it was put, also when the page is moved away from under it.
    LaunchedEffect(ruler.visible) {
        val view = viewportState.viewport?.takeIf { viewportState.isReady } ?: return@LaunchedEffect
        if (!ruler.visible) return@LaunchedEffect
        val seen = ruler.broughtInto(view.visiblePageRect(viewportState.widthPx, viewportState.heightPx))
        if (seen != ruler) onRulerChange(seen)
    }

    if (hasLowLatencyInk && lowLatency && !lowLatencyFailed) {
        PlatformInkSurface(
            layout = layout,
            controller = controller,
            selection = selection,
            viewportState = viewportState,
            ruler = ruler,
            onRulerChange = onRulerChange,
            settings = settings,
            onMultiFingerTap = onMultiFingerTap,
            onStylusCommand = onStylusCommand,
            onGestureActive = onGestureActive,
            onPullPastEnd = onPullPastEnd,
            onUnavailable = { error ->
                lowLatencyFailed = true
                onLowLatencyUnavailable(error)
            },
            text = text,
            textRevision = textRevision,
            documentRevision = documentRevision,
            modifier = modifier,
        )
    } else {
        CanvasSurface(
            layout = layout,
            controller = controller,
            selection = selection,
            viewportState = viewportState,
            ruler = ruler,
            onRulerChange = onRulerChange,
            settings = settings,
            onMultiFingerTap = onMultiFingerTap,
            onStylusCommand = onStylusCommand,
            onGestureActive = onGestureActive,
            onPullPastEnd = onPullPastEnd,
            text = text,
            textRevision = textRevision,
            documentRevision = documentRevision,
            modifier = modifier,
        )
    }
}

/**
 * Draws the canvas again when pictures of ink are there for it, and lets them go when the canvas is
 * closed or the system is short of memory: they are made again from the strokes at any time.
 */
@Composable
internal fun OnInkPictures(pictures: InkPictures?, drawAgain: () -> Unit) {
    val current by rememberUpdatedState(drawAgain)
    val pressure = rememberMemoryPressure()
    DisposableEffect(pictures, pressure) {
        pictures?.onReady = { current() }
        val stop = pressure.onShort { pictures?.clear() }
        onDispose {
            stop()
            pictures?.onReady = {}
            pictures?.clear()
        }
    }
}

/** Tells when the system is short of memory. */
internal fun interface MemoryPressure {
    /** Calls [then] each time, until what this returns is called. */
    fun onShort(then: () -> Unit): () -> Unit
}

@Composable
internal expect fun rememberMemoryPressure(): MemoryPressure

/** The surface that shows ink before the rest of the screen is drawn, where the platform has one. */
@Composable
internal expect fun PlatformInkSurface(
    layout: CanvasLayout,
    controller: InkController,
    selection: SelectionSession,
    viewportState: CanvasViewportState,
    ruler: RulerState,
    onRulerChange: (RulerState) -> Unit,
    settings: AppSettings,
    onMultiFingerTap: (fingers: Int) -> Unit,
    onStylusCommand: (StylusButtonAction) -> Unit,
    onGestureActive: (Boolean) -> Unit,
    onPullPastEnd: () -> Unit,
    onUnavailable: (Throwable) -> Unit,
    text: NoteTextBinding?,
    textRevision: Int,
    documentRevision: Int,
    modifier: Modifier,
)

/** Whether there is such a surface here. */
internal expect val hasLowLatencyInk: Boolean
