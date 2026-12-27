package com.example.noteapp.core.sync

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.doc.keepOverwrittenTexts
import com.example.noteapp.core.doc.referencedAssetNames
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.doc.textsOverwrittenBy
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.lock.NoteSeal
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.stats.SessionLog
import kotlin.random.Random
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path
import okio.use

/**
 * What of a note's synced changes is in this copy of it.
 *
 * Kept inside the note's own directory, so that a copy put back from somewhere older brings back
 * the older answer with it and the rest is fetched again.
 */
@Serializable
data class NoteHave(
    /** Every change up to here is in the note. */
    val seen: VersionVector = VersionVector.NOTHING,
    /** Segments taken in whose predecessors have not been found. Their changes are in the note too. */
    val loose: Set<String> = emptySet(),
    /** How many of this device's time sessions have been sent. */
    val sessionsSent: Int = 0,
)

/** What happened to one note in a run. */
data class NoteOutcome(
    val fetched: Boolean = false,
    val sent: Boolean = false,
    /** Files left for a better connection, or not in the storage yet. */
    val waiting: Int = 0,
    /** When the note was last edited, as of the changes that are now in the storage. */
    val asOfMillis: Long = 0L,
    /** The password has not been given, so nothing was done but to leave it for later. */
    val locked: Boolean = false,
    /** `NoteLocks.lockedAs`, as it was when this was done. */
    val lockedAs: String = "",
)

/**
 * Brings one note and its copy in the storage into step.
 *
 * Safe to stop at any point. Changes go into the note before it is recorded that they are there,
 * and into the storage before it is remembered that they were sent, so being cut short means doing
 * something twice, which merging makes harmless.
 */
