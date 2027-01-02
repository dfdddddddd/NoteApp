package com.example.noteapp.ui.note.ink

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.isLightPaper
import com.example.noteapp.ui.note.text.fillOf
import com.example.noteapp.ui.note.image.ImageLayer
import com.example.noteapp.ui.note.pdf.PdfLayer
import com.example.noteapp.ui.note.text.TextFrameCache
import kotlin.math.roundToInt

/**
 * How a highlighter is mixed with what it lies on, so that it looks like ink *under* the text although the text, in a
 * PDF or a photograph, is part of the picture and nothing can be put beneath it.
 *
 * On light paper it takes light away, as a real one does: white paper gets its colour and black letters stay as black as
 * they were. On dark paper it adds light instead, so that white letters stay white. On plain paper both come out as the
 * colour laid on thinly, which is what a highlighter always looked like here.
 */
enum class HighlightMix(private val isLight: Boolean, private val isOnPaper: Boolean) {
    LIGHT(true, true),
    DARK(false, true),

    /** The same where there may be nothing at all below: in a picture without paper, or a page that is laid over another. */
    LIGHT_OR_NOTHING(true, false),
    DARK_OR_NOTHING(false, false),
    ;

    val opposite: HighlightMix
        get() = when (this) {
            LIGHT -> DARK
            DARK -> LIGHT
            LIGHT_OR_NOTHING -> DARK_OR_NOTHING
            DARK_OR_NOTHING -> LIGHT_OR_NOTHING
        }

    /**
     * On paper it is done with the plain multiplication a graphics chip does for free. That needs a solid colour, and would
     * make a hole where there is no paper.
     */
    val blend: BlendMode
        get() = if (!isLight) BlendMode.Screen else if (isOnPaper) BlendMode.Modulate else BlendMode.Multiply

    /** What to draw a mark of [brush] with, where it is laid on with [alpha], which leaves out that of its colour. */
    fun colour(brush: BrushSpec, alpha: Float): ArgbColor {
        val color = brush.color
        val thick = (alpha * color.alpha / 255f).coerceIn(0f, 1f)
        if (!isOnPaper) return color.withAlpha((thick * 255).roundToInt())
        fun part(value: Int): Int = (if (isLight) 255 - (255 - value) * thick else value * thick).roundToInt()
        return ArgbColor.of(0xFF, part(color.red), part(color.green), part(color.blue))
    }

    companion object {
        fun on(paper: ArgbColor, mayBeNothing: Boolean = false): HighlightMix =
            if (paper.isLightPaper) { if (mayBeNothing) LIGHT_OR_NOTHING else LIGHT } else if (mayBeNothing) DARK_OR_NOTHING else DARK
    }
}

/** What the highlighters of a page lie on: its paper, and in [elsewhere], in page points, what is dark on light paper or light on dark. */
class HighlightGround(val mix: HighlightMix, val elsewhere: Path? = null)

/** Runs [draw] for each kind of ground, held to where that is. */
internal inline fun DrawScope.onEachGround(ground: HighlightGround, draw: DrawScope.(HighlightMix) -> Unit) {
    val elsewhere = ground.elsewhere ?: return draw(ground.mix)
    clipPath(elsewhere, ClipOp.Difference) { draw(ground.mix) }
    clipPath(elsewhere, ClipOp.Intersect) { draw(ground.mix.opposite) }
}

/** What is on a page beside its ink, as far as a highlighter can lie on it. */
class HighlightedThings(val cache: TextFrameCache, val images: ImageLayer?, val pdf: PdfLayer?, val floatingOrder: (ObjectId) -> List<ObjectId>)

/** What [page] is under its highlighters: [paper], and the PDF, pictures, sticky notes and tables on it. */
internal fun highlightGroundOf(page: ObjectId, paper: ArgbColor, text: HighlightedThings?, mayBeNothing: Boolean = false): HighlightGround {
    val isPdf = text?.pdf?.isPdfPage(page) == true
    val mix = HighlightMix.on(if (isPdf) ArgbColor.WHITE else paper, mayBeNothing)
    if (text == null) return HighlightGround(mix)
    val isLight = isPdf || paper.isLightPaper

    // Bottom first, for what lies on top decides.
    val places = HashMap<ObjectId, MutableList<Pair<Transform, Boolean>>>()
    fun put(id: ObjectId, place: Transform, light: Boolean) { places.getOrPut(id) { ArrayList() } += place to light }
    for (picture in text.images?.imagesOn(page).orEmpty()) text.images?.isLight(picture.asset)?.let { put(picture.id, picture.transform, it) }
    for (placed in text.pdf?.placedOn(page).orEmpty()) put(placed.id, placed.transform, true)
    for (frame in text.cache.framesOn(page)) frame.spec.fill?.let { put(frame.id, frame.outer.asTransform(), it.isLightPaper) }
    for (table in text.cache.tablesOn(page)) for (cell in table.cells) {
        table.spec.fillOf(cell.style, cell.position)?.let { put(table.id, cell.frame.outer.asTransform(), it.isLightPaper) }
    }
    if (places.values.all { all -> all.all { it.second == isLight } }) return HighlightGround(mix)

    val order = text.floatingOrder(page)
    var elsewhere = Path()
    for (id in order + (places.keys - order.toSet())) for ((place, light) in places[id].orEmpty()) {
        elsewhere = Path.combine(if (light == isLight) PathOperation.Difference else PathOperation.Union, elsewhere, place.outline())
    }
    return HighlightGround(mix, elsewhere.takeUnless { it.isEmpty })
}

private fun com.example.noteapp.core.doc.RectPt.asTransform() = Transform(left, top, width, height)

private fun Transform.outline(): Path = Path().apply {
    addRect(Rect(x, y, x + width, y + height))
    if (rotationDegrees != 0f) {
        val matrix = androidx.compose.ui.graphics.Matrix()
        matrix.translate(x + width / 2f, y + height / 2f)
        matrix.rotateZ(rotationDegrees)
        matrix.translate(-x - width / 2f, -y - height / 2f)
        transform(matrix)
    }
}

