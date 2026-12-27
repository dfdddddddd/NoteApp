package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.FractionalIndex
import com.example.noteapp.core.oplog.StructuralFields
import com.example.noteapp.core.oplog.longOrNull
import com.example.noteapp.core.oplog.refOrNull

/**
 * Audio recorded while writing: the track itself, and a mark on every stroke written during it.
 *
 * ## Why a mark on the stroke, not a clock
 *
 * A stroke's own timestamps come from the touch screen's clock, which restarts at every boot and
 * is not wall-clock time. Comparing it with an audio recording's start would be right until the
 * tablet restarts and quietly wrong afterwards - strokes from another day would claim to be inside
 * a recording. So the recorder tells the committer *where in the recording it is* when a stroke is
 * committed, and the stroke carries that: a reference to the track and an offset in milliseconds.
 * There is no clock to disagree.
 *
 * ## The track is created when recording starts
 *
 * Strokes need something to point at while the recording is still running, so the track object
 * exists from the first moment and is *completed* (given its file and length) when the recording
 * stops. A recording that never completes - the app was killed - leaves a track with no file,
 * which is simply ignored; the marks on its strokes then point at nothing and do no harm.
 */
data class AudioMark(val track: ObjectId, val atMillis: Long)

/**
 * Where a recording sits on a page of the note, and how big it is, in the page's points.
 *
 * A placed recording is a child of its page, exactly as a picture is. That is what makes every
 * picture action - moving, resizing, locking, stacking, anchoring to text, being copied with the
 * page - the same code for both, rather than a second version of each that drifts.
 */
data class AudioPlacement(val page: ObjectId, val transform: Transform) {
    val x: Float get() = transform.x
    val y: Float get() = transform.y
}

/** A finished recording. */
data class AudioTrack(
    val id: ObjectId,
    /** The file under `assets/`. */
    val asset: String,
    val durationMillis: Long,
    val startedAtMillis: Long,
    /** Null while it is only the floating player; set while it is on a page. */
    val placement: AudioPlacement? = null,
    /** Locked in place: it cannot be changed until unlocked. */
    val locked: Boolean = false,
    /** Null for the default colour. */
    val color: ArgbColor? = null,
)

/** The colours a recording can be, in the order the menu shows them. */
object AudioColors {
    val ALL: List<ArgbColor> = StickyColors.ALL

    /** What a recording with no colour of its own is drawn in. */
    val DEFAULT: ArgbColor = ArgbColor.of(0xFF, 0xE3, 0xE7, 0xEE)
}

/** The size and place a recording gets when it is put on a page. */
object RecordingShape {
    const val WIDTH_POINTS: Float = 168f
    const val HEIGHT_POINTS: Float = 40f

    /** How much of what is on screen a new one may take up: readable, without covering the writing. */
    private const val SHARE_OF_VIEW = 0.4f
    private const val MIN_WIDTH_POINTS = 16f

    /**
     * In the middle of what is [visible], and small enough to sit there at any zoom - at 800% a
     * recording of its ordinary size would be wider than the screen. Kept on the [page]; null is
     * paper with no edge.
     */
    fun placedIn(visible: RectPt, page: RectPt?): Transform {
        val width = (visible.width * SHARE_OF_VIEW).coerceIn(MIN_WIDTH_POINTS, WIDTH_POINTS)
        val height = width * HEIGHT_POINTS / WIDTH_POINTS
        var x = (visible.left + visible.right - width) / 2f
        var y = (visible.top + visible.bottom - height) / 2f
        if (page != null) {
            x = x.coerceIn(page.left, (page.right - width).coerceAtLeast(page.left))
            y = y.coerceIn(page.top, (page.bottom - height).coerceAtLeast(page.top))
        }
        return Transform(x, y, width, height)
    }

    /** [stored] with the ordinary size, where a recording was saved with none. */
    fun sized(stored: Transform): Transform =
        if (stored.width > 0f && stored.height > 0f) stored
        else stored.copy(width = WIDTH_POINTS, height = HEIGHT_POINTS)
}

/**
 * Puts a recording on [page] at [at], in front of what is there. It can then be moved, resized,
 * locked, coloured and stacked like a picture. A recording not placed is only the floating player.
 */
fun NoteDocument.placeAudioTrack(track: ObjectId, page: ObjectId, at: Transform) =
    edit("Add recording to page") {
        val front = state.children(page).lastOrNull { it != track }?.let(state::orderOf)
        setParent(track, page)
        setOrder(track, FractionalIndex.after(front))
        setSpec(track, Fields.TRANSFORM, at)
    }

/** Takes a recording off its page. The recording stays in the note, as the floating player. */
fun NoteDocument.unplaceAudioTrack(track: ObjectId) = edit("Remove recording from page") { unplace(track) }

/**
 * Off its page and back to the note itself, unlocked and unanchored: neither means anything for a
 * recording that is nowhere in particular.
 */
private fun NoteDocument.Editor.unplace(track: ObjectId) {
    setParent(track, DocumentState.ROOT)
    if (state.field(track, Fields.TEXT_ANCHOR) != null) {
        clear(track, Fields.TEXT_ANCHOR)
        clear(track, Fields.TEXT_ANCHOR_DY)
    }
    if (state.isLocked(track)) setBool(track, Fields.LOCKED, false)
}

/**
 * Removes [target] as part of clearing or deleting its page.
 *
 * A recording is only ever deleted by deleting *it*. Losing an hour of audio because the page it
 * happened to sit on was cleared is not what anybody clearing a page means, so it goes back to
 * the floating player instead.
 */
internal fun NoteDocument.Editor.removeWithPage(target: ObjectId) {
    if (state.typeOf(target) == ObjectTypes.AUDIO_TRACK) unplace(target) else delete(target)
}

