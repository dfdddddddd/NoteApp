package com.example.noteapp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.ColorMath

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
        fun of(scheme: ColorScheme, dark: Boolean, text: Color? = null): AppColors = AppColors(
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
            onSelected = text?.readableOn(listOf(scheme.primaryContainer)) ?: scheme.onPrimaryContainer,
            line = scheme.outlineVariant.copy(alpha = 0.5f),
        )
    }
}

val appColors: AppColors
    @Composable @ReadOnlyComposable
    get() = AppColors.of(MaterialTheme.colorScheme, LocalIsDarkTheme.current, LocalTextColour.current)

/** The colour picked for the app's text, or null. Only for what is not painted with the scheme's own. */
internal val LocalTextColour = staticCompositionLocalOf<Color?> { null }

/**
 * This scheme with its words in [text], or in the nearest shade of it that can be read wherever words stand.
 * Small print gets one halfway to what it would have been, which is quieter and can be read as well.
 *
 * Buttons, warnings and what is lit keep their colours: those say something.
 */
internal fun ColorScheme.withText(text: Color, dark: Boolean): ColorScheme {
    val colours = AppColors.of(this, dark)
    val shade = text.readableOn(listOf(
        surface, colours.ground, colours.card, colours.field, colours.strip, colours.side,
        surfaceContainerLowest, surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
    ))
    return copy(onSurface = shade, onBackground = shade, onSurfaceVariant = lerp(shade, onSurfaceVariant, 0.5f))
}

private fun Color.readableOn(backgrounds: List<Color>): Color =
    Color(ColorMath.readableOn(ArgbColor(toArgb()), backgrounds.map { ArgbColor(it.toArgb()) }).packed)
