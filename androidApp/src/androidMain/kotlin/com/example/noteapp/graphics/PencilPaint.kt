package com.example.noteapp.graphics

import android.graphics.Bitmap as AndroidBitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Path
import android.graphics.Shader
import com.example.noteapp.core.ink.GrainLayer
import com.example.noteapp.core.ink.PencilGrain
import java.nio.ByteBuffer

/**
 * Fills one pass of a pencil line with [PencilGrain].
 *
 * Shared by both renderers and by everything that is exported, as the shapes are. The tiles hold
 * opacity only and take on the paint's colour, so there is one set of them for every pencil.
 *
 * Of one thread, as any [Paint] is; the tiles themselves are shared.
 */
actual class PencilPaint actual constructor() {
    private val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.FILTER_BITMAP_FLAG).apply { style = AndroidPaint.Style.FILL }
    private val shaders = arrayOfNulls<Shader>(GrainLayer.entries.size)

    /** @param canvas in page points, for that is what the grain is measured in. */
    fun fill(canvas: AndroidCanvas, path: Path, colour: Int, alpha: Int, layer: GrainLayer) {
        paint.color = colour
        paint.alpha = alpha
        paint.shader = shaders[layer.ordinal] ?: shaderOf(layer).also { shaders[layer.ordinal] = it }
        canvas.drawPath(path, paint)
    }

    private fun shaderOf(layer: GrainLayer): Shader =
        BitmapShader(tiles[layer.ordinal], Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).apply {
            setLocalMatrix(Matrix().apply { setScale(PencilGrain.TEXEL_POINTS, PencilGrain.TEXEL_POINTS) })
        }

    private companion object {
        val tiles: List<AndroidBitmap> by lazy {
            GrainLayer.entries.map { layer ->
                AndroidBitmap.createBitmap(PencilGrain.SIZE, PencilGrain.SIZE, AndroidBitmap.Config.ALPHA_8).apply {
                    copyPixelsFromBuffer(ByteBuffer.wrap(PencilGrain.alphas(layer)))
                }
            }
        }
    }
}
