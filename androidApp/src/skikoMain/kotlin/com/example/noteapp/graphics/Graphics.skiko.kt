package com.example.noteapp.graphics

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.asSkiaPath
import com.example.noteapp.core.ink.GrainLayer
import com.example.noteapp.core.ink.PencilGrain
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontEdging
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.PaintStrokeJoin
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Typeface
import org.jetbrains.skia.impl.use

private typealias SkiaPaint = org.jetbrains.skia.Paint
private typealias SkiaCanvas = org.jetbrains.skia.Canvas

actual fun paintOf(color: Int, stroke: Boolean, round: Boolean, smooth: Boolean): Paint = SkiaPaint().apply {
    isAntiAlias = smooth
    this.color = color
    mode = if (stroke) PaintMode.STROKE else PaintMode.FILL
    if (round) {
        strokeCap = PaintStrokeCap.ROUND
        strokeJoin = PaintStrokeJoin.ROUND
    }
}

actual var Paint.color: Int
    get() = (this as SkiaPaint).color
    set(value) { (this as SkiaPaint).color = value }
actual var Paint.strokeWidth: Float
    get() = (this as SkiaPaint).strokeWidth
    set(value) { (this as SkiaPaint).strokeWidth = value }

actual fun Canvas.save(): Int = (this as SkiaCanvas).save()
actual fun Canvas.restore() { (this as SkiaCanvas).restore() }
actual fun Canvas.translate(dx: Float, dy: Float) { (this as SkiaCanvas).translate(dx, dy) }
actual fun Canvas.scale(sx: Float, sy: Float) { (this as SkiaCanvas).scale(sx, sy) }
actual fun Canvas.rotate(degrees: Float, px: Float, py: Float) { (this as SkiaCanvas).rotate(degrees, px, py) }
actual fun Canvas.clipRect(left: Float, top: Float, right: Float, bottom: Float) { clipRect(Rect(left, top, right, bottom)) }
actual fun Canvas.drawColor(color: Int) { drawPaint(paintOf(color)) }
actual fun Canvas.drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) { drawRect(Rect(left, top, right, bottom), paint) }
actual fun Canvas.drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) {
    drawRRect(RRect.makeLTRB(left, top, right, bottom, rx, ry), paint)
}
actual fun Canvas.drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) { (this as SkiaCanvas).drawCircle(cx, cy, radius, paint) }
actual fun Canvas.drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint) { (this as SkiaCanvas).drawLine(x1, y1, x2, y2, paint) }
actual fun Canvas.drawShape(path: Path, paint: Paint) { drawPath(path.asSkiaPath(), paint) }

private val linear: SamplingMode = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

actual fun Canvas.drawPicture(picture: Bitmap, left: Float, top: Float, right: Float, bottom: Float, smooth: Boolean) {
    val image = picture.image
    drawImageRect(
        image, Rect(0f, 0f, image.width.toFloat(), image.height.toFloat()), Rect(left, top, right, bottom),
        if (smooth) linear else SamplingMode.DEFAULT, null, true,
    )
}

actual fun Canvas.drawPartOfPicture(picture: Bitmap, fromX: Int, fromY: Int, toX: Int, toY: Int, left: Float, top: Float, right: Float, bottom: Float) {
    drawImageRect(picture.image, Rect(fromX.toFloat(), fromY.toFloat(), toX.toFloat(), toY.toFloat()), Rect(left, top, right, bottom), linear, null, true)
}

actual class GlyphPaint(val font: Font, val paint: SkiaPaint)

/** What each face is called where the app may run: Windows, Linux, the iPad. The first one there is used. */
private val NAMES = mapOf(
    Face.SERIF to listOf("Noto Serif", "Times New Roman", "Georgia", "Liberation Serif", "DejaVu Serif"),
    Face.SANS_SERIF to listOf("Roboto", "Segoe UI", "Helvetica Neue", "Noto Sans", "Liberation Sans", "DejaVu Sans", "Arial"),
    Face.MONOSPACE to listOf("Roboto Mono", "Consolas", "Menlo", "Noto Sans Mono", "Liberation Mono", "DejaVu Sans Mono", "Courier New"),
)
private val faces = HashMap<Triple<Face, Boolean, Boolean>, Typeface?>()

