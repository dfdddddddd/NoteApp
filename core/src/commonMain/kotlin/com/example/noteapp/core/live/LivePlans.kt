package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

/** Where to meet, as whom, and in which notes, as one device keeps it. */
@Serializable
data class LivePlans(
    val server: String = "",
    val name: String = "",
    /** The invitations of the notes that are written together, by the note. */
    val invites: Map<String, String> = emptyMap(),
    /** Whether this computer is the meeting place, whenever the app runs. */
    val isServer: Boolean = false,
    /** What those who begin a meeting on this computer need. */
    val ownPassword: String = "",
    /** The notes that were last written together with this device as the meeting place. */
    val hosted: Set<String> = emptySet(),
    /** What this device is known by to those it was paired with. Empty until it was. */
    val deviceId: String = "",
    val devices: List<KnownDevice> = emptyList(),
    /** Whether scanning the invitation to a note pairs the two devices as well. */
    val remembersOthers: Boolean = true,
    /** Who may edit a note from another device, for each note where that is not everybody. */
    val rules: Map<String, NoteRule> = emptyMap(),
) {
    fun writeTo(fileSystem: FileSystem, file: Path) {
        val temporary = file.parent!! / "${file.name}.tmp"
        fileSystem.createDirectories(file.parent!!)
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(serializer(), this@LivePlans)) }
        fileSystem.atomicMove(temporary, file)
    }

    companion object {
        /** Nothing is planned when there is no such file, or it cannot be read. */
        fun readFrom(fileSystem: FileSystem, file: Path): LivePlans =
            runCatching { NoteJson.decodeFromString(serializer(), fileSystem.read(file) { readUtf8() }) }.getOrElse { LivePlans() }
    }
}
