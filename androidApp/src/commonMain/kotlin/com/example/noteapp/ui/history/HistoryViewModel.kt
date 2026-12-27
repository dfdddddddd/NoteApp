package com.example.noteapp.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.NoteVersion
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.export.NoteExportRunner
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.language.appText
import com.example.noteapp.language.reason
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One note's earlier versions: the list of them, and the one being looked at. */
class HistoryViewModel(
    private val noteId: NoteId,
    private val history: NoteHistory,
    private val runner: NoteExportRunner,
    private val service: NoteExportService,
    private val repository: LibraryRepository,
    private val store: NoteStore,
    /** Told of a note that was changed or made here, so that the rest of the app catches up with it. */
    private val onChanged: (NoteId) -> Unit,
) : ViewModel() {

    /** Something that was done, and the note to open to see it. */
    data class Message(val text: String, val open: NoteId? = null)

    data class UiState(
        val title: String = "",
        val loading: Boolean = true,
        /** Newest first. The first is how the note is now. */
        val versions: List<NoteVersion> = emptyList(),
        val selected: String? = null,
        /** Null while the selected one is being opened. */
        val view: VersionView? = null,
        val viewFailed: Boolean = false,
        /** While one thing is being done, another cannot be asked for. */
        val busy: Boolean = false,
        val message: Message? = null,
    ) {
        val selectedVersion: NoteVersion? get() = versions.firstOrNull { it.id == selected }
        val nowSelected: Boolean get() = selected != null && selected == versions.firstOrNull()?.id
    }

    private val _state = MutableStateFlow(UiState(title = repository.note(noteId)?.title.orEmpty()))
    val state = _state.asStateFlow()

    private var viewing: Job? = null
    private var darkPaper = false

    init {
        viewModelScope.launch {
            // So that the top of the list is how the note is now, whatever has not been kept yet.
            runCatching { withContext(ioDispatcher) { history.keep(noteId) } }.onFailure(::failed)
            reload()
        }
    }

    private suspend fun reload() {
        val versions = runCatching { withContext(ioDispatcher) { history.versions(noteId) } }.onFailure(::failed).getOrDefault(emptyList())
        _state.update { it.copy(versions = versions, loading = false) }
        if (_state.value.selected.let { it != null && versions.none { version -> version.id == it } }) select(null)
    }

    private fun failed(error: Throwable) {
        if (error is CancellationException) throw error
        _state.update { it.copy(message = Message(appText(Res.string.history_failed, error.reason()))) }
    }

    fun setDarkPaper(dark: Boolean) {
        if (dark == darkPaper) return
        darkPaper = dark
        select(_state.value.selected)
    }

    /** Opens [version] to look at, or none. */
    fun select(version: String?) {
        val previous = viewing
        previous?.cancel()
        _state.update { it.copy(selected = version, view = null, viewFailed = false) }
        if (version == null) return
        viewing = viewModelScope.launch {
            previous?.join()
            try {
                runner.withVersion({ history.open(noteId, version) }) { source ->
                    val view = withContext(Dispatchers.Default) { VersionView(version, source, service, darkPaper) }
                    try {
                        _state.update { if (it.selected == version) it.copy(view = view) else it }
                        awaitCancellation()
                    } finally {
                        withContext(NonCancellable) { view.close() }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (damaged: Exception) {
                _state.update { if (it.selected == version) it.copy(viewFailed = true) else it }
            }
        }
    }

    /** Makes the note what it was in the selected version. */
    fun restore() = withSelected { version ->
        history.restore(noteId, version.id)
        registered(noteId)
        select(null)
        Message(appText(Res.string.history_restored), open = noteId)
    }

    /** Makes a new note of the selected version, named after the note and [date], beside the note it came from. */
    fun copyOut(date: String) = withSelected { version ->
        val title = appText(Res.string.history_copy_title, version.title.ifBlank { appText(Res.string.untitled_note) }, date)
        val copy = history.copy(noteId, version.id, title)
        repository.registerNote(store.readManifest(copy), repository.note(noteId)?.folderId)
        onChanged(copy)
        Message(appText(Res.string.history_copied, title), open = copy)
    }

    fun rename(name: String?) = withSelected { version ->
        history.rename(noteId, version.id, name)
        null
    }

    fun delete() = withSelected { version ->
        history.delete(noteId, version.id)
        null
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun registered(id: NoteId) {
        repository.registerNote(store.readManifest(id))
        onChanged(id)
    }

    private fun withSelected(act: suspend (NoteVersion) -> Message?) {
        val version = _state.value.selectedVersion ?: return
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            runCatching { withContext(ioDispatcher) { act(version) } }
                .onSuccess { done -> if (done != null) _state.update { it.copy(message = done) } }
                .onFailure(::failed)
            runCatching { withContext(ioDispatcher) { history.keep(noteId) } }
            reload()
            _state.update { it.copy(busy = false) }
        }
    }
}
