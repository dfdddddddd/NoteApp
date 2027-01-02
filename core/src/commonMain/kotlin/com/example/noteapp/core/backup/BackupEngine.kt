package com.example.noteapp.core.backup

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.doc.referencedAssetNames
import com.example.noteapp.core.doc.setTitle
import com.example.noteapp.core.format.DocumentSnapshot
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.lock.LockState
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.sync.NetworkAllowance
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.SyncTrouble
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.HashingSource
import okio.Path
import okio.blackholeSink
import okio.buffer
import okio.use

data class BackupReport(
    val copied: Set<NoteId>,
    /** Copies and big files left for a better connection. */
    val waitingFiles: Int,
    /** Locked notes that cannot be copied before the password has been given once. */
    val locked: Set<NoteId>,
    /** Notes copied only a while ago, and edited since. Their turn comes. */
    val putOff: Int,
    val troubles: List<SyncTrouble>,
) {
    val stoppedBy: SyncProblem? get() = troubles.firstNotNullOfOrNull { (it.cause as? SyncProblem)?.takeIf(SyncProblem::stopsEverything) }
}

/** A note of which there are copies. */
data class KeptNote(
    val id: NoteId,
    /** Null when no list says what it was called. */
    val entry: KeptEntry?,
    /** From the newest to the oldest. */
    val copies: List<BackupCopy>,
    /** Whether the note is in this library, and not in its trash. */
    val isHere: Boolean,
    val isInTrash: Boolean,
)

/** What came back: as which note, and how many of its pictures, PDFs and recordings were not there. */
data class BroughtBack(val id: NoteId, val missingFiles: Int)

/** A copy that arrived whole and is no note. */
class DamagedCopyException(cause: Throwable) : Exception("the copy cannot be read", cause)

/**
 * Keeps whole copies of the notes in a second place, and gets notes back from there.
 *
 * It only ever goes one way: what is in the backup changes nothing here unless the person asks for it. And it
 * takes the notes from this device, not from what sync has stored, so neither has to work for the other to.
 * A note that was deleted keeps its copies; one that was damaged or emptied keeps those from before.
 */