/**
 * Brings recordings placed by an earlier version onto their pages. They used to stay children of
 * the note and name their page in a field; nothing else about them has changed. Returns true if
 * there were any.
 */
fun NoteDocument.adoptPlacedRecordings(): Boolean = withDocumentLock {
    val old = state.children(DocumentState.ROOT).filter {
        state.typeOf(it) == ObjectTypes.AUDIO_TRACK && state.field(it, Fields.AUDIO_PAGE).refOrNull() != null
    }
    if (old.isEmpty()) return@withDocumentLock false
    edit("Place recordings", undoable = false) {
        for (track in old) {
            val page = state.field(track, Fields.AUDIO_PAGE).refOrNull() ?: continue
            if (state.exists(page) && !state.isDeleted(page)) {
                val front = state.children(page).lastOrNull()?.let(state::orderOf)
                setParent(track, page)
                setOrder(track, FractionalIndex.after(front))
                setSpec(track, Fields.TRANSFORM, RecordingShape.sized(state.transformOfObject(track)))
            }
            clear(track, Fields.AUDIO_PAGE)
        }
    }
    true
}

fun NoteDocument.setAudioColor(track: ObjectId, color: ArgbColor?) {
    if (state.isLocked(track)) return
    edit("Colour recording") {
        if (color == null) set(track, Fields.AUDIO_COLOR, FieldValue.Absent) else setSpec(track, Fields.AUDIO_COLOR, color)
    }
}

/**
 * Places a copy of a recording, as one undo step. Its file must already have been written with
 * `OpenNote.writeAsset`; writing tied to the original stays tied to the original.
 */
fun NoteDocument.pasteRecording(page: ObjectId, asset: String, copied: AudioTrack, at: Transform): ObjectId =
    edit("Paste recording") {
        val track = create(type = ObjectTypes.AUDIO_TRACK, parent = page)
        setText(track, Fields.ASSET, asset)
        setLong(track, Fields.AUDIO_DURATION, copied.durationMillis)
        setLong(track, Fields.AUDIO_STARTED_AT, copied.startedAtMillis)
        copied.color?.let { setSpec(track, Fields.AUDIO_COLOR, it) }
        setSpec(track, Fields.TRANSFORM, at)
        track
    }

/** Starts a track: the object strokes can point at while the recording runs. */
fun NoteDocument.beginAudioTrack(startedAtMillis: Long): ObjectId = edit("Record audio", undoable = false) {
    val track = create(type = ObjectTypes.AUDIO_TRACK, parent = DocumentState.ROOT)
    setLong(track, Fields.AUDIO_STARTED_AT, startedAtMillis)
    track
}

/** Completes a track once its file is safely stored. Order matters: the file first, then this. */
fun NoteDocument.finishAudioTrack(track: ObjectId, asset: String, durationMillis: Long) =
    edit("Record audio", undoable = false) {
        setText(track, Fields.ASSET, asset)
        setLong(track, Fields.AUDIO_DURATION, durationMillis)
    }

/** Removes a recording. Its marks stay on the strokes, pointing at nothing. */
fun NoteDocument.deleteAudioTrack(track: ObjectId) = edit("Delete recording") { delete(track) }

/**
 * Drops a track whose recording never came to anything. The counterpart of [beginAudioTrack], and
 * like it not an edit the user made: undo must not offer to bring an empty recording back.
 */
fun NoteDocument.discardAudioTrack(track: ObjectId) =
    edit("Record audio", undoable = false) { delete(track) }

/** The finished recordings, oldest first, whether on a page or only in the note. */
fun DocumentState.audioTracks(): List<AudioTrack> =
    (children(DocumentState.ROOT, ObjectTypes.AUDIO_TRACK).mapNotNull { audioTrack(it, page = null) } + pages().flatMap(::recordingsOn))
        .sortedBy { it.startedAtMillis }

/** The recordings on one page, bottom first. */
fun DocumentState.recordingsOn(page: ObjectId): List<AudioTrack> =
    children(page, ObjectTypes.AUDIO_TRACK).mapNotNull { audioTrack(it, page) }

/** One recording, or null if [id] is not a finished one. */
fun DocumentState.audioTrackOf(id: ObjectId): AudioTrack? {
    if (typeOf(id) != ObjectTypes.AUDIO_TRACK || isDeleted(id)) return null
    val parent = field(id, StructuralFields.PARENT).refOrNull()
    return audioTrack(id, page = parent?.takeIf { it != DocumentState.ROOT && !isDeleted(it) })
}

private fun DocumentState.audioTrack(id: ObjectId, page: ObjectId?): AudioTrack? {
    if (typeOf(id) != ObjectTypes.AUDIO_TRACK) return null
    // No file or no length: still being recorded, or never finished.
    val asset = assetNameOf(id) ?: return null
    val duration = field(id, Fields.AUDIO_DURATION).longOrNull() ?: return null
    return AudioTrack(
        id = id,
        asset = asset,
        durationMillis = duration,
        startedAtMillis = field(id, Fields.AUDIO_STARTED_AT).longOrNull() ?: 0L,
        placement = page?.let { AudioPlacement(it, RecordingShape.sized(transformOfObject(id))) },
        locked = isLocked(id),
        color = spec<ArgbColor?>(id, Fields.AUDIO_COLOR, null),
    )
}

/** Where in a recording [stroke] was written, or null if it was not written during one. */
fun DocumentState.audioMarkOf(stroke: ObjectId): AudioMark? {
    val track = field(stroke, Fields.AUDIO_REF).refOrNull() ?: return null
    val at = field(stroke, Fields.AUDIO_AT).longOrNull() ?: return null
    return AudioMark(track, at)
}
