package com.example.noteapp.ui.system

import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

/**
 * While something is on screen that is behind a password: no screenshots, and nothing to be seen
 * of it among the recent apps.
 *
 * The flag is the window's, and several places may want it at once - two panes, or a dialog over a
 * note - so it stays until the last of them lets go. A dialog's own window takes it from this one.
 */
@Composable
actual fun SecureScreen(active: Boolean) {
    if (!active) return
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val wanted = wants[window] ?: 0
        wants[window] = wanted + 1
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            val left = (wants[window] ?: 1) - 1
            if (left > 0) wants[window] = left else {
                wants.remove(window)
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

/** Only touched on the main thread. */
private val wants = java.util.WeakHashMap<Window, Int>()
