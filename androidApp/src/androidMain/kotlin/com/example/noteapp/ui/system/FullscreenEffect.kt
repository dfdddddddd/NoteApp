package com.example.noteapp.ui.system

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Hides the status and navigation bars for the whole app, not just for an open note.
 *
 * ## Why this is one effect at the top rather than one per screen
 *
 * It used to live in the note editor, which meant the library, the settings screen and an empty
 * pane all got the bars back - and with two panes open, *which* editor owned the window had to be
 * decided, because two of them hiding and showing bars would fight over it every time the focus
 * moved. The window belongs to the activity, so the decision belongs there too: one owner, one
 * piece of state, and no screen below has to know the window exists.
 *
 * ## The behaviour
 *
 * `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE` is what makes this safe to apply everywhere: a swipe
 * from either edge brings the bars back over the content for a few seconds and then takes them
 * away again, so nothing is ever unreachable - the clock, the battery and the back gesture are all
 * one swipe away from any screen. Everything below is still inset normally, so with the preference
 * off the layout is unchanged.
 *
 * Re-applied on every resume. Returning from another app, leaving split-screen or dismissing a
 * permission dialog can leave the system showing the bars again, and without this the app would
 * come back half out of fullscreen until something else happened to re-run the effect.
 *
 * Sheets, dialogs and menus are windows of their own: see [KeepFullscreen].
 */
@Composable
fun FullscreenEffect(enabled: Boolean) {
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(view, lifecycleOwner, enabled) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }

        fun apply() {
            if (bars == null) return
            bars.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (enabled) {
                bars.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                bars.show(WindowInsetsCompat.Type.systemBars())
            }
        }

        apply()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) apply()
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Leaving the app's own UI behind means leaving the window as the system expects it.
            bars?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

/** Whether the app is fullscreen, for the windows that open over it. */
val LocalFullscreen = staticCompositionLocalOf { false }

/**
 * Keeps the bars hidden while a sheet, a dialog or a menu is open. Call it anywhere in its content.
 *
 * Android asks the window that has the focus whether the bars are shown. Each of these is a window of its own,
 * and a new window wants them, so opening the eraser's settings used to bring the whole app out of
 * fullscreen. It runs as the window is attached, before it has the focus, so the bars do not flash.
 */
@Composable
actual fun KeepFullscreen() {
    val view = LocalView.current
    val fullscreen = LocalFullscreen.current
    DisposableEffect(view, fullscreen) {
        if (fullscreen) hideBarsFor(view)
        onDispose { }
    }
}

private fun hideBarsFor(view: View) {
    val window = windowOf(view)
    when {
        window != null -> WindowCompat.getInsetsController(window, view).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // A menu is a bare view given to the window manager; there is no Window to ask.
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> view.windowInsetsController?.run {
            // The name this had in Android 11; the number is the same.
            @Suppress("DEPRECATION")
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
        else -> hideBarsBeforeAndroid11(view.rootView)
    }
}

@Suppress("DEPRECATION")
private fun hideBarsBeforeAndroid11(root: View) {
    root.systemUiVisibility = root.systemUiVisibility or View.SYSTEM_UI_FLAG_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
}

/** The window of the dialog or sheet [view] is in, or null in a menu. */
private fun windowOf(view: View): Window? =
    generateSequence(view as Any?) { (it as? View)?.parent }.firstNotNullOfOrNull { (it as? DialogWindowProvider)?.window }
