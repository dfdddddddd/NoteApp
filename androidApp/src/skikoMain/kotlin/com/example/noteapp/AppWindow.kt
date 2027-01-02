package com.example.noteapp

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import com.example.noteapp.di.injectOrNull
import com.example.noteapp.together.DeviceService
import com.example.noteapp.together.HostPlace
import com.example.noteapp.together.LendingService
import com.example.noteapp.together.TogetherService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
    KeepsAwakeForOthers()
    NoteAppTheme(themeMode = current.themeMode, dynamicColor = false, density = current.uiDensity, textColor = current.textColor) {
        AppRoot(pendingImport = pending, onImportHandled = onImportHandled, pendingInvite = invite, onInviteHandled = onInviteHandled)
        NoticeHost()
    }
}

/** While others reach a note by this device, it must not go to sleep. */
@Composable
private fun KeepsAwakeForOthers() {
    val isHosting by remember { inject<TogetherService>() }.keepsAwake.collectAsState()
    val door by remember { inject<DeviceService>() }.door.collectAsState()
    val visits by remember { inject<LendingService>() }.visits.collectAsState()
    val isNeeded = isHosting || door != null || visits.isNotEmpty()
    LaunchedEffect(isNeeded) {
        if (!isNeeded) return@LaunchedEffect
        try { while (true) { keepAwake(true); delay(AWAKE_EVERY) } } finally { keepAwake(false) }
    }
    val scope = rememberCoroutineScope()
    LifecycleStartEffect(Unit) {
        if (hasBeenAway) { hasBeenAway = false; if (losesConnectionsWhenAway) scope.launch { injectOrNull<HostPlace>()?.again() } }
        onStopOrDispose { hasBeenAway = true }
    }
}

private var hasBeenAway = false

/** Before a computer that was told once would fall asleep. */
private const val AWAKE_EVERY = 30_000L

/** Asked again and again while it is to stay awake, and once with false. */
internal expect fun keepAwake(on: Boolean)

/** Whether the system takes away what listens for others while the app is out of sight. */
internal expect val losesConnectionsWhenAway: Boolean
