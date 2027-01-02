package com.example.noteapp.core.backup

import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import okio.ByteString

/** One copy of one note, as it was at [modifiedAtMillis]. What is in it never changes. */
data class BackupCopy(
    val note: NoteId,
    val modifiedAtMillis: Long,
    /** Says which changes are in it: two devices that have the same note make one copy of it between them. */
    val tag: String,
    /** What it is locked with, or [OPEN]. */
    val lock: String,
    val size: Long = 0,
) {
    val isLocked: Boolean get() = lock != OPEN
    val path: String get() = "${BackupPaths.folderOf(note)}$modifiedAtMillis.$tag.$lock${BackupPaths.COPY}"

    /** How many changes are in it. Of two copies edited at one time, one of which has heard of more from other devices, that is the newer. */
    private val changes: Long get() = tag.substringBefore('v').toLongOrNull() ?: 0L

    companion object {
        const val OPEN = "open"
        val NEWEST_FIRST: Comparator<BackupCopy> = compareByDescending<BackupCopy> { it.modifiedAtMillis }.thenByDescending { it.changes }

        internal fun tagOf(changes: Long, content: ByteString) = "${changes}v${content.sha256().hex().take(TAG_LENGTH)}"
        private const val TAG_LENGTH = 12
    }
}

/** A picture, PDF or recording that is too big to be sent again with every copy of its note. */
data class BackupPart(val note: NoteId, /** Of its bytes as they are stored. */ val hash: String, val isSealed: Boolean) {
    val path: String get() = "${BackupPaths.folderOf(note)}$hash.${if (isSealed) SEALED else BackupCopy.OPEN}${BackupPaths.PART}"

    internal companion object {
        const val SEALED = "sealed"
    }
}

/** A list of the notes one device has copied: titles and folders, which the copies do not tell without being fetched. */
data class BackupList(val device: String, val number: Long) {
    val path: String get() = "${BackupPaths.ROOT}$device.$number${BackupPaths.LIST}"
}

/**
 * The names of the files of a backup.
 *
 * All begin with [ROOT], which sync does not know. So a place can be one device's backup and another's
 * sync, and neither takes the other's files for its own. As in sync, a name that this would not have
 * written is not looked at: anyone with the account can put files there.
 */
object BackupPaths {
    const val ROOT = "b/"
    internal const val COPY = ".inknote"
    internal const val PART = ".part"
    internal const val LIST = ".list"

    fun folderOf(note: NoteId) = "$ROOT${note.value}/"

    fun isOurs(path: String): Boolean = copy(path) != null || part(path) != null || list(path) != null

    fun noteOf(path: String): NoteId? {
        if (!path.startsWith(ROOT)) return null
        val id = path.substring(ROOT.length).substringBefore('/', "")
        return if (Ids.isSafeNoteId(id)) NoteId(id) else null
    }

    fun copy(path: String, size: Long = 0): BackupCopy? {
        val (note, words) = wordsOf(path, COPY, 3) ?: return null
        val at = words[0].toLongOrNull() ?: return null
        return BackupCopy(note, at, words[1], words[2], size).takeIf { it.path == path }
    }

    fun part(path: String): BackupPart? {
        val (note, words) = wordsOf(path, PART, 2) ?: return null
        return BackupPart(note, words[0], words[1] == BackupPart.SEALED).takeIf { it.path == path }
    }

    fun list(path: String): BackupList? {
        if (!path.startsWith(ROOT) || !path.endsWith(LIST)) return null
        val words = path.removePrefix(ROOT).removeSuffix(LIST).split('.')
        if (words.size != 2 || !Ids.isSafeNoteId(words[0])) return null
        return BackupList(words[0], words[1].toLongOrNull() ?: return null).takeIf { it.path == path }
    }

    private fun wordsOf(path: String, end: String, count: Int): Pair<NoteId, List<String>>? {
        val note = noteOf(path) ?: return null
        if (!path.endsWith(end)) return null
        val words = path.removePrefix(folderOf(note)).removeSuffix(end).split('.')
        // Each becomes part of a file's name here as well.
        return if (words.size == count && words.all(Ids::isSafeNoteId)) note to words else null
    }
}

/**
 * Which copies of a note are kept: the newest few, the last of each day for two weeks, and the last of
 * each month for a year. So a note that was damaged or emptied does not push out how it was before.
 */
object BackupThinning {
    const val NEWEST = 3
    private const val DAY = 24 * 60 * 60 * 1000L
    private const val DAYS = 14
    private const val MONTHS = 12

    fun toDrop(copies: List<BackupCopy>, nowMillis: Long): List<BackupCopy> {
        val covered = mutableSetOf<Pair<String, Long>>()
        return copies.sortedWith(BackupCopy.NEWEST_FIRST).filterIndexed { index, copy ->
            // By the calendar and not by age: then what was kept yesterday is not in the way of what is kept today.
            val day = copy.modifiedAtMillis.floorDiv(DAY)
            val age = nowMillis.floorDiv(DAY) - day
            val lastOfDay = covered.add("day" to day) && age <= DAYS
            val lastOfMonth = covered.add("month" to day.floorDiv(30L)) && age <= MONTHS * 30
            !(index < NEWEST || lastOfDay || lastOfMonth)
        }
    }
}