private fun typeface(face: Face, bold: Boolean, italic: Boolean): Typeface? {
    val kind = if (face == Face.DEFAULT) Face.SANS_SERIF else face
    return faces.getOrPut(Triple(kind, bold, italic)) {
        val style = when {
            bold && italic -> FontStyle.BOLD_ITALIC
            bold -> FontStyle.BOLD
            italic -> FontStyle.ITALIC
            else -> FontStyle.NORMAL
        }
        NAMES.getValue(kind).firstNotNullOfOrNull { FontMgr.default.matchFamilyStyle(it, style) }
            ?: FontMgr.default.legacyMakeTypeface("", style)
    }
}

actual fun glyphPaint(face: Face, bold: Boolean, italic: Boolean, size: Float): GlyphPaint = GlyphPaint(
    Font(typeface(face, bold, italic), size).apply { isSubpixel = true; edging = FontEdging.ANTI_ALIAS },
    SkiaPaint().apply { isAntiAlias = true },
)
actual var GlyphPaint.ink: Int
    get() = paint.color
    set(value) { paint.color = value }
actual var GlyphPaint.size: Float
    get() = font.size
    set(value) { font.size = value }

/** Some letters are not in every face, and are then drawn from one that has them. */
private fun GlyphPaint.fontFor(codePoint: Int): Font {
    if (codePoint < 0x250 || font.getUTF32Glyph(codePoint) != 0.toShort()) return font
    val other = others.getOrPut(codePoint) { FontMgr.default.matchFamilyStyleCharacter(null, FontStyle.NORMAL, emptyArray(), codePoint) } ?: return font
    return Font(other, font.size).apply { isSubpixel = true; edging = FontEdging.ANTI_ALIAS }
}
private val others = HashMap<Int, Typeface?>()

/** Calls [body] for each stretch of [text] that one font can draw. */
private inline fun GlyphPaint.stretches(text: String, from: Int, to: Int, body: (from: Int, to: Int, font: Font) -> Unit) {
    var start = from
    var current: Font? = null
    var i = from
    while (i < to) {
        val point = text.pointAt(i, to)
        val wanted = fontFor(point)
        val now = current
        if (now != null && now !== wanted) {
            body(start, i, now)
            start = i
        }
        current = wanted
        i += if (point > 0xFFFF) 2 else 1
    }
    current?.let { body(start, to, it) }
}

private fun String.pointAt(index: Int, end: Int): Int {
    val high = this[index]
    if (!high.isHighSurrogate() || index + 1 >= end || !this[index + 1].isLowSurrogate()) return high.code
    return ((high.code - 0xD800) shl 10) + (this[index + 1].code - 0xDC00) + 0x10000
}

actual fun GlyphPaint.widthOf(text: String): Float {
    val each = FloatArray(text.length).also { advances(text, 0, text.length, it) }
    return each.sum()
}
actual fun GlyphPaint.advances(text: String, from: Int, to: Int, into: FloatArray) {
    var i = from
    while (i < to) {
        val point = text.pointAt(i, to)
        val font = fontFor(point)
        into[i - from] = font.getWidths(shortArrayOf(font.getUTF32Glyph(point)))[0]
        i += 1
        // The second half of a pair is no letter of its own.
        if (point > 0xFFFF) into[i++ - from] = 0f
    }
}
actual fun GlyphPaint.lineShape(): Triple<Float, Float, Float> = font.metrics.let { Triple(-it.ascent, it.descent, it.leading) }
actual fun GlyphPaint.inkBounds(text: String): FloatArray = font.measureText(text).let { floatArrayOf(it.left, it.top, it.right, it.bottom) }
actual fun Canvas.drawText(text: String, from: Int, to: Int, x: Float, y: Float, paint: GlyphPaint) {
    var at = x
    paint.stretches(text, from, to) { start, end, font ->
        val piece = text.substring(start, end)
        drawString(piece, at, y, font, paint.paint)
        if (end < to) at += paint.widthOf(piece)
    }
}

actual class Bitmap(internal val pixels: SkiaBitmap) {
    /** Drawing takes an image; one that is finished shares the pixels, another is copied each time. */
    private var made: Image? = null
    internal val image: Image get() = made ?: Image.makeFromBitmap(pixels).also { if (pixels.isImmutable) made = it }
}

