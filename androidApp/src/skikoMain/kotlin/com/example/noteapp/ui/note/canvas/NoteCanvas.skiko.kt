package com.example.noteapp.ui.note.canvas

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.ink.RulerState
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.tools.StylusButtonAction
import com.example.noteapp.ui.note.ink.InkController
import com.example.noteapp.ui.note.text.NoteTextBinding

internal actual val hasLowLatencyInk: Boolean = false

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
) = Unit

@Composable
internal actual fun rememberMemoryPressure(): MemoryPressure = NONE

private val NONE = MemoryPressure { {} }
