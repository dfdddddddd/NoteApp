package com.example.noteapp.core.storage

import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.library.LibraryShelf
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.common.Ids
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * Moves a library from one folder to another without ever being the only copy that is damaged.
 *
 * ## The order, per note
 *
 * 1. Copy the note into `<id>.moving` beside where it will go - a name that is never a note.
 * 2. **Read both back and compare them byte for byte.** A copy that is short, or differs by a flipped
 *    byte on a failing card, must not be the thing the original is deleted in favour of.
 * 3. Rename it into place. A rename within one folder is atomic: a note is either not there or whole.
 * 4. Only then delete the original.
 *
 * A crash at any point leaves the original intact and at worst a stray `.moving` folder, which the
 * next run removes before it starts. Running it again is the recovery.
 *
 * ## What it will not do
 *
 * It never overwrites. A note whose id is already in the destination (two devices' copies, say) is
 * *left where it was* and reported, as is any top-level file the destination already has: choosing
 * which of two versions of someone's work to throw away is not this class's decision.
 */
class LibraryMigration(private val fileSystem: FileSystem) {

    class Result(
        val moved: List<String>,
        /** Notes not moved because the destination already has one of that id. They stay put. */
        val conflicts: List<String>,
        /** Notes that could not be moved or verified. They stay put. */
        val failed: List<String>,
        /** Top-level files left in the source because the destination already has its own. */
        val keptFiles: List<String>,
    ) {
        val isClean: Boolean get() = conflicts.isEmpty() && failed.isEmpty() && keptFiles.isEmpty()
        val total: Int get() = moved.size + conflicts.size + failed.size
    }

    /** True when [root] holds a library: any note, or any of the files the app keeps beside them. */
    fun hasLibrary(root: Path): Boolean {
        if (!fileSystem.exists(root)) return false
        if (noteIds(root).isNotEmpty()) return true
        return TOP_LEVEL_FILES.any { fileSystem.exists(root / it) }
    }

    /** Note ids that are safe directory names and have a manifest, sorted. */
    fun noteIds(root: Path): List<String> {
        val notes = root / NOTES
        if (!fileSystem.exists(notes)) return emptyList()
        return fileSystem.list(notes)
            .filter { fileSystem.metadataOrNull(it)?.isDirectory == true }
            .map { it.name }
            .filter { Ids.isSafeNoteId(it) && fileSystem.exists(notes / it / MANIFEST) }
            .sorted()
    }

    /** How many notes [migrate] would move: what a progress bar counts. */
    fun count(from: Path): Int = noteIds(from).size

    fun migrate(from: Path, to: Path, progress: (done: Int, total: Int) -> Unit = { _, _ -> }): Result {
        val ids = noteIds(from)
        fileSystem.createDirectories(to / NOTES)
        // What an earlier, interrupted run left behind. Never a note, so safe to remove.
        for (leftover in fileSystem.list(to / NOTES)) {
            if (leftover.name.endsWith(STAGING_SUFFIX)) fileSystem.deleteRecursively(leftover)
        }

        val moved = ArrayList<String>()
        val conflicts = ArrayList<String>()
        val failed = ArrayList<String>()
        progress(0, ids.size)
        for ((index, id) in ids.withIndex()) {
            val source = from / NOTES / id
            val destination = to / NOTES / id
            val staging = to / NOTES / (id + STAGING_SUFFIX)
            when {
                fileSystem.exists(destination) -> conflicts += id
                else -> try {
                    copyTree(source, staging)
                    check(sameTree(source, staging)) { "the copy of $id does not match the original" }
                    fileSystem.atomicMove(staging, destination)
                    fileSystem.deleteRecursively(source)
                    moved += id
                } catch (_: Throwable) {
                    runCatching { fileSystem.deleteRecursively(staging) }
                    failed += id
                }
            }
            progress(index + 1, ids.size)
        }

        val kept = ArrayList<String>()
        val icons = from / LibraryLookStore.ICONS_DIRECTORY
        val pictures = fileSystem.listOrNull(icons).orEmpty().map { "${LibraryLookStore.ICONS_DIRECTORY}/${it.name}" }
        if (pictures.isNotEmpty()) fileSystem.createDirectories(to / LibraryLookStore.ICONS_DIRECTORY)
        for (name in TOP_LEVEL_FILES + pictures) {
            val source = from / name
            if (!fileSystem.exists(source)) continue
            val destination = to / name
            if (fileSystem.exists(destination)) {
                kept += name
                setAside(source)
                continue
            }
            try {
                val staging = to / (name + STAGING_SUFFIX)
                fileSystem.copy(source, staging)
                check(sameFile(source, staging)) { "the copy of $name does not match the original" }
                fileSystem.atomicMove(staging, destination)
                fileSystem.delete(source)
            } catch (_: Throwable) {
                kept += name
            }
        }

        runCatching { if (fileSystem.listOrNull(icons)?.isEmpty() == true) fileSystem.delete(icons) }

        // The index this app has says all that is in it, and is what the one in the new place is made from.
        runCatching { fileSystem.delete(from / LibraryShelf.FILE_NAME, mustExist = false) }

        // The single-file copies kept beside the notes are derived and are rebuilt in the new
        // place; the old ones would only stop the old folder being removed.
        if (conflicts.isEmpty() && failed.isEmpty() && kept.isEmpty()) {
            com.example.noteapp.core.format.NoteMirror.removeCopies(fileSystem, from)
        }

        // The folder is only removed once there is nothing in it that was not moved.
        if (conflicts.isEmpty() && failed.isEmpty() && kept.isEmpty()) removeIfEmpty(from)
        return Result(moved, conflicts, failed, kept)
    }

    private fun setAside(file: Path) {
        var name = file.name + KEPT_SUFFIX
        while (fileSystem.exists(file.parent!! / name)) name += KEPT_SUFFIX
        runCatching { fileSystem.atomicMove(file, file.parent!! / name) }
    }

    private fun removeIfEmpty(root: Path) {
        runCatching {
            val notes = root / NOTES
            if (fileSystem.exists(notes) && fileSystem.list(notes).isEmpty()) fileSystem.delete(notes)
            if (fileSystem.exists(root) && fileSystem.list(root).isEmpty()) fileSystem.delete(root)
        }
    }

    private fun copyTree(source: Path, target: Path) {
        fileSystem.deleteRecursively(target)
        fileSystem.createDirectories(target)
        for (path in fileSystem.listRecursively(source)) {
            val relative = path.relativeTo(source)
            val metadata = fileSystem.metadata(path)
            if (metadata.isDirectory) {
                fileSystem.createDirectories(target / relative)
            } else {
                (target / relative).parent?.let { fileSystem.createDirectories(it) }
                fileSystem.copy(path, target / relative)
            }
        }
    }

    /** Same files, same sizes, same bytes. Streams, so a 200 MB PDF is not held in memory. */
    private fun sameTree(a: Path, b: Path): Boolean {
        val left = files(a)
        val right = files(b)
        if (left.keys != right.keys) return false
        return left.all { (relative, path) -> sameFile(path, right.getValue(relative)) }
    }

    private fun files(root: Path): Map<String, Path> = fileSystem.listRecursively(root)
        .filter { fileSystem.metadata(it).isRegularFile }
        .associateBy { it.relativeTo(root).toString() }

    private fun sameFile(a: Path, b: Path): Boolean {
        if (fileSystem.metadata(a).size != fileSystem.metadata(b).size) return false
        fileSystem.source(a).buffer().use { x ->
            fileSystem.source(b).buffer().use { y ->
                val bx = ByteArray(CHUNK)
                val by = ByteArray(CHUNK)
                while (true) {
                    val nx = x.read(bx)
                    if (nx == -1) return y.read(by) == -1
                    var filled = 0
                    while (filled < nx) {
                        val ny = y.read(by, filled, nx - filled)
                        if (ny == -1) return false
                        filled += ny
                    }
                    for (i in 0 until nx) if (bx[i] != by[i]) return false
                }
            }
        }
    }

    companion object {
        const val NOTES = "notes"
        const val MANIFEST = "manifest.json"
        const val STAGING_SUFFIX = ".moving"

        /** The files the app keeps beside `notes/`: settings, saved templates, the open tabs, how folders look. */
        val TOP_LEVEL_FILES = listOf("settings.json", "templates.json", "workspace.json", LibraryLookStore.FILE_NAME, NoteLocks.BOOK_FILE)

        /** Put after the name of a file that stays behind, so that it is reported once and not at every start. */
        const val KEPT_SUFFIX = ".kept"

        private const val CHUNK = 64 * 1024
    }
}
