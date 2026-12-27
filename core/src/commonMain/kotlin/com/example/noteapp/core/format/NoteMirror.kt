package com.example.noteapp.core.format

import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.export.ExportNaming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okio.FileSystem
import okio.Path
import kotlin.random.Random

/**
 * A single `.inknote` file for every note, kept beside the library's working folders.
 *
 * ## Why this exists
 *
 * A note is *worked on* as a folder - a journal and the stroke files - because that is what makes a
 * crash lose at most one stroke. But a folder is not something a person can open, attach, send or
 * tap in a file manager. So next to `notes/` the app keeps `Title.inknote`: the same note, packed,
 * refreshed whenever the note is left. Tapping it opens the note in the app.
 *
 * ## It is derived, and it only ever touches what it made
 *
 * The copy is never the source of truth; the working folder is. Which files this class wrote is
 * recorded in `mirrors.json`, and it overwrites or deletes *only* those. A `.inknote` the person
 * put in the same folder - their own export, a note from another device - is never replaced or
 * removed, even if it has the same title: the copy takes another name instead.
 *
 * Each copy is built in a temporary file and moved into place, so a crash leaves the previous copy
 * whole rather than a half-written one.
 */
class NoteMirror(
    private val fileSystem: FileSystem,
    private val root: Path,
    /** Packs a note to a file, with its snapshot current. [NoteSessions.packNote] in production. */
    private val pack: suspend (NoteId, Path) -> Unit,
    private val readManifest: (NoteId) -> NoteManifest,
    /** `NoteLocks.nameOfLock`: a copy made under another lock, or under none, is out of date. */
    private val lockOf: (NoteId) -> String = { "" },
    private val random: Random = Random.Default,
) {
    /** A note that should have a copy, and when it last changed. */
    data class Target(val id: NoteId, val title: String, val modifiedAtMillis: Long)

    class Report(val written: List<NoteId>, val removed: List<NoteId>, val failed: List<Pair<NoteId, String>>)

    @Serializable
    private data class Record(val file: String, val modifiedAtMillis: Long, val lock: String = "")

    private val mutex = Mutex()
    private val statePath get() = root / STATE_FILE

    /**
     * Brings the copies in line with [live]: writes the missing or stale ones and removes those of
     * notes that are no longer live (trashed, deleted).
     *
     * Cheap when nothing changed: one small read, and a comparison per note.
     */
    suspend fun sync(live: List<Target>): Report = mutex.withLock {
        val records = load().toMutableMap()
        val written = mutableListOf<NoteId>()
        val removed = mutableListOf<NoteId>()
        val failed = mutableListOf<Pair<NoteId, String>>()

        removeAbandonedTemporaries()
        val liveIds = live.map { it.id.value }.toSet()
        for ((id, record) in records.toList()) {
            if (id !in liveIds) {
                deleteQuietly(root / record.file)
                records.remove(id)
                removed += NoteId(id)
            }
        }
        for (target in live) {
            val record = records[target.id.value]
            val upToDate = record != null &&
                record.modifiedAtMillis >= target.modifiedAtMillis &&
                record.lock == lockOf(target.id) &&
                fileSystem.exists(root / record.file) &&
                record.file == fileNameFor(target.title, target.id, records, keep = record.file)
            if (upToDate) continue
            try {
                records[target.id.value] = write(target, records)
                written += target.id
                // Recorded as each is written, not at the end: a copy the record does not know about
                // looks like somebody else's file, so an interrupted run would leave it there for
                // good and write "Title (2)" beside it.
                save(records)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += target.id to describe(error)
                if (dropUnlocked(target.id, records)) save(records)
            }
        }
        if (removed.isNotEmpty()) save(records)
        Report(written, removed, failed)
    }

    /** Rewrites one note's copy now, for the moment it is left. */
    suspend fun refresh(id: NoteId): Report = mutex.withLock {
        val records = load().toMutableMap()
        val manifest = readManifest(id)
        val failed = mutableListOf<Pair<NoteId, String>>()
        val written = mutableListOf<NoteId>()
        try {
            records[id.value] = write(Target(id, manifest.title, manifest.modifiedAtMillis), records)
            written += id
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed += id to describe(error)
            dropUnlocked(id, records)
        }
        save(records)
        Report(written, emptyList(), failed)
    }

    /** A copy that anyone can open must not outlive the lock because a new one could not be written. */
    private fun dropUnlocked(id: NoteId, records: MutableMap<String, Record>): Boolean {
        val record = records[id.value] ?: return false
        if (record.lock.isNotEmpty() || lockOf(id).isEmpty()) return false
        deleteQuietly(root / record.file)
        records.remove(id.value)
        return true
    }

    /** The path of the copy of [id], if this class has written one that is still there. */
    suspend fun copyOf(id: NoteId): Path? = mutex.withLock {
        load()[id.value]?.let { root / it.file }?.takeIf { fileSystem.exists(it) }
    }

    private suspend fun write(target: Target, records: MutableMap<String, Record>): Record {
        val previous = records[target.id.value]
        val name = fileNameFor(target.title, target.id, records, keep = previous?.file)
        val destination = root / name
        val temporary = root / "$TEMP_PREFIX${Base62.random(TEMP_LENGTH, random)}$TEMP_SUFFIX"
        fileSystem.createDirectories(root)
        val lock = lockOf(target.id)
        try {
            pack(target.id, temporary)
            // Packing snapshots the note, which stamps its manifest; the stamp the package carries
            // is what an opener compares, so it is read back rather than assumed.
            val packedModified = maxOf(target.modifiedAtMillis, runCatching { readManifest(target.id).modifiedAtMillis }.getOrDefault(0L))
            fileSystem.atomicMove(temporary, destination)
            // A renamed note leaves its old copy behind; it was ours, so it goes.
            if (previous != null && previous.file != name) deleteQuietly(root / previous.file)
            return Record(name, packedModified, lock)
        } catch (error: Throwable) {
            deleteQuietly(temporary)
            throw error
        }
    }

    /**
     * The file name for [title]: the title if it is free or already this note's, otherwise
     * `Title (2).inknote` and so on. "Taken" means another note's copy *or any file that is not
     * one of ours* - a person's own export with the same name is not overwritten.
     */
    private fun fileNameFor(
        title: String,
        id: NoteId,
        records: Map<String, Record>,
        keep: String?,
    ): String {
        val base = ExportNaming.baseName(title)
        val takenByOthers = records.filterKeys { it != id.value }.values.map { it.file.lowercase() }.toSet()
        var number = 1
        while (true) {
            val name = if (number == 1) "$base.${AppInfo.NOTE_EXTENSION}" else "$base ($number).${AppInfo.NOTE_EXTENSION}"
            val mine = keep != null && name.equals(keep, ignoreCase = true)
            val free = name.lowercase() !in takenByOthers && (mine || !fileSystem.exists(root / name))
            if (free) return name
            number++
        }
    }

    private fun load(): Map<String, Record> {
        val path = statePath
        if (!fileSystem.exists(path)) return emptyMap()
        return runCatching {
            NoteJson.decodeFromString(
                MapSerializer(String.serializer(), Record.serializer()),
                fileSystem.read(path) { readUtf8() },
            )
                // A record is a name in this folder and nothing else; one that is a path is not ours.
                .filterValues { it.file.isNotBlank() && '/' !in it.file && '\\' !in it.file && it.file != ".." }
        }.getOrDefault(emptyMap())
    }

    private fun save(records: Map<String, Record>) {
        fileSystem.createDirectories(root)
        val temporary = root / "$STATE_FILE.tmp"
        fileSystem.write(temporary) {
            writeUtf8(NoteJson.encodeToString(MapSerializer(String.serializer(), Record.serializer()), records))
        }
        fileSystem.atomicMove(temporary, statePath)
    }

    private fun describe(error: Exception): String =
        error.message ?: error::class.simpleName ?: "unknown error"

    /** Half-made copies from a run that was killed. Only ever ours, and only one run at a time. */
    private fun removeAbandonedTemporaries() {
        val files = runCatching { fileSystem.list(root) }.getOrDefault(emptyList())
        files.filter { it.name.startsWith(TEMP_PREFIX) && it.name.endsWith(TEMP_SUFFIX) }.forEach(::deleteQuietly)
    }

    private fun deleteQuietly(path: Path) {
        runCatching { fileSystem.delete(path, mustExist = false) }
    }

    companion object {
        const val STATE_FILE = "mirrors.json"
        private const val TEMP_PREFIX = ".mirror-"
        private const val TEMP_SUFFIX = ".tmp"
        private const val TEMP_LENGTH = 10

        /** Deletes the copies a library recorded, and the record: for a folder the library left. */
        fun removeCopies(fileSystem: FileSystem, root: Path) {
            val state = root / STATE_FILE
            if (!fileSystem.exists(state)) return
            runCatching {
                val records = NoteJson.decodeFromString(
                    MapSerializer(String.serializer(), Record.serializer()),
                    fileSystem.read(state) { readUtf8() },
                )
                for (record in records.values) {
                    val file = root / record.file
                    if (record.file.isNotBlank() && '/' !in record.file) fileSystem.delete(file, mustExist = false)
                }
            }
            runCatching { fileSystem.delete(state, mustExist = false) }
        }
    }
}
