package com.example.noteapp.ui.note.canvas

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.text.NoteTextBinding

internal actual val hasLowLatencyInk: Boolean = true

@Composable
internal actual fun PlatformInkSurface(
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
) = LowLatencyCanvasSurface(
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
    onUnavailable = onUnavailable,
    text = text,
    textRevision = textRevision,
    documentRevision = documentRevision,
    modifier = modifier,
)

@Composable
internal actual fun rememberMemoryPressure(): MemoryPressure {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        MemoryPressure { then ->
            val memory = object : ComponentCallbacks2 {
                override fun onTrimMemory(level: Int) = then()
                @Deprecated("Deprecated in Java")
                override fun onLowMemory() = Unit
                override fun onConfigurationChanged(newConfig: Configuration) = Unit
            }
            context.registerComponentCallbacks(memory);
            { context.unregisterComponentCallbacks(memory) }
        }
    }
}
