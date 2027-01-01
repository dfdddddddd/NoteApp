package com.example.noteapp.core.office

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.VerticalAlign

/** A presentation, as things to draw. Everything is in points, as pages are. */
class SlideDeck(
    val widthPoints: Float,
    val heightPoints: Float,
    val slides: List<Slide>,
    /** Whether something is drawn as an empty frame, such as a chart of a rare kind. */
    val hasGaps: Boolean,
    private val file: OfficePackage,
) {
    /** The bytes of a picture named by [SlidePicture.part]. */
    fun picture(part: String): ByteArray? = OfficePackage.guarded { file.bytes(part) }
}

class Slide(val background: SlideFill?, /** Bottom first. */ val shapes: List<SlideShape>)

sealed interface SlideFill {
    data class Solid(val color: ArgbColor) : SlideFill

    /** Colours at places from 0 to 1. [degrees] go clockwise from left to right; null spreads from the middle. */
    data class Gradient(val stops: List<Pair<Float, ArgbColor>>, val degrees: Float?) : SlideFill
    data class Picture(val picture: SlidePicture) : SlideFill
}

/**
 * A picture in the file, less what is cut off at each side, in parts of its size; less than nothing leaves that much
 * free. [opacity] is from 0 to 1. With [tiles] it is laid down over and over, at so many times its own size.
 */
data class SlidePicture(
    val part: String,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
    val opacity: Float = 1f,
    val tiles: Pair<Float, Float>? = null,
)

data class SlideLine(val color: ArgbColor, val widthPoints: Float, val dashed: Boolean = false, val arrowAtStart: Boolean = false, val arrowAtEnd: Boolean = false)

class SlideText(
    val paragraphs: List<RichParagraph>,
    val left: Float = 7.2f,
    val top: Float = 3.6f,
    val right: Float = 7.2f,
    val bottom: Float = 3.6f,
    val align: VerticalAlign = VerticalAlign.TOP,
    /** False for text that goes on in one line however narrow its box. */
    val wraps: Boolean = true,
    /** Whether all of the text together is in the middle of its box, as one block. */
    val inMiddle: Boolean = false,
    /** Text written up or down the page: how far it is turned, clockwise. */
    val turned: Float = 0f,
    /** How small it may be made to fit its box, for the app's letters are not as wide as those it was set in. */
    val smallest: Float = 0.8f,
) {
    /** The same with so much less room: left, top, right, bottom. */
    internal fun within(less: List<Float>) = SlideText(paragraphs, left + less[0], top + less[1], right + less[2], bottom + less[3], align, wraps, inMiddle, turned, smallest)
}

class SlideShape(
    val box: RectPt,
    /** Clockwise about the middle of [box]. */
    val degrees: Float = 0f,
    val flippedAcross: Boolean = false,
    val flippedDown: Boolean = false,
    val outline: List<SlideOutline> = emptyList(),
    val fill: SlideFill? = null,
    val line: SlideLine? = null,
    val text: SlideText? = null,
    val table: SlideTable? = null,
)

class SlideTable(val columnWidths: List<Float>, val rowHeights: List<Float>, val cells: List<SlideTableCell>)

class SlideTableCell(
    val row: Int,
    val column: Int,
    val rowSpan: Int,
    val columnSpan: Int,
    val text: SlideText?,
    val fill: SlideFill?,
    /** Left, top, right, bottom. */
    val lines: List<SlideLine?>,
)

/** One line of a shape, from the corner of its box. */
class SlideOutline(val steps: List<Step>, val filled: Boolean = true, val drawn: Boolean = true) {
    sealed interface Step {
        data class Move(val x: Float, val y: Float) : Step
        data class Line(val x: Float, val y: Float) : Step
        data class Curve(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val x: Float, val y: Float) : Step
        data object Close : Step
    }
}
