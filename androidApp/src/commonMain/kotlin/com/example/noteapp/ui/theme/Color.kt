package com.example.noteapp.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Fallback palette for devices without Material You, and for users who turn wallpaper colours off.
 *
 * Built around a desaturated ink blue. The surface tones are deliberately close to paper white and
 * near-black so that a page sitting on them reads as a sheet on a desk rather than as a floating
 * rectangle - the canvas is the subject of this app, and chrome that competes with it is wrong.
 */
private val InkBlue = Color(0xFF1E4B6D)
private val InkBlueLight = Color(0xFF9CCBF0)
private val Graphite = Color(0xFF4A5560)
private val GraphiteLight = Color(0xFFB9C5D1)
private val Highlighter = Color(0xFF7A5900)
private val HighlighterLight = Color(0xFFF2C94C)

internal val LightColors = lightColorScheme(
    primary = InkBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE5FF),
    onPrimaryContainer = Color(0xFF001E31),
    secondary = Graphite,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E3F0),
    onSecondaryContainer = Color(0xFF0D1B26),
    tertiary = Highlighter,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDF95),
    onTertiaryContainer = Color(0xFF261A00),
    background = Color(0xFFFCFCFF),
    onBackground = Color(0xFF191C1E),
    surface = Color(0xFFFCFCFF),
    onSurface = Color(0xFF191C1E),
    surfaceVariant = Color(0xFFDDE3EA),
    onSurfaceVariant = Color(0xFF41484D),
    outline = Color(0xFF71787E),
    outlineVariant = Color(0xFFC1C7CE),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    // Named rather than left to Material's defaults, which are tinted purple.
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F7FA),
    surfaceContainer = Color(0xFFEDF0F4),
    surfaceContainerHigh = Color(0xFFE6EAEF),
    surfaceContainerHighest = Color(0xFFDFE4EA),
)

internal val DarkColors = darkColorScheme(
    primary = InkBlueLight,
    onPrimary = Color(0xFF003351),
    primaryContainer = Color(0xFF004B74),
    onPrimaryContainer = Color(0xFFCDE5FF),
    secondary = GraphiteLight,
    onSecondary = Color(0xFF23303B),
    secondaryContainer = Color(0xFF394652),
    onSecondaryContainer = Color(0xFFD5E3F0),
    tertiary = HighlighterLight,
    onTertiary = Color(0xFF3F2E00),
    tertiaryContainer = Color(0xFF5C4300),
    onTertiaryContainer = Color(0xFFFFDF95),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE2E2E6),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE2E2E6),
    surfaceVariant = Color(0xFF41484D),
    onSurfaceVariant = Color(0xFFC1C7CE),
    outline = Color(0xFF8B9198),
    outlineVariant = Color(0xFF41484D),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF0B0C10),
    surfaceContainerLow = Color(0xFF181A1F),
    surfaceContainer = Color(0xFF1E2026),
    surfaceContainerHigh = Color(0xFF282B31),
    surfaceContainerHighest = Color(0xFF33363D),
)
