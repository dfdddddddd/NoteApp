package com.example.noteapp.core.settings

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.NoteJsonPretty
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.noteapp.core.common.withNoteLock
import okio.FileSystem
import okio.IOException
import okio.Path

/**
 * Reads and writes [AppSettings] as one JSON file, and exposes it as observable state.
 *
 * A plain file rather than Android's DataStore or iOS's UserDefaults, so settings behave the same
 * on every target and the whole of this module stays testable against an in-memory filesystem.
 * The file is small and written rarely, so there is nothing to gain from a key-value store.
 *
 * Writes go through a temporary file and an atomic rename. Preferences are not notes, but a
 * half-written settings file would still greet the user with a reset app, and the cost of doing it
 * properly is one extra line.
 */
class SettingsStore(
    private val fileSystem: FileSystem,
    private val path: Path,
    private val random: Random = Random.Default,
    /** Two settings changed one right after the other are changed on two threads; each has to see the other's. */
    private val lock: NoteLock = NoOpNoteLock,
) {
    private val state = MutableStateFlow(AppSettings())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    val current: AppSettings get() = state.value

    /**
     * Loads from disk, falling back to defaults.
     *
     * A settings file that cannot be parsed is replaced by defaults rather than crashing the app
     * on launch - being unable to start is a far worse failure than losing preferences.
     */
    fun load(): AppSettings {
        val loaded = if (fileSystem.exists(path)) {
            runCatching {
                NoteJsonPretty.decodeFromString(
                    AppSettings.serializer(),
                    fileSystem.read(path) { readUtf8() },
                )
            }.getOrElse { AppSettings() }
        } else {
            AppSettings()
        }
        // Mint the actor id on first run and persist it immediately, so the very first stroke is
        // already stamped with a stable identity.
        val ensured = if (loaded.actorId == null) {
            loaded.copy(actorId = Ids.actor(random)).also(::write)
        } else {
            loaded
        }
        state.value = ensured
        return ensured
    }

    fun update(transform: (AppSettings) -> AppSettings): AppSettings = lock.withNoteLock {
        val updated = transform(state.value)
        if (updated != state.value) {
            // Shown first: whoever pressed the switch need not wait for the storage.
            state.value = updated
            write(updated)
        }
        updated
    }

    /** The identity this install writes operations under. Available after [load]. */
    fun actorId(): ActorId = state.value.actorId ?: update {
        it.copy(actorId = Ids.actor(random))
    }.actorId!!

    /** With no room left the choice holds until the app is closed, and is written with the next one. That is no reason to end the app. */
    private fun write(settings: AppSettings) = try {
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = checkNotNull(path.parent) / "${path.name}.tmp"
        fileSystem.write(temporary) {
            writeUtf8(NoteJsonPretty.encodeToString(AppSettings.serializer(), settings))
        }
        fileSystem.atomicMove(temporary, path)
    } catch (_: IOException) {
    }

    companion object {
        const val FILE_NAME: String = "settings.json"
    }
}
