package com.example.noteapp.core.common

import kotlin.jvm.JvmInline
import kotlin.random.Random
import kotlinx.serialization.Serializable

/**
 * Identity of one writing device+install. Every operation carries one, and it is the
 * tie-breaker for concurrent writes, so it must be stable for the lifetime of an install and
 * unique across devices. Generated once and kept in settings.
 */
@Serializable
@JvmInline
value class ActorId(val value: String) : Comparable<ActorId> {
    override fun compareTo(other: ActorId): Int = value.compareTo(other.value)
    override fun toString(): String = value
}

/** Identity of one object inside a document: a page, a stroke, a text box, an image. */
@Serializable
@JvmInline
value class ObjectId(val value: String) : Comparable<ObjectId> {
    override fun compareTo(other: ObjectId): Int = value.compareTo(other.value)
    override fun toString(): String = value
}

/** Identity of a note. Also the directory name of its working copy on disk. */
@Serializable
@JvmInline
value class NoteId(val value: String) {
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class FolderId(val value: String) {
    override fun toString(): String = value
}

@Serializable
@JvmInline
value class TagId(val value: String) {
    override fun toString(): String = value
}

/**
 * Id factories.
 *
 * Ids are fixed-length base62 so that string comparison is a stable total order - the document
 * model uses [ObjectId] ordering as the final tie-breaker when two actors concurrently insert at
 * the same position. 16 base62 digits is ~95 bits of entropy, which makes an accidental
 * collision across a user's whole library negligible without needing a central allocator.
 */
object Ids {
    const val OBJECT_ID_LENGTH: Int = 16
    const val NOTE_ID_LENGTH: Int = 16
    const val ACTOR_ID_LENGTH: Int = 12

    /** Longest note id accepted from a file. Generated ids are 16; the slack is for other tools. */
    const val MAX_NOTE_ID_LENGTH: Int = 64

    /**
     * Whether [value] is safe to use as a directory name under the library.
     *
     * A note's id names its working directory, and an id read from a *package manifest* is
     * attacker-controlled: `".."` would make the note directory the library root itself, and the
     * import path deletes that directory before writing into it. So everything that turns an id
     * into a path refuses anything but plain ASCII letters and digits. Generated ids are base62
     * and always pass; this is a boundary check, not a format change.
     */
    fun isSafeNoteId(value: String): Boolean =
        value.isNotEmpty() &&
            value.length <= MAX_NOTE_ID_LENGTH &&
            value.all { (it in 'a'..'z') || (it in 'A'..'Z') || (it in '0'..'9') }

    fun actor(random: Random = Random.Default): ActorId =
        ActorId(Base62.random(ACTOR_ID_LENGTH, random))

    fun obj(random: Random = Random.Default): ObjectId =
        ObjectId(Base62.random(OBJECT_ID_LENGTH, random))

    fun note(random: Random = Random.Default): NoteId =
        NoteId(Base62.random(NOTE_ID_LENGTH, random))

    fun folder(random: Random = Random.Default): FolderId =
        FolderId(Base62.random(NOTE_ID_LENGTH, random))

    fun tag(random: Random = Random.Default): TagId =
        TagId(Base62.random(NOTE_ID_LENGTH, random))
}
