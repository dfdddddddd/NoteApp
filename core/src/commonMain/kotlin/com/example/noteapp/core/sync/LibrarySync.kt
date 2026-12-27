package com.example.noteapp.core.sync

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.format.DocumentSnapshot
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.PurgeLog
import com.example.noteapp.core.lock.NoteSeal
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.LamportClock
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.stats.TimeTotals
import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okio.FileSystem
import okio.Path

/**
 * Keeps folders, favourites, the trash, colours and icons the same on every device.
 *
 * The database is compared with the [LibraryDocument] as it was after the last run: what differs was
 * changed here. That only holds if everything in the document was put into the database, so what has
 * been put there is kept track of ([Kept.shown]), and a database that is not the same one any more is
 * filled from the document instead of being believed.
 */
class LibrarySync(
    private val repository: LibraryRepository,
    private val look: LibraryLookStore,
    private val purges: PurgeLog,
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val storage: SyncStorage,
    private val memory: SyncMemory,
    private val fileSystem: FileSystem,
    /** This store's own file, in the app's private storage. */
    private val file: Path,
    private val scratch: Path,
    private val deflate: Deflate,
    private val clock: Clock,
    private val actor: () -> ActorId,
    private val random: Random = Random.Default,
    /** After a note was removed because another device removed it. */
    private val onRemoved: (NoteId) -> Unit = {},
) {
    @Serializable
    private data class Kept(
        val document: JsonObject? = null,
        val seen: VersionVector = VersionVector.NOTHING,
        val loose: Set<String> = emptySet(),
        /** Folders and notes that were in the database as the document has them. */
        val shown: Set<String> = emptySet(),
        /** The database those were in. */
        val token: String? = null,
    )

    private var kept: Kept? = null
    private var iconsCompared = false
    private lateinit var document: LibraryDocument

    private fun load(): Kept {
        kept?.let { return it }
        val read = runCatching {
            NoteJson.decodeFromString(Kept.serializer(), fileSystem.read(file) { readUtf8() })
                .also { it.document?.let { json -> documentFrom(json) } }
        }.getOrElse { Kept() }
        document = documentFrom(read.document)
        return read.also { kept = it }
    }

    private fun documentFrom(json: JsonObject?): LibraryDocument {
        val state = json?.let { DocumentSnapshot.restore(DocumentSnapshot.fromJson(it)) } ?: DocumentState()
        return LibraryDocument(state, LamportClock(actor(), maxOf(state.highestOpId?.lamport ?: 0L, memory.content.clocks[""] ?: 0L)))
    }

    private fun save(changed: Kept) {
        val whole = changed.copy(document = DocumentSnapshot.of(LIBRARY_ID, document.state).toJson())
        kept = whole
        file.parent?.let { fileSystem.createDirectories(it) }
        val temporary = file.parent!! / "${file.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(Kept.serializer(), whole)) }
        fileSystem.atomicMove(temporary, file)
    }

    /** Whether [id] was removed for good somewhere, and so is not to be fetched. */
    fun isGone(id: NoteId): Boolean {
        load()
        return document.isGone(id)
    }

    suspend fun run(allowance: NetworkAllowance) {
        try {
            val log = SegmentLog(null, actor(), storage, memory, fileSystem, scratch, deflate, random)
            val before = load()
            // Fetched first and taken in at once, so that nothing done meanwhile falls between.
            val arrived = mutableListOf<Pair<SegmentName, Pair<SegmentInfo, List<Operation>>>>()
            for (name in log.wanted(before.seen, before.loose)) {
                log.read(name) { arrived += name to (SegmentInfo(it.header.before, it.header.after) to it.operations) }
            }
            val openNow = sessions.openNoteIds()
            val purged = purges.read()
            val shown = repository.atOnce {
                takeLocalChanges(before, purged)
                arrived.forEach { (_, segment) -> document.merge(segment.second) }
                keepWhatWasEdited(openNow)
                show(openNow)
            }
            val infos = arrived.map { it.second.first } + before.loose.mapNotNull { memory.content.segments[it] }
            val seen = log.reachable(before.seen, infos)
            val loose = (before.loose + arrived.map { it.first.path }).filterTo(mutableSetOf()) { path ->
                memory.content.segments[path]?.let { !seen.covers(it.after) } == true
            }
            save(before.copy(seen = seen, loose = loose, shown = shown, token = repository.token))
            // Only now is it certain that the others will hear of it.
            document.notes.forEach { if (document.lockOf(it) == null && !hasSealedFiles(it)) store.locks.forgetRemoval(it) }
            purges.done(purged)
            removeGoneNotes(openNow)
            send(log)
            exchangeIcons()
            clearStorageOfGoneNotes()
        } catch (failure: Throwable) {
            // What is in memory may be ahead of what was written; the file is what to go on from.
            kept = null
            throw failure
        }
    }

    /** Files that only the lock's key can open, until somebody who has them sends them anew. */
    private fun hasSealedFiles(id: NoteId) = memory.filesOf(id).any { it.endsWith(NoteSeal.LOCKED) }

    private fun takeLocalChanges(before: Kept, purged: PurgeLog.Purged) {
        val sameDatabase = repository.token != null && repository.token == before.token
        if (!sameDatabase) repository.token = Base62.random(TOKEN_LENGTH, random)
        val shown = if (sameDatabase) before.shown else emptySet()

        // A folder's icon is in a file of its own, which can be lost by itself.
        if (!iconsCompared && !look.wasRead) {
            document.folders.forEach { id -> document.iconOf(id)?.let { look.setFolderIcon(id, it) } }
        }
        iconsCompared = true

        purged.folders.forEach { if (repository.folder(it) == null) document.purge(it) }
        for (id in purged.notes) if (!store.exists(id)) {
            document.purge(id)
            memory.forget(id)
        }
        for (row in repository.everyFolder()) {
            if (row.id.value in shown || !document.knows(row.id)) document.takeFolder(row, look.look.value.iconOf(row.id))
        }
        for (row in repository.everyNote()) {
            if (row.id.value in shown || !document.knows(row.id)) document.takeNote(row)
        }
        store.locks.knownVaults().forEach(document::takeVault)
        for (id in document.notes) {
            val lock = store.locks.recordOf(id) ?: continue
            document.takeLock(id, lock)
            if (lock.inForce && store.hasContents(id)) runCatching { store.readManifest(id) }.getOrNull()?.let(document::takeCard)
        }
    }

    /** Brings back a note removed elsewhere that has something in it nobody else has seen. */
    private fun keepWhatWasEdited(openNow: Set<NoteId>) {
        for (id in document.notes) {
            if (document.isGone(id) && id !in openNow && store.exists(id) && store.hasContents(id) && hasUnsentEdits(id)) document.revive(id)
        }
    }

    private fun hasUnsentEdits(id: NoteId): Boolean {
        val edited = runCatching { store.readManifest(id).modifiedAtMillis }.getOrNull()
        return edited == null || edited != memory.content.sentAsOf[id.value] ||
            fileSystem.exists(store.noteDirectory(id) / NoteStore.JOURNAL_FILE)
    }

    /** Locks and unlocks what was locked or unlocked elsewhere, which can be done without the password. */
    private fun showLocks() {
        val locks = store.locks
        locks.learn(document.vaults)
        for (id in document.notes) {
            if (document.isGone(id)) continue
            val lock = document.lockOf(id)
            val here = locks.recordOf(id)
            if (lock == null) {
                if (here?.inForce == true) if (store.hasContents(id)) locks.removeLock(id) else locks.dropLock(id)
            } else if (!store.exists(id)) {
                val card = document.card(id) ?: continue
                store.createPlaceholder(card, lock)
                repository.registerNote(card)
            } else {
                if (here?.inForce != true || here.current?.salt != lock.salt) {
                    locks.lock(id, lock)
                    store.removeDerived(id)
                }
                val card = document.card(id) ?: continue
                if (!store.hasContents(id) && store.readManifest(id).modifiedAtMillis < card.modifiedAtMillis) {
                    store.writePlaceholder(card)
                    repository.registerNote(card)
                }
            }
        }
    }

    /** Makes the database say what the document says. Answers what is in it as a result. */
    private fun show(openNow: Set<NoteId>): Set<String> {
        val shown = mutableSetOf<String>()
        showLocks()
        for (id in document.folders) {
            val now = repository.folder(id)
            if (document.isGone(id)) {
                if (now != null) repository.dropFolder(id)
                continue
            }
            val wanted = document.folder(id, now)
            if (wanted != now) repository.upsertFolder(wanted)
            if (look.look.value.iconOf(id) != document.iconOf(id)) look.setFolderIcon(id, document.iconOf(id))
            shown += id.value
        }
        for (id in document.notes) {
            // A gone note keeps its row until its files are gone: see removeGoneNotes.
            val now = repository.note(id)?.takeUnless { document.isGone(id) } ?: continue
            val wanted = document.note(id, now)
            if (wanted != now) repository.upsertNote(wanted)
            shown += id.value
        }
        return shown
    }

    private fun removeGoneNotes(openNow: Set<NoteId>) {
        for (id in document.notes) {
            if (!document.isGone(id) || id in openNow) continue
            if (repository.note(id) == null && !store.exists(id)) continue
            // Files before the row, or the next start would find them and list the note again.
            store.deleteNoteDirectory(id)
            repository.dropNote(id)
            memory.forget(id)
            onRemoved(id)
        }
    }

    private suspend fun send(log: SegmentLog) {
        val held = log.held()
        val after = log.claim(kept!!.seen, kept!!.loose, document.state.versions())
        val operations = document.state.operationsBetween(held, after)
        if (operations.isNotEmpty()) {
            log.write(SegmentInfo(held, after), clock.nowMillis(), operations, emptyList(), emptyList()) { null }
            save(kept!!.copy(seen = after))
        }
        log.clearFolded()
        while (true) {
            val segments = log.foldable() ?: break
            val info = log.folded(segments)
            if (!kept!!.seen.covers(info.after)) break
            log.write(info, clock.nowMillis(), document.state.operationsBetween(info.before, info.after), emptyList(), emptyList(), folds = segments) { null }
        }
    }

    /** The pictures of the person's own icons, those that are on a folder. */
    private suspend fun exchangeIcons() {
        val used = document.folders.filterNot(document::isGone)
            .mapNotNull { LibraryLookStore.ownIconId(document.iconOf(it)) }.distinct()
        for (id in used) {
            val there = IconPath(id).path
            if (IconPath.parse(there) == null) continue
            val here = look.iconFile(id)
            if (here != null && there !in memory.content.files) {
                storage.write(there, here)
                memory.added(there, fileSystem.metadata(here).size ?: 0L)
            } else if (here == null && there in memory.content.files) {
                val picture = scratch / "in.icon"
                try {
                    fileSystem.createDirectories(scratch)
                    storage.read(there, picture)
                    look.storeIcon(id, picture)
                } catch (_: SyncProblem.Gone) {
                    memory.removed(listOf(there))
                } finally {
                    fileSystem.delete(picture, mustExist = false)
                }
            }
        }
    }

    private suspend fun clearStorageOfGoneNotes() {
        for (path in memory.content.files.keys.toList()) {
            val note = noteOfPath(path) ?: continue
            // Still here means its removal is waiting for something; it may yet be brought back.
            if (!document.isGone(note) || store.exists(note)) continue
            storage.delete(path)
            memory.removed(listOf(path))
        }
    }

    /** Lists a note whose changes have come in, where the library says it belongs. */
    fun arrived(id: NoteId) {
        val before = load()
        val manifest = runCatching { store.readManifest(id) }.getOrNull() ?: return
        val times = TimeTotals.of(store.readSessions(id))
        repository.atOnce {
            val row = repository.registerNote(manifest)
            if (id.value !in before.shown && document.knows(id)) repository.upsertNote(document.note(id, row))
            repository.updateTimeTotals(id, times.openMillis, times.activeMillis, times.sessions)
        }
        if (id.value !in before.shown && document.knows(id)) save(before.copy(shown = before.shown + id.value))
    }

    private companion object {
        val LIBRARY_ID = NoteId("library")
        const val TOKEN_LENGTH = 16
    }
}
