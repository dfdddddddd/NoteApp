package com.example.noteapp.core.lock

import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteManifest
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.stats.SessionLog
import okio.FileHandle
import okio.FileSystem
import okio.ForwardingFileSystem
import okio.Path
import okio.Sink
import okio.Source
import okio.buffer
import okio.use

/**
 * The file system as it is, except that files of locked notes are sealed when written and opened
 * when read. For a note without a lock it costs one look in a map.
 *
 * A sealed file is known by its first bytes, so a note can be half sealed - while it is being
 * locked, or after the app was killed in the middle of that - and still be read.
 */
internal class SealingFileSystem(
    private val raw: FileSystem,
    notes: Path,
    private val locks: NoteLocks,
    private val crypto: Crypto,
) : ForwardingFileSystem(raw) {
    private val prefix = "$notes/"

    private fun noteOf(path: Path): NoteId? {
        val text = path.toString()
        if (!text.startsWith(prefix)) return null
        val id = text.substring(prefix.length).substringBefore('/')
        return if (Ids.isSafeNoteId(id)) NoteId(id) else null
    }

    /** Inside a note's folder, and not one of the files that say nothing of what is in it. */
    private fun holdsContent(path: Path, id: NoteId): Boolean {
        val name = path.toString().substring(prefix.length + id.value.length).removePrefix("/").removeSuffix(".tmp")
        return name.isNotEmpty() && name !in READABLE
    }

    /** The note a file belongs to and its lock, or null when the file is to be left as it is. */
    private class Place(val id: NoteId, val lock: LockFile)

    private fun placeOf(path: Path): Place? {
        val id = noteOf(path) ?: return null
        val lock = locks.recordOf(id) ?: return null
        return if (holdsContent(path, id)) Place(id, lock) else null
    }

    // ------------------------------------------------------------------ reading

    private fun opened(handle: FileHandle, place: Place): FileHandle {
        try {
            val header = SealedFile.headerOf(handle) ?: return handle
            val key = locks.keyOf(place.id, header.keyId) ?: throw NoteLockedException(place.id)
            return SealedHandle(handle, crypto, key, header)
        } catch (failure: Throwable) {
            handle.close()
            throw failure
        }
    }

    override fun source(file: Path): Source {
        val place = placeOf(file) ?: return raw.source(file)
        return opened(raw.openReadOnly(file), place).use { it.source() }
    }

    override fun openReadOnly(file: Path): FileHandle {
        val place = placeOf(file) ?: return raw.openReadOnly(file)
        return opened(raw.openReadOnly(file), place)
    }

    /** Of a sealed file only to cut it short or to flush it. */
    override fun openReadWrite(file: Path, mustCreate: Boolean, mustExist: Boolean): FileHandle {
        val place = placeOf(file) ?: return raw.openReadWrite(file, mustCreate, mustExist)
        return opened(raw.openReadWrite(file, mustCreate, mustExist), place)
    }

    // ------------------------------------------------------------------ writing

    /** The key what is written to [place] is sealed with, or null when it is not to be sealed. */
    private fun sealingKey(place: Place): Pair<NoteLockKey, ByteArray>? {
        if (!place.lock.inForce) return null
        val current = place.lock.current ?: throw NoteLockedException(place.id)
        val key = locks.keyOf(place.id, current.keyName)
        if (key != null) return current to key
        // Locked on another device while the note is open on this one, which cannot seal it yet. What
        // is being written is kept as it is, and sealed with everything else once it can be.
        if (place.lock.state == LockState.SEALING) return null
        throw NoteLockedException(place.id)
    }

    private fun kindOf(path: Path) =
        if (path.name == NoteStore.JOURNAL_FILE) SealedFile.Kind.GROWING else SealedFile.Kind.WHOLE

    override fun sink(file: Path, mustCreate: Boolean): Sink {
        val (current, key) = placeOf(file)?.let(::sealingKey) ?: return raw.sink(file, mustCreate)
        return SealingSink(raw.sink(file, mustCreate), crypto, key, SealedFile.newHeader(crypto, kindOf(file), current.keyId))
    }

    override fun appendingSink(file: Path, mustExist: Boolean): Sink {
        val place = placeOf(file) ?: return raw.appendingSink(file, mustExist)
        if (!raw.exists(file)) return if (mustExist) raw.appendingSink(file, true) else sink(file)
        // Started before the lock, or sealed with a key that is being replaced.
        settle(file)
        // By what the file is, not by what it should be: a lock that came from another device may have
        // left it sealed with the key before, and plain text at its end could never be read again.
        val header = raw.openReadOnly(file).use(SealedFile::headerOf) ?: return raw.appendingSink(file, mustExist)
        val handle = raw.openReadWrite(file)
        val (sealed, pieces) = (opened(handle, place) as SealedHandle).use { opened ->
            // What a crash left at the end goes first: nothing written after it could be read.
            if (handle.size() > opened.growing.goodBytes) handle.resize(opened.growing.goodBytes)
            header to opened.growing.pieces
        }
        return SealingSink(raw.appendingSink(file), crypto, checkNotNull(locks.keyOf(place.id, sealed.keyId)), sealed, pieces)
    }

    override fun atomicMove(source: Path, target: Path) {
        val id = noteOf(target)
        if (id != null && holdsContent(target, id) && raw.metadataOrNull(source)?.isRegularFile == true) {
            // Begun before the note was locked, or while it still was.
            placeOf(target)?.let { adapt(source, it, kindOf(target)) }
        }
        raw.atomicMove(source, target)
        noteOf(source)?.let(locks::invalidate)
        id?.let(locks::invalidate)
    }

    override fun delete(path: Path, mustExist: Boolean) {
        raw.delete(path, mustExist)
        if (path.name == LockFile.FILE_NAME) noteOf(path)?.let(locks::invalidate)
    }

    // --------------------------------------------------------- locking what is there

    /** Makes the file at [path] what the note's lock says it is to be. True when it had to be changed. */
    fun settle(path: Path): Boolean = placeOf(path)?.let { adapt(path, it, kindOf(path)) } ?: false

    private fun adapt(path: Path, place: Place, kind: SealedFile.Kind): Boolean {
        val header = raw.openReadOnly(path).use(SealedFile::headerOf)
        val wanted = sealingKey(place)
        if (header?.keyId == wanted?.first?.keyName) return false
        // Not to be sealed only because the key is not here: as it is, it can at least be read later.
        if (header != null && wanted == null && place.lock.inForce) return false
        val before = raw.metadata(path)
        val partial = path.parent!! / "${path.name}$PARTIAL"
        try {
            opened(raw.openReadOnly(path), place).use { it.source() }.use { from ->
                val into = raw.sink(partial)
                val out = if (wanted == null) into else {
                    SealingSink(into, crypto, wanted.second, SealedFile.newHeader(crypto, kind, wanted.first.keyId))
                }
                out.buffer().use { it.writeAll(from) }
            }
            // The file it replaces is the only one there is.
            raw.openReadWrite(partial, mustExist = true).use { it.flush() }
            val now = raw.metadataOrNull(path)
            // Deleted or written again meanwhile, and then it has been sealed on the way.
            if (now?.size != before.size || now?.lastModifiedAtMillis != before.lastModifiedAtMillis) return false
            raw.atomicMove(partial, path)
        } finally {
            raw.delete(partial, mustExist = false)
        }
        return true
    }

    companion object {
        const val PARTIAL = ".sealing"

        /** What is not sealed: see the plan in `docs/milestones/M9-lock-plan.md`. */
        val READABLE = setOf(NoteManifest.FILE_NAME, LockFile.FILE_NAME, NoteStore.SYNC_FILE, SessionLog.FILE_NAME)
    }
}
