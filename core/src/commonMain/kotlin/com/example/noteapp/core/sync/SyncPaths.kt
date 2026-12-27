package com.example.noteapp.core.sync

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.AssetNames

/**
 * The name of a segment: whose changes, on what, and which of that device's segments it stands for.
 *
 * Names come back from a storage anyone with the account can write to, and parts of them become
 * file names here. So [parse] takes nothing it would not have written itself.
 */
data class SegmentName(
    /** The note, or null for the library's own changes. */
    val note: NoteId?,
    val actor: ActorId,
    val first: Int,
    val last: Int = first,
) {
    val path: String
        get() = (note?.let { "$NOTES${it.value}/" } ?: LIBRARY) + "${actor.value}.$first-$last$SUFFIX"

    /** How many of the device's segments were folded into this one. */
    val span: Int get() = last - first + 1

    companion object {
        const val NOTES = "n/"
        const val LIBRARY = "l/"
        const val SUFFIX = ".seg"

        fun parse(path: String): SegmentName? {
            val note: NoteId?
            val file: String
            if (path.startsWith(NOTES)) {
                val id = path.substring(NOTES.length).substringBefore('/', "")
                if (!Ids.isSafeNoteId(id)) return null
                note = NoteId(id)
                file = path.substring(NOTES.length + id.length + 1)
            } else if (path.startsWith(LIBRARY)) {
                note = null
                file = path.substring(LIBRARY.length)
            } else {
                return null
            }
            if (!file.endsWith(SUFFIX)) return null
            val parts = file.removeSuffix(SUFFIX).split('.')
            if (parts.size != 2) return null
            val (actor, range) = parts
            if (!Ids.isSafeNoteId(actor)) return null
            val ends = range.split('-').map { it.toIntOrNull() ?: return null }
            if (ends.size != 2 || ends[0] < 1 || ends[1] < ends[0]) return null
            return SegmentName(note, ActorId(actor), ends[0], ends[1]).takeIf { it.path == path }
        }
    }
}

/** The name of a picture, PDF or recording of a note. */
data class AssetPath(val note: NoteId, val name: String) {
    val path: String get() = "$ASSETS${note.value}/$name"

    companion object {
        const val ASSETS = "a/"

        fun parse(path: String): AssetPath? {
            if (!path.startsWith(ASSETS)) return null
            val parts = path.substring(ASSETS.length).split('/')
            if (parts.size != 2 || !Ids.isSafeNoteId(parts[0]) || !AssetNames.isValid(parts[1])) return null
            return AssetPath(NoteId(parts[0]), parts[1])
        }
    }
}

/** The name of one of the person's own folder icons. */
data class IconPath(val id: String) {
    val path: String get() = "$ICONS$id$SUFFIX"

    companion object {
        const val ICONS = "i/"
        private const val SUFFIX = ".png"

        fun parse(path: String): IconPath? =
            path.takeIf { it.startsWith(ICONS) && it.endsWith(SUFFIX) }
                ?.removePrefix(ICONS)?.removeSuffix(SUFFIX)
                ?.takeIf { id -> id.length in 1..64 && id.all { it in Base62.DIGITS } }
                ?.let(::IconPath)
    }
}

/** The note a stored file belongs to, or null for the library's own and for anything unknown. */
fun noteOfPath(path: String): NoteId? = SegmentName.parse(path)?.note ?: AssetPath.parse(path)?.note
