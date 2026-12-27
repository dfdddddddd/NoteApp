package com.example.noteapp.core.sync

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.lock.NoteSeal
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.stats.TimeSession
import kotlin.random.Random
import okio.FileSystem
import okio.Path
import okio.use

/**
 * The segments of one thing - a note, or the library - as they are in the storage.
 *
 * What is in the storage is always worked out from the segments that are there. Remembering "this
 * was sent" would be simpler and would go on being believed after someone emptied the folder.
 */
class SegmentLog(
    private val note: NoteId?,
    private val actor: ActorId,
    private val storage: SyncStorage,
    private val memory: SyncMemory,
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val deflate: Deflate,
    private val random: Random = Random.Default,
    /** What is written is sealed with, or null when the note is not locked. */
    private val seal: NoteSeal? = null,
    private val sealFor: (SegmentLock) -> NoteSeal = { throw MalformedSegmentException("sealed, where nothing is") },
) {
    private val lock = seal?.name.orEmpty()

    private val key = note?.value ?: ""

    val names: List<SegmentName>
        get() = memory.content.files.keys.mapNotNull(SegmentName::parse).filter { it.note == note }

    private fun infoOf(name: SegmentName): SegmentInfo? = memory.content.segments[name.path]

    /**
     * Everything the storage can give a device that has nothing.
     *
     * A segment counts only when what it builds on is there as well, so that a hole left by a
     * deleted file is found and filled by whoever still has what was in it.
     *
     * Nor does one count that is not sealed as the note is now. So when a note is locked, or its lock
     * taken off, everything is there still to be sent, and [clearOutdated] can go.
     */
    fun held(): VersionVector = reachable(VersionVector.NOTHING, names.mapNotNull(::infoOf).filter { it.lock == lock })

    private val outdated: List<SegmentName> get() = names.filter { name -> infoOf(name)?.let { it.lock != lock } == true }

    /** Whether something is there from before the note was locked, or from before it was not any more. */
    val hasOutdated: Boolean get() = outdated.isNotEmpty()

    /** Removes what is there from before the note was locked, once all it holds is there sealed. Or the reverse. */
    suspend fun clearOutdated() {
        val held = held()
        for (name in outdated) {
            if (!held.covers(infoOf(name)!!.after)) continue
            storage.delete(name.path)
            memory.removed(listOf(name.path))
        }
    }

    /** [have], and what can be added to it from [infos] without leaving a gap. */
    fun reachable(have: VersionVector, infos: List<SegmentInfo>): VersionVector {
        var reached = have
        do {
            val before = reached
            for (info in infos) if (reached.covers(info.before)) reached += info.after
        } while (reached != before)
        return reached
    }

    fun infos(): List<SegmentInfo> = names.mapNotNull(::infoOf)

    /** The segments that hold something a copy that has seen [have] lacks, or that were never read. */
    fun wanted(have: VersionVector, loose: Set<String>): List<SegmentName> = names.filter { name ->
        val info = infoOf(name)
        name.path !in memory.content.damaged && (info == null || (!have.covers(info.after) && name.path !in loose))
    }.sortedWith(compareBy({ it.actor }, { it.first }))

    /**
     * Fetches [name] and hands it to [use]. False when it has gone from the storage since: whoever
     * folded it away has put what it held into another.
     */
    suspend fun read(name: SegmentName, use: suspend (SegmentFile.Reader) -> Unit): Boolean {
        val file = scratch / "in.seg"
        try {
            fileSystem.createDirectories(scratch)
            try {
                storage.read(name.path, file)
            } catch (_: SyncProblem.Gone) {
                memory.removed(listOf(name.path))
                return false
            }
            SegmentFile.open(fileSystem, file, deflate, sealFor).use { reader ->
                use(reader)
                val info = reader.info
                memory.update {
                    it.copy(
                        segments = it.segments + (name.path to info),
                        clocks = it.clocks + (key to maxOf(it.clocks[key] ?: 0L, info.after.highest)),
                    )
                }
            }
            return true
        } catch (damaged: MalformedSegmentException) {
            // Cut off on the way is worth trying again; damaged where it is kept is not.
            if (fileSystem.metadataOrNull(file)?.size == memory.content.files[name.path]) {
                memory.update { it.copy(damaged = it.damaged + name.path) }
            }
            throw damaged
        } finally {
            fileSystem.delete(file, mustExist = false)
        }
    }

    /** Sends one segment under the next free number, or in place of [folds]. */
    suspend fun write(
        info: SegmentInfo,
        modifiedAtMillis: Long,
        operations: List<Operation>,
        sessions: List<TimeSession>,
        strokeIds: Collection<String>,
        folds: List<SegmentName> = emptyList(),
        stroke: (String) -> ByteArray?,
    ) {
        val name = if (folds.isEmpty()) SegmentName(note, actor, nextNumber()) else SegmentName(note, actor, folds.first().first, folds.last().last)
        // A number is spent whether or not the upload is heard to have worked: it may have, and a
        // name must never stand for two different files.
        memory.update {
            it.copy(
                lastSegment = it.lastSegment + (key to maxOf(it.lastSegment[key] ?: 0, name.last)),
                clocks = it.clocks + (key to maxOf(it.clocks[key] ?: 0L, info.after.highest)),
            )
        }
        val file = scratch / "out.seg"
        try {
            SegmentFile.write(
                fileSystem, file, deflate,
                SegmentHeader(before = info.before, after = info.after, modifiedAtMillis = modifiedAtMillis),
                operations, sessions, strokeIds, stroke, seal,
            )
            storage.write(name.path, file)
            memory.added(name.path, fileSystem.metadata(file).size ?: 0L, info.copy(lock = lock))
        } finally {
            fileSystem.delete(file, mustExist = false)
        }
        for (old in folds) {
            storage.delete(old.path)
            memory.removed(listOf(old.path))
        }
    }

    private fun nextNumber(): Int {
        val there = names.filter { it.actor == actor }.maxOfOrNull { it.last } ?: 0
        val used = memory.content.lastSegment[key]
        // With no memory of the numbers used, one may be of a segment that has since been deleted,
        // and which others still know under that name. So go on from somewhere new.
        return if (used == null) there + 1 + random.nextInt(FRESH_START) else maxOf(there, used) + 1
    }

    /**
     * The newest [FOLD] of this device's segments, when they are all of about one size.
     *
     * Folding only like with like is what keeps it cheap: whatever is in the storage is sent again
     * once for each twelvefold growth of the note's history, not at every fold.
     */
    fun foldable(): List<SegmentName>? {
        val mine = names.filter { it.actor == actor && infoOf(it)?.lock == lock }.sortedBy { it.first }.takeLast(FOLD)
        if (mine.size < FOLD) return null
        return mine.takeIf { segments -> segments.map { size(it.span) }.distinct().size == 1 }
    }

    /** This device's segments that a fold already holds, left when it was cut short before clearing up. */
    suspend fun clearFolded() {
        val mine = names.filter { it.actor == actor }
        for (name in mine) {
            if (mine.none { it != name && infoOf(it) != null && it.first <= name.first && it.last >= name.last }) continue
            storage.delete(name.path)
            memory.removed(listOf(name.path))
        }
    }

    /**
     * What a copy may say it has: [seen], and [versions] of its document.
     *
     * The document only knows the last change it has of each device, so while something in it came
     * from a segment whose predecessors are missing, only this device's own can be vouched for.
     */
    fun claim(seen: VersionVector, loose: Set<String>, versions: VersionVector): VersionVector =
        seen + if (loose.isEmpty()) versions else VersionVector(mapOf(actor to versions[actor]).filterValues { it > 0 })

    /** What folding [segments] into one makes of them. */
    fun folded(segments: List<SegmentName>): SegmentInfo {
        val infos = segments.map { infoOf(it)!! }
        return SegmentInfo(infos.first().before, infos.fold(VersionVector.NOTHING) { all, info -> all + info.after })
    }

    private fun size(span: Int): Int = generateSequence(span) { it / FOLD }.takeWhile { it >= FOLD }.count()

    companion object {
        const val FOLD = 12
        private const val FRESH_START = 1_000_000
    }
}
