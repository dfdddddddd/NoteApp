package com.example.noteapp.graphics

import android.graphics.Bitmap as AndroidBitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import com.example.noteapp.core.ink.GrainLayer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

actual fun paintOf(color: Int, stroke: Boolean, round: Boolean, smooth: Boolean): Paint = AndroidPaint().apply {
    isAntiAlias = smooth
    this.color = color
    if (stroke) style = AndroidPaint.Style.STROKE
    if (round) {
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
}

// Inside each of these the platform's own member is what is called.
actual var Paint.color: Int
    get() = getColor()
    set(value) = setColor(value)
actual var Paint.strokeWidth: Float
    get() = getStrokeWidth()
    set(value) = setStrokeWidth(value)

actual fun Canvas.save(): Int = (this as AndroidCanvas).save()
actual fun Canvas.restore() = (this as AndroidCanvas).restore()
actual fun Canvas.translate(dx: Float, dy: Float) = (this as AndroidCanvas).translate(dx, dy)
actual fun Canvas.scale(sx: Float, sy: Float) = (this as AndroidCanvas).scale(sx, sy)
actual fun Canvas.rotate(degrees: Float, px: Float, py: Float) = (this as AndroidCanvas).rotate(degrees, px, py)
actual fun Canvas.clipRect(left: Float, top: Float, right: Float, bottom: Float) {
    (this as AndroidCanvas).clipRect(left, top, right, bottom)
}
actual fun Canvas.drawColor(color: Int) = (this as AndroidCanvas).drawColor(color)
actual fun Canvas.drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) =
    (this as AndroidCanvas).drawRect(left, top, right, bottom, paint)
actual fun Canvas.drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) =
    (this as AndroidCanvas).drawRoundRect(left, top, right, bottom, rx, ry, paint)
actual fun Canvas.drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) = (this as AndroidCanvas).drawCircle(cx, cy, radius, paint)
actual fun Canvas.drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint) = (this as AndroidCanvas).drawLine(x1, y1, x2, y2, paint)
actual fun Canvas.drawShape(path: Path, paint: Paint) = drawPath(path.asAndroidPath(), paint)

private val smoothly = AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG or AndroidPaint.ANTI_ALIAS_FLAG)

actual fun Canvas.drawPicture(picture: Bitmap, left: Float, top: Float, right: Float, bottom: Float, smooth: Boolean) =
    drawBitmap(picture, null, RectF(left, top, right, bottom), smoothly.takeIf { smooth })

actual fun Canvas.drawPartOfPicture(picture: Bitmap, fromX: Int, fromY: Int, toX: Int, toY: Int, left: Float, top: Float, right: Float, bottom: Float) =
    drawBitmap(picture, android.graphics.Rect(fromX, fromY, toX, toY), RectF(left, top, right, bottom), smoothly)

actual typealias GlyphPaint = AndroidPaint

actual fun glyphPaint(face: Face, bold: Boolean, italic: Boolean, size: Float): GlyphPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
    isSubpixelText = true
    val plain = when (face) {
        Face.SERIF -> Typeface.SERIF
        Face.SANS_SERIF -> Typeface.SANS_SERIF
        Face.MONOSPACE -> Typeface.MONOSPACE
        Face.DEFAULT -> Typeface.DEFAULT
    }
    typeface = Typeface.create(plain, (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0))
    textSize = size
}
actual var GlyphPaint.ink: Int
    get() = getColor()
    set(value) = setColor(value)
actual var GlyphPaint.size: Float
    get() = textSize
    set(value) { textSize = value }
