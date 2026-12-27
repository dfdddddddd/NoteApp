package com.example.noteapp.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.stats.NoteTime
import com.example.noteapp.core.stats.StatsBuilder
import com.example.noteapp.core.stats.StatsReport
import com.example.noteapp.core.stats.TimeStats
import com.example.noteapp.language.appText
import com.example.noteapp.language.shownTitle
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.zoneOffsetMillis
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.StringResource

enum class StatsPeriod(val label: StringResource, val days: Int?) {
    WEEK(Res.string.stats_week, 7),
    MONTH(Res.string.stats_month, 30),
    ALL(Res.string.stats_all, null),
}

/** Time spent on notes: read from each note's own session log, grouped for the screen. */
class StatsViewModel(
    private val repository: LibraryRepository,
    private val store: NoteStore,
    private val nowMillis: () -> Long = { com.example.noteapp.platform.nowMillis() },
) : ViewModel() {

    data class UiState(
        val period: StatsPeriod = StatsPeriod.WEEK,
        val report: StatsReport? = null,
        val loading: Boolean = true,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    // Read once per visit, not per period: the logs are small files and the period is a filter.
    private var notes: List<NoteTime> = emptyList()

    init {
        viewModelScope.launch {
            notes = withContext(ioDispatcher) { load() }
            publish(_state.value.period)
        }
    }

    fun setPeriod(period: StatsPeriod) = publish(period)

    private fun publish(period: StatsPeriod) {
        val zone = zone()
        val today = TimeStats.dayOf(nowMillis(), zone)
        val from = period.days?.let { today - (it - 1) }
        _state.value = UiState(period, StatsBuilder.build(notes, from, zone), loading = false)
    }

    private fun zone() = TimeStats.ZoneOffset { at -> zoneOffsetMillis(at) }

    private fun load(): List<NoteTime> {
        val folders = repository.allFolders().associate { it.id to it.name }
        return repository.allNotes().map { note ->
            NoteTime(
                noteId = note.id.value,
                title = note.shownTitle(),
                folder = note.folderId?.let { folders[it] } ?: appText(Res.string.group_no_folder),
                sessions = runCatching { store.readSessions(note.id) }.getOrDefault(emptyList()),
            )
        }
    }
}