actual val Bitmap.widthPx: Int get() = pixels.width
actual val Bitmap.heightPx: Int get() = pixels.height
actual val Bitmap.bytes: Long get() = pixels.computeByteSize().toLong()
actual fun Bitmap.recycle() = pixels.close()
actual fun newBitmap(width: Int, height: Int): Bitmap? {
    val pixels = SkiaBitmap()
    if (!pixels.allocN32Pixels(width, height)) return null
    pixels.erase(0)
    return Bitmap(pixels)
}
actual fun canvasOn(bitmap: Bitmap): Canvas = SkiaCanvas(bitmap.pixels)
actual fun Bitmap.finished(): Bitmap = apply { pixels.setImmutable() }
actual fun Bitmap.toImageBitmap(manySizes: Boolean): ImageBitmap = pixels.asComposeImageBitmap()
actual fun ImageBitmap.toBitmap(): Bitmap = Bitmap(asSkiaBitmap())

private fun straight(width: Int, height: Int) = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)

actual fun Bitmap.readRow(y: Int, into: IntArray) {
    val row = checkNotNull(pixels.readPixels(straight(pixels.width, 1), pixels.width * 4, 0, y))
    for (x in 0 until pixels.width) {
        val at = x * 4
        into[x] = (row[at + 3].toInt() and 0xFF shl 24) or (row[at + 2].toInt() and 0xFF shl 16) or (row[at + 1].toInt() and 0xFF shl 8) or (row[at].toInt() and 0xFF)
    }
}
actual fun bitmapOfRows(width: Int, height: Int, toBeDrawn: Boolean, rows: (y: Int, row: IntArray) -> Unit): Bitmap {
    val all = ByteArray(width * height * 4)
    val row = IntArray(width)
    var at = 0
    for (y in 0 until height) {
        rows(y, row)
        for (pixel in row) {
            all[at++] = pixel.toByte()
            all[at++] = (pixel shr 8).toByte()
            all[at++] = (pixel shr 16).toByte()
            all[at++] = (pixel shr 24).toByte()
        }
    }
    return Bitmap(SkiaBitmap().apply { installPixels(straight(width, height), all, width * 4) })
}
actual fun Bitmap.encoded(format: PictureFormat, quality: Int): ByteArray {
    val kind = when (format) {
        PictureFormat.PNG -> EncodedImageFormat.PNG
        PictureFormat.JPEG -> EncodedImageFormat.JPEG
        PictureFormat.WEBP -> EncodedImageFormat.WEBP
    }
    return checkNotNull(image.encodeToData(kind, quality)) { "the picture could not be encoded" }.bytes
}
actual fun pictureSize(bytes: ByteArray): PictureSize? = runCatching {
    val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
    PictureSize(codec.width, codec.height, "image/" + codec.encodedImageFormat.name.lowercase())
}.getOrNull()

actual fun turnOf(bytes: ByteArray): Int = runCatching { Codec.makeFromData(Data.makeFromBytes(bytes)).encodedOrigin.ordinal + 1 }.getOrDefault(1)

