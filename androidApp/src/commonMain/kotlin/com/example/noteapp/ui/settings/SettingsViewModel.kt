package com.example.noteapp.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.platform.ioDispatcher
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Edits [AppSettings].
 *
 * Thin, but not pointless: [SettingsStore.update] writes a file, and that must not happen on the
 * main thread even for a file this small. The store already exposes its state as a [StateFlow], so
 * there is nothing to mirror here.
 */
class SettingsViewModel(
    private val settings: SettingsStore,
) : ViewModel() {

    val state: StateFlow<AppSettings> = settings.settings

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            withContext(ioDispatcher) { settings.update(transform) }
        }
    }
}
