package com.example.noteapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.di.inject
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.NoticeHost
import com.example.noteapp.stats.NoteTimeTracker
import com.example.noteapp.ui.AppRoot
import com.example.noteapp.ui.theme.NoteAppTheme

/** The whole app, in its window. [pending] is a `.inknote` that was opened with it. */
@Composable
fun AppWindow(pending: FileRef?, onImportHandled: () -> Unit, invite: String? = null, onInviteHandled: () -> Unit = {}) {
    val settings: SettingsStore = remember { inject() }
    val current by settings.settings.collectAsState()
    // A window that is put away is not time spent on a note.
    LifecycleStartEffect(Unit) {
        inject<NoteTimeTracker>().resumeAll()
        onStopOrDispose { inject<NoteTimeTracker>().pauseAll() }
    }
    NoteAppTheme(themeMode = current.themeMode, dynamicColor = false, density = current.uiDensity, textColor = current.textColor) {
        AppRoot(pendingImport = pending, onImportHandled = onImportHandled, pendingInvite = invite, onInviteHandled = onInviteHandled)
        NoticeHost()
    }
}
