package com.example.noteapp.core.doc

/**
 * A copied picture or recording, held for pasting - in this note, another note, or (a picture,
 * through the platform's system clipboard) another app.
 *
 * It holds the **bytes**, not an asset name: an asset name only means something inside the note it
 * came from, and a picture copied in one tab must paste into another. One per process, like
 * [com.example.noteapp.core.ink.StrokeClipboard], so copy and paste work across tabs and panes.
 */
class PictureClipboard {

    class Entry(
        val bytes: ByteArray,
        val extension: String,
        /** Where and how big the original was, in points, so a paste keeps its size and shape. */
        val transform: Transform,
        /**
         * What the platform put on the system clipboard for this copy - on Android a content URI -
         * so a paste can tell "our own copy, still there" (paste with its size) from "something
         * another app copied since" (paste as a new picture).
         */
        val systemToken: String? = null,
        /** Set when what was copied is a recording: its length, colour and when it was made. */
        val recording: AudioTrack? = null,
        /** Set when what was copied is a graph: [bytes] are then a picture of it, for other apps. */
        val graph: GraphSpec? = null,
        val crop: ImageCrop = ImageCrop.WHOLE,
        val altText: String = "",
    ) {
        fun withToken(token: String) = Entry(bytes, extension, transform, token, recording, graph, crop, altText)
    }

    var entry: Entry? = null
        private set

    /** True when there is anything to paste, picture or recording. */
    val hasPicture: Boolean get() = entry != null

    fun copy(entry: Entry) {
        this.entry = entry
    }

    fun clear() {
        entry = null
    }

    companion object {
        /** How far a paste is offset from the original, so the copy is visibly a second picture. */
        const val PASTE_OFFSET_POINTS: Float = 16f

        /**
         * Where a pasted copy of [original] goes: offset down and right, so it is seen to be a copy
         * rather than lying exactly on top of the original. If that would leave the page, it goes to
         * the page's top-left margin instead; and a copy larger than the page is shrunk to fit,
         * keeping its proportions. [within] is null on an unbounded canvas.
         */
        fun placementFor(original: Transform, within: RectPt?, marginPoints: Float = 36f): Transform =
            shownPlacementFor(original.asShown(), within, marginPoints).asStored()

        private fun shownPlacementFor(original: Transform, within: RectPt?, marginPoints: Float): Transform {
            val moved = original.copy(
                x = original.x + PASTE_OFFSET_POINTS,
                y = original.y + PASTE_OFFSET_POINTS,
                rotationDegrees = original.rotationDegrees,
            )
            if (within == null) return moved
            var placed = moved
            val roomWidth = within.width - marginPoints * 2f
            val roomHeight = within.height - marginPoints * 2f
            if (placed.width > roomWidth || placed.height > roomHeight) {
                val scale = minOf(roomWidth / placed.width, roomHeight / placed.height).coerceAtLeast(0.01f)
                placed = placed.copy(width = placed.width * scale, height = placed.height * scale)
            }
            val fits = placed.x >= within.left && placed.y >= within.top &&
                placed.x + placed.width <= within.right && placed.y + placed.height <= within.bottom
            return if (fits) placed else placed.copy(x = within.left + marginPoints, y = within.top + marginPoints)
        }
    }
}

/**
 * Places a picture from the clipboard, as one undo step. The file must already have been written
 * with `OpenNote.writeAsset`, as for any picture.
 */
fun NoteDocument.pastePicture(page: com.example.noteapp.core.common.ObjectId, asset: String, placement: Transform, crop: ImageCrop = ImageCrop.WHOLE, altText: String = "") =
    edit("Paste picture") {
        val image = create(type = ObjectTypes.IMAGE, parent = page)
        setText(image, Fields.ASSET, asset)
        setSpec(image, Fields.TRANSFORM, placement)
        if (!crop.isWhole) setSpec(image, Fields.CROP, crop)
        if (altText.isNotEmpty()) setText(image, Fields.ALT_TEXT, altText)
        image
    }
