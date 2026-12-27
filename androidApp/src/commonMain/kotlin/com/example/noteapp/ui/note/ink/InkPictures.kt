package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.canvas.CanvasLayout
import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.ink.InkPart
import com.example.noteapp.core.ink.InkRegion
import com.example.noteapp.core.ink.InkTiles
import com.example.noteapp.core.ink.LoadedStroke
import com.example.noteapp.core.ink.SelectionSession
import com.example.noteapp.core.ink.Viewport
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.Canvas
import com.example.noteapp.graphics.canvasOn
import com.example.noteapp.graphics.clipRect
import com.example.noteapp.graphics.drawPicture
import com.example.noteapp.graphics.finished
import com.example.noteapp.graphics.newBitmap
import com.example.noteapp.graphics.restore
import com.example.noteapp.graphics.save
import com.example.noteapp.graphics.scale
import com.example.noteapp.graphics.translate
import com.example.noteapp.platform.noteLock
import com.example.noteapp.platform.onMainThread
import com.example.noteapp.ui.note.canvas.viewportIn
import com.example.noteapp.ui.note.canvas.visibleRectIn
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The pictures a crowded page of ink is drawn from, for one open note. What is shown when is decided
 * in [InkTiles]; here they are painted, and put on the canvas.
 *
 * Both canvas surfaces draw through this. Exports, previews and thumbnails do not: they are drawn
 * once, at their own size, and have to be right the first time.
 */
class InkPictures(
    /** Has to run one thing at a time: the painter keeps paths and paints of its own. */
    painting: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    limits: InkTiles.Limits = InkTiles.Limits(),
    private val tellOn: (() -> Unit) -> Unit = ::onMainThread,
) {
    /** Called on the main thread when the canvas is worth drawing again. Set by the surface. */
    var onReady: () -> Unit = {}

    /** Off only to measure what the canvas does without. */
    var isEnabled: Boolean = true

    @Volatile
    private var simplify = true
    private val painter = strokePainter()

    private val tiles = InkTiles(
        scope = CoroutineScope(SupervisorJob() + painting),
        lock = noteLock(),
        limits = limits,
        onReady = { tellOn { onReady() } },
        paint = ::paint,
    )

    /**
     * What to draw for the ink of each of [pages]; one that is missing is drawn from its strokes.
     * All the pages on the screen have to be given at once.
     */
    fun plan(
        pages: List<PlacedPage>,
        layout: CanvasLayout,
        viewport: Viewport,
        widthPx: Float,
        heightPx: Float,
        controller: InkController,
        activePageId: ObjectId?,
        selection: SelectionSession?,
        simplifyDistantInk: Boolean,
    ): Map<ObjectId, List<InkPart<Bitmap>>> {
        if (!isEnabled) return emptyMap()
        if (simplify != simplifyDistantInk) {
            simplify = simplifyDistantInk
            tiles.clear()
        }
        return tiles.frame(pages.map { page ->
            val onScreen = page.visibleRectIn(viewport, widthPx, heightPx)
            InkTiles.View(
                page = page.id,
                strokes = controller.cache.strokesInDrawOrder(page.id),
                without = controller.setAside(page.id, activePageId, selection),
                scale = page.viewportIn(viewport).scale,
                visible = layout.inkClip(page)?.let { paper ->
                    RectPt(
                        maxOf(onScreen.left, paper.left - page.originX), maxOf(onScreen.top, paper.top - page.originY),
                        minOf(onScreen.right, paper.right - page.originX), minOf(onScreen.bottom, paper.bottom - page.originY),
                    )
                } ?: onScreen,
            )
        })
    }

    /** Draws [parts] on a canvas in screen pixels; [strokes] draws those that are in no picture. */
    fun draw(canvas: Canvas, parts: List<InkPart<Bitmap>>, viewport: Viewport, strokes: (List<LoadedStroke>) -> Unit) {
        for (part in parts) {
            val clip = part.clip?.on(viewport)
            if (clip != null) {
                canvas.save()
                canvas.clipRect(clip[0].toFloat(), clip[1].toFloat(), clip[2].toFloat(), clip[3].toFloat())
            }
            when (part) {
                is InkPart.Picture -> {
                    val (left, top, right, bottom) = part.region.on(viewport)
                    canvas.drawPicture(
                        part.picture, left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat(),
                        smooth = part.region.scale != viewport.scale,
                    )
                }
                is InkPart.Strokes -> strokes(part.strokes)
            }
            if (clip != null) canvas.restore()
        }
    }

    /** Lets the memory go: the canvas is no longer looked at, or it is needed for something else. */
    fun clear() = tiles.clear()

    val bytes: Long get() = tiles.bytes

    private fun paint(strokes: List<LoadedStroke>, region: InkRegion): Bitmap? {
        val bitmap = newBitmap(region.width, region.height) ?: return null
        val canvas = canvasOn(bitmap)
        canvas.translate(-region.left.toFloat(), -region.top.toFloat())
        canvas.scale(region.scale, region.scale)
        val simple = simplify
        for (stroke in strokes) painter(canvas, stroke, region.scale, simple)
        // On its way to the graphics chip already now, not in the frame that shows it.
        return bitmap.finished()
    }
}

/**
 * What draws finished strokes on the platform's own canvas, which is in page points: the stroke, the pixels
 * to the point, and whether it may be drawn simply where nobody would see the difference. Of one thread.
 */
internal expect fun strokePainter(): (Canvas, LoadedStroke, Float, Boolean) -> Unit
