package com.example.noteapp.core.library

import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.TagId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.CanvasMode
import kotlinx.serialization.Serializable

/** How a note's file stands relative to the configured sync provider. Milestone 9 drives it. */
@Serializable
enum class SyncState { LOCAL_ONLY, SYNCED, PENDING, CONFLICT, ERROR }

@Serializable
enum class NoteSort { TITLE, CREATED, MODIFIED, OPENED, TOTAL_TIME }

@Serializable
enum class SortDirection { ASCENDING, DESCENDING }

@Serializable
enum class LibraryView {
    GRID,
    LIST,

    /** Folders drawn large, with what is loose among them: a place at a time, not every note at once. */
    FOLDERS,
}

data class FolderEntry(
    val id: FolderId,
    val name: String,
    val parentId: FolderId? = null,
    val color: ArgbColor? = null,
    val orderKey: String = "",
    val createdAtMillis: Long = 0L,
    val modifiedAtMillis: Long = 0L,
    val trashedAtMillis: Long? = null,
) {
    val isTrashed: Boolean get() = trashedAtMillis != null
}

/**
 * One row of the library index.
 *
 * Mirrors the cheap facts from a note's `manifest.json` so the library can be listed, sorted and
 * searched without opening any note. Anything here can be recomputed from the note files.
 */
data class NoteEntry(
    val id: NoteId,
    val title: String,
    val canvasMode: CanvasMode = CanvasMode.PAGED,
    val folderId: FolderId? = null,
    val coverColor: ArgbColor? = null,
    val favourite: Boolean = false,
    val createdAtMillis: Long = 0L,
    val modifiedAtMillis: Long = 0L,
    val openedAtMillis: Long? = null,
    val trashedAtMillis: Long? = null,
    val pageCount: Int = 0,
    val strokeCount: Int = 0,
    val totalOpenMillis: Long = 0L,
    val totalActiveMillis: Long = 0L,
    val sessionCount: Int = 0,
    val syncState: SyncState = SyncState.LOCAL_ONLY,
    val locked: Boolean = false,
    /** Chosen to be looked at on a watch. */
    val onWatch: Boolean = false,
) {
    val isTrashed: Boolean get() = trashedAtMillis != null

    /** Untitled notes still need something to show in a tab and the library. */
    fun displayTitle(fallback: String = "Untitled note"): String =
        title.ifBlank { fallback }
}

data class TagEntry(
    val id: TagId,
    val name: String,
    val color: ArgbColor? = null,
)

/**
 * What a trash purge removed.
 *
 * Returned rather than acted on, because deleting the rows and reclaiming the note directories
 * are two different concerns: the caller owns the filesystem. Dropping a row without removing its
 * working directory would leak the disk permanently.
 */
data class PurgeResult(
    val purgedNotes: List<NoteId>,
    val purgedFolders: List<FolderId>,
) {
    val isEmpty: Boolean get() = purgedNotes.isEmpty() && purgedFolders.isEmpty()
}

/**
 * Compares titles the way a person reads them, so "Lecture 2" sorts before "Lecture 10".
 *
 * Plain lexicographic ordering puts "10" before "2", which looks like a bug to a user with
 * numbered lecture notes - exactly the audience this app is for.
 */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var endA = i
                while (endA < a.length && a[endA].isDigit()) endA++
                var endB = j
                while (endB < b.length && b[endB].isDigit()) endB++
                // Compare as numbers, ignoring leading zeros, then fall back to length.
                val numA = a.substring(i, endA).trimStart('0')
                val numB = b.substring(j, endB).trimStart('0')
                if (numA.length != numB.length) return numA.length - numB.length
                val byDigits = numA.compareTo(numB)
                if (byDigits != 0) return byDigits
                i = endA
                j = endB
            } else {
                val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (byChar != 0) return byChar
                i++
                j++
            }
        }
        return (a.length - i) - (b.length - j)
    }
}
