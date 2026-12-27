package com.example.noteapp.storage

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteMirror
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.platform.ioDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the `.inknote` file beside each note up to date, off the main thread and out of the way.
 *
 * Nothing here can hurt a note: the copies are derived, written by [NoteMirror] into temporary files
 * and moved into place, and a failure is simply a copy that is a little out of date until the next
 * time. So errors are swallowed rather than shown - a person writing should not be told about a
 * file they did not ask for.
 */
class NoteCopies(
    private val mirror: NoteMirror,
    private val settings: SettingsStore,
    private val repository: LibraryRepository,
    private val scope: CoroutineScope,
) {
    private val enabled: Boolean get() = settings.current.keepInknoteCopies

    init {
        // Turning the setting on writes every copy that is missing, without waiting for each note
        // to be opened and left.
        scope.launch {
            settings.settings.map { it.keepInknoteCopies }.distinctUntilChanged().drop(1).filter { it }
                .collect { reconcile() }
        }
    }

    /** A note was just left: write its file now. A trashed note gets none. */
    fun noteLeft(id: NoteId) {
        if (!enabled) return
        scope.launch(ioDispatcher) {
            runCatching {
                if (repository.note(id)?.trashedAtMillis == null) mirror.refresh(id)
            }
        }
    }

    /** Makes the files match the library: missing or stale ones written, trashed notes' removed. */
    fun reconcile() {
        if (!enabled) return
        scope.launch(ioDispatcher) {
            runCatching {
                mirror.sync(
                    repository.allNotes().map { NoteMirror.Target(it.id, it.displayTitle(), it.modifiedAtMillis) },
                )
            }
        }
    }
}
