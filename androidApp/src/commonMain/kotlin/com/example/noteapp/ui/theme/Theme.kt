package com.example.noteapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.settings.UiDensity
import com.example.noteapp.platform.systemColours

/**
 * Spacing and target sizes that change with the density preference.
 *
 * A large tablet and a small folding phone are both first-class targets, and a toolbar sized for one is wrong
 * on the other. Routing the few numbers that matter through a composition local keeps the choice
 * in one place instead of scattering `if (compact)` through the UI.
 */
data class AppMetrics(
    val screenPadding: Dp,
    val cardSpacing: Dp,
    val toolbarIcon: Dp,
    val minTouchTarget: Dp,
    val gridMinCardWidth: Dp,
) {
    companion object {
        val Comfortable = AppMetrics(
            screenPadding = 16.dp,
            cardSpacing = 12.dp,
            toolbarIcon = 24.dp,
            minTouchTarget = 48.dp,
            gridMinCardWidth = 168.dp,
        )

        /** Tighter, for phones and for users who want more on screen. */
        val Compact = AppMetrics(
            screenPadding = 10.dp,
            cardSpacing = 8.dp,
            toolbarIcon = 20.dp,
            // Never below 48dp: this is an accessibility floor, not a style choice.
            minTouchTarget = 48.dp,
            gridMinCardWidth = 140.dp,
        )

        fun of(density: UiDensity): AppMetrics =
            if (density == UiDensity.COMPACT) Compact else Comfortable
    }
}

val LocalAppMetrics = staticCompositionLocalOf { AppMetrics.Comfortable }

/**
 * True when the app is painting a dark theme, which the canvas needs separately from the chrome:
 * paper and ruling may invert while ink colours stay exactly as the user drew them.
 */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

@Composable
fun NoteAppTheme(
    themeMode: ThemeMode = ThemeMode.FOLLOW_SYSTEM,
    dynamicColor: Boolean = true,
    density: UiDensity = UiDensity.COMFORTABLE,
    /** See [com.example.noteapp.core.settings.AppSettings.textColor]. */
    textColor: ArgbColor? = null,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }

    val colors = (if (dynamicColor) systemColours(dark) else null) ?: if (dark) DarkColors else LightColors

    val text = textColor?.let { Color(it.packed) }
    val worded = remember(colors, text, dark) { if (text == null) colors else colors.withText(text, dark) }

    CompositionLocalProvider(
        LocalTextColour provides text,
        LocalAppMetrics provides AppMetrics.of(density),
        LocalIsDarkTheme provides dark,
    ) {
        MaterialTheme(
            colorScheme = worded,
            typography = AppTypography,
            content = content,
        )
    }
}
