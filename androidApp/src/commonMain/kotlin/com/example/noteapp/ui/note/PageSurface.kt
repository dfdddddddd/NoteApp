package com.example.noteapp.ui.note

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.resolveColors
import com.example.noteapp.core.render.PagePainter
import com.example.noteapp.core.render.wholePaperFrame
import com.example.noteapp.ui.note.ink.ComposePaintTarget
import com.example.noteapp.ui.theme.LocalIsDarkTheme

internal fun ArgbColor.toComposeColor(): Color = Color(packed)

/**
 * Draws one page's paper and ruling, with no ink and no input.
 *
 * Used where a page is shown but not drawn on - page thumbnails, settings previews. The ruling
 * itself now comes from [PagePainter] in shared code rather than being written against Compose
 * here, so this and the interactive low-latency surface cannot disagree about where a line goes.
 */
@Composable
fun PageSurface(
    pageSize: PageSize,
    background: BackgroundSpec,
    modifier: Modifier = Modifier,
    invertPaperInDarkTheme: Boolean = true,
) {
    val isDark = LocalIsDarkTheme.current
    val colors = remember(background, isDark, invertPaperInDarkTheme) {
        background.resolveColors(darkTheme = isDark, invertPaperPreference = invertPaperInDarkTheme)
    }

    Canvas(modifier = modifier.aspectRatio(pageSize.paper.width / pageSize.heightPoints)) {
        // One scalar carries the whole points-to-pixels mapping.
        val scale = size.width / pageSize.paper.width
        PagePainter.paint(
            target = ComposePaintTarget(this),
            background = background,
            colors = colors,
            frame = pageSize.wholePaperFrame(scale),
        )
    }
}
