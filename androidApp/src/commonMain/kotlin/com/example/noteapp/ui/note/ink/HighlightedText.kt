package com.example.noteapp.ui.note.ink

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.ink.TextLine
import com.example.noteapp.core.ink.TextLineFinder
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.ui.note.image.ImageLayer
import com.example.noteapp.ui.note.pdf.PdfLayer
import com.example.noteapp.ui.note.text.PlacedTextFrame
import com.example.noteapp.ui.note.text.TextFrameCache
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The text a highlighter runs along, whatever kind it is: typed here, printed in a PDF or a picture, or written by hand.
 *
 * Typed text is known. Print is found in the picture of the page that is on the screen anyway, which needs no reader and
 * no network, and is the same on every system and for a scan. That picture is gone through once, in the background, before
 * the pen comes down: see [prepare]. Nothing here ever waits for it.
 */
class HighlightedText(
    private val frames: TextFrameCache,
    private val images: ImageLayer,
    private val pdf: PdfLayer,
    private val ink: PageInkCache,
    private val scope: CoroutineScope,
    private val looking: CoroutineDispatcher = Dispatchers.Default,
) {
    private val lock = Guard()

    /** By picture, the one used last at the end. */
    private val found = LinkedHashMap<String, PrintedMarks>()
    private val underWay = HashSet<String>()

    /** Goes through the PDF and the pictures on [page], if that has not been done. Asked for in every frame. */
    fun prepare(page: ObjectId) {
        pdf.pageRef(page)?.let(::marksOf)
        for (placed in pdf.placedOn(page)) marksOf(placed.ref)
        for (picture in images.imagesOn(page)) marksOf(picture.asset) { images.bitmapHeld(picture.asset) }
    }

    fun lineUnder(page: ObjectId, x0: Float, y0: Float, x1: Float, y1: Float): TextLine? {
        val x = (x0 + x1) / 2f
        val y = (y0 + y1) / 2f
        val floating = frames.framesOn(page).filter { it.kind != com.example.noteapp.ui.note.text.TextFrameKind.BODY } +
            frames.tablesOn(page).flatMap { table -> table.cells.map { it.frame } }
        typed(floating, x0, y0, x1, y1)?.let { return it }

        for (picture in images.imagesOn(page).asReversed()) {
            if (!picture.transform.holds(x, y)) continue
            val marks = marksOf(picture.asset) { images.bitmapHeld(picture.asset) } ?: continue
            val crop = picture.crop
            printed(picture.transform, x0, y0, x1, y1) { u, v -> marks.isMarked(crop.left + u * crop.width, crop.top + v * crop.height) }?.let { return it }
        }
        for (placed in pdf.placedOn(page).asReversed()) {
            if (!placed.transform.holds(x, y)) continue
            marksOf(placed.ref)?.let { printed(placed.transform, x0, y0, x1, y1, it::isMarked) }?.let { return it }
        }
        typed(frames.framesOn(page) - floating.toSet(), x0, y0, x1, y1)?.let { return it }

        val ref = pdf.pageRef(page)
        val size = pdf.sizeOf(page)
        if (ref != null && size != null) {
            marksOf(ref)?.let { printed(Transform(0f, 0f, size.first, size.second), x0, y0, x1, y1, it::isMarked) }?.let { return it }
        }
        return written(page, x0, y0, x1, y1)
    }

    private fun typed(frames: List<PlacedTextFrame>, x0: Float, y0: Float, x1: Float, y1: Float): TextLine? {
        if (abs(y1 - y0) > STEEPEST * abs(x1 - x0) && hypot(x1 - x0, y1 - y0) > SHORT) return null
        val left = minOf(x0, x1)
        val right = maxOf(x0, x1)
        val y = (y0 + y1) / 2f
        for (frame in frames.asReversed()) {
            val line = frame.layout.lines.filter { !it.isEmpty && it.segments.isNotEmpty() }.minByOrNull { abs(frame.textOriginY + (it.topPoints + it.bottomPoints) / 2f - y) } ?: continue
            if (y < frame.textOriginY + line.topPoints - BESIDE || y > frame.textOriginY + line.bottomPoints + BESIDE) continue
            if (right < frame.textOriginX + line.bounds.left || left > frame.textOriginX + line.bounds.right) continue
            val letters = line.segments.maxOf { it.style.sizePoints }
            val top = frame.textOriginY + line.baselinePoints - ABOVE * letters
            val bottom = frame.textOriginY + line.baselinePoints + BELOW * letters
            return TextLine(left, (top + bottom) / 2f, 0f, bottom - top)
        }
        return null
    }

    /** In a picture at [place]. [isMarked] is asked for places from 0 to 1 across it and down it. */
    private fun printed(place: Transform, x0: Float, y0: Float, x1: Float, y1: Float, isMarked: (Float, Float) -> Boolean): TextLine? {
        val turn = place.rotationDegrees * PI.toFloat() / 180f
        val cos = cos(turn)
        val sin = sin(turn)
        val middleX = place.x + place.width / 2f
        val middleY = place.y + place.height / 2f
        return lineAlong(x0, y0, x1, y1, TextLine.angleOf(0f, 0f, cos, sin)) { finder ->
            finder.fill { x, y ->
                val dx = x - middleX
                val dy = y - middleY
                isMarked((dx * cos + dy * sin) / place.width + 0.5f, (dy * cos - dx * sin) / place.height + 0.5f)
            }
        }
    }

    private fun written(page: ObjectId, x0: Float, y0: Float, x1: Float, y1: Float): TextLine? {
        val around = RectPt(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1)).inflate(AROUND)
        val strokes = ink.strokesInDrawOrder(page).filter { !it.drawsBeneathInk && !it.brush.isTape && it.bounds.intersects(around) }
        if (strokes.isEmpty()) return null
        return lineAlong(x0, y0, x1, y1, 0f) { finder -> for (stroke in strokes) finder.stroke(stroke.points.x, stroke.points.y, stroke.brush.sizePoints / 2f) }
    }

    /** Along the lines as they should be, or, in a page that was photographed or written askew, along the stroke. */
    private fun lineAlong(x0: Float, y0: Float, x1: Float, y1: Float, angle: Float, ink: (TextLineFinder) -> Unit): TextLine? {
        TextLineFinder(x0, y0, x1, y1, angle).also(ink).line()?.let { return it }
        val own = TextLine.angleOf(x0, y0, x1, y1)
        val off = abs(own - angle).let { minOf(it, PI.toFloat() - it) }
        if (hypot(x1 - x0, y1 - y0) < LONG || off < 0.005f || off > ASKEW) return null
        return TextLineFinder(x0, y0, x1, y1, own).also(ink).line()
    }

    private fun marksOf(ref: PdfPageRef): PrintedMarks? = marksOf("${ref.asset}#${ref.index}") { pdf.bitmapHeld(ref) }

    private fun marksOf(id: String, bitmap: () -> Bitmap?): PrintedMarks? {
        lock.hold {
            found.remove(id)?.let { found[id] = it; return it }
            if (id in underWay) return null
        }
        val picture = bitmap() ?: return null
        lock.hold { underWay += id }
        scope.launch(looking) {
            val marks = runCatching { PrintedMarks.of(picture) }.getOrNull()
            lock.hold {
                // What could not be gone through is not tried again in every frame.
                if (marks != null) { underWay -= id; found[id] = marks }
                while (found.size > KEPT) found.remove(found.keys.first())
            }
        }
        return null
    }

    private fun Transform.holds(x: Float, y: Float): Boolean = ImageLayer.rotatedBoundsOf(bounds, rotationDegrees).contains(x, y)

    private companion object {
        const val KEPT = 12
        const val BESIDE = 6f
        const val AROUND = 90f
        const val SHORT = 8f
        const val STEEPEST = 0.47f

        /** What letters take up over and under the line they stand on, as parts of their size, with a little room. */
        const val ABOVE = 0.84f
        const val BELOW = 0.28f

        /** How long a stroke has to be for its own direction to say anything, in points, and how far askew a page can be. */
        const val LONG = 40f
        const val ASKEW = 0.3f
    }
}
