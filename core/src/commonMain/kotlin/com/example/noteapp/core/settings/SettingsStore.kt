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
import kotlinx.coroutines.flow.updateAndGet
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
    /** Settings are written from several threads, and one file is written at a time. */
    private val lock: NoteLock = NoOpNoteLock,
) {
    private val state = MutableStateFlow(AppSettings())
    /** What was written last. Before anything is read these are nobody's settings, and not to be written. Only with [lock]. */
    private var written: AppSettings = state.value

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
        written = ensured
        return ensured
    }

    /** Changes the settings and writes them. */
    fun update(transform: (AppSettings) -> AppSettings): AppSettings = change(transform).also { save() }

    /**
     * Changes the settings for the whole app at once, and leaves the writing to a [save] on another thread.
     * [transform] is given them as they are now, and may be asked again when another change came between.
     */
    fun change(transform: (AppSettings) -> AppSettings): AppSettings = state.updateAndGet(transform)

    /**
     * Writes the settings as they are by now, if they are not written yet. So however many of these run at
     * once, and in whatever order, the last one leaves what was set last.
     */
    fun save() = lock.withNoteLock {
        val now = state.value
        if (now != written && write(now)) written = now
    }

    /** The identity this install writes operations under. Available after [load]. */
    fun actorId(): ActorId = state.value.actorId ?: update {
        it.copy(actorId = Ids.actor(random))
    }.actorId!!

    /** With no room left the choice holds until the app is closed, and is written with the next one. That is no reason to end the app. */
    private fun write(settings: AppSettings): Boolean = try {
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = checkNotNull(path.parent) / "${path.name}.tmp"
        fileSystem.write(temporary) {
            writeUtf8(NoteJsonPretty.encodeToString(AppSettings.serializer(), settings))
        }
        fileSystem.atomicMove(temporary, path)
        true
    } catch (_: IOException) {
        false
    }

    companion object {
        const val FILE_NAME: String = "settings.json"
    }
}
