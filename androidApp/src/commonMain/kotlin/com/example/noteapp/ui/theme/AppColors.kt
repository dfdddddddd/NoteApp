package com.example.noteapp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/**
 * What each surface of the app is painted with: cards on a tinted ground.
 *
 * Named for their job, and taken from the Material scheme so that they follow the wallpaper with
 * everything else. Screens use these and never pick a surface role themselves, because the same
 * job is a different role by day and by night: a card is the *lightest* surface in both, which in
 * Material's numbering is the lowest container in a light theme and a raised one in a dark theme.
 */
data class AppColors(
    /** Behind everything on a screen. */
    val ground: Color,
    /** What content sits on. */
    val card: Color,
    /** A control at rest on a card. */
    val field: Color,
    /** The tab strip, a step behind the ground. */
    val strip: Color,
    /** The panel beside the library's notes: darker than the ground, by day and by night. */
    val side: Color,
    /** The chosen one of several, and a tool that is on. */
    val selected: Color,
    val onSelected: Color,
    /** The hairline between rows of a card. */
    val line: Color,
) {
    companion object {
        fun of(scheme: ColorScheme, dark: Boolean): AppColors = AppColors(
            ground = if (dark) scheme.surface else scheme.surfaceContainer,
            card = if (dark) scheme.surfaceContainer else scheme.surfaceContainerLowest,
            field = scheme.surfaceContainerHigh,
            strip = if (dark) scheme.surfaceContainerLowest else scheme.surfaceContainerHighest,
            // Material's own steps are too small to tell two halves of a screen apart, so each is taken further.
            side = if (dark) {
                Color.Black.copy(alpha = 0.35f).compositeOver(scheme.surfaceContainerLowest)
            } else {
                Color.Black.copy(alpha = 0.05f).compositeOver(scheme.surfaceContainerHighest)
            },
            selected = scheme.primaryContainer,
            onSelected = scheme.onPrimaryContainer,
            line = scheme.outlineVariant.copy(alpha = 0.5f),
        )
    }
}

val appColors: AppColors
    @Composable @ReadOnlyComposable
    get() = AppColors.of(MaterialTheme.colorScheme, LocalIsDarkTheme.current)