class BackupEngine(
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val repository: LibraryRepository,
    private val storage: SyncStorage,
    private val memory: BackupMemory,
    /** As it is, without opening what is locked. */
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val clock: Clock,
    private val actor: () -> ActorId,
    private val random: Random = Random.Default,
    /** Returns once it is a good moment to hold a note for a while: the pen is not down. */
    private val quiet: suspend () -> Unit = {},
    private val partFromBytes: Long = PART_FROM_BYTES,
) {
    /** Held for one note at a time, so that whoever wants a note back need not wait for all the others to be copied. */
    private val oneAtATime = Mutex()

    /** Packed copies that are too big for the connection there was: they need not be packed again to know that. */
    private val tooBig = mutableMapOf<NoteId, Pair<String, Long>>()

    /** With [all], also what was copied only a while ago: the person asked, or is leaving. */
    suspend fun run(allowance: NetworkAllowance, all: Boolean = false): BackupReport {
        val copied = mutableSetOf<NoteId>()
        val locked = mutableSetOf<NoteId>()
        val troubles = mutableListOf<SyncTrouble>()
        var waiting = 0
        var putOff = 0

        /** Whether to go on. */
        suspend fun attempt(note: NoteId?, block: suspend () -> Unit): Boolean = try {
            oneAtATime.withLock { block() }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NoteLockedException) {
            // The app was left meanwhile.
            note?.let(locked::add)
            true
        } catch (failure: Exception) {
            troubles += SyncTrouble(note, failure)
            (failure as? SyncProblem)?.stopsEverything != true
        }

        var goOn = attempt(null) { memory.take(storage.changes(memory.content.cursor)) } && troubles.isEmpty()
        if (goOn) {
            val live = repository.allNotes().sortedByDescending { it.modifiedAtMillis }
            for ((index, row) in live.withIndex()) {
                goOn = attempt(row.id) {
                    when (val outcome = copy(row.id, allowance, all)) {
                        Outcome.PutOff -> putOff += 1
                        Outcome.Locked -> locked += row.id
                        is Outcome.Done -> { if (outcome.isNew) copied += row.id; waiting += outcome.waiting }
                    }
                    enter(row)
                }
                if (!goOn) break
                // The first time takes long, and may be cut short. What is there by then has to have its title.
                if (copied.size > 0 && index % LIST_EVERY == LIST_EVERY - 1) { goOn = attempt(null) { sendList() }; if (!goOn) break }
            }
            if (goOn) attempt(null) { sendList() }
        }
        if (troubles.isEmpty() && waiting == 0 && locked.isEmpty() && putOff == 0) memory.update { it.copy(lastGoodMillis = clock.nowMillis()) }
        return BackupReport(copied, waiting, locked, putOff, troubles)
    }

    private sealed interface Outcome {
        data object PutOff : Outcome
        data object Locked : Outcome
        class Done(val isNew: Boolean, val waiting: Int) : Outcome
    }

    private suspend fun copy(id: NoteId, allowance: NetworkAllowance, all: Boolean): Outcome {
        // In the library and not on the disk: its copies are all there is of it. Or it is another device's to copy.
        if (!store.exists(id) || !store.hasContents(id)) return Outcome.Done(isNew = false, waiting = 0)
        val before = memory.content.copied[id.value]
        val isThere = before != null && before.path in memory.content.files
        val lock = lockOf(id)
        if (isThere && before!!.looked == looksOf(id)) {
            val waiting = sendParts(id, before.parts, allowance)
            clearReadable(id)
            return Outcome.Done(isNew = false, waiting)
        }
        // Each copy is the whole note, so it is not made every few minutes while somebody writes. A lock does not wait.
        if (isThere && !all && before!!.lock == lock && clock.nowMillis() - before.atMillis in 0 until PUT_OFF_MILLIS) return Outcome.PutOff
        val canOpen = store.locks.canOpen(id)
        val state = store.locks.recordOf(id)?.state
        if (!canOpen && (state == LockState.SEALING || state == LockState.OPENING)) return Outcome.Locked
        tooBig[id]?.let { (looked, size) -> if (looked == looksOf(id) && !allowance.permits(size)) return Outcome.Done(isNew = false, waiting = 1) }

        quiet()
        return if (!canOpen) copyClosed(id, lock, before, allowance) else copyOpen(id, lock, before, allowance)
    }

    private suspend fun copyOpen(id: NoteId, lock: String, before: Copied?, allowance: NetworkAllowance): Outcome {
        // Let go of before anything is sent, which may take minutes.
        val note = sessions.acquire(id)
        val made = try {
            if (!note.settleLock()) throw NoteLockedException(id)
            val (versions, modifiedAt, assets) = note.withDocumentLock { Triple(note.state.versions(), note.manifest().modifiedAtMillis, note.state.referencedAssetNames()) }
            val tag = versions.actors.sortedBy { it.value }.let { actors ->
                BackupCopy.tagOf(actors.sumOf { versions[it] }, actors.joinToString { "${it.value}=${versions[it]}" }.encodeUtf8())
            }
            pack(BackupCopy(id, modifiedAt, tag, lock), partsOf(id, lock, assets, before)) {
                // Written in meanwhile: then it is not known what is in the copy, and another one is made the next time.
                note.withDocumentLock { if (note.transactionsSinceSnapshot == 0 && note.state.versions() == versions) looksOf(id) else "" }
            }
        } finally {
            sessions.release(id)
        }
        return send(made, allowance)
    }

    /** Without the password: as it is stored, which is sealed. */
    private suspend fun copyClosed(id: NoteId, lock: String, before: Copied?, allowance: NetworkAllowance): Outcome {
        val looked = looksOf(id)
        val directory = store.noteDirectory(id)
        val content = listOf(DocumentSnapshot.FILE_NAME, NoteStore.JOURNAL_FILE).map { directory / it }.filter(fileSystem::exists).joinToString { hashOf(it) }
        val assets = fileSystem.listOrNull(directory / NoteStore.ASSETS_DIRECTORY).orEmpty().map { it.name }
        val copy = BackupCopy(id, store.readManifest(id).modifiedAtMillis, BackupCopy.tagOf(0, content.encodeUtf8()), lock)
        return send(pack(copy, partsOf(id, lock, assets, before)) { looked }, allowance)
    }

    /** A copy to be sent, which is in [outgoing] unless it is there already. */
    private class Packed(val copy: BackupCopy, val parts: Map<String, BackupPart>, val looked: String)

    private val outgoing = scratch / "out${BackupPaths.COPY}"

    private suspend fun pack(copy: BackupCopy, parts: Map<String, BackupPart>, looks: () -> String): Packed {
        if (copy.path !in memory.content.files) {
            fileSystem.createDirectories(scratch)
            sessions.packNote(copy.note, outgoing, parts.entries.associate { (name, part) -> "${NoteStore.ASSETS_DIRECTORY}/$name" to part.hash })
            check(store.readPackageManifest(outgoing).noteId == copy.note) { "the copy of ${copy.note.value} is of another note" }
        }
        return Packed(copy, parts, looks())
    }

    private suspend fun send(made: Packed, allowance: NetworkAllowance): Outcome {
        val copy = made.copy
        val id = copy.note
        val isNew = copy.path !in memory.content.files
        if (isNew) try {
            val size = fileSystem.metadata(outgoing).size ?: 0L
            if (!allowance.permits(size)) {
                tooBig[id] = made.looked to size
                return Outcome.Done(isNew = false, waiting = 1)
            }
            // Locked, or not any more, since this began.
            check(lockOf(id) == copy.lock) { "note ${id.value} was locked or unlocked meanwhile" }
            storage.write(copy.path, outgoing)
            memory.added(copy.path, size)
        } finally {
            fileSystem.delete(outgoing, mustExist = false)
        }
        tooBig -= id
        val named = made.parts.mapValues { it.value.path }
        memory.update { it.copy(copied = it.copied + (id.value to Copied(made.looked, copy.path, copy.lock, clock.nowMillis(), named))) }
        val waiting = sendParts(id, named, allowance)
        clearReadable(id)
        for (old in BackupThinning.toDrop(memory.copiesOf(id), clock.nowMillis())) if (old.path != copy.path) remove(old.path)
        return Outcome.Done(isNew, waiting)
    }

    private fun partsOf(id: NoteId, lock: String, assets: Collection<String>, before: Copied?): Map<String, BackupPart> {
        val isSealed = lock != BackupCopy.OPEN
        return assets.mapNotNull { name ->
            val file = store.noteDirectory(id) / NoteStore.ASSETS_DIRECTORY / name
            val size = fileSystem.metadataOrNull(file)?.size ?: return@mapNotNull null
            if (size < partFromBytes) return@mapNotNull null
            // A file that is not sealed has the hash for its name. One that is never changes either, as long as the lock does not.
            val hash = if (!isSealed) name.substringBefore('.') else {
                before?.takeIf { it.lock == lock }?.parts?.get(name)?.let(BackupPaths::part)?.hash ?: hashOf(file)
            }
            name to BackupPart(id, hash, isSealed)
        }.toMap()
    }

    /** Sends what is not there. Answers how many have to wait. */
    private suspend fun sendParts(id: NoteId, parts: Map<String, String>, allowance: NetworkAllowance): Int {
        var waiting = 0
        for ((name, path) in parts) {
            if (path in memory.content.files) continue
            val file = store.noteDirectory(id) / NoteStore.ASSETS_DIRECTORY / name
            val size = fileSystem.metadata(file).size ?: 0L
            if (!allowance.permits(size)) { waiting += 1; continue }
            // A damaged one must not take the place of a good one that another device may still have.
            check(hashOf(file) == BackupPaths.part(path)?.hash) { "$name of ${id.value} is damaged" }
            storage.write(path, file)
            memory.added(path, size)
        }
        return waiting
    }

    /** Once a locked note is there sealed, what anyone could read of it is removed. */
    private suspend fun clearReadable(id: NoteId) {
        val copied = memory.content.copied[id.value] ?: return
        if (copied.lock == BackupCopy.OPEN || store.locks.lockedAs(id).isEmpty() || copied.path !in memory.content.files) return
        for (path in filesOf(id)) {
            val isReadable = BackupPaths.copy(path)?.isLocked == false || BackupPaths.part(path)?.isSealed == false
            if (isReadable) remove(path)
        }
    }

    private fun filesOf(id: NoteId): List<String> = memory.content.files.keys.filter { it.startsWith(BackupPaths.folderOf(id)) }

    private suspend fun remove(path: String) {
        storage.delete(path)
        memory.removed(path)
    }

    private fun lockOf(id: NoteId): String = store.locks.nameOfLock(id).replace('-', 'r').ifEmpty { BackupCopy.OPEN }

    /** Changes whenever the note does, and costs next to nothing to find out. */
    private fun looksOf(id: NoteId): String {
        val files = listOf(DocumentSnapshot.FILE_NAME, NoteStore.JOURNAL_FILE)
            .map { fileSystem.metadataOrNull(store.noteDirectory(id) / it)?.let { about -> "${about.size}@${about.lastModifiedAtMillis}" } }
        return "${store.readManifest(id).modifiedAtMillis} $files ${lockOf(id)}"
    }

    private fun hashOf(file: Path): String = HashingSource.sha256(fileSystem.source(file)).use { hashing ->
        hashing.buffer().readAll(blackholeSink())
        hashing.hash.hex()
    }

    // ------------------------------------------------------------- the list

    private fun enter(row: NoteEntry) {
        val copied = memory.content.copied[row.id.value]?.let { BackupPaths.copy(it.path) } ?: return
        val folders = generateSequence(row.folderId?.let(repository::folder)) { it.parentId?.let(repository::folder) }.take(DEEPEST)
            .map { KeptFolder(it.id.value, it.name) }.toList().asReversed()
        // The library's row is behind while the note is open.
        val title = if (store.exists(row.id)) store.readManifest(row.id).title else row.title
        val entry = KeptEntry(title, copied.modifiedAtMillis, folders, row.favourite)
        memory.update { it.copy(entries = it.entries + (row.id.value to entry)) }
    }

    private fun ownList(): BackupList? = listsThere()[actor().value]

    /** The last list of each device. */
    private fun listsThere(): Map<String, BackupList> =
        memory.content.files.keys.mapNotNull(BackupPaths::list).groupBy { it.device }.mapValues { (_, lists) -> lists.maxBy { it.number } }

    private suspend fun sendList() {
        val noted = memory.content.files.keys.mapNotNullTo(mutableSetOf()) { path -> BackupPaths.noteOf(path)?.value }
        memory.update { it.copy(entries = it.entries.filterKeys(noted::contains)) }
        val entries = memory.content.entries
        val own = ownList()
        val file = scratch / "out${BackupPaths.LIST}"
        try {
            fileSystem.createDirectories(scratch)
            if (own == null && entries.isEmpty() || own != null && read(own) == entries) return
            fileSystem.write(file) { writeUtf8(NoteJson.encodeToString(LIST, entries)) }
            // Under a new name each time: a file of a backup is never written over.
            val new = BackupList(actor().value, maxOf((own?.number ?: 0L) + 1, clock.nowMillis()))
            storage.write(new.path, file)
            memory.added(new.path, fileSystem.metadata(file).size ?: 0L)
            read[new.path] = entries
        } finally {
            fileSystem.delete(file, mustExist = false)
        }
        val current = ownList()
        memory.content.files.keys.mapNotNull(BackupPaths::list).filter { it.device == actor().value && it != current }.forEach { remove(it.path) }
    }

    private val read = mutableMapOf<String, Map<String, KeptEntry>>()

    /** What [list] says, or nothing when it cannot be read: the copies are there all the same. */
    private suspend fun read(list: BackupList): Map<String, KeptEntry> = read[list.path] ?: run {
        val file = scratch / "in${BackupPaths.LIST}"
        try {
            fileSystem.createDirectories(scratch)
            storage.read(list.path, file)
            runCatching { NoteJson.decodeFromString(LIST, fileSystem.read(file) { readUtf8() }) }.getOrElse { emptyMap() }.also { read[list.path] = it }
        } catch (_: SyncProblem.Gone) {
            emptyMap()
        } finally {
            fileSystem.delete(file, mustExist = false)
        }
    }

    /** Every note there are copies of, whichever device made them, the last edited first. */
    suspend fun notes(): List<KeptNote> = oneAtATime.withLock {
        memory.take(storage.changes(memory.content.cursor))
        val entries = mutableMapOf<String, KeptEntry>()
        // Of two that know it as of the same edit, the one that was written later.
        for (list in listsThere().values.sortedBy { it.number }) for ((id, entry) in read(list)) {
            if (entries[id].let { it == null || it.modifiedAtMillis <= entry.modifiedAtMillis }) entries[id] = entry
        }
        memory.allCopies().map { (id, copies) ->
            val row = repository.note(id)?.takeIf { store.exists(id) }
            KeptNote(id, entries[id.value], copies, isHere = row != null && !row.isTrashed, isInTrash = row?.isTrashed == true)
        }.sortedByDescending { it.copies.first().modifiedAtMillis }
    }

    // --------------------------------------------------------- getting it back

    /**
     * Gets [copy] back. A note that is not here comes back as itself. When it is here, nothing happens to that one,
     * and the copy becomes a note of its own, called what [titleOfCopy] makes of its title.
     */
    suspend fun bringBack(kept: KeptNote, copy: BackupCopy, titleOfCopy: (String) -> String = { it }): BroughtBack = oneAtATime.withLock {
        val folder = scratch / "back"
        try {
            fileSystem.deleteRecursively(folder)
            fileSystem.createDirectories(folder)
            val file = folder / "copy"
            storage.read(copy.path, file)
            val wanted = damagedUnless { store.partsOf(file) }
            val parts = mutableMapOf<String, Path>()
            for (hash in wanted.values.toSet()) {
                val part = BackupPart(copy.note, hash, copy.isLocked)
                if (BackupPaths.part(part.path) == null) continue
                val there = folder / hash
                try { storage.read(part.path, there) } catch (_: SyncProblem.Gone) { continue }
                // The note without it is better than no note.
                if (hashOf(there) == hash) parts[hash] = there
            }
            // Whatever is in that folder, even if the library does not list it, is not to be replaced.
            val isCopy = fileSystem.exists(store.noteDirectory(copy.note))
            val id = if (isCopy) Ids.note(random) else copy.note
            damagedUnless {
                check(store.readPackageManifest(file).noteId == copy.note) { "it is of another note" }
                store.unpack(file, asNoteId = id, parts = parts)
            }
            try {
                if (store.locks.canOpen(id)) sessions.withNote(id) { note -> if (isCopy) note.document.setTitle(titleOfCopy(note.manifest().title)) }
                repository.registerNote(store.readManifest(id), folderFor(kept.entry?.folders.orEmpty()))
                if (!isCopy) {
                    if (repository.note(id)?.isTrashed == true) repository.restoreNote(id)
                    if (kept.entry?.favourite == true) repository.setFavourite(id, true)
                }
            } catch (failure: Exception) {
                if (failure is CancellationException) throw failure
                store.deleteNoteDirectory(id)
                repository.dropNote(id)
                throw DamagedCopyException(failure)
            }
            BroughtBack(id, wanted.values.count { it !in parts })
        } finally {
            fileSystem.deleteRecursively(folder)
        }
    }

    private inline fun <T> damagedUnless(block: () -> T): T = try { block() } catch (failure: RuntimeException) { throw DamagedCopyException(failure) }

    /** The folder a note was in, made again where it is not there any more. */
    private fun folderFor(folders: List<KeptFolder>): FolderId? = folders.fold(null as FolderId?) { parent, wanted ->
        if (!Ids.isSafeNoteId(wanted.id)) return@fold parent
        val same = repository.folder(FolderId(wanted.id))
        when {
            same != null && !same.isTrashed -> same.id
            else -> repository.folders(parent).firstOrNull { it.name == wanted.name }?.id
                ?: repository.createFolder(wanted.name, parent).id
        }
    }

    /** Removes every copy of a note. Only for one that is not here: of the others a new copy would be made at once. */
    suspend fun forget(kept: KeptNote) = oneAtATime.withLock {
        check(repository.note(kept.id)?.isTrashed != false) { "note ${kept.id.value} is here" }
        // The copies last: should this be cut short, there is still something to see and to remove.
        for (path in filesOf(kept.id).sortedBy { BackupPaths.copy(it) != null }) remove(path)
        memory.update { it.copy(copied = it.copied - kept.id.value, entries = it.entries - kept.id.value) }
    }

    private companion object {
        /** From this size on a picture, PDF or recording is sent once and not with each copy. */
        const val PART_FROM_BYTES = 1024L * 1024
        const val PUT_OFF_MILLIS = 15 * 60 * 1000L
        const val LIST_EVERY = 20
        const val DEEPEST = 32
        val LIST = MapSerializer(String.serializer(), KeptEntry.serializer())
    }
}
