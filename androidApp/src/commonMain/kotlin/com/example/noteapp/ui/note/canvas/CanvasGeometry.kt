package com.example.noteapp.ui.note.canvas

import androidx.compose.ui.graphics.Matrix
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.StrokeTransform
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.core.render.PageFrame

/**
 * The bridge between canvas space and one page's own coordinates.
 *
 * A stroke stores page-local points, so everything that draws or hit-tests a page has to compose
 * two transforms: page-local to canvas, then canvas to screen. Expressing the first as a
 * *viewport* rather than as an extra offset is what lets every renderer written for milestone 2
 * work unchanged - [com.example.noteapp.ui.note.ink.drawInkLayer] takes a viewport, and a page's
 * viewport is just the canvas viewport with its origin moved.
 */
fun PlacedPage.viewportIn(canvas: Viewport): Viewport = Viewport(
    scale = canvas.scale,
    offsetXPx = canvas.toScreenX(originX),
    offsetYPx = canvas.toScreenY(originY),
    limits = canvas.limits,
)

/** The visible region of the screen, expressed in this page's own points. */
fun PlacedPage.visibleRectIn(canvas: Viewport, viewWidthPx: Float, viewHeightPx: Float): RectPt {
    val visible = canvas.visiblePageRect(viewWidthPx, viewHeightPx)
    return RectPt(
        left = visible.left - originX,
        top = visible.top - originY,
        right = visible.right - originX,
        bottom = visible.bottom - originY,
    )
}

/**
 * Where to draw this page's paper and ruling, clipped to what is on screen.
 *
 * The clip is not an optimisation so much as the thing that makes an infinite note possible at
 * all: a note grown to fifty thousand points would otherwise ask the painter for every ruled line
 * in the document on every frame.
 */
fun PlacedPage.frameIn(canvas: Viewport, viewWidthPx: Float, viewHeightPx: Float): PageFrame =
    PageFrame(
        scale = canvas.scale,
        originXPx = canvas.toScreenX(originX),
        originYPx = canvas.toScreenY(originY),
        widthPx = rect.width * canvas.scale,
        heightPx = rect.height * canvas.scale,
        clipPx = RectPt(0f, 0f, viewWidthPx, viewHeightPx),
        beforeXPx = (originX - rect.left) * canvas.scale,
        beforeYPx = (originY - rect.top) * canvas.scale,
        sheetWidthPx = size?.takeIf { it.hasSideSpace }?.let { it.widthPoints * canvas.scale },
    )

/**
 * The same affine transform, as Compose understands it.
 *
 * Used to show a selection being dragged without writing anything to the document: the strokes
 * under the finger are drawn through this, and the document only hears about it when the finger
 * lifts.
 */
fun StrokeTransform.toComposeMatrix(): Matrix {
    val matrix = Matrix()
    // Column-major 4x4, the same layout Skia uses.
    matrix[0, 0] = a
    matrix[0, 1] = b
    matrix[1, 0] = c
    matrix[1, 1] = d
    matrix[3, 0] = tx
    matrix[3, 1] = ty
    return matrix
}
