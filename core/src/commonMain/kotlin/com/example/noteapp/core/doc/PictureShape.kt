package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/**
 * Turning a picture and cutting its edges off.
 *
 * Neither touches the file: the turn is part of the picture's [Transform], and what is left of it is an
 * [ImageCrop] beside it. So both can be taken back at any time, and nothing is lost by them.
 *
 * ## Stored, and as it is seen
 *
 * A turned picture is stored as its box *before* the turn, and is drawn turned about the middle of it. A photo
 * on its side therefore looks tall and is stored wide. Whoever moves, stretches or cuts it goes by what they
 * see, so all of that is worked out for [asShown] and turned back with [asStored].
 */

/** What is left of a picture: its edges as parts of the whole file's width and height, before any turn. */
@Serializable
data class ImageCrop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isWhole: Boolean get() = this == WHOLE

    /** The same part of the picture once that is turned clockwise by [quarters] quarter turns. */
    fun turned(quarters: Int): ImageCrop {
        var crop = this
        repeat(quarters.mod(4)) { crop = ImageCrop(1f - crop.bottom, crop.left, 1f - crop.top, crop.right) }
        return crop
    }

    /** Itself, or the whole picture when what a file says makes no sense: it must be shown all the same. */
    fun orWhole(): ImageCrop =
        if (left >= 0f && top >= 0f && right <= 1f && bottom <= 1f && width > 0f && height > 0f) this else WHOLE

    companion object {
        val WHOLE = ImageCrop()
    }
}

/** How many quarter turns clockwise, from 0 to 3. Another angle, which this app does not make, counts as the nearest. */
val Transform.quarterTurns: Int get() = (rotationDegrees / 90f).roundToInt().mod(4)

private val Transform.isOnItsSide: Boolean
    get() = quarterTurns % 2 == 1 && abs(rotationDegrees.mod(180f) - 90f) < 0.01f

/** The box a turned picture is seen in: the same middle, with width and height changed over if it lies on its side. */
fun Transform.asShown(): Transform = if (!isOnItsSide) this else copy(
    x = x + (width - height) / 2f, y = y + (height - width) / 2f, width = height, height = width,
)

/** The way back from [asShown], which is the same way. */
fun Transform.asStored(): Transform = asShown()

/** Dragging the frame round what is to be left of a picture. All of it in parts of the picture, as it is seen. */
object CropFrame {
    /** Which edges a drag has hold of: one, or the two that meet in a corner. */
    data class Grip(val left: Boolean = false, val top: Boolean = false, val right: Boolean = false, val bottom: Boolean = false)

    /** No side of what is left is shorter than this part of the picture, or it could not be taken hold of again. */
    const val LEAST: Float = 0.05f

    /** What is taken hold of at [x], [y], reaching [reachX] and [reachY] far. Null when no edge is near. */
    fun gripAt(crop: ImageCrop, x: Float, y: Float, reachX: Float, reachY: Float): Grip? {
        if (x < crop.left - reachX || x > crop.right + reachX || y < crop.top - reachY || y > crop.bottom + reachY) return null
        val (toLeft, toRight) = abs(x - crop.left) to abs(x - crop.right)
        val (toTop, toBottom) = abs(y - crop.top) to abs(y - crop.bottom)
        return Grip(
            left = toLeft <= reachX && toLeft <= toRight, right = toRight <= reachX && toRight < toLeft,
            top = toTop <= reachY && toTop <= toBottom, bottom = toBottom <= reachY && toBottom < toTop,
        ).takeIf { it != Grip() }
    }

    /** [from] with the edges of [grip] moved by [dx] and [dy], inside the picture. */
    fun dragged(from: ImageCrop, grip: Grip, dx: Float, dy: Float): ImageCrop = ImageCrop(
        left = if (grip.left) (from.left + dx).coerceIn(0f, maxOf(0f, from.right - LEAST)) else from.left,
        top = if (grip.top) (from.top + dy).coerceIn(0f, maxOf(0f, from.bottom - LEAST)) else from.top,
        right = if (grip.right) (from.right + dx).coerceIn(minOf(1f, from.left + LEAST), 1f) else from.right,
        bottom = if (grip.bottom) (from.bottom + dy).coerceIn(minOf(1f, from.top + LEAST), 1f) else from.bottom,
    )
}

object PictureShape {
    /** [from] turned a quarter clockwise about its middle, and moved or made smaller only if the page has no room for it. */
    fun turned(from: Transform, within: RectPt?): Transform {
        val turned = from.copy(rotationDegrees = (from.rotationDegrees + 90f).mod(360f))
        if (within == null) return turned
        val shown = turned.asShown()
        val scale = minOf(1f, within.width / shown.width, within.height / shown.height)
        val (width, height) = shown.width * scale to shown.height * scale
        return shown.copy(
            x = (shown.x + (shown.width - width) / 2f).coerceIn(within.left, maxOf(within.left, within.right - width)),
            y = (shown.y + (shown.height - height) / 2f).coerceIn(within.top, maxOf(within.top, within.bottom - height)),
            width = width, height = height,
        ).asStored()
    }

    /** Where [from], showing [before] of its picture, goes to show [after]: what is seen in both stays where it is. */
    fun cropped(from: Transform, before: ImageCrop, after: ImageCrop): Transform {
        val shown = from.asShown()
        val (old, new) = before.turned(from.quarterTurns) to after.turned(from.quarterTurns)
        val (width, height) = shown.width / old.width to shown.height / old.height
        return shown.copy(
            x = shown.x + (new.left - old.left) * width,
            y = shown.y + (new.top - old.top) * height,
            width = new.width * width, height = new.height * height,
        ).asStored()
    }
}

fun DocumentState.cropOf(image: ObjectId): ImageCrop = spec(image, Fields.CROP, ImageCrop.WHOLE).orWhole()

/**
 * Writes a picture's place and what is left of it as one step to undo. With [beside], it is anchored to the text and
 * measured from that paragraph. Refused when it is locked.
 */
fun NoteDocument.reshapeImage(
    image: ObjectId,
    placed: Transform,
    crop: ImageCrop = state.cropOf(image),
    beside: TextAnchoring.ParagraphTop? = null,
) {
    if (state.isLocked(image)) return
    edit(if (crop != state.cropOf(image)) "Crop picture" else "Turn picture") {
        setSpec(image, Fields.TRANSFORM, placed)
        if (crop != state.cropOf(image)) setSpec(image, Fields.CROP, crop)
        if (beside != null) {
            set(image, Fields.TEXT_ANCHOR, FieldValue.Ref(beside.paragraph))
            setFloat(image, Fields.TEXT_ANCHOR_DY, placed.y - beside.top)
        }
    }
}

/** What the pictures on [page] are of, as the person described them, top of the page first. */
fun DocumentState.describedImagesOn(page: ObjectId): List<ImageContent> =
    imagesOn(page).mapNotNull(::imageContent).filter { it.altText.isNotBlank() }.sortedBy { it.transform.asShown().y }