actual fun Bitmap.turned(turn: Int): Bitmap {
    if (turn !in 2..8) return this
    val width = pixels.width
    val height = pixels.height
    val onItsSide = turn >= 5
    val out = checkNotNull(newBitmap(if (onItsSide) height else width, if (onItsSide) width else height)) { "no memory for the picture" }
    val w = width.toFloat()
    val h = height.toFloat()
    // Where a pixel at x, y goes, for each of the eight.
    val place = when (turn) {
        2 -> Matrix33(-1f, 0f, w, 0f, 1f, 0f, 0f, 0f, 1f)
        3 -> Matrix33(-1f, 0f, w, 0f, -1f, h, 0f, 0f, 1f)
        4 -> Matrix33(1f, 0f, 0f, 0f, -1f, h, 0f, 0f, 1f)
        5 -> Matrix33(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        6 -> Matrix33(0f, -1f, h, 1f, 0f, 0f, 0f, 0f, 1f)
        7 -> Matrix33(0f, -1f, h, -1f, 0f, w, 0f, 0f, 1f)
        else -> Matrix33(0f, 1f, 0f, -1f, 0f, w, 0f, 0f, 1f)
    }
    SkiaCanvas(out.pixels).concat(place).drawImage(image, 0f, 0f)
    return out.finished()
}

actual fun decodePicture(bytes: ByteArray, sample: Int): Bitmap? = runCatching {
    // Lying as it does in the file: an image made straight from the file would have been turned already.
    val whole = Codec.makeFromData(Data.makeFromBytes(bytes)).use { codec ->
        val all = SkiaBitmap().also { check(it.allocN32Pixels(codec.width, codec.height)) }
        codec.readPixels(all)
        Image.makeFromBitmap(all.setImmutable())
    }
    val pixels = SkiaBitmap()
    if (!pixels.allocN32Pixels((whole.width / sample).coerceAtLeast(1), (whole.height / sample).coerceAtLeast(1))) return null
    pixels.erase(0)
    SkiaCanvas(pixels).drawImageRect(
        whole, Rect(0f, 0f, whole.width.toFloat(), whole.height.toFloat()), Rect(0f, 0f, pixels.width.toFloat(), pixels.height.toFloat()), linear, null, true,
    )
    Bitmap(pixels).finished()
}.getOrNull()

actual class Tile actual constructor(piece: Bitmap) {
    private val image = piece.finished().image
    internal fun paint(left: Float, top: Float, scaleX: Float, scaleY: Float) = SkiaPaint().apply {
        shader = image.makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT, SamplingMode.LINEAR, Matrix33.makeTranslate(left, top).makeConcat(Matrix33.makeScale(scaleX, scaleY)))
    }
}
actual fun Canvas.drawTiles(tile: Tile, left: Float, top: Float, right: Float, bottom: Float, scaleX: Float, scaleY: Float) {
    drawRect(Rect(left, top, right, bottom), tile.paint(left, top, scaleX, scaleY))
}

actual class PencilPaint {
    private val paint = SkiaPaint().apply { isAntiAlias = true }
    private val shaders = arrayOfNulls<Shader>(GrainLayer.entries.size)

    internal fun fill(canvas: Canvas, path: Path, colour: Int, alpha: Int, layer: GrainLayer) {
        paint.color = (colour and 0xFFFFFF) or (alpha.coerceIn(0, 255) shl 24)
        paint.shader = shaders[layer.ordinal] ?: shaderOf(layer).also { shaders[layer.ordinal] = it }
        canvas.drawPath(path.asSkiaPath(), paint)
    }

    /** Opacity only, which takes on the paint's colour, so there is one tile for every pencil. */
    private fun shaderOf(layer: GrainLayer): Shader {
        val size = PencilGrain.SIZE
        val tile = Image.makeRaster(ImageInfo(size, size, ColorType.ALPHA_8, ColorAlphaType.PREMUL), PencilGrain.alphas(layer), size)
        val scale = PencilGrain.TEXEL_POINTS
        return tile.makeShader(FilterTileMode.REPEAT, FilterTileMode.REPEAT, SamplingMode.LINEAR, Matrix33.makeScale(scale, scale))
    }
}
actual fun PencilPaint.fillPath(canvas: Canvas, path: Path, colour: Int, alpha: Int, layer: GrainLayer) = fill(canvas, path, colour, alpha, layer)

// The outline of a stroke is many pieces laid over each other, and stroking it would draw the edge of every one:
// so the tape is filled whole, and its inside is taken out again, in a layer of its own.
actual class LiftedTapePaint {
    internal val fill = SkiaPaint().apply { isAntiAlias = true }
    internal val clear = SkiaPaint().apply { isAntiAlias = true; blendMode = BlendMode.DST_OUT }
}
actual fun LiftedTapePaint.drawPath(canvas: Canvas, path: Path, inside: Path?, colour: Int) {
    val skia = path.asSkiaPath()
    canvas.saveLayer(skia.bounds.inflate(1f), null)
    fill.color = colour
    canvas.drawPath(skia, fill)
    if (inside != null) canvas.drawPath(inside.asSkiaPath(), clear)
    canvas.restore()
}

/** All of it as Apple's graphics take it: blue, green, red and how opaque, the colours already weakened by that. */
internal fun Bitmap.premultiplied(): ByteArray =
    checkNotNull(pixels.readPixels(ImageInfo(pixels.width, pixels.height, ColorType.BGRA_8888, ColorAlphaType.PREMUL), pixels.width * 4, 0, 0)) { "the picture cannot be read" }
