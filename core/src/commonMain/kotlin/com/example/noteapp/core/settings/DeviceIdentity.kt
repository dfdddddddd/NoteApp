package com.example.noteapp.core.settings

import com.example.noteapp.core.common.Ids
import kotlin.random.Random
import okio.FileSystem
import okio.Path

/**
 * Makes sure no two devices write under one name.
 *
 * Every change is stamped with the device it was made on, and merging relies on that stamp being
 * used once. The name is kept in the settings, and the settings are in the library folder, which a
 * person can see and may well copy to another device - with the name in it. So it is believed only
 * when a file in this install's own storage, which does not travel, says the same.
 *
 * Taking a new name costs nothing: notes already written keep the old one on what it wrote.
 */
class DeviceIdentity(
    private val fileSystem: FileSystem,
    /** In storage private to this install, and left out of backups and device transfers. */
    private val path: Path,
    private val random: Random = Random.Default,
) {
    /** Call once at start, before any note is opened. */
    fun confirm(settings: SettingsStore) {
        // Read here, not trusted to have been: writing the name into settings that were never read
        // would put every one of them back to its default.
        settings.load()
        val here = runCatching { fileSystem.read(path) { readUtf8() }.trim() }.getOrNull()
        val stored = settings.actorId().value
        if (here == stored) return
        val name = Ids.actor(random)
        // The private file first: were it the other way round, a stop between the two would only
        // cost one more new name, but this way there is not even that.
        path.parent?.let { fileSystem.createDirectories(it) }
        val temporary = path.parent!! / "${path.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(name.value) }
        fileSystem.atomicMove(temporary, path)
        settings.update { it.copy(actorId = name) }
    }
}
