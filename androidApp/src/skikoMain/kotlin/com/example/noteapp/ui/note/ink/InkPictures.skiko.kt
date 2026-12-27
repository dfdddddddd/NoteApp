package com.example.noteapp.ui.note.ink

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.graphics.Canvas

internal actual fun strokePainter(): (Canvas, LoadedStroke, Float, Boolean) -> Unit {
    val paths = InkPathCache()
    val scope = CanvasDrawScope()
    return { canvas, stroke, scale, simplify ->
        // The size is only for what fills the whole canvas, which no stroke does.
        scope.draw(Density(1f), LayoutDirection.Ltr, canvas.asComposeCanvas(), Size(1f, 1f)) {
            drawStroke(stroke, paths, scale, simplify, lifted = false)
        }
    }
}