actual fun GlyphPaint.widthOf(text: String): Float = measureText(text)
actual fun GlyphPaint.advances(text: String, from: Int, to: Int, into: FloatArray) { getTextWidths(text, from, to, into) }
actual fun GlyphPaint.lineShape(): Triple<Float, Float, Float> = fontMetrics.let { Triple(-it.ascent, it.descent, it.leading) }
actual fun GlyphPaint.inkBounds(text: String): FloatArray {
    val bounds = Rect().also { getTextBounds(text, 0, text.length, it) }
    return floatArrayOf(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
}
actual fun Canvas.drawText(text: String, from: Int, to: Int, x: Float, y: Float, paint: GlyphPaint) =
    (this as AndroidCanvas).drawText(text, from, to, x, y, paint)

actual typealias Bitmap = AndroidBitmap

actual val Bitmap.widthPx: Int get() = width
actual val Bitmap.heightPx: Int get() = height
actual val Bitmap.bytes: Long get() = allocationByteCount.toLong()
@Suppress("EXTENSION_SHADOWED_BY_MEMBER")
actual fun Bitmap.recycle() = recycle()
actual fun newBitmap(width: Int, height: Int): Bitmap? = try {
    AndroidBitmap.createBitmap(width, height, AndroidBitmap.Config.ARGB_8888)
} catch (_: OutOfMemoryError) {
    null
}
actual fun canvasOn(bitmap: Bitmap): Canvas = AndroidCanvas(bitmap)
actual fun Bitmap.finished(): Bitmap = apply { prepareToDraw() }
actual fun Bitmap.toImageBitmap(manySizes: Boolean): ImageBitmap = apply { if (manySizes) setHasMipMap(true) }.asImageBitmap()
actual fun ImageBitmap.toBitmap(): Bitmap = asAndroidBitmap()
actual fun Bitmap.readRow(y: Int, into: IntArray) = getPixels(into, 0, width, 0, y, width, 1)
actual fun bitmapOfRows(width: Int, height: Int, toBeDrawn: Boolean, rows: (y: Int, row: IntArray) -> Unit): Bitmap {
    val bitmap = AndroidBitmap.createBitmap(width, height, AndroidBitmap.Config.ARGB_8888)
    // Straight storage is what keeps the colour of an invisible pixel.
    bitmap.isPremultiplied = toBeDrawn
    val row = IntArray(width)
    for (y in 0 until height) {
        rows(y, row)
        bitmap.setPixels(row, 0, width, 0, y, width, 1)
    }
    return bitmap
}
actual fun Bitmap.encoded(format: PictureFormat, quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val kind = when (format) {
        PictureFormat.PNG -> AndroidBitmap.CompressFormat.PNG
        PictureFormat.JPEG -> AndroidBitmap.CompressFormat.JPEG
        @Suppress("DEPRECATION") // The replacement starts at Android 11; this runs on 10.
        PictureFormat.WEBP -> AndroidBitmap.CompressFormat.WEBP
    }
    check(compress(kind, quality, out)) { "the picture could not be encoded" }
    return out.toByteArray()
}
actual fun pictureSize(bytes: ByteArray): PictureSize? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    return if (options.outWidth <= 0 || options.outHeight <= 0) null else PictureSize(options.outWidth, options.outHeight, options.outMimeType)
}
actual fun decodePicture(bytes: ByteArray, sample: Int): Bitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })

actual class Tile actual constructor(piece: Bitmap) {
    private val shader = BitmapShader(piece, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    private val place = Matrix()
    private val paint = AndroidPaint(AndroidPaint.FILTER_BITMAP_FLAG)

    internal fun at(left: Float, top: Float, scaleX: Float, scaleY: Float): AndroidPaint {
        place.setScale(scaleX, scaleY)
        place.postTranslate(left, top)
        shader.setLocalMatrix(place)
        paint.shader = shader
        return paint
    }
}
actual fun Canvas.drawTiles(tile: Tile, left: Float, top: Float, right: Float, bottom: Float, scaleX: Float, scaleY: Float) =
    (this as AndroidCanvas).drawRect(left, top, right, bottom, tile.at(left, top, scaleX, scaleY))

actual fun PencilPaint.fillPath(canvas: Canvas, path: Path, colour: Int, alpha: Int, layer: GrainLayer) =
    fill(canvas, path.asAndroidPath(), colour, alpha, layer)
actual fun LiftedTapePaint.drawPath(canvas: Canvas, path: Path, inside: Path?, colour: Int) =
    draw(canvas, path.asAndroidPath(), inside?.asAndroidPath(), colour)

actual fun Bitmap.turned(turn: Int): Bitmap {
    val matrix = matrixFor(turn) ?: return this
    return AndroidBitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

actual fun turnOf(bytes: ByteArray): Int = runCatching {
    ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
}.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

/** The turn that makes an EXIF orientation upright, or null when none is needed. */
internal fun matrixFor(orientation: Int): Matrix? {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
        else -> return null
    }
    return matrix
}
