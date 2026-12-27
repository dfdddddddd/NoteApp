package com.example.noteapp.core.library

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.common.NoteJsonPretty
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import com.example.noteapp.core.common.withNoteLock
import okio.FileSystem
import okio.Path
import kotlin.random.Random

/** How the library looks on this device, beyond what the index and the settings hold. */
@Serializable
data class LibraryLook(
    /** The icon chosen for a folder, by name. A name this build does not know is drawn as a folder. */
    val folderIcons: Map<String, String> = emptyMap(),
    /** The page each note was last left on, newest last. */
    val lastPages: Map<String, String> = emptyMap(),
    /**
     * The pictures added as icons, by the names folders have them under, oldest first. Read from the
     * files there are rather than kept in this one, so that the two cannot disagree.
     */
    @Transient val ownIcons: List<String> = emptyList(),
) {
    fun iconOf(folder: FolderId): String? = folderIcons[folder.value]
    fun lastPageOf(note: NoteId): String? = lastPages[note.value]
}

/**
 * Keeps [LibraryLook] in a small file of its own.
 *
 * Not a column in the library database: a new column raises the database's version, and Android
 * refuses to open a database newer than the app - so going back to an earlier build, which is a
 * thing people do to compare two, would stop it from starting. An earlier build ignores this file.
 */
class LibraryLookStore(
    private val fileSystem: FileSystem,
    private val path: Path,
    /** The screens and sync both change it, on their own threads. */
    private val lock: NoteLock = NoOpNoteLock,
) {
    private val state = MutableStateFlow(LibraryLook())
    val look: StateFlow<LibraryLook> = state.asStateFlow()

    /** False when there was no file to read, or none that could be: then "no icons" means nothing. */
    var wasRead: Boolean = false
        private set

    /** A file that cannot be read is an absent one: this is only how things look. */
    fun load() {
        state.value = runCatching {
            NoteJsonPretty.decodeFromString(LibraryLook.serializer(), fileSystem.read(path) { readUtf8() })
        }.also { wasRead = it.isSuccess }.getOrElse { LibraryLook() }.copy(ownIcons = iconsThere())
    }

    private val icons: Path get() = path.parent!! / ICONS_DIRECTORY

    private fun iconsThere(): List<String> = runCatching {
        fileSystem.list(icons).filter { it.name.endsWith(ICON_SUFFIX) }
            .sortedBy { fileSystem.metadata(it).lastModifiedAtMillis ?: 0 }
            .map { OWN_ICON_PREFIX + it.name.removeSuffix(ICON_SUFFIX) }
    }.getOrElse { emptyList() }

    /**
     * Keeps [png] as an icon any folder can have, and answers the name to give it by. Throws when it
     * cannot be written: unlike the rest here it is something the person handed over.
     */
    fun addIcon(png: ByteArray, random: Random = Random.Default): String {
        val id = Base62.random(ICON_ID_LENGTH, random)
        fileSystem.createDirectories(icons)
        // The library is a folder that can be looked in, and Android's gallery looks in all of them.
        val hidden = icons / ".nomedia"
        if (!fileSystem.exists(hidden)) fileSystem.write(hidden) {}
        val temporary = icons / "$id.tmp"
        fileSystem.write(temporary) { write(png) }
        fileSystem.atomicMove(temporary, icons / (id + ICON_SUFFIX))
        val name = OWN_ICON_PREFIX + id
        state.update { it.copy(ownIcons = it.ownIcons + name) }
        return name
    }

    /** The picture of an icon of the person's own, or null when it is not there or not one. */
    fun iconPicture(name: String): ByteArray? = fileOf(name)?.let { runCatching { fileSystem.read(it) { readByteArray() } }.getOrNull() }

    /** Keeps a picture that came from another device, under the name it has there. */
    fun storeIcon(id: String, from: Path) {
        val icon = fileOf(OWN_ICON_PREFIX + id) ?: return
        fileSystem.createDirectories(icons)
        val hidden = icons / ".nomedia"
        if (!fileSystem.exists(hidden)) fileSystem.write(hidden) {}
        val temporary = icons / "$id.tmp"
        fileSystem.copy(from, temporary)
        fileSystem.atomicMove(temporary, icon)
        state.update { it.copy(ownIcons = (it.ownIcons - (OWN_ICON_PREFIX + id)) + (OWN_ICON_PREFIX + id)) }
    }

    /** Where the picture of an icon of the person's own is, or null when it is not here. */
    fun iconFile(id: String): Path? = fileOf(OWN_ICON_PREFIX + id)?.takeIf { fileSystem.exists(it) }

    /** Throws an icon away. Folders that had it are plain folders again. */
    fun removeIcon(name: String) {
        fileOf(name)?.let { runCatching { fileSystem.delete(it, mustExist = false) } }
        update { look -> look.copy(ownIcons = look.ownIcons - name, folderIcons = look.folderIcons.filterValues { it != name }) }
    }

    /** Only for names made here: the name comes out of a file, and must not lead anywhere else. */
    private fun fileOf(name: String): Path? = name.removePrefix(OWN_ICON_PREFIX)
        .takeIf { isOwnIcon(name) && it.isNotEmpty() && it.all { digit -> digit in Base62.DIGITS } }
        ?.let { icons / (it + ICON_SUFFIX) }

    fun setFolderIcon(folder: FolderId, icon: String?) = update {
        it.copy(folderIcons = if (icon == null) it.folderIcons - folder.value else it.folderIcons + (folder.value to icon))
    }

    fun setLastPage(note: NoteId, page: ObjectId) = update {
        // Taken out first so that it goes to the end: the oldest are the ones dropped.
        val pages = (it.lastPages - note.value) + (note.value to page.value)
        it.copy(lastPages = pages.entries.drop((pages.size - MAX_LAST_PAGES).coerceAtLeast(0)).associate { (k, v) -> k to v })
    }

    private fun update(change: (LibraryLook) -> LibraryLook): Unit = lock.withNoteLock {
        val next = change(state.value)
        if (next == state.value) return
        state.value = next
        // Failing to remember which icon was picked must not get in the way of anything.
        runCatching {
            path.parent?.let { fileSystem.createDirectories(it) }
            val temporary = path.parent!! / "${path.name}.tmp"
            fileSystem.write(temporary) { writeUtf8(NoteJsonPretty.encodeToString(LibraryLook.serializer(), next)) }
            fileSystem.atomicMove(temporary, path)
        }
    }

    companion object {
        const val FILE_NAME: String = "library-look.json"
        const val MAX_LAST_PAGES: Int = 1_000

        /** Beside [FILE_NAME]: the pictures added as icons. */
        const val ICONS_DIRECTORY: String = "folder-icons"
        private const val ICON_SUFFIX = ".png"
        private const val ICON_ID_LENGTH = 12

        /** Sets a picture's name apart from a built-in icon's. A build without pictures draws a folder. */
        private const val OWN_ICON_PREFIX = "own-"

        /** The part of an own icon's name that names its picture; null for a built-in one. */
        fun ownIconId(name: String?): String? = name?.takeIf(::isOwnIcon)?.removePrefix(OWN_ICON_PREFIX)

        fun isOwnIcon(name: String?): Boolean = name != null && name.startsWith(OWN_ICON_PREFIX)
    }
}
