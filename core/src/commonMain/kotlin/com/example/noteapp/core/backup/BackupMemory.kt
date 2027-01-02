package com.example.noteapp.core.backup

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.sync.StorageChanges
import kotlin.concurrent.Volatile
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

@Serializable
data class KeptFolder(val id: String, val name: String)

/** What the copies of a note do not say of it. */
@Serializable
data class KeptEntry(
    val title: String,
    /** When it was last edited, as of its newest copy. */
    val modifiedAtMillis: Long,
    /** The folders it was in, from the outermost. */
    val folders: List<KeptFolder> = emptyList(),
    val favourite: Boolean = false,
)

/** What was copied of a note the last time. */
@Serializable
data class Copied(
    /** How the note's files looked then. As long as they look the same there is nothing to copy. */
    val looked: String,
    val path: String,
    val lock: String,
    val atMillis: Long,
    /** The big files it goes with: where each is in the backup, by its name here. */
    val parts: Map<String, String> = emptyMap(),
)

@Serializable
data class BackupMemoryContent(
    /** Which storage, of whose, all this is about. */
    val account: String = "",
    val cursor: String? = null,
    /** Every file of a backup that is there, with its size. Other devices' too. */
    val files: Map<String, Long> = emptyMap(),
    val copied: Map<String, Copied> = emptyMap(),
    /** This device's own list. Notes that were deleted stay in it for as long as there are copies of them. */
    val entries: Map<String, KeptEntry> = emptyMap(),
    /** When every note here was last known to be there as well. */
    val lastGoodMillis: Long? = null,
)

/**
 * What the backup remembers between runs, in the app's private storage and apart from what sync remembers.
 * When it is lost, all is looked at once more, and what is there already is not sent again.
 */
class BackupMemory(private val fileSystem: FileSystem, private val path: Path) {
    /** Read by the screen while a run writes it. */
    @Volatile
    var content: BackupMemoryContent = runCatching {
        NoteJson.decodeFromString(BackupMemoryContent.serializer(), fileSystem.read(path) { readUtf8() })
    }.getOrElse { BackupMemoryContent() }
        private set

    fun update(change: (BackupMemoryContent) -> BackupMemoryContent) {
        val changed = change(content)
        if (changed == content) return
        content = changed
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = path.parent!! / "${path.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(BackupMemoryContent.serializer(), changed)) }
        fileSystem.atomicMove(temporary, path)
    }

    /** Starts over when [account] is not the one all this is about. */
    fun about(account: String) {
        if (content.account != account) update { BackupMemoryContent(account = account) }
    }

    fun take(changes: StorageChanges) = update {
        val new = changes.files.filterKeys(BackupPaths::isOurs)
        it.copy(files = if (changes.isEverything) new else it.files - changes.removed + new, cursor = changes.cursor)
    }

    fun added(path: String, size: Long) = update { it.copy(files = it.files + (path to size)) }
    fun removed(path: String) = update { it.copy(files = it.files - path) }

    /** From the newest to the oldest. */
    fun copiesOf(note: NoteId): List<BackupCopy> {
        val folder = BackupPaths.folderOf(note)
        return content.files.filterKeys { it.startsWith(folder) }.mapNotNull { (path, size) -> BackupPaths.copy(path, size) }.sortedWith(BackupCopy.NEWEST_FIRST)
    }

    fun allCopies(): Map<NoteId, List<BackupCopy>> = content.files.mapNotNull { (path, size) -> BackupPaths.copy(path, size) }
        .groupBy { it.note }.mapValues { (_, copies) -> copies.sortedWith(BackupCopy.NEWEST_FIRST) }
}
