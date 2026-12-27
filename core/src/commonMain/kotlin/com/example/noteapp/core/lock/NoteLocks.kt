package com.example.noteapp.core.lock

import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.format.NoteStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path
import okio.use

/** A locked note was asked for while the password has not been given. */
class NoteLockedException(val noteId: NoteId) : RuntimeException("note ${noteId.value} is locked")

/**
 * Which notes are locked, with what, and the keys while they are in memory.
 *
 * Everything that reads or writes a note's files goes through [fileSystem], which seals and opens
 * them on the way, so nothing else has to know that a note is locked.
 *
 * Keys come into memory with [unlock] and leave it with [forget]. A note that is open at that moment
 * can still be saved: it holds on to its own key until it is closed ([retain], [release]).
 */
class NoteLocks(
    private val raw: FileSystem,
    root: Path,
    private val crypto: Crypto,
    private val vaults: Vaults = Vaults(crypto),
    private val guard: NoteLock = NoOpNoteLock,
    /** Where a sealed file is put, opened, for what can only read real files. No other app can look there. */
    private val workRoot: Path = root / ".private" / "opened",
) {
    @Serializable
    private data class Book(val vaults: List<VaultInfo> = emptyList())

    private val notes: Path = root / NoteStore.NOTES_DIRECTORY
    private val bookPath: Path = root / BOOK_FILE

    private val sealing = SealingFileSystem(raw, notes, this, crypto)
    val fileSystem: FileSystem get() = sealing

    private val files = HashMap<NoteId, LockFile?>()
    private var known: Map<String, VaultInfo>? = null
    private val open = LinkedHashMap<String, OpenVault>()

    /** Notes that are open now: how many times, and their keys by [NoteLockKey.keyName]. */
    private class Held(var holders: Int = 0, val keys: MutableMap<String, ByteArray> = HashMap())

    private val held = HashMap<NoteId, Held>()

    private val _changes = MutableStateFlow(0)

    /** Goes up when a note is locked or not any more, and when the keys come or go. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    // ------------------------------------------------------------- the password

    /** Whether a password has been chosen, on this device or on one it syncs with. */
    val hasPassword: Boolean get() = guard.withNoteLock { book().isNotEmpty() }

    /** Whether the password has been given since the last [forget]. */
    val isUnlocked: Boolean get() = guard.withNoteLock { open.isNotEmpty() }

    fun knownVaults(): List<VaultInfo> = guard.withNoteLock { book().values.sortedBy { it.id } }

    /**
     * A recovery code that is not in force yet. Between being shown and being written down it must
     * be worth nothing, or the code before it would be lost with nobody having the new one.
     */
    class Prepared internal constructor(val words: List<String>, internal val entropy: ByteArray?, internal val vaults: List<OpenVault>)

    /** The first password, and the code that goes with it. Nothing has changed until [keep]. */
    fun preparePassword(password: String, language: RecoveryWords.Language, nowMillis: Long): Prepared {
        val made = vaults.create(password, language, nowMillis)
        return Prepared(made.words, null, listOf(made.vault))
    }

    /** A new recovery code for everything that is unlocked. Nothing has changed until [keep]. */
    fun prepareCode(language: RecoveryWords.Language): Prepared {
        // The keys are copied: the code is often taken to another app, and leaving forgets them.
        val unlocked = guard.withNoteLock { open.values.map { OpenVault(it.info, it.key.copyOf()) } }
        check(unlocked.isNotEmpty()) { "nothing is unlocked" }
        val entropy = vaults.newEntropy()
        return Prepared(RecoveryWords.of(entropy, language), entropy, unlocked)
    }

    /** The code has been written down. From now on it counts, and one before it is worth nothing. */
    fun keep(prepared: Prepared, nowMillis: Long) {
        if (prepared.entropy != null) {
            val book = guard.withNoteLock { book() }
            // The password may have been changed on another device since.
            return learn(prepared.vaults.map { vaults.withCode(OpenVault(book[it.info.id] ?: it.info, it.key), prepared.entropy, nowMillis) })
        }
        guard.withNoteLock {
            save(book() + prepared.vaults.associate { it.info.id to it.info })
            prepared.vaults.forEach { open[it.info.id] = it }
        }
        changed()
    }

    /** True when the password opened something, or for [note], when that one can be opened now. */
    fun unlock(password: String, note: NoteId? = null): Boolean = unlock(note) { vaults.open(it, password) }

    fun unlockWithCode(entropy: ByteArray, note: NoteId? = null): Boolean = unlock(note) { vaults.openWithCode(it, entropy) }

    private fun unlock(note: NoteId?, open: (VaultInfo) -> OpenVault?): Boolean {
        // Outside the guard: this is the slow part, on purpose, and saving must not wait for it.
        val opened = knownVaults().mapNotNull(open)
        guard.withNoteLock { opened.forEach { this.open[it.info.id] = it } }
        if (opened.isNotEmpty()) changed()
        return if (note == null) opened.isNotEmpty() else canOpen(note)
    }

    /** Copies of the keys of everything that is unlocked, to be put where only a fingerprint gets at them. */
    fun unlockedKeys(): Map<String, ByteArray> = guard.withNoteLock { open.mapValues { it.value.key.copyOf() } }

    /** Unlocks with keys that [unlockedKeys] once gave. They are the vaults' own, whatever the password is now. */
    fun unlockWithKeys(keys: Map<String, ByteArray>, note: NoteId? = null): Boolean =
        unlock(note) { info -> keys[info.id]?.let { OpenVault(info, it.copyOf()) } }

    /** Changes the password of everything that is unlocked. Notes themselves are not touched. */
    fun changePassword(password: String, nowMillis: Long) = change { vaults.withPassword(it, password, nowMillis) }

    private fun change(new: (OpenVault) -> VaultInfo) {
        val before = guard.withNoteLock { open.values.toList() }
        check(before.isNotEmpty()) { "nothing is unlocked" }
        learn(before.map(new))
    }

    /** Takes in what another device, or a file, says of vaults. The newest word on each one counts. */
    fun learn(infos: List<VaultInfo>) {
        val newer = guard.withNoteLock {
            val book = book()
            val newer = infos.filter { it.isValid && (book[it.id]?.let { known -> it > known } ?: true) }
                .groupBy { it.id }.mapValues { (_, same) -> same.max() }
            if (newer.isEmpty()) return
            save(book + newer)
            for ((id, info) in newer) open[id]?.let { open[id] = OpenVault(info, it.key) }
            newer
        }
        for ((id, file) in lockedNotes()) {
            val keys = file.keys.map { key -> newer[key.vault.id]?.let { key.copy(vault = it) } ?: key }
            if (keys != file.keys) write(id, file.copy(keys = keys))
        }
        changed()
    }

    /** Drops the keys. What is open can still be saved. */
    fun forget() {
        guard.withNoteLock {
            for ((id, holding) in held) recordOf(id)?.keys?.forEach { key -> derive(key)?.let { holding.keys[key.keyName] = it } }
            open.values.forEach { it.key.fill(0) }
            open.clear()
        }
        changed()
    }

    private fun book(): Map<String, VaultInfo> = known ?: run {
        val stored = if (!raw.exists(bookPath)) emptyList() else {
            runCatching { NoteJson.decodeFromString(Book.serializer(), raw.read(bookPath) { readUtf8() }).vaults }.getOrDefault(emptyList())
        }
        // The notes know too, should the book be lost or left behind when the library was moved.
        val inNotes = listed().mapNotNull(::recordOf).flatMap { it.keys }.map { it.vault }
        (stored + inNotes).filter { it.isValid }.groupBy { it.id }.mapValues { (_, same) -> same.max() }.also { known = it }
    }

    private fun save(book: Map<String, VaultInfo>) {
        writeWhole(bookPath, NoteJson.encodeToString(Book.serializer(), Book(book.values.sortedBy { it.id })))
        known = book
    }

    // ---------------------------------------------------------------- the notes

    /** What `lock.json` of [id] says, or null when there is none. */
    fun recordOf(id: NoteId): LockFile? = guard.withNoteLock {
        if (id in files) return files[id]
        val path = pathOf(id)
        val file = if (!raw.exists(path)) null else {
            runCatching { NoteJson.decodeFromString(LockFile.serializer(), raw.read(path) { readUtf8() }) }.getOrDefault(LockFile.UNREADABLE)
        }
        files[id] = file
        file
    }

    /** Whether [id] can only be opened with the password. */
    fun isLocked(id: NoteId): Boolean = recordOf(id)?.needsKey == true

    /**
     * Whether [id] can be opened now: it is not locked, or the password has been given. That something
     * still has it open from before, with its key, does not count: whoever comes now has to know it.
     */
    fun canOpen(id: NoteId): Boolean = guard.withNoteLock {
        val file = recordOf(id) ?: return true
        if (!file.needsKey) return true
        val needed = if (file.state == LockState.SEALED) file.keys.take(1) else file.keys
        needed.isNotEmpty() && needed.all { it.vault.id in open }
    }

    fun lockedNotes(): Map<NoteId, LockFile> = guard.withNoteLock {
        listed().mapNotNull { id -> recordOf(id)?.takeIf { it.needsKey }?.let { id to it } }.toMap()
    }

    private fun listed(): List<NoteId> =
        raw.listOrNull(notes).orEmpty().filter { Ids.isSafeNoteId(it.name) }.map { NoteId(it.name) }

    /** A key for a copy of [id], which is to be locked like it. Null when [id] is not locked. */
    internal fun keyLike(id: NoteId): NoteLockKey? = recordOf(id)?.takeIf { it.inForce }?.current?.copy(salt = newSalt())

    /** What [id] is locked with, in short: it changes whenever a copy of the note made before is out of date. */
    fun nameOfLock(id: NoteId): String =
        lockedAs(id).let { if (it.isEmpty()) it else "$it-${recordOf(id)?.current?.vault?.revision}" }

    /** A key for a note that is to be locked, from the password that has been given. Null when none has. */
    fun newKey(): NoteLockKey? = guard.withNoteLock {
        open.values.firstOrNull()?.let { NoteLockKey(it.info, newSalt()) }
    }

    private fun newSalt() = crypto.randomBytes(SALT_BYTES).toByteString().base64()

    /**
     * Says that [id] is locked with [key]. From now on what is written is sealed; what is there
     * already is sealed by `OpenNote.settleLock`.
     */
    fun lock(id: NoteId, key: NoteLockKey) {
        val before = recordOf(id)
        if (before?.inForce == true && before.current?.salt == key.salt) {
            if (before.current == key) return
            return write(id, before.copy(keys = listOf(key) + before.keys.drop(1)))
        }
        write(id, LockFile(LockState.SEALING, listOf(key) + before?.keys.orEmpty().filter { it.salt != key.salt }))
    }

    /** Says that [id] is not locked any more. Its files are opened by `OpenNote.settleLock`. */
    fun removeLock(id: NoteId) {
        val before = recordOf(id) ?: return
        if (before.inForce) write(id, before.copy(state = LockState.OPENING))
    }

    /** Makes one file of a note what its lock says. */
    internal fun settle(path: Path) = sealing.settle(path)

    /** Every file of [id] is now as its lock says, as long as that is still [asOf]. */
    internal fun settled(id: NoteId, asOf: LockFile) {
        guard.withNoteLock {
            if (recordOf(id) != asOf) return
            when (asOf.state) {
                // The keys before this one are still what some file in the cloud may be sealed with.
                LockState.SEALING -> write(id, LockFile(LockState.SEALED, asOf.keys.take(KEYS_KEPT)))
                LockState.OPENING -> write(id, LockFile(LockState.REMOVED, asOf.keys.take(KEYS_KEPT)))
                else -> Unit
            }
        }
    }

    /** For a note none of whose contents are here, so that there is nothing to be opened. */
    internal fun dropLock(id: NoteId) {
        raw.delete(pathOf(id), mustExist = false)
        invalidate(id)
        changed()
    }

    /** Everybody knows that the lock was taken off, so it need not be remembered any longer. */
    fun forgetRemoval(id: NoteId) = guard.withNoteLock {
        if (recordOf(id)?.state == LockState.REMOVED) {
            raw.delete(pathOf(id), mustExist = false)
            files[id] = null
        }
    }

    private fun write(id: NoteId, file: LockFile) {
        guard.withNoteLock {
            writeWhole(pathOf(id), NoteJson.encodeToString(LockFile.serializer(), file))
            files[id] = file
        }
        changed()
    }

    private fun writeWhole(path: Path, text: String) {
        path.parent?.let { raw.createDirectories(it) }
        val partial = path.parent!! / "${path.name}.tmp"
        raw.write(partial) { writeUtf8(text) }
        raw.openReadWrite(partial, mustExist = true).use { it.flush() }
        raw.atomicMove(partial, path)
    }

    private fun pathOf(id: NoteId) = notes / id.value / LockFile.FILE_NAME

    /** Something other than this class changed the note's folder: what was read of it no longer counts. */
    internal fun invalidate(id: NoteId) = guard.withNoteLock { files.remove(id) }

    private fun changed() = _changes.update { it + 1 }

    // ----------------------------------------------------------------- the keys

    /** The key of [id] that goes by [keyName], or null when it is not in memory. */
    internal fun keyOf(id: NoteId, keyName: String): ByteArray? = guard.withNoteLock {
        held[id]?.keys?.get(keyName)?.let { return it }
        val key = recordOf(id)?.keys?.firstOrNull { it.keyName == keyName } ?: return null
        derive(key)?.also { held[id]?.keys?.set(keyName, it) }
    }

    private fun derive(key: NoteLockKey): ByteArray? = derive(key.vault.id, key.salt)

    private fun derive(vaultId: String, salt: String): ByteArray? =
        open[vaultId]?.let { crypto.hmacSha256(it.key, NoteLockKey.bytesOf(salt)) }

    /** What [id] is to be sealed with now, or null when it is not locked. */
    fun sealOf(id: NoteId): NoteSeal? {
        val file = recordOf(id)?.takeIf { it.inForce } ?: return null
        val current = file.current ?: throw NoteLockedException(id)
        return sealFor(id, current.vault.id, current.salt)
    }

    /** What opens a file of [id] that says it was sealed with [salt]: not always what [sealOf] seals with. */
    fun sealFor(id: NoteId, vaultId: String, salt: String): NoteSeal = guard.withNoteLock {
        val key = held[id]?.keys?.get(NoteLockKey.nameOf(salt)) ?: derive(vaultId, salt) ?: throw NoteLockedException(id)
        NoteSeal(vaultId, salt, key, crypto)
    }

    /** [NoteLockKey.keyName] of what [id] is locked with, or empty when it is not locked. */
    fun lockedAs(id: NoteId): String = recordOf(id)?.takeIf { it.inForce }?.let { it.current?.keyName ?: "unreadable" }.orEmpty()

    /** [id] is being opened. */
    internal fun retain(id: NoteId) = guard.withNoteLock { held.getOrPut(id, ::Held).holders += 1 }

    internal fun release(id: NoteId) = guard.withNoteLock {
        val holding = held[id] ?: return@withNoteLock
        holding.holders -= 1
        if (holding.holders > 0) return@withNoteLock
        held.remove(id)
        runCatching { raw.deleteRecursively(workRoot / id.value) }
    }

    /** A real file with what is in the sealed file at [path] of [id]. It is gone when the note is closed. */
    internal fun openedCopy(id: NoteId, path: Path): Path {
        val copy = workRoot / id.value / path.name
        if (raw.exists(copy)) return copy
        raw.createDirectories(copy.parent!!)
        val partial = copy.parent!! / "${path.name}.part"
        fileSystem.source(path).use { from -> raw.write(partial) { writeAll(from) } }
        raw.atomicMove(partial, copy)
        return copy
    }

    /** For when the app starts: opened copies that a crash left behind. */
    fun clearOpenedCopies() {
        guard.withNoteLock { if (held.values.none { it.holders > 0 }) runCatching { raw.deleteRecursively(workRoot) } }
    }

    companion object {
        /** The vaults known here, beside the settings. Nothing in it is secret. */
        const val BOOK_FILE: String = "locks.json"
        private const val SALT_BYTES = 32
        private const val KEYS_KEPT = 4
    }
}

