package com.example.noteapp.core.format

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.format.zip.ZipWriter
import kotlin.random.Random
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** One kept moment of a note, as the list of them shows it. */
@Serializable
data class NoteVersion(
    val id: String,
    /** When the note was last edited as of then, which is what a person knows it by. */
    val editedAtMillis: Long,
    val keptAtMillis: Long,
    val title: String,
    val pageCount: Int,
    val strokeCount: Int,
    /** What is in it, to tell whether anything has changed since. */
    val digest: String,
    /** Given by the person. A named version is never thinned out. */
    val name: String? = null,
)

/**
 * The versions in one note's folder: `versions/<id>.version`, each a ZIP of `version.json` (small,
 * for the list) and `content.json` ([VersionContent]).
 *
 * A file that cannot be read is left out of the list and otherwise left alone.
 */
internal class VersionFiles(private val fileSystem: FileSystem, private val deflate: Deflate, noteDirectory: Path) {
    private val directory = noteDirectory / NoteStore.VERSIONS_DIRECTORY

    private fun ids(): List<String> =
        if (!fileSystem.exists(directory)) emptyList()
        else fileSystem.list(directory).filter { it.name.endsWith(EXTENSION) }.map { it.name.removeSuffix(EXTENSION) }

    private fun pathOf(id: String): Path {
        require(isSafeId(id)) { "'$id' is not a version's name" }
        return directory / "$id$EXTENSION"
    }

    /** Newest first. */
    fun list(): List<NoteVersion> = ids().mapNotNull { id ->
        runCatching { read(id) { info(it) }.copy(id = id) }.getOrNull()
    }.sortedWith(compareByDescending<NoteVersion> { it.keptAtMillis }.thenByDescending { it.id })

    private fun <T> read(id: String, block: (ZipReader) -> T): T {
        val path = pathOf(id)
        if (!fileSystem.exists(path)) throw NoteNotFoundException("version '$id' is not there")
        return ZipReader.open(fileSystem, path, deflate).use(block)
    }

    private fun info(zip: ZipReader) = NoteJson.decodeFromString(NoteVersion.serializer(), zip.readUtf8(INFO))

    fun content(id: String): VersionContent = VersionContent.decode(read(id) { it.readUtf8(CONTENT) })

    fun write(version: NoteVersion, encoded: String) {
        val path = pathOf(version.id)
        fileSystem.createDirectories(directory)
        val partial = directory / "${version.id}.part"
        try {
            ZipWriter(fileSystem.sink(partial).buffer(), deflate).use { zip ->
                zip.addFile(INFO, NoteJson.encodeToString(NoteVersion.serializer(), version).encodeToByteArray())
                zip.addFile(CONTENT, encoded.encodeToByteArray())
            }
            fileSystem.atomicMove(partial, path)
        } catch (failure: Throwable) {
            runCatching { fileSystem.delete(partial, mustExist = false) }
            throw failure
        }
    }

    fun rename(id: String, name: String?) {
        val (info, content) = read(id) { info(it) to it.readUtf8(CONTENT) }
        write(info.copy(id = id, name = name?.trim()?.ifEmpty { null }), content)
    }

    fun delete(id: String) = fileSystem.delete(pathOf(id), mustExist = false)

    /**
     * Which of [names] a version needs. All of them when a version cannot be read: it may be only
     * for the moment, and a file that is gone does not come back.
     */
    fun needed(names: Set<String>): Set<String> {
        val found = mutableSetOf<String>()
        for (id in ids()) {
            val text = runCatching { read(id) { it.readUtf8(CONTENT) } }.getOrElse { return names }
            // Names are random or hashes, so finding one in the text is finding it used.
            (names - found).filterTo(found) { it in text }
            if (found.size == names.size) break
        }
        return found
    }

    companion object {
        private const val EXTENSION = ".version"
        private const val INFO = "version.json"
        private const val CONTENT = "content.json"

        fun newId(atMillis: Long, random: Random): String = "$atMillis-${Base62.random(6, random)}"
        fun digestOf(encoded: String): String = encoded.encodeUtf8().sha256().hex()
        private fun isSafeId(id: String) = id.length in 1..64 && id.all { it in Base62.DIGITS || it == '-' }
    }
}
