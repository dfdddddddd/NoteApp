package com.example.noteapp.graphics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.NativeCanvas
import androidx.compose.ui.graphics.NativePaint
import androidx.compose.ui.graphics.Path

/*
 * Drawing below Compose, the same on every platform.
 *
 * Text that is set where the core says, pictures and tiles of ink are drawn on the platform's own canvas:
 * Android's, or Skia's on Windows, Linux and the iPad. These are the few things that takes, by the names
 * Android has for them, so on Android each is the call itself and costs nothing.
 */

typealias Canvas = NativeCanvas
typealias Paint = NativePaint

/** A paint for shapes. [round] ends and corners are for lines. */
expect fun paintOf(color: Int = 0xFF000000.toInt(), stroke: Boolean = false, round: Boolean = false, smooth: Boolean = true): Paint

expect var Paint.color: Int
expect var Paint.strokeWidth: Float

expect fun Canvas.save(): Int
expect fun Canvas.restore()
expect fun Canvas.translate(dx: Float, dy: Float)
expect fun Canvas.scale(sx: Float, sy: Float)
expect fun Canvas.rotate(degrees: Float, px: Float, py: Float)
expect fun Canvas.clipRect(left: Float, top: Float, right: Float, bottom: Float)
expect fun Canvas.drawColor(color: Int)
expect fun Canvas.drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint)
expect fun Canvas.drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint)
expect fun Canvas.drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint)
expect fun Canvas.drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint)
expect fun Canvas.drawShape(path: Path, paint: Paint)

/** The whole of [picture] in a rectangle. [smooth] when it does not come out at its own size. */
expect fun Canvas.drawPicture(picture: Bitmap, left: Float, top: Float, right: Float, bottom: Float, smooth: Boolean = true)

/** The part of [picture] between [fromX], [fromY], [toX] and [toY], in its own pixels, in a rectangle. */
expect fun Canvas.drawPartOfPicture(picture: Bitmap, fromX: Int, fromY: Int, toX: Int, toY: Int, left: Float, top: Float, right: Float, bottom: Float)

/** Letters of one face and size, with the colour they are drawn in. */
expect class GlyphPaint

enum class Face { SERIF, SANS_SERIF, MONOSPACE, DEFAULT }

expect fun glyphPaint(face: Face, bold: Boolean, italic: Boolean, size: Float): GlyphPaint
expect var GlyphPaint.ink: Int
expect var GlyphPaint.size: Float
expect fun GlyphPaint.widthOf(text: String): Float

/** The advance of every UTF-16 unit from [from] to [to], put in [into] from its start. */
expect fun GlyphPaint.advances(text: String, from: Int, to: Int, into: FloatArray)

/** Ascent, descent and leading; all three positive. */
expect fun GlyphPaint.lineShape(): Triple<Float, Float, Float>

/** Left, top, right and bottom of what [text] really inks, from its start on the baseline. */
expect fun GlyphPaint.inkBounds(text: String): FloatArray
expect fun Canvas.drawText(text: String, from: Int, to: Int, x: Float, y: Float, paint: GlyphPaint)

fun Canvas.drawText(text: String, x: Float, y: Float, paint: GlyphPaint) = drawText(text, 0, text.length, x, y, paint)

/** A picture in memory. */
expect class Bitmap

expect val Bitmap.widthPx: Int
expect val Bitmap.heightPx: Int
expect val Bitmap.bytes: Long

/** Gives the memory back at once; it is not to be used any more. */
expect fun Bitmap.recycle()

/** Transparent, or null when there is no memory for one of this size. */
expect fun newBitmap(width: Int, height: Int): Bitmap?
expect fun canvasOn(bitmap: Bitmap): Canvas

/** Says that nothing more is drawn on it. On its way to the graphics chip then, not when first shown. */
expect fun Bitmap.finished(): Bitmap
expect fun Bitmap.toImageBitmap(manySizes: Boolean = false): ImageBitmap
expect fun ImageBitmap.toBitmap(): Bitmap

/** One row of pixels as straight ARGB. */
expect fun Bitmap.readRow(y: Int, into: IntArray)

/**
 * [rows] fills one row after another, in straight ARGB.
 *
 * With [toBeDrawn] false it is only to be [encoded]: what is transparent then keeps its colour, but
 * Android refuses to draw such a picture.
 */
expect fun bitmapOfRows(width: Int, height: Int, toBeDrawn: Boolean = true, rows: (y: Int, row: IntArray) -> Unit): Bitmap

/** [turn] is one of the eight ways a camera may have been held: 1 to 8, as photos say it (EXIF). */
expect fun Bitmap.turned(turn: Int): Bitmap

/** How the picture has to be turned to stand upright, for [turned]; 1 when it does. */
expect fun turnOf(bytes: ByteArray): Int

enum class PictureFormat { PNG, JPEG, WEBP }

expect fun Bitmap.encoded(format: PictureFormat, quality: Int = 100): ByteArray

class PictureSize(val width: Int, val height: Int, val mime: String?)

/** What the file says of itself, without decoding it; null when it is no picture. */
expect fun pictureSize(bytes: ByteArray): PictureSize?

/** Decoded with every [sample]th pixel in each direction, or null when it cannot be. */
expect fun decodePicture(bytes: ByteArray, sample: Int = 1): Bitmap?

/** A picture laid side by side to fill whatever is drawn with it. */
expect class Tile(piece: Bitmap)

/** Fills a rectangle with [tile], each piece [scaleX] and [scaleY] times its size and the first one in the corner. */
expect fun Canvas.drawTiles(tile: Tile, left: Float, top: Float, right: Float, bottom: Float, scaleX: Float, scaleY: Float)

/** Fills a pass of a pencil line with grain. Of one thread, as any [Paint] is. */
expect class PencilPaint()

/** On a canvas in page points, for that is what the grain is measured in. */
expect fun PencilPaint.fillPath(canvas: Canvas, path: Path, colour: Int, alpha: Int, layer: com.example.noteapp.core.ink.GrainLayer)

/** Draws a cover tape that is lifted: its border and nothing else. Of one thread too. */
expect class LiftedTapePaint()

expect fun LiftedTapePaint.drawPath(canvas: Canvas, path: Path, inside: Path?, colour: Int)
