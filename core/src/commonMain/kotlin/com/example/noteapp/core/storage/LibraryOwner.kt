package com.example.noteapp.core.storage

import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

/**
 * Which app uses a library that more than one can reach.
 *
 * Two NoteApps on one device - a test build and the signed one - are two apps to Android and find the
 * same folder in Documents. A note has one writer: a second one adding to the same journal would leave
 * both with half of it. So the app that uses the library puts its id in it, and any other asks first.
 */
class LibraryOwner(private val fileSystem: FileSystem, private val root: Path) {
    @Serializable
    private data class Content(val app: String)

    private val path = root / FILE_NAME

    /** Null when no app has said so, or it cannot be read. */
    fun app(): String? = runCatching { NoteJson.decodeFromString(Content.serializer(), fileSystem.read(path) { readUtf8() }).app }.getOrNull()

    fun take(app: String) {
        if (app() == app) return
        fileSystem.createDirectories(root)
        val temporary = root / "$FILE_NAME.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(Content.serializer(), Content(app))) }
        fileSystem.atomicMove(temporary, path)
    }

    /**
     * The other app that may be using the library, or null when [me] can go ahead.
     *
     * @param usedBefore whether [me] has had this library open. Builds before this one did not say who
     *   they are, so a library without a name is only taken for granted by who knows it, or is alone.
     * @param related the ids NoteApp has gone by.
     * @param isInstalled null for an app Android will not tell about.
     */
    fun otherThan(me: String, usedBefore: Boolean, related: List<String>, isInstalled: (String) -> Boolean?): String? {
        val owner = app()
        return when {
            owner == me -> null
            owner != null -> owner.takeIf { isInstalled(it) != false }
            usedBefore || !LibraryMigration(fileSystem).hasLibrary(root) -> null
            else -> related.firstOrNull { it != me && isInstalled(it) == true }
        }
    }

    companion object {
        const val FILE_NAME: String = "used-by.json"
    }
}
