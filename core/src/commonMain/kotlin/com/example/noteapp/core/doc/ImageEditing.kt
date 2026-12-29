package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.stringOrNull
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pictures on a page.
 *
 * An image object holds *where* and *which*, never the pixels: the picture is a file under
 * `assets/` (see [com.example.noteapp.core.format.AssetNames]) and the object names it. That keeps
 * the journal small however large the photograph, lets the same file back several objects, and
 * means moving or rotating a picture is a transform write like any other.
 */

/** What an image object is, as the renderer and the handles see it. */
data class ImageContent(
    val id: ObjectId,
    val asset: String,
    val transform: Transform,
    val altText: String,
    val locked: Boolean,
    val crop: ImageCrop = ImageCrop.WHOLE,
)

fun DocumentState.imagesOn(page: ObjectId): List<ObjectId> =
    children(page, ObjectTypes.IMAGE)

/**
 * An image's content, or null if the object names no asset - which is how a half-written or
 * foreign object reads, and renderers skip it rather than failing the page.
 */
fun DocumentState.imageContent(image: ObjectId): ImageContent? {
    val asset = assetNameOf(image) ?: return null
    return ImageContent(
        id = image,
        asset = asset,
        transform = transformOfObject(image),
        altText = field(image, Fields.ALT_TEXT).stringOrNull().orEmpty(),
        locked = isLocked(image),
        crop = cropOf(image),
    )
}

/**
 * Places a picture whose file has already been written with `OpenNote.writeAsset`.
 *
 * The file comes first and this second, for the reason strokes work that way: the operation is
 * durable the moment it returns, and a durable reference to a file that is not there is a hole in
 * the user's page.
 */
fun NoteDocument.addImage(
    page: ObjectId,
    asset: String,
    bounds: RectPt,
    altText: String = "",
): ObjectId = edit("Add image") {
    val image = create(type = ObjectTypes.IMAGE, parent = page)
    setText(image, Fields.ASSET, asset)
    setSpec(
        image,
        Fields.TRANSFORM,
        Transform(x = bounds.left, y = bounds.top, width = bounds.width, height = bounds.height),
    )
    if (altText.isNotEmpty()) setText(image, Fields.ALT_TEXT, altText)
    image
}

/** Says what is on a picture, for the search and for someone who hears the page. */
fun NoteDocument.setImageAltText(image: ObjectId, altText: String) {
    if (state.isLocked(image)) return
    edit("Describe image") { setText(image, Fields.ALT_TEXT, altText.trim()) }
}

/**
 * Deletes a picture. Refused when locked, like every other destructive edit: the lock is enforced
 * here so that no caller can forget it. Undoable, because the object is only tombstoned and its
 * file is kept for as long as any object names it.
 */
fun NoteDocument.deleteImage(image: ObjectId) {
    if (state.isLocked(image)) return
    edit("Delete image") { delete(image) }
}

/**
 * How big to place a picture of [pixelWidth] x [pixelHeight] pixels.
 *
 * Scaled down to fit [maxWidth] x [maxHeight], keeping its proportions, and never scaled *up*: a
 * small picture placed on a page should not arrive blurry. A picture is shown at one point per
 * [pointsPerPixel] of its own resolution unless that is too big for the space.
 */
object ImageFit {
    fun size(
        pixelWidth: Int,
        pixelHeight: Int,
        maxWidth: Float,
        maxHeight: Float,
        pointsPerPixel: Float = 0.5f,
    ): Pair<Float, Float> {
        require(pixelWidth > 0 && pixelHeight > 0) { "an image has to have pixels" }
        val naturalWidth = pixelWidth * pointsPerPixel
        val naturalHeight = pixelHeight * pointsPerPixel
        val scale = min(1f, min(maxWidth / naturalWidth, maxHeight / naturalHeight))
        return naturalWidth * scale to naturalHeight * scale
    }

    /**
     * [current] put back to the size a picture of [pixelWidth] x [pixelHeight] arrived at: its own
     * proportions, fitted in [maxWidth] x [maxHeight] - with its top-left corner where it is, because
     * "reset the size" is not "move it". Nor is it "turn it back" or "show all of it": quarter turns
     * and [crop] stay. A slant, which this app does not make, goes.
     */
    fun reset(current: Transform, pixelWidth: Int, pixelHeight: Int, maxWidth: Float, maxHeight: Float, crop: ImageCrop = ImageCrop.WHOLE): Transform {
        val across = (pixelWidth * crop.width).roundToInt().coerceAtLeast(1)
        val down = (pixelHeight * crop.height).roundToInt().coerceAtLeast(1)
        val turns = current.quarterTurns
        val (width, height) = if (turns % 2 == 0) size(across, down, maxWidth, maxHeight) else size(down, across, maxWidth, maxHeight)
        val shown = current.asShown()
        return Transform(shown.x, shown.y, width, height, rotationDegrees = turns * 90f).asStored()
    }
}
