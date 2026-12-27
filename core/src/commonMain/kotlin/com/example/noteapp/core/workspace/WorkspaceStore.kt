package com.example.noteapp.core.workspace

import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.NoteJsonPretty
import com.example.noteapp.core.common.withNoteLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.FileSystem
import okio.Path

/**
 * The open tabs and panes, held in memory and written to one file.
 *
 * ## Why this is not in settings
 *
 * [com.example.noteapp.core.settings.AppSettings] is what the user chose; this is where the user
 * was. They have different lifetimes and different failure modes: losing a preference is annoying,
 * losing the session loses nothing at all because every note is already on disk. Keeping them
 * apart also means the session can be written often and the preferences rarely.
 *
 * ## Writes are explicit
 *
 * A pan changes a tab's view anchor, and a note is panned continuously - so a store that wrote on
 * every change would write a file per frame. Instead [set] only updates memory, and [flush] writes
 * if anything has changed since the last write. Structural edits flush immediately because they
 * are rare and the user would notice losing one; view anchors ride along on the next flush, which
 * the app does when it goes to the background. Nothing here is at risk either way: a session file
 * is a convenience, and the worst case is reopening the tab you had rather than the tab you had
 * scrolled.
 */
class WorkspaceStore(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val policy: WorkspacePolicy = WorkspacePolicy(),
    /** Written on whatever thread is free, one at a time: they share the temporary file. */
    private val lock: NoteLock = NoOpNoteLock,
) {
    private val state = MutableStateFlow(Workspace.empty(WorkspaceIds.pane()))

    /** The last value written, so [flush] can tell whether there is anything to do. */
    private var written: Workspace? = null

    val workspace: StateFlow<Workspace> = state.asStateFlow()

    val current: Workspace get() = state.value

    val isDirty: Boolean get() = written != state.value

    /**
     * Reads the session back, dropping anything that no longer makes sense.
     *
     * [exists] is asked about every note with a tab, because the library is the authority on what
     * is there: a note can be trashed on this device or deleted on another, and a tab pointing at
     * nothing would be a row that opens an editor onto a missing file. A session file that cannot
     * be parsed at all is replaced by an empty workspace rather than being allowed to stop the app
     * from starting, which is the same rule the settings file follows.
     */
    fun load(exists: (NoteId) -> Boolean = { true }): Workspace {
        val stored = if (fileSystem.exists(path)) {
            runCatching {
                NoteJsonPretty.decodeFromString(
                    Workspace.serializer(),
                    fileSystem.read(path) { readUtf8() },
                )
            }.getOrNull()
        } else {
            null
        }
        val restored = (stored ?: Workspace.empty(WorkspaceIds.pane()))
            .normalised(policy)
            .retainNotes(policy, exists)
        state.value = restored
        // Treated as written, repair or no repair: a load that changed nothing must not make the
        // next flush rewrite the same bytes, and one that dropped a tab leaves the file as the user
        // left it - so a note missing only because it was trashed and then restored still has its
        // tab next time. The first real edit writes the whole workspace as it then stands, so
        // nothing stale can accumulate.
        written = restored
        return restored
    }

    /** Replaces the workspace in memory. Nothing reaches the disk until [flush]. */
    fun set(workspace: Workspace) {
        state.value = workspace.normalised(policy)
    }

    /** As [set], and writes. For the structural edits a user would notice losing. */
    fun setAndFlush(workspace: Workspace) {
        set(workspace)
        flush()
    }

    fun update(transform: (Workspace) -> Workspace) {
        set(transform(state.value))
    }

    /** As [update], and writes. */
    fun updateAndFlush(transform: (Workspace) -> Workspace) {
        update(transform)
        flush()
    }

    /**
     * Writes the session if it has changed. Returns whether it wrote.
     *
     * Through a temporary file and an atomic rename, like the settings file: a half-written session
     * would be unparseable and would greet the user with no tabs, and the cost of doing it properly
     * is one line.
     */
    fun flush(): Boolean = lock.withNoteLock {
        val snapshot = state.value
        if (written == snapshot) return@withNoteLock false
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = path.parent?.div("${path.name}.tmp") ?: return@withNoteLock false
        fileSystem.write(temporary) {
            writeUtf8(NoteJsonPretty.encodeToString(Workspace.serializer(), snapshot))
        }
        fileSystem.atomicMove(temporary, path)
        written = snapshot
        true
    }

    companion object {
        const val FILE_NAME: String = "session.json"
    }
}
