package com.example.noteapp.export

import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.export.ExportNaming
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.language.appText
import com.example.noteapp.platform.File
import com.example.noteapp.platform.FileAccess
import com.example.noteapp.platform.FileRef
import com.example.noteapp.platform.asFile
import com.example.noteapp.platform.create
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * Turns a note into a `.inknote` file other apps can handle.
 *
 * Two destinations, because they answer different needs. "Save a copy" goes through the storage
 * access framework, so the user picks where it lands - Downloads, a Syncthing folder, Drive - and
 * no storage permission is involved. "Share" hands a copy to another app through `FileProvider`.
 *
 * Both start from the same staged package in the cache directory. Staging rather than streaming
 * straight to the destination keeps the archive writer working against a seekable file, and means
 * a failure part-way through leaves nothing half-written where the user chose to put it.
 */
class NoteExporter(
    private val sessions: NoteSessions,
    private val fileSystem: FileSystem,
    /** On Android inside `cacheDir`, and declared in `res/xml/file_paths.xml`. */
    private val stagingDirectory: Path,
) {

    /**
     * Packs [noteId] and returns the staged file.
     *
     * Goes through [NoteSessions.packNote], which snapshots first and joins an open session, so
     * exporting a note you are editing captures what is on screen.
     */
    suspend fun stage(noteId: NoteId, title: String): Path {
        fileSystem.createDirectories(stagingDirectory)
        val staged = stagingDirectory / fileName(title)
        fileSystem.delete(staged, mustExist = false)
        sessions.packNote(noteId, staged)
        return staged
    }

    /** Copies a staged package into a destination the user chose. */
    fun copyToUri(staged: Path, destination: FileRef, resolver: FileAccess) {
        val output = resolver.create(destination)
            ?: error(appText(Res.string.export_no_location))
        output.buffer().use { out ->
            fileSystem.read(staged) { out.writeAll(this) }
        }
    }

    /** The staged file as a [File], for `FileProvider.getUriForFile`. */
    fun asFile(staged: Path): File = staged.asFile()

    /**
     * Stages bytes the app produced rather than a packed note: a table as a picture or a sheet.
     *
     * Through the same staging directory as everything else, so the one `clearStaging` call still
     * cleans up after every kind of export and `file_paths.xml` needs no second entry.
     */
    fun stageBytes(fileName: String, bytes: ByteArray): Path {
        fileSystem.createDirectories(stagingDirectory)
        val staged = stagingDirectory / fileName
        fileSystem.delete(staged, mustExist = false)
        fileSystem.write(staged) { write(bytes) }
        return staged
    }

    /**
     * A filename for an export that is not a note package: [extension] instead of `.inknote`.
     *
     * [suffix] distinguishes one table from the note it came from, so a folder of exports is
     * readable - "Lecture 3-table.xlsx" rather than three files called "Lecture 3".
     */
    fun fileName(title: String, extension: String, suffix: String = ""): String =
        ExportNaming.fileName(title.ifBlank { appText(Res.string.untitled_note) }, extension, suffix)

    /**
     * Where a file of this name is staged, with its folder made.
     *
     * [group] keeps one note's files apart from another's: two notes called "Lecture" exported
     * together would otherwise stage over each other, and the second would silently replace the
     * first.
     */
    fun stagingPath(fileName: String, group: String = ""): Path {
        val folder = if (group.isEmpty()) stagingDirectory else stagingDirectory / group
        fileSystem.createDirectories(folder)
        return (folder / fileName).also { fileSystem.delete(it, mustExist = false) }
    }

    fun clearStaging() {
        if (fileSystem.exists(stagingDirectory)) {
            fileSystem.list(stagingDirectory).forEach { fileSystem.deleteRecursively(it, mustExist = false) }
        }
    }

    /** A `.inknote` filename from a note title; see [ExportNaming.baseName]. */
    fun fileName(title: String): String = "${ExportNaming.baseName(title.ifBlank { appText(Res.string.untitled_note) })}.${AppInfo.NOTE_EXTENSION}"

    companion object {
        const val MIME_TYPE: String = AppInfo.NOTE_MIME_TYPE
        const val STAGING_DIRECTORY_NAME: String = "exports"
    }
}

/** What a screen needs to fire a share intent once a package has been staged. */
data class ShareRequest(
    val file: File,
    val mimeType: String = NoteExporter.MIME_TYPE,
    /** More files for the same share, when an export made several. */
    val more: List<File> = emptyList(),
)
