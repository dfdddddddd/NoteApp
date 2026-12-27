package com.example.noteapp.ui.system

import android.app.Activity
import android.view.Display
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * Asks for the display's fastest mode while this is on screen.
 *
 * Ink reaches the glass two or three frames after the pen moved, so the length of a frame is most
 * of what the hand feels: 17 ms each at 60 Hz, 8 ms at 120 Hz. A tablet that picks its own rate
 * raises it for a finger, and is not bound to do the same for a pen. It is a request - a tablet set
 * to its standard rate, or saving power, still decides for itself.
 */
@Composable
actual fun HighRefreshRateEffect() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.context as? Activity)?.window
        val before = window?.attributes?.preferredDisplayModeId ?: 0
        @Suppress("DEPRECATION") // View.getDisplay() is null until attached; this runs at once.
        val display = window?.windowManager?.defaultDisplay
        val wanted = display?.let { fastestMode(it.mode, it.supportedModes.toList()) }
        if (window != null && wanted != null) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = wanted }
        }
        onDispose {
            if (window != null && wanted != null) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = before }
            }
        }
    }
}

private fun fastestMode(current: Display.Mode, supported: List<Display.Mode>): Int? = fastestModeId(
    current.toRate(),
    supported.map { it.toRate() },
)

private fun Display.Mode.toRate() = DisplayRate(modeId, physicalWidth, physicalHeight, refreshRate)

/** A display mode, without the platform class, which cannot be made in a test. */
data class DisplayRate(val id: Int, val width: Int, val height: Int, val hz: Float)

/**
 * The fastest mode at the present resolution, or null when there is nothing faster to ask for.
 *
 * Only at the present resolution: changing that as well would relayout the app and soften it.
 */
fun fastestModeId(current: DisplayRate, supported: List<DisplayRate>): Int? =
    supported
        .filter { it.width == current.width && it.height == current.height }
        .maxByOrNull { it.hz }
        ?.takeIf { fastest -> supported.any { it.sameSize(fastest) && it.hz < fastest.hz } }
        ?.id

private fun DisplayRate.sameSize(other: DisplayRate) = width == other.width && height == other.height