class NoteSync(
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val storage: SyncStorage,
    private val memory: SyncMemory,
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val deflate: Deflate,
    private val actor: () -> ActorId,
    private val random: Random = Random.Default,
    /** Returns once it is a good moment to hold the note for a while: the pen is not down. */
    private val quiet: suspend () -> Unit = {},
) {
    suspend fun run(id: NoteId, allowance: NetworkAllowance): NoteOutcome {
        return try {
            if (!store.locks.canOpen(id)) NoteOutcome(locked = true) else runOpen(id, allowance)
        } catch (_: NoteLockedException) {
            // The app was left meanwhile, or this note goes by another password.
            NoteOutcome(locked = true)
        }
    }

    private suspend fun runOpen(id: NoteId, allowance: NetworkAllowance): NoteOutcome {
        if (store.hasContents(id)) sessions.settleLock(id)
        val seal = store.locks.sealOf(id)
        val log = SegmentLog(id, actor(), storage, memory, fileSystem, scratch, deflate, random, seal) { store.locks.sealFor(id, it.vault, it.salt) }
        val fetched = fetch(id, log)
        if (!store.exists(id) || !store.hasContents(id)) return NoteOutcome(fetched)
        if (fetched) sessions.settleLock(id)
        val waitingToSend = sendAssets(id, allowance, seal)
        val (sent, asOf) = send(id, log, seal)
        log.clearOutdated()
        fold(id, log, seal)
        val waitingToFetch = fetchAssets(id, allowance, seal)
        val waitingToReplace = replaceAssets(id, allowance, seal)
        return NoteOutcome(fetched, sent, maxOf(waitingToSend, waitingToReplace) + waitingToFetch, asOf, lockedAs = seal?.name.orEmpty())
    }

    /** Locked, or not any more, since this run began: what it would send now is not what should be sent. */
    private fun checkStillLockedAs(id: NoteId, seal: NoteSeal?) {
        if (store.locks.lockedAs(id) != seal?.name.orEmpty()) throw NoteLockedException(id)
    }

    private suspend fun fetch(id: NoteId, log: SegmentLog): Boolean {
        val wanted = log.wanted(have(id).seen, have(id).loose)
        var left = wanted
        while (left.isNotEmpty()) {
            val putOff = left.filterNot { fetch(id, it, log) }
            if (putOff.size == left.size) break
            left = putOff
        }
        if (left.size == wanted.size) return false
        // Something loose may have found its place among what came later.
        settle(id, log)
        return store.exists(id)
    }

    /**
     * False when [name] has to wait: the note has never been here, and this only adds to something.
     * Listing a note without its pages would be worse than not listing it yet.
     */
    private suspend fun fetch(id: NoteId, name: SegmentName, log: SegmentLog): Boolean {
        fun waits(before: VersionVector) = !before.isEmpty && !(store.exists(id) && store.hasContents(id))
        if (memory.content.segments[name.path]?.let { waits(it.before) } == true) return false
        var taken = true
        log.read(name) { segment ->
            if (waits(segment.header.before)) {
                taken = false
            } else {
                quiet()
                sessions.withArrival(id) { note -> take(note, name, segment) }
            }
        }
        return taken
    }

    private fun take(note: NoteStore.OpenNote, name: SegmentName, segment: SegmentFile.Reader) {
        // One unit: a stroke nothing names yet is what the note's own tidying up removes.
        note.withDocumentLock {
            for (stroke in segment.strokeIds) if (!note.strokeDataExists(stroke)) note.storeStrokeData(stroke, segment.stroke(stroke))
            val overwritten = note.state.textsOverwrittenBy(segment.operations, have(note.noteId).seen, segment.header.after)
            note.merge(segment.operations, segment.header.modifiedAtMillis)
            note.document.keepOverwrittenTexts(overwritten)
            // On the storage itself before it is written down that it is there.
            note.snapshot()
        }
        val known = store.readSessions(note.noteId).mapTo(mutableSetOf()) { it.key }
        segment.sessions.filter { it.key !in known }.forEach { store.appendSession(note.noteId, it) }
        val have = have(note.noteId)
        val info = segment.info
        keep(note.noteId, if (have.seen.covers(info.before)) have.copy(seen = have.seen + info.after) else have.copy(loose = have.loose + name.path))
    }

    private fun settle(id: NoteId, log: SegmentLog) {
        if (!store.exists(id)) return
        val have = have(id)
        val there = log.names.mapTo(mutableSetOf()) { it.path }
        val infos = have.loose.mapNotNull { memory.content.segments[it] }
        val seen = log.reachable(have.seen, infos)
        val loose = have.loose.filterTo(mutableSetOf()) { path ->
            path in there && memory.content.segments[path]?.let { !seen.covers(it.after) } == true
        }
        keep(id, have.copy(seen = seen, loose = loose))
    }

    private suspend fun send(id: NoteId, log: SegmentLog, seal: NoteSeal?): Pair<Boolean, Long> {
        val held = log.held()
        val have = have(id)
        quiet()
        val part = part(id) { state ->
            val claim = log.claim(have.seen, have.loose, state.versions())
            claim to state.operationsBetween(held, claim)
        } ?: return false to 0L
        val all = store.readSessions(id)
        val mine = all.filter { it.actor == actor().value }
        // Whatever is there from before the lock is about to be removed, and other devices' with it.
        val unsent = if (log.hasOutdated) all else mine.drop(have.sessionsSent)
        // Having only looked at a note is not worth a file each time.
        if (part.operations.isEmpty() && unsent.size < SESSIONS_WORTH_SENDING) return false to part.modifiedAtMillis
        val info = SegmentInfo(held, part.claim)
        checkStillLockedAs(id, seal)
        log.write(info, part.modifiedAtMillis, part.operations, unsent, part.strokeIds) { bytesOf(id, it) }
        keep(id, have(id).copy(seen = part.claim, sessionsSent = mine.size))
        return true to part.modifiedAtMillis
    }

    private suspend fun fold(id: NoteId, log: SegmentLog, seal: NoteSeal?) {
        log.clearFolded()
        while (true) {
            val segments = log.foldable() ?: return
            val info = log.folded(segments)
            // It is made from what is in the note, so all of it has to be.
            if (!have(id).seen.covers(info.after)) return
            quiet()
            val part = part(id) { info.after to it.operationsBetween(info.before, info.after) } ?: return
            val mine = store.readSessions(id).filter { it.actor == actor().value }.take(have(id).sessionsSent)
            checkStillLockedAs(id, seal)
            log.write(info, part.modifiedAtMillis, part.operations, mine, part.strokeIds, folds = segments) { bytesOf(id, it) }
        }
    }

    private class Part(
        val operations: List<Operation>,
        /** What a copy that has these and what came before them has seen. */
        val claim: VersionVector,
        val modifiedAtMillis: Long,
        val strokeIds: Set<String>,
    )

    private suspend fun part(id: NoteId, choose: (DocumentState) -> Pair<VersionVector, List<Operation>>): Part? {
        if (!store.exists(id)) return null
        return sessions.withNote(id) { note ->
            note.withDocumentLock {
                val (claim, operations) = choose(note.state)
                // Nobody else may see a change this device could still lose to a power cut.
                if (operations.isNotEmpty() && note.transactionsSinceSnapshot > 0) note.snapshot()
                val strokes = DocumentState().apply { applyAll(operations) }.referencedStrokeDataIds()
                Part(operations, claim, note.manifest().modifiedAtMillis, strokes)
            }
        }
    }

    /** A stroke's file is written once and never changed, so it can be read with the note closed. */
    private fun bytesOf(id: NoteId, stroke: String): ByteArray? = store.strokeBytes(id, stroke)

    private suspend fun assets(id: NoteId): Set<String> =
        sessions.withNote(id) { note -> note.withDocumentLock { note.state.referencedAssetNames() } }

    private fun placeOf(id: NoteId, asset: String, seal: NoteSeal?): String = AssetPath(id, seal?.nameOf(asset) ?: asset).path

    private suspend fun sendAssets(id: NoteId, allowance: NetworkAllowance, seal: NoteSeal?): Int {
        var waiting = 0
        for (name in assets(id)) {
            val there = placeOf(id, name, seal)
            val here = store.noteDirectory(id) / NoteStore.ASSETS_DIRECTORY / name
            if (there in memory.content.files || AssetPath.parse(there) == null || !fileSystem.exists(here)) continue
            val size = fileSystem.metadata(here).size ?: continue
            if (!allowance.permits(size)) { waiting += 1; continue }
            checkStillLockedAs(id, seal)
            // The file as it is stored: that of a locked note is sealed already.
            storage.write(there, here)
            memory.added(there, size)
        }
        return waiting
    }

    private suspend fun fetchAssets(id: NoteId, allowance: NetworkAllowance, seal: NoteSeal?): Int {
        var waiting = 0
        for (name in assets(id)) {
            if (AssetPath.parse(AssetPath(id, name).path) == null || fileSystem.exists(store.noteDirectory(id) / NoteStore.ASSETS_DIRECTORY / name)) continue
            // Under the name it has now, or the one it had before the note was locked or unlocked.
            val (there, sealed) = (listOf(seal, null) + earlierSeals(id)).map { placeOf(id, name, it) to it }.let { places ->
                places.firstOrNull { (path, _) -> path in memory.content.files } ?: places.first()
            }
            val size = memory.content.files[there]
            // Not sent yet by the device that has it: that device may be waiting for Wi-Fi itself.
            if (size == null || !allowance.permits(size)) { waiting += 1; continue }
            val file = scratch / "in.asset"
            try {
                fileSystem.createDirectories(scratch)
                storage.read(there, file)
                sessions.withNote(id) { note ->
                    note.storeAsset(name) {
                        if (sealed == null) fileSystem.source(file) else sealed.open(fileSystem.openReadOnly(file)).use { it.source() }
                    }
                }
            } catch (_: SyncProblem.Gone) {
                memory.removed(listOf(there))
                waiting += 1
            } finally {
                fileSystem.delete(file, mustExist = false)
            }
        }
        return waiting
    }

    /** What the note's files there may be sealed with, going by the segments that are there. */
    private fun earlierSeals(id: NoteId): List<NoteSeal> =
        store.locks.recordOf(id)?.keys.orEmpty().mapNotNull { key ->
            try { store.locks.sealFor(id, key.vault.id, key.salt) } catch (_: NoteLockedException) { null }
        }

    /**
     * Removes the files that are there from before the note was locked, or from before it was not any
     * more, once the ones that take their place are there. Answers how many of those are missing.
     */
    private suspend fun replaceAssets(id: NoteId, allowance: NetworkAllowance, seal: NoteSeal?): Int {
        val used = assets(id)
        val current = used.mapTo(mutableSetOf()) { placeOf(id, it, seal) }
        fun outdated() = memory.filesOf(id).mapNotNull(AssetPath::parse)
            .filter { if (seal == null) it.name.endsWith(NoteSeal.LOCKED) else it.path !in current }
        if (outdated().isEmpty()) return 0
        val waiting = sendAssets(id, allowance, seal)
        val replaced = memory.content.files.keys
        val allReplaced = current.all { it in replaced }
        for (old in outdated()) {
            val itself = old.name in used && placeOf(id, old.name, seal) in replaced
            if (!allReplaced && !itself) continue
            checkStillLockedAs(id, seal)
            storage.delete(old.path)
            memory.removed(listOf(old.path))
        }
        return waiting
    }

    private fun haveFile(id: NoteId) = store.noteDirectory(id) / NoteStore.SYNC_FILE

    private fun have(id: NoteId): NoteHave = runCatching {
        NoteJson.decodeFromString(NoteHave.serializer(), fileSystem.read(haveFile(id)) { readUtf8() })
    }.getOrElse { NoteHave() }

    private fun keep(id: NoteId, have: NoteHave) {
        if (have == have(id)) return
        val path = haveFile(id)
        val temporary = path.parent!! / "${path.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(NoteHave.serializer(), have)) }
        fileSystem.atomicMove(temporary, path)
    }

    private companion object {
        const val SESSIONS_WORTH_SENDING = 10
    }
}
