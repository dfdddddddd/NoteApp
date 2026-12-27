package com.example.noteapp.core.sync

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.oplog.VersionVector
import kotlin.concurrent.Volatile
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

/** What a segment holds: the changes in [after] that are not in [before]. */
@Serializable
data class SegmentInfo(
    val before: VersionVector,
    val after: VersionVector,
    /** `NoteSeal.name` of what it is sealed with; empty when anyone can read it. */
    val lock: String = "",
)

@Serializable
data class SyncMemoryContent(
    /** Which storage, of whose, all this is about. */
    val account: String = "",
    val cursor: String? = null,
    /** Every file in the storage, by path, with its size. */
    val files: Map<String, Long> = emptyMap(),
    /** What the segments among them hold, for those that were read or written here. */
    val segments: Map<String, SegmentInfo> = emptyMap(),
    /** The number of this device's last segment, by note; `""` is the library. Used even if it failed. */
    val lastSegment: Map<String, Int> = emptyMap(),
    /** When each note was last edited as of the last time it was completely in step. */
    val inStep: Map<String, Long> = emptyMap(),
    /** What each note that is in step was locked with then, for those that were. */
    val lockedAs: Map<String, String> = emptyMap(),
    /** When each note was last edited as of the last of its changes that were sent. */
    val sentAsOf: Map<String, Long> = emptyMap(),
    /** The highest change number each note has reached anywhere. Outlives a change of account. */
    val clocks: Map<String, Long> = emptyMap(),
    /** Segments that could not be read though they arrived whole. Not fetched over and over. */
    val damaged: Set<String> = emptySet(),
    val lastRunMillis: Long? = null,
)

/**
 * What sync remembers between runs, in the app's private storage.
 *
 * All of it can be worked out again from the storage and the notes, so a file that is lost or
 * damaged costs one full comparison and nothing else. It is written after what it records has
 * happened, never before - except [SyncMemoryContent.lastSegment], for which the reverse is safe.
 */
class SyncMemory(private val fileSystem: FileSystem, private val path: Path) {
    /** Read by the screen while a run writes it. */
    @Volatile
    var content: SyncMemoryContent = read()
        private set

    fun update(change: (SyncMemoryContent) -> SyncMemoryContent) {
        val changed = change(content)
        if (changed == content) return
        content = changed
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = path.parent!! / "${path.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(SyncMemoryContent.serializer(), changed)) }
        fileSystem.atomicMove(temporary, path)
    }

    /** Starts over when [account] is not the one all this is about. */
    fun about(account: String) {
        if (content.account != account) update { SyncMemoryContent(account = account, clocks = it.clocks) }
    }

    fun clockFloor(note: NoteId): Long = content.clocks[note.value] ?: 0L

    /** Files of [note] in the storage. */
    fun filesOf(note: NoteId): Set<String> = content.files.keys.filterTo(mutableSetOf()) { noteOfPath(it) == note }

    /** Applies what a storage said has changed, and answers which paths that touched. */
    fun take(changes: StorageChanges): Set<String> {
        val before = content.files
        val files = if (changes.isEverything) changes.files else before - changes.removed + changes.files
        // A file whose size is another is another file, whatever is remembered under its name.
        val touched = (before.keys + files.keys).filterTo(mutableSetOf()) { before[it] != files[it] }
        // Said here, with the cursor, so that a run cut short after this still comes back to them.
        val notes = touched.mapNotNull { noteOfPath(it)?.value }.toSet()
        update {
            it.copy(
                files = files,
                segments = it.segments - touched,
                damaged = it.damaged - touched,
                inStep = it.inStep - notes,
                cursor = changes.cursor,
            )
        }
        return touched
    }

    fun added(path: String, size: Long, info: SegmentInfo? = null) = update {
        it.copy(files = it.files + (path to size), segments = if (info == null) it.segments else it.segments + (path to info))
    }

    /** [note] is gone from here: if it ever comes back it is a note with everything still to send. */
    fun forget(note: NoteId) = update { it.copy(inStep = it.inStep - note.value, sentAsOf = it.sentAsOf - note.value) }

    fun removed(paths: Collection<String>) = update {
        it.copy(files = it.files - paths.toSet(), segments = it.segments - paths.toSet())
    }

    private fun read(): SyncMemoryContent = runCatching {
        NoteJson.decodeFromString(SyncMemoryContent.serializer(), fileSystem.read(path) { readUtf8() })
    }.getOrElse { SyncMemoryContent() }
}
