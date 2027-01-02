package com.example.noteapp.core.format

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.Deflate
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoOpNoteLock
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.StoredOnlyDeflate
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.format.zip.MalformedZipException
import com.example.noteapp.core.lock.LockFile
import com.example.noteapp.core.lock.LockState
import com.example.noteapp.core.lock.NoCrypto
import com.example.noteapp.core.lock.NoteLockKey
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.SealingFileSystem
import com.example.noteapp.core.lock.VaultInfo
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.core.doc.canvasMode
import com.example.noteapp.core.doc.createdAtMillis
import com.example.noteapp.core.doc.initialiseNewNote
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.doc.pageCount
import com.example.noteapp.core.doc.referencedAssetNames
import com.example.noteapp.core.doc.referencedStrokeDataIds
import com.example.noteapp.core.doc.totalStrokeCount
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.LamportClock
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.undo.UndoManager
import kotlin.random.Random
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.channels.Channel
import okio.Closeable
import okio.FileNotFoundException
import okio.FileSystem
import com.example.noteapp.core.format.zip.ZipReader
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.stats.SessionLog
import com.example.noteapp.core.stats.TimeSession
import com.example.noteapp.core.format.zip.ZipWriter
import okio.IOException
import okio.Path
import okio.HashingSource
import okio.Source
import okio.blackholeSink
import okio.buffer
import okio.use

class NoteNotFoundException(message: String) : RuntimeException(message)

/** The note is known, but what is in it has yet to come from another device. */
class NoteNotHereException(val noteId: NoteId) : RuntimeException("the contents of ${noteId.value} are not here yet")

/**
 * Notes on disk.
 *
 * ## The live working directory, and why a note is not simply a ZIP
 *
 * The spec defines `.inknote` as a ZIP container, and for *interchange* - export, import, sync,
 * backup - that is exactly what [pack] and [unpack] produce. But a ZIP is the wrong thing to be
 * editing. Adding one stroke to a ZIP means rewriting the whole archive, which for a 200-page note
 * is tens of megabytes of I/O per pen lift. That is incompatible with both "never lose data" and
 * "pen feel", so while a note is open it lives unpacked:
 *
 * ```
 * <library>/notes/<noteId>/
 *   manifest.json          small header: title, counts, timestamps
 *   document.json          materialised snapshot, with a stamp per field
 *   journal.oplog          append-only transactions written since that snapshot
 *   strokes/<dataId>.stroke  immutable point data, shared between stroke objects
 *   assets/                images, imported PDFs, audio
 *   index/                 recognised text (milestone 8)
 *   thumbnails/
 *   versions/              how the note was earlier, on this device; see [NoteHistory]
 *   lock.json              that the note is locked, when it is; see [NoteLocks]
 * ```
 *
 * Saving a stroke is then an append plus a flush. The snapshot is rewritten occasionally in the
 * background to keep the journal short, and that is the whole of autosave.
 *
 * ## Write ordering
 *
 * Stroke geometry is written and flushed *before* the operation that references it. The reverse
 * order would allow a crash to leave a note holding a stroke whose points do not exist - a visible
 * hole in a user's drawing. This way a crash can only leave an unreferenced point file, which is
 * invisible and reclaimed by [OpenNote.collectGarbage].
 */
class NoteStore(
    fileSystem: FileSystem,
    val root: Path,
    private val clock: Clock,
    private val deflate: Deflate = StoredOnlyDeflate,
    private val random: Random = Random.Default,
    /**
     * One lock per open note, shared by the document, the journal owner and the ink cache.
     *
     * Platforms where a note can be touched from more than one thread - which is every production
     * target - must supply a real reentrant lock; see [NoteLock]. The default is for the
     * single-threaded test suite.
     */
    private val noteLockFactory: () -> NoteLock = { NoOpNoteLock },
    /**
     * A number this device's next change to a note must be above, whatever the file says.
     *
     * A note put back from an older copy would otherwise number new changes like ones already sent
     * to other devices, and two different changes with one number cannot be merged.
     */
    private val clockFloor: (NoteId) -> Long = { 0L },
    /** Which notes are locked. Their files are sealed and opened on the way: see [NoteLocks.fileSystem]. */
    val locks: NoteLocks = NoteLocks(fileSystem, root, NoCrypto),
    /** Where the notes' ink is kept a second time, to be read quickly: a folder of this app's own. See [InkPack]. */
    private val inkPacks: Path? = null,
    /** Where a stroke is until it is in its note's folder: a folder of this app's own. See [NewInk]. */
    newInk: Path? = null,
    /** Whether new strokes go there first. When not, only what is there from before is taken over. */
    private val isInkStoredAside: Boolean = newInk != null,
) {
    /** The files as they are, for a package, which holds a locked note as it is stored. */
    private val stored: FileSystem = fileSystem
    private val fileSystem: FileSystem = locks.fileSystem
    private val newInk: NewInk? = newInk?.let { NewInk(stored, it, noteLockFactory(), noteLockFactory()) }

    /** Puts the strokes that are still in the app's own storage into the note's folder. */
    private fun settleInk(noteId: NoteId) {
        newInk?.settle(noteId) { stroke, bytes -> writeStroke(noteDirectory(noteId), stroke, bytes) }
    }

    private fun writeStroke(directory: Path, stroke: String, bytes: ByteArray) {
        val path = directory / STROKES_DIRECTORY / "$stroke$STROKE_EXTENSION"
        try {
            fileSystem.write(path) { write(bytes) }
        } catch (_: IOException) {
            // The directory is there but for the first stroke, and asking each time takes a while.
            path.parent?.let { fileSystem.createDirectories(it) }
            fileSystem.write(path) { write(bytes) }
        }
    }

    /** A stroke of a note that may be closed, or null when it is not there. */
    fun strokeBytes(noteId: NoteId, stroke: String): ByteArray? {
        newInk?.read(noteId, stroke)?.let { return it }
        val path = noteDirectory(noteId) / STROKES_DIRECTORY / "$stroke$STROKE_EXTENSION"
        return if (OpenNote.isSafeStrokeId(stroke) && fileSystem.exists(path)) fileSystem.read(path) { readByteArray() } else null
    }

    fun notesDirectory(): Path = root / NOTES_DIRECTORY

    fun noteDirectory(noteId: NoteId): Path {
        // The id is about to become a filesystem path. Everything reaching here from the app's own
        // flows is a generated base62 id; anything else - above all an id read out of an imported
        // package - must not be able to name "..", an absolute path or a nested one, because the
        // unpack path *deletes* this directory before writing it.
        require(Ids.isSafeNoteId(noteId.value)) {
            "note id is not a safe directory name: '${noteId.value}'"
        }
        return notesDirectory() / noteId.value
    }

    fun exists(noteId: NoteId): Boolean =
        fileSystem.exists(noteDirectory(noteId) / NoteManifest.FILE_NAME)

    /**
     * Whether what is in the note is here. When not, all there is of it is its title and its lock:
     * it was locked on another device, and cannot be fetched before the password has been given.
     */
    fun hasContents(noteId: NoteId): Boolean {
        val directory = noteDirectory(noteId)
        return fileSystem.exists(directory / DocumentSnapshot.FILE_NAME) || fileSystem.exists(directory / JOURNAL_FILE)
    }

    /** Lists a note that is locked elsewhere, by what can be known of it: see [hasContents]. */
    fun createPlaceholder(manifest: NoteManifest, lock: NoteLockKey) {
        require(!exists(manifest.noteId)) { "note ${manifest.noteId.value} already exists" }
        fileSystem.createDirectories(noteDirectory(manifest.noteId))
        locks.lock(manifest.noteId, lock)
        writePlaceholder(manifest)
    }

    /** What is known of a note whose contents are not here has changed. */
    fun writePlaceholder(manifest: NoteManifest) {
        check(!hasContents(manifest.noteId)) { "note ${manifest.noteId.value} says for itself what is in it" }
        writeJson(fileSystem, noteDirectory(manifest.noteId) / NoteManifest.FILE_NAME, manifest.toJson())
    }

    /** Removes what can be made again and would show what is in a locked note. */
    fun removeDerived(noteId: NoteId) {
        val index = noteDirectory(noteId) / INDEX_DIRECTORY
        removePack(noteId)
        for (derived in listOf(noteDirectory(noteId) / THUMBNAILS_DIRECTORY, index / SEARCH_FILE, index / "$SEARCH_FILE.tmp")) {
            fileSystem.deleteRecursively(derived)
        }
    }

    private fun packOf(noteId: NoteId): Path? = inkPacks?.let { it / "${noteId.value}${InkPack.EXTENSION}" }
    private fun removePack(noteId: NoteId) { packOf(noteId)?.let { runCatching { stored.delete(it, mustExist = false) } } }

    fun listNoteIds(): List<NoteId> {
        val dir = notesDirectory()
        if (!fileSystem.exists(dir)) return emptyList()
        return fileSystem.list(dir)
            .filter { fileSystem.exists(it / NoteManifest.FILE_NAME) }
            .map { NoteId(it.name) }
            .sortedBy { it.value }
    }

    /** Reads just the header. Cheap enough to call for every note in the library. */
    fun readManifest(noteId: NoteId): NoteManifest {
        val path = noteDirectory(noteId) / NoteManifest.FILE_NAME
        if (!fileSystem.exists(path)) {
            throw NoteNotFoundException("no manifest for note ${noteId.value}")
        }
        val text = fileSystem.read(path) { readUtf8() }
        return NoteManifest.fromJson(NoteJson.parseToJsonElement(text) as JsonObject)
    }

    /** Creates a new note directory and writes its first transaction. */
    fun create(
        noteId: NoteId,
        actor: ActorId,
        title: String,
        canvasMode: CanvasMode = CanvasMode.PAGED,
        pageSize: PageSize = PageSize.DEFAULT,
        background: BackgroundSpec = BackgroundSpec.BLANK,
        scrollAxis: ScrollAxis = ScrollAxis.VERTICAL,
    ): OpenNote {
        require(!exists(noteId)) { "note ${noteId.value} already exists" }
        val directory = noteDirectory(noteId)
        fileSystem.createDirectories(directory / NoteStore.STROKES_DIRECTORY)
        fileSystem.createDirectories(directory / ASSETS_DIRECTORY)

        val open = openInternal(noteId, actor, DocumentState(), lamportStart = 0)
        open.document.initialiseNewNote(
            title = title,
            canvasMode = canvasMode,
            pageSize = pageSize,
            background = background,
            scrollAxis = scrollAxis,
            // The paper the user chose, measured across the scroll axis: an endless note that
            // scrolls down is as wide as its paper, one that scrolls sideways is as tall as it.
            scrollWidthPoints = if (scrollAxis == ScrollAxis.VERTICAL) {
                pageSize.widthPoints
            } else {
                pageSize.heightPoints
            },
        )
        open.snapshot()
        return open
    }

    /**
     * Opens an existing note: load the snapshot, replay the journal, repair a torn tail.
     *
     * A journal whose last frame was cut short by the app being killed is truncated to the last
     * verified boundary. That lost frame is the transaction that was in flight, which is precisely
     * the "at most one stroke" the acceptance criteria allow.
     */
    fun open(noteId: NoteId, actor: ActorId): OpenNote {
        if (!exists(noteId)) throw NoteNotFoundException("note ${noteId.value} does not exist")
        if (!locks.canOpen(noteId)) throw NoteLockedException(noteId)
        if (locks.isLocked(noteId) && !hasContents(noteId)) throw NoteNotHereException(noteId)
        val directory = noteDirectory(noteId)
        // Left by the app being killed. What cannot be put there now is found where it is.
        runCatching { settleInk(noteId) }

        val snapshotPath = directory / DocumentSnapshot.FILE_NAME
        val state = if (fileSystem.exists(snapshotPath)) {
            val text = fileSystem.read(snapshotPath) { readUtf8() }
            DocumentSnapshot.restore(
                DocumentSnapshot.fromJson(NoteJson.parseToJsonElement(text) as JsonObject),
            )
        } else {
            DocumentState()
        }

        val journalPath = directory / NoteStore.JOURNAL_FILE
        val replay = Journal.read(fileSystem, journalPath)
        if (replay.wasTruncated) {
            Journal.truncateTo(fileSystem, journalPath, replay.validBytes)
        }
        state.applyAll(replay.operations)

        val lastChange = runCatching { readManifest(noteId).modifiedAtMillis }.getOrDefault(0L)
        // Left by the app being killed. One that somebody is still writing is given up by them, and nothing is lost by it.
        runCatching { fileSystem.list(noteDirectory(noteId)).filter { it.name.endsWith(SAVING) }.forEach { fileSystem.delete(it, mustExist = false) } }
        val isSaved = lastChange > 0L && fileSystem.exists(snapshotPath) && !fileSystem.exists(journalPath)
        return openInternal(
            noteId = noteId,
            actor = actor,
            state = state,
            lamportStart = state.highestOpId?.lamport ?: 0L,
            recoveredTransactions = replay.transactionCount,
            repairedBytes = replay.damagedTailBytes,
            // Edits replayed from the journal are newer than the manifest, which is only written
            // with a snapshot. The journal's own time is when the last of them was made.
            modifiedAtMillis = if (replay.transactionCount > 0) {
                val now = clock.nowMillis()
                maxOf(lastChange, minOf(now, fileSystem.metadata(journalPath).lastModifiedAtMillis ?: now))
            } else {
                lastChange
            },
        ).also { if (isSaved) it.isSaved() }
    }

    /**
     * Starts a note that is arriving from another device: nothing in it yet, not even a page, since
     * all of that is on its way. It is not a note to anyone else until its first snapshot.
     */
    fun createForArrival(noteId: NoteId, actor: ActorId): OpenNote {
        require(!exists(noteId) || !hasContents(noteId)) { "note ${noteId.value} already exists" }
        val directory = noteDirectory(noteId)
        val lock = locks.recordOf(noteId)?.takeIf { it.inForce }?.current
        // Left by an arrival that was cut short, or the title of a note that is locked. Everything
        // in it is still where it came from.
        newInk?.forget(noteId)
        if (fileSystem.exists(directory)) fileSystem.deleteRecursively(directory)
        fileSystem.createDirectories(directory / STROKES_DIRECTORY)
        lock?.let { locks.lock(noteId, it) }
        fileSystem.createDirectories(directory / ASSETS_DIRECTORY)
        return openInternal(noteId, actor, DocumentState(), lamportStart = 0, modifiedAtMillis = 0)
    }

    internal fun versionsOf(noteId: NoteId) = VersionFiles(fileSystem, deflate, noteDirectory(noteId))

    /**
     * A version of a note, held like a note so that it can be drawn like one. It reads the note's
     * stroke and picture files, and writes nothing: what is changed in it is gone when it closes.
     */
    internal fun openVersion(noteId: NoteId, content: VersionContent, actor: ActorId): OpenNote {
        val state = content.toState(actor)
        return openInternal(noteId, actor, state, lamportStart = state.highestOpId?.lamport ?: 0L, readOnly = true)
    }

    /** Creates [noteId] out of [content], with copies of the files of [source] that it needs. */
    internal fun createFrom(noteId: NoteId, source: NoteId, content: VersionContent, title: String, actor: ActorId) {
        require(!exists(noteId)) { "note ${noteId.value} already exists" }
        settleInk(source)
        val from = noteDirectory(source)
        val directory = noteDirectory(noteId)
        try {
            // Before anything is written: a copy of a locked note is locked from its first byte.
            locks.keyLike(source)?.let { locks.lock(noteId, it) }
            for ((folder, names) in listOf(
                STROKES_DIRECTORY to content.strokeIds.filter(OpenNote::isSafeStrokeId).map { "$it$STROKE_EXTENSION" },
                ASSETS_DIRECTORY to content.assetNames.filter(AssetNames::isValid),
            )) {
                fileSystem.createDirectories(directory / folder)
                for (name in names) if (fileSystem.exists(from / folder / name)) fileSystem.copy(from / folder / name, directory / folder / name)
            }
            val state = content.toState(actor)
            openInternal(noteId, actor, state, lamportStart = state.highestOpId?.lamport ?: 0L).use { note ->
                note.document.edit("New note", undoable = false) {
                    setText(DocumentState.ROOT, Fields.TITLE, title)
                    setLong(DocumentState.ROOT, Fields.CREATED_AT, clock.nowMillis())
                }
                note.snapshot()
            }
        } catch (failure: Throwable) {
            runCatching { deleteNoteDirectory(noteId) }
            throw failure
        }
    }

    private fun openInternal(
        noteId: NoteId,
        actor: ActorId,
        state: DocumentState,
        lamportStart: Long,
        recoveredTransactions: Int = 0,
        repairedBytes: Long = 0,
        modifiedAtMillis: Long = clock.nowMillis(),
        readOnly: Boolean = false,
    ): OpenNote {
        val directory = noteDirectory(noteId)
        fileSystem.createDirectories(directory)
        val journal = Journal(fileSystem, directory / NoteStore.JOURNAL_FILE)
        // One lock for everything that can touch this note: edits (which append to the journal),
        // undo, snapshots, garbage collection and the ink cache. Created here so the document and
        // the handle can never end up with two different locks.
        val lock = noteLockFactory()
        val lastEdit = LastEdit(modifiedAtMillis)
        val committed = CommitListener()
        val document = NoteDocument(
            noteId = noteId,
            state = state,
            lamport = LamportClock(actor, maxOf(lamportStart, clockFloor(noteId))),
            wallClock = clock,
            sink = NoteDocument.OperationSink {
                if (!readOnly) {
                    lastEdit.atMillis = clock.nowMillis()
                    journal.append(it)
                    for (listener in committed.listeners) listener(it)
                }
            },
            undoManager = UndoManager(),
            random = random,
            lock = lock,
        )
        locks.retain(noteId)
        val pack = if (readOnly) null else if (locks.isLocked(noteId)) null.also { removePack(noteId) } else packOf(noteId)?.let { InkPack(stored, it, noteLockFactory()) }
        return OpenNote(
            noteId = noteId,
            document = document,
            journal = journal,
            fileSystem = fileSystem,
            locks = locks,
            removeDerived = { removeDerived(noteId) },
            newInk = newInk,
            isInkStoredAside = isInkStoredAside,
            writeStroke = { stroke, bytes -> writeStroke(directory, stroke, bytes) },
            settle = { settleInk(noteId) },
            settling = noteLockFactory(),
            directory = directory,
            random = random,
            lock = lock,
            lastEdit = lastEdit,
            committed = committed,
            pack = pack,
            versions = if (readOnly) null else VersionFiles(fileSystem, deflate, directory),
            recoveredTransactions = recoveredTransactions,
            repairedJournalBytes = repairedBytes,
        )
    }

    /**
     * Records a session of time spent on a note, in the note's own `sessions.jsonl`.
     *
     * Kept in the note rather than in the library index, which is a disposable cache: the time you
     * spent is part of the note's history, travels with a `.inknote`, and merges across devices
     * (see [SessionLog.merge]). One line is appended; nothing already written is touched, and a
     * crash part-way through a line costs that line only.
     */
    fun appendSession(noteId: NoteId, session: TimeSession) {
        if (!exists(noteId)) return
        val path = noteDirectory(noteId) / SessionLog.FILE_NAME
        fileSystem.appendingSink(path).buffer().use { it.writeUtf8(SessionLog.encode(session) + "\n") }
    }

    /** Every session recorded for [noteId]; empty for a note with none, or one that is gone. */
    fun readSessions(noteId: NoteId): List<TimeSession> {
        val path = noteDirectory(noteId) / SessionLog.FILE_NAME
        if (!fileSystem.exists(path)) return emptyList()
        return SessionLog.decode(fileSystem.read(path) { readUtf8() })
    }

    /**
     * The searchable text of a note, kept in `index/search.txt`.
     *
     * Derived, never authoritative: it is the note's typed and recognised text as of
     * [stampMillis] (the note's modified time), written so search can start without opening every
     * note. A reader that finds the stamp older than the note rebuilds it. First line `#<stamp>`,
     * the text after it.
     *
     * A locked note has none: it is found by its title only.
     */
    fun writeSearchText(noteId: NoteId, stampMillis: Long, text: String, reading: String = "") {
        if (!exists(noteId) || locks.isLocked(noteId)) return
        val directory = noteDirectory(noteId) / INDEX_DIRECTORY
        fileSystem.createDirectories(directory)
        val temporary = directory / "$SEARCH_FILE.tmp"
        fileSystem.write(temporary) { writeUtf8(if (reading.isEmpty()) "#$stampMillis\n$text" else "#$stampMillis $reading\n$text") }
        fileSystem.atomicMove(temporary, directory / SEARCH_FILE)
    }

    /** A note's searchable text and the modified time it was made at, or null if there is none. */
    fun readSearchText(noteId: NoteId): StoredSearchText? {
        val path = noteDirectory(noteId) / INDEX_DIRECTORY / SEARCH_FILE
        if (locks.isLocked(noteId) || !fileSystem.exists(path)) return null
        val content = fileSystem.read(path) { readUtf8() }
        val newline = content.indexOf('\n')
        if (newline < 1 || content[0] != '#') return null
        val header = content.substring(1, newline)
        val stamp = header.substringBefore(' ').toLongOrNull() ?: return null
        return StoredSearchText(stamp, content.substring(newline + 1), reading = header.substringAfter(' ', ""))
    }

    /** What handwriting recognition read from a note, or null if it has not been read. */
    fun readRecognition(noteId: NoteId): NoteRecognition? {
        val path = noteDirectory(noteId) / INDEX_DIRECTORY / RECOGNISED_FILE
        if (!fileSystem.exists(path)) return null
        return runCatching {
            NoteJson.decodeFromString(NoteRecognition.serializer(), fileSystem.read(path) { readUtf8() })
        }.getOrNull()
    }

    /** Stores what recognition read, in `index/recognised.json`. Derived: it can always be redone. */
    fun writeRecognition(noteId: NoteId, recognition: NoteRecognition) {
        if (!exists(noteId)) return
        val directory = noteDirectory(noteId) / INDEX_DIRECTORY
        fileSystem.createDirectories(directory)
        val temporary = directory / "$RECOGNISED_FILE.tmp"
        fileSystem.write(temporary) {
            writeUtf8(NoteJson.encodeToString(NoteRecognition.serializer(), recognition))
        }
        fileSystem.atomicMove(temporary, directory / RECOGNISED_FILE)
    }

    /** What a person put right in the note's handwritten maths. Nothing when that cannot be read. */
    fun readMaths(noteId: NoteId): NoteMaths {
        val path = noteDirectory(noteId) / INDEX_DIRECTORY / MATHS_FILE
        if (!fileSystem.exists(path)) return NoteMaths()
        return runCatching { NoteJson.decodeFromString(NoteMaths.serializer(), fileSystem.read(path) { readUtf8() }) }.getOrDefault(NoteMaths())
    }

    fun writeMaths(noteId: NoteId, maths: NoteMaths) {
        if (!exists(noteId)) return
        val directory = noteDirectory(noteId) / INDEX_DIRECTORY
        fileSystem.createDirectories(directory)
        val temporary = directory / "$MATHS_FILE.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(NoteMaths.serializer(), maths)) }
        fileSystem.atomicMove(temporary, directory / MATHS_FILE)
    }

    /** Removes a note's working directory outright. The library's trash is a separate concept. */
    fun deleteNoteDirectory(noteId: NoteId) {
        val directory = noteDirectory(noteId)
        removePack(noteId)
        newInk?.forget(noteId)
        if (fileSystem.exists(directory)) fileSystem.deleteRecursively(directory)
    }

    /**
     * Writes a `.inknote` package for [noteId] at [destination].
     *
     * Packs whatever is on disk. That is complete even when the snapshot is stale, because the
     * journal travels with the package as `ops/journal.oplog` and a reader applies it after
     * `document.json` - but it is not *canonical*: the same content could pack to different bytes
     * depending on how much was still in the journal. Use [NoteSessions.packNote], which
     * snapshots first, whenever the bytes matter (export, sync, deduplication).
     *
     * A locked note is packed as it is stored, sealed, with its `lock.json`. One with files that
     * are still to be sealed is refused.
     */
    fun pack(noteId: NoteId, destination: Path) = pack(noteId, destination) { read -> read() }

    /**
     * [pack] for a note somebody may be writing in. [hold] runs what it is given while nothing in the note can change.
     *
     * That is only the reading of the few small files that do change. Strokes, pictures and PDFs never do under their name, and one the
     * note mentions is not deleted, so they are read afterwards: there can be thousands, and whoever has the note on the screen would wait.
     *
     * The files named in [apart] are left out, and [PARTS_FILE] says what they are: the name of each, and the hash of its bytes. Only
     * [unpack] with those files makes a whole note of such a package, so it is for the backup and never for a person.
     */
    internal fun pack(noteId: NoteId, destination: Path, apart: Map<String, String> = emptyMap(), hold: (read: () -> Unit) -> Unit) {
        val directory = noteDirectory(noteId)
        val changing = mutableMapOf<String, ByteArray>()
        var there = emptySet<Path>()
        var lock = ""
        hold {
            if (!exists(noteId)) throw NoteNotFoundException("note ${noteId.value} does not exist")
            check(isSettled(noteId)) { "note ${noteId.value} is being locked" }
            lock = locks.nameOfLock(noteId)
            if (locks.canOpen(noteId)) settleInk(noteId)
            for ((name, path) in collectFiles(directory, skip = LASTING)) changing[name] = stored.read(path) { readByteArray() }
            // Only their names. One that comes later is not in what was just read, and may be half written.
            there = LASTING.flatMap { fileSystem.listOrNull(directory / it).orEmpty() }.toSet()
        }
        destination.parent?.let { fileSystem.createDirectories(it) }

        val lasting = LASTING.filter { fileSystem.exists(directory / it) }
            .flatMap { collectFiles(directory / it, it, directory) { child -> child in there } }.toMap() - apart.keys
        if (apart.isNotEmpty()) changing[PARTS_FILE] = NoteJson.encodeToString(PARTS, apart.toList().sortedBy { it.first }.toMap()).encodeToByteArray()
        ZipWriter(fileSystem.sink(destination).buffer(), deflate).use { zip ->
            for (name in (changing.keys + lasting.keys).sorted()) {
                val content = changing[name] ?: try {
                    stored.read(lasting.getValue(name)) { readByteArray() }
                } catch (_: FileNotFoundException) {
                    continue // Tidied away meanwhile, which is only done to what the note does not mention.
                }
                zip.addFile(name, content)
            }
        }
        // Half of it sealed and half not is no note.
        check(isSettled(noteId) && locks.nameOfLock(noteId) == lock) { "note ${noteId.value} was locked or unlocked meanwhile" }
    }

    private fun isSettled(noteId: NoteId) = locks.recordOf(noteId)?.state.let { it != LockState.SEALING && it != LockState.OPENING }

    /**
     * Reads the manifest out of a `.inknote` package without unpacking it.
     *
     * Costs two small reads - the archive's directory sits at the end of the file, so a 200 MB
     * package gives up its 2 KB header without being expanded. Import uses it to find out which
     * note a file claims to be before deciding where to put it.
     */
    fun readPackageManifest(source: Path): NoteManifest =
        ZipReader.open(fileSystem, source, deflate).use { zip ->
            NoteManifest.fromJson(
                NoteJson.parseToJsonElement(zip.readUtf8(NoteManifest.FILE_NAME)) as JsonObject,
            )
        }

    /** What was left out of the package at [source]: see [pack]. */
    fun partsOf(source: Path): Map<String, String> = ZipReader.open(fileSystem, source, deflate).use(::partsIn)

    private fun partsIn(zip: ZipReader): Map<String, String> =
        if (zip.entries.none { it.name == PARTS_FILE }) emptyMap() else NoteJson.decodeFromString(PARTS, zip.readUtf8(PARTS_FILE))

    /**
     * Restores a `.inknote` package into the library.
     *
     * The note id comes from the package's manifest unless [asNoteId] overrides it, which import
     * uses when a note of that id is already present - two devices may legitimately hold different
     * edits of the same note, and silently overwriting one would be data loss.
     *
     * ## This is the app's security boundary
     *
     * A package arrives from anywhere - a mail attachment, a download, another app - so nothing
     * in it is trusted. Three rules, each enforced here:
     *
     * * **Entry names are validated** before they become paths: only plain relative names made of
     *   normal path segments are accepted, so every file an archive can produce lands inside the
     *   staging directory and nowhere else.
     * * **The note id is validated** (see [NoteManifest.fromJson] and [noteDirectory]), because
     *   the id names the directory this method replaces.
     * * **Nothing that exists is touched until the whole archive has verified.** Entries are
     *   extracted into a fresh staging directory; every CRC has passed before the existing
     *   directory, if any, is replaced. A corrupt archive therefore leaves the library exactly as
     *   it was, instead of half an import that the index would later register as a note.
     *
     * The packed journal, `ops/journal.oplog` (§1.2 of FORMAT.md), is moved to the working
     * directory's `journal.oplog` so that [open] replays it - §5.3's rule that a reader applies
     * the journal after the snapshot. Without that move the newest edits in a package were
     * silently ignored.
     *
     * @param parts the files that were left out of it, by their hash. One that is missing is missing in the note as well.
     */
    fun unpack(source: Path, asNoteId: NoteId? = null, parts: Map<String, Path> = emptyMap()): NoteId {
        ZipReader.open(fileSystem, source, deflate).use { zip ->
            val manifestJson = NoteJson.parseToJsonElement(
                zip.readUtf8(NoteManifest.FILE_NAME),
            ) as JsonObject
            val manifest = NoteManifest.fromJson(manifestJson)
            val noteId = asNoteId ?: manifest.noteId
            val directory = noteDirectory(noteId)

            val staging = stagingDirectory() / "import-${Base62.random(STAGING_NAME_LENGTH, random)}"
            fileSystem.createDirectories(staging)
            try {
                for (entry in zip.entries) {
                    if (entry.isDirectory) continue
                    requireSafeEntryName(entry.name)
                    // About some device's own copy, so never true of this one.
                    if (entry.name == SYNC_FILE || entry.name == PARTS_FILE || entry.name.startsWith("$VERSIONS_DIRECTORY/")) continue
                    val target = staging / entry.name
                    target.parent?.let { fileSystem.createDirectories(it) }
                    val bytes = zip.read(entry.name)
                    fileSystem.write(target) { write(bytes) }
                }

                if (parts.isNotEmpty()) for ((name, hash) in partsIn(zip)) {
                    requireSafeEntryName(name)
                    if (!name.startsWith("$ASSETS_DIRECTORY/")) throw MalformedZipException("not a picture, a PDF or a recording: '$name'")
                    val target = staging / name
                    target.parent?.let { stored.createDirectories(it) }
                    stored.copy(parts[hash] ?: continue, target)
                }

                // Put the packed journal where open() replays it (§5.3). A package that already
                // carries a top-level journal is left alone rather than guessed about.
                val packedJournal = staging / OPS_DIRECTORY / JOURNAL_FILE
                val liveJournal = staging / JOURNAL_FILE
                if (fileSystem.exists(packedJournal) && !fileSystem.exists(liveJournal)) {
                    fileSystem.atomicMove(packedJournal, liveJournal)
                    // The ops directory should now be empty; removing it keeps a re-export from
                    // shipping a stale duplicate. Non-empty means the archive held more under
                    // ops/ than the journal, which is preserved.
                    runCatching { fileSystem.delete(staging / OPS_DIRECTORY, mustExist = false) }
                }

                // Rewrite the manifest when the id changed, so the file and its folder agree.
                if (noteId != manifest.noteId) {
                    writeJson(
                        fileSystem,
                        staging / NoteManifest.FILE_NAME,
                        manifest.copy(noteId = noteId).toJson(),
                    )
                }

                val newVault = checkLock(staging)

                // Everything verified; now, and only now, replace what was there.
                newInk?.forget(noteId)
                if (fileSystem.exists(directory)) fileSystem.deleteRecursively(directory)
                directory.parent?.let { fileSystem.createDirectories(it) }
                fileSystem.atomicMove(staging, directory)
                newVault?.let { locks.learn(listOf(it)) }
            } catch (failure: Throwable) {
                runCatching { fileSystem.deleteRecursively(staging) }
                throw failure
            }
            return noteId
        }
    }

    /**
     * Looks at the `lock.json` of a package before it is let in. The vault it names is returned when
     * it is a new one. About one that is known here already the file is not believed: it could say
     * that another password opens it, and then nothing here could be opened any more.
     */
    private fun checkLock(staging: Path): VaultInfo? {
        val path = staging / LockFile.FILE_NAME
        if (!stored.exists(path)) return null
        val lock = NoteJson.decodeFromString(LockFile.serializer(), stored.read(path) { readUtf8() })
        if (!lock.needsKey) {
            stored.delete(path)
            return null
        }
        val current = lock.current ?: throw MalformedManifestException("a locked note without a key")
        if (!current.vault.isValid) throw MalformedManifestException("a lock that cannot be opened")
        val known = locks.knownVaults().firstOrNull { it.id == current.vault.id } ?: return current.vault
        val corrected = lock.copy(keys = lock.keys.map { if (it.vault.id == known.id) it.copy(vault = known) else it })
        stored.write(path) { writeUtf8(NoteJson.encodeToString(LockFile.serializer(), corrected)) }
        return null
    }

    /** Where imports are assembled before they replace anything. Outside `notes/`, so a crash
     *  cannot leave a half-import where the library scan would register it as a note. */
    private fun stagingDirectory(): Path = root / STAGING_DIRECTORY

    /** Tidies up after a crash: strokes that were not in their note yet, and half an import. Called by the library at launch. */
    fun cleanStaleStaging() {
        // Those of a note that is not there are left alone. Its folder may only be out of reach at the moment.
        for (note in newInk?.notes().orEmpty()) runCatching { if (exists(note) && locks.canOpen(note)) settleInk(note) }
        // Of notes that went without this app being asked.
        inkPacks?.takeIf(stored::exists)?.let { packs -> runCatching { stored.list(packs).filterNot { exists(NoteId(it.name.removeSuffix(InkPack.EXTENSION))) }.forEach { stored.delete(it) } } }
        val staging = stagingDirectory()
        if (!fileSystem.exists(staging)) return
        for (child in fileSystem.list(staging)) {
            runCatching { fileSystem.deleteRecursively(child) }
        }
    }

    private fun collectFiles(
        from: Path,
        called: String = "",
        directory: Path = from,
        skip: Set<String> = emptySet(),
        wanted: (childOfFrom: Path) -> Boolean = { true },
    ): List<Pair<String, Path>> {
        val result = mutableListOf<Pair<String, Path>>()
        fun walk(current: Path, prefix: String) {
            for (child in fileSystem.list(current)) {
                if (current == from && !wanted(child)) continue
                val metadata = fileSystem.metadataOrNull(child) ?: continue
                val name = if (prefix.isEmpty()) child.name else "$prefix/${child.name}"
                if (metadata.isDirectory) {
                    // A package is the note, not its past, which is this device's own.
                    if (name != VERSIONS_DIRECTORY && name !in skip) walk(child, name)
                } else {
                    // The live journal is packed under ops/ so the package keeps the operation
                    // log that version history and CRDT merging will need.
                    val entryName = if (child.name == JOURNAL_FILE && prefix.isEmpty()) {
                        "$OPS_DIRECTORY/$JOURNAL_FILE"
                    } else {
                        name
                    }
                    // What this device has had from sync is about this device's copy, not the note.
                    val travels = name != SYNC_FILE && !name.endsWith(SAVING) && !name.endsWith(SealingFileSystem.PARTIAL) &&
                        !(name == LockFile.FILE_NAME && locks.recordOf(NoteId(directory.name))?.needsKey != true)
                    if (travels && metadata.size != 0L) result += entryName to child
                }
            }
        }
        walk(from, called)
        return result
    }

    companion object {
        const val NOTES_DIRECTORY: String = "notes"
        const val STROKES_DIRECTORY: String = "strokes"

        /** Folders whose files never change under their name. */
        private val LASTING = setOf(STROKES_DIRECTORY, ASSETS_DIRECTORY)

        const val ASSETS_DIRECTORY: String = "assets"
        const val INDEX_DIRECTORY: String = "index"
        const val THUMBNAILS_DIRECTORY: String = "thumbnails"
        const val VERSIONS_DIRECTORY: String = "versions"
        const val OPS_DIRECTORY: String = "ops"
        const val JOURNAL_FILE: String = "journal.oplog"
        const val SEARCH_FILE: String = "search.txt"
        const val RECOGNISED_FILE: String = "recognised.json"
        const val MATHS_FILE: String = "maths.json"
        const val STROKE_EXTENSION: String = ".stroke"

        /** What of a note's synced changes is in this copy of it. See `NoteSync`. */
        const val SYNC_FILE: String = "sync.json"
        const val STAGING_DIRECTORY: String = "import-staging"

        /** In a package for the backup: the files that are kept beside it, each with its hash. */
        const val PARTS_FILE: String = "parts.json"
        private val PARTS = MapSerializer(String.serializer(), String.serializer())

        /** The end of the name of a snapshot that is being written. */
        internal const val SAVING: String = ".saving.tmp"
        private const val STAGING_NAME_LENGTH = 10

        /**
         * Refuses an archive entry name that could name anything outside the directory it is
         * extracted into. Accepted names are plain relative paths: `/`-separated, with every
         * segment a normal file name.
         */
        internal fun requireSafeEntryName(name: String) {
            val safe = name.isNotEmpty() &&
                !name.startsWith("/") &&
                '\\' !in name &&
                ':' !in name &&
                '\u0000' !in name &&
                name.split('/').none { it.isEmpty() || it == "." || it == ".." }
            if (!safe) {
                throw MalformedZipException("entry name is not a safe relative path: '$name'")
            }
        }

        internal fun writeJson(fileSystem: FileSystem, path: Path, json: JsonObject, sync: Boolean = false) {
            val temporary = path.parent!! / "${path.name}.tmp"
            fileSystem.write(temporary) {
                writeUtf8(NoteJson.encodeToString(JsonObject.serializer(), json))
            }
            if (sync) fileSystem.openReadWrite(temporary, mustExist = true).use { it.flush() }
            fileSystem.atomicMove(temporary, path)
        }
    }

    /** When a note was last edited, shared by the journal sink that moves it and the manifest. */
    internal class LastEdit(var atMillis: Long)

    /**
     * A note held open for editing.
     *
     * Owns the journal handle, so it must be closed. Closing snapshots first, which keeps the next
     * open fast without ever being *required* for correctness - the journal alone is always enough
     * to reconstruct the document.
     */
    internal class CommitListener {
        /** Replaced as a whole, holding the note, and read holding it. */
        var listeners: List<(List<Operation>) -> Unit> = emptyList()
    }

    class OpenNote internal constructor(
        val noteId: NoteId,
        val document: NoteDocument,
        private val journal: Journal,
        private val fileSystem: FileSystem,
        private val locks: NoteLocks,
        private val removeDerived: () -> Unit,
        private val newInk: NewInk?,
        private val isInkStoredAside: Boolean,
        private val writeStroke: (stroke: String, bytes: ByteArray) -> Unit,
        private val settle: () -> Unit,
        /** One at a time: two at work on one file would replace it with halves of each other's. */
        private val settling: NoteLock,
        val directory: Path,
        private val lastEdit: LastEdit,
        private val committed: CommitListener,
        private val random: Random,
        /** The note's earlier versions, or null when this is one of them and only to be read. */
        private val versions: VersionFiles?,
        private val pack: InkPack?,
        /** The note's one lock, shared with [document]. See [NoteLock]. */
        val lock: NoteLock = NoOpNoteLock,
        /** Transactions replayed from the journal when this note was opened. */
        val recoveredTransactions: Int = 0,
        /** Bytes discarded from a torn journal tail. Non-zero means a crash was repaired. */
        val repairedJournalBytes: Long = 0,
    ) : Closeable {

        private var closed = false

        /**
         * Told of every change as it is written down, holding the note: what is done here must be quick, and must not
         * change the note. For sending it to those who are writing in it too, of whom there can be several groups.
         */
        fun listen(listener: (List<Operation>) -> Unit) = lock.withNoteLock { committed.listeners += listener }
        fun stopListening(listener: (List<Operation>) -> Unit) = lock.withNoteLock { committed.listeners -= listener }
        private val isReadOnly: Boolean get() = versions == null

        /** Files that only an earlier version still needs, as far as has been found out. */
        private val neededByVersions = HashSet<String>()

        /**
         * Assets stored since this note was opened, which [collectGarbage] leaves alone.
         *
         * Storing a file and naming it in the document are two steps, with an arbitrary wait between
         * them - a PDF is inspected page by page first - and autosave may collect garbage during it.
         * An unused file is reclaimed the next time the note is opened; a collected one that was
         * about to be used would be a photograph or a recording lost.
         */
        private val storedThisSession = HashSet<String>()

        /**
         * Runs [block] holding this note's lock.
         *
         * For a caller that needs several steps to be one atomic unit against every other writer:
         * a snapshot followed by packing the files it wrote, or a snapshot followed by garbage
         * collection. Reentrant, so the steps may themselves lock.
         */
        fun <T> withDocumentLock(block: () -> T): T = lock.withNoteLock(block)

        val state: DocumentState get() = document.state

        /** Transactions appended since the last snapshot. Drives the autosave policy. */
        val transactionsSinceSnapshot: Int get() = journal.transactionsAppended - foldedIn

        /** How many of the journal's transactions a snapshot has in it already, though they are still in the journal. */
        private var foldedIn = 0

        /** Goes up with every snapshot, for one that was begun before another to see that it comes too late. */
        private var snapshots = 0

        /** When the note was last edited as far as what is in its files goes, if all of it is in the snapshot. */
        private var savedEdit: Long? = null
        internal fun isSaved() { savedEdit = lastEdit.atMillis }

        /**
         * Writes stroke geometry and flushes it, returning the id to reference it by. Where the notes' folder is slow, it is
         * written to the app's own storage, and [settleInk] has to be called a moment later: see [inkToSettle].
         *
         * Must be called before the operation that names the result. See the class comment on
         * [NoteStore] for why that order is not negotiable.
         */
        fun writeStrokeData(points: StrokePoints): String = lock.withNoteLock {
            check(!closed) { "note ${noteId.value} is closed" }
            check(!isReadOnly) { "a version is only to be read" }
            val dataId = Base62.random(STROKE_DATA_ID_LENGTH, random)
            val encoded = StrokeCodec.encode(points)
            // A locked note leaves nothing outside its own folder.
            if (newInk != null && isInkStoredAside && !locks.isLocked(noteId) && newInk.write(noteId, dataId, encoded)) inkToSettle.trySend(Unit)
            else writeStroke(dataId, encoded)
            justWritten = dataId to encoded
            pack?.add(dataId, encoded)
            dataId
        }

        /** Has something in it when there are strokes for [settleInk]. */
        internal val inkToSettle = Channel<Unit>(Channel.CONFLATED)

        /** Puts new strokes where the note is. The note is not held, and can be written in meanwhile. */
        fun settleInk() = settle()

        /** Read back at once by whoever draws it, which need not wait for the storage. */
        private var justWritten: Pair<String, ByteArray>? = null

        fun readStrokeData(dataId: String): StrokePoints = lock.withNoteLock {
            justWritten?.let { (id, encoded) ->
                justWritten = null
                if (id == dataId) return@withNoteLock StrokeCodec.decode(encoded)
            }
            // Locked so that a read can never overlap the garbage collector deleting the file it
            // has just decided is unreferenced.
            readStrokeAside(dataId)
        }

        /**
         * [readStrokeData] for many at once, without holding the note: a stroke that is collected as garbage at that moment is
         * missing, and so it should be. What was read from the note's files is quicker to find the next time, after [keepInk].
         */
        fun readStrokeAside(dataId: String): StrokePoints {
            pack?.read(dataId)?.let { bytes -> runCatching { StrokeCodec.decode(bytes) }.getOrNull()?.let { return it } }
            val bytes = newInk?.read(noteId, dataId) ?: try {
                fileSystem.read(strokePath(dataId)) { readByteArray() }
            } catch (_: FileNotFoundException) {
                throw NoteNotFoundException("stroke data '$dataId' is missing from ${noteId.value}")
            }
            return StrokeCodec.decode(bytes).also { pack?.add(dataId, bytes) }
        }

        /** Writes down what [readStrokeAside] came across. */
        fun keepInk() { pack?.flush() }

        fun strokeDataExists(dataId: String): Boolean = newInk?.has(noteId, dataId) == true || fileSystem.exists(strokePath(dataId))

        val modifiedAtMillis: Long get() = lastEdit.atMillis

        fun manifest(): NoteManifest = NoteManifest(
            noteId = noteId,
            title = state.noteTitle,
            canvasMode = state.canvasMode,
            createdAtMillis = state.createdAtMillis,
            // When it was last *edited*. Snapshots also happen when a note is merely opened, read by
            // the indexer or packed, and none of those is a change to it.
            modifiedAtMillis = lastEdit.atMillis,
            pageCount = state.pageCount(),
            strokeCount = state.totalStrokeCount(),
            lastWriterActor = document.actor,
        )

        /**
         * Folds the journal into a fresh snapshot.
         *
         * Deliberately not atomic across the two files. The snapshot is written and moved into
         * place first, then the journal is reset; a crash between them leaves operations that the
         * snapshot already contains, and replaying those is a no-op because every register carries
         * the stamp that set it. Trying to make it atomic would need a two-phase protocol for no
         * benefit.
         */
        fun snapshot(): Unit = lock.withNoteLock {
            // Locked against every writer: serialising the state mid-edit would tear the snapshot,
            // and closing the journal under a concurrent append could lose a committed
            // transaction - the append would land in a file deleted a line later.
            check(!closed) { "note ${noteId.value} is closed" }
            check(!isReadOnly) { "a version of ${noteId.value} would replace the note" }
            // Whoever snapshots a note is about to copy it, send it or close it, and all it names has to be in it.
            settle()
            NoteStore.writeJson(
                fileSystem,
                directory / DocumentSnapshot.FILE_NAME,
                DocumentSnapshot.of(noteId, state).toJson(),
                // The journal is deleted below on the strength of this file, so it has to be on the
                // storage itself by then and not only in the system's cache: a battery that dies at
                // the wrong moment would otherwise take both.
                sync = true,
            )
            NoteStore.writeJson(
                fileSystem,
                directory / NoteManifest.FILE_NAME,
                manifest().toJson(),
            )
            snapshots += 1
            clearJournal()
        }

        private fun clearJournal() {
            journal.close()
            fileSystem.delete(directory / NoteStore.JOURNAL_FILE, mustExist = false)
            journal.reset()
            foldedIn = 0
            savedEdit = lastEdit.atMillis
        }

        /**
         * [snapshot] while the note is being written in: it is held only to take down what is in it, and to put the finished file in
         * place. In a full note writing it takes long enough to see the pen stop.
         *
         * What was written meanwhile is in the journal, which then stays as it is. The part of it that the snapshot knows as well changes
         * nothing when it is read again. A snapshot that somebody else made meanwhile is the better one, and this one is thrown away.
         */
        fun snapshotAside() {
            var begunAt = 0
            var transactions = 0
            val taken = lock.withNoteLock {
                check(!closed) { "note ${noteId.value} is closed" }
                check(!isReadOnly) { "a version of ${noteId.value} would replace the note" }
                begunAt = snapshots
                transactions = journal.transactionsAppended
                DocumentSnapshot.of(noteId, state)
            }
            settle()
            // A name of its own. The app may ask for one as it goes to the background while the autosave is at it, or the note may be open
            // anew before the last one is through: two in one file would be half of each.
            val aside = directory / "${DocumentSnapshot.FILE_NAME}.${Ids.obj().value}${NoteStore.SAVING}"
            try {
                fileSystem.write(aside) { writeUtf8(NoteJson.encodeToString(JsonObject.serializer(), taken.toJson())) }
                fileSystem.openReadWrite(aside, mustExist = true).use { it.flush() }
                lock.withNoteLock {
                    if (closed || snapshots != begunAt) return@withNoteLock
                    fileSystem.atomicMove(aside, directory / DocumentSnapshot.FILE_NAME)
                    snapshots += 1
                    NoteStore.writeJson(fileSystem, directory / NoteManifest.FILE_NAME, manifest().toJson())
                    if (journal.transactionsAppended == transactions) clearJournal() else foldedIn = transactions
                }
            } finally {
                fileSystem.delete(aside, mustExist = false)
            }
        }

        /**
         * Takes in changes from another device, made by [modifiedAtMillis].
         *
         * The strokes they name must have been stored first ([storeStrokeData]), for the reason
         * strokes are always written before the change that names them.
         */
        fun merge(operations: List<Operation>, modifiedAtMillis: Long): Int = lock.withNoteLock {
            check(!closed) { "note ${noteId.value} is closed" }
            val before = lastEdit.atMillis
            val changed = document.merge(operations)
            // The note was edited when it was edited, not when that was heard of here.
            lastEdit.atMillis = maxOf(before, modifiedAtMillis)
            changed
        }

        /** Stores a stroke's points under the name they have on the device they came from. */
        fun storeStrokeData(dataId: String, encoded: ByteArray): Unit = lock.withNoteLock {
            check(!closed) { "note ${noteId.value} is closed" }
            require(isSafeStrokeId(dataId)) { "'$dataId' is not a stroke's name" }
            val path = strokePath(dataId)
            if (!fileSystem.exists(path)) writeWhole(path, encoded)
        }

        /** A stroke's points as they are stored, or null when they are not there. */
        fun strokeBytes(dataId: String): ByteArray? = lock.withNoteLock {
            newInk?.read(noteId, dataId) ?: strokePath(dataId).takeIf { isSafeStrokeId(dataId) && fileSystem.exists(it) }
                ?.let { path -> fileSystem.read(path) { readByteArray() } }
        }

        /** Stores a file that came from another device. False when it is not what its name says. */
        fun storeAsset(name: String, from: Path): Boolean = storeAsset(name) { fileSystem.source(from) }

        /** [open] is asked twice: once to check the file, and once to keep it. */
        fun storeAsset(name: String, open: () -> Source): Boolean {
            if (!AssetNames.isValid(name)) return false
            // Read once to check it, without holding the note: it may be a hundred-megabyte PDF.
            val hash = HashingSource.sha256(open()).use { hashing ->
                hashing.buffer().readAll(blackholeSink())
                hashing.hash.hex()
            }
            if (hash != name.substringBefore('.')) return false
            val path = directory / ASSETS_DIRECTORY / name
            val partial = directory / ASSETS_DIRECTORY / "$name.arriving"
            fileSystem.createDirectories(directory / ASSETS_DIRECTORY)
            lock.withNoteLock { storedThisSession += partial.name }
            open().use { from -> fileSystem.write(partial) { writeAll(from) } }
            lock.withNoteLock {
                storedThisSession -= partial.name
                storedThisSession += name
                fileSystem.atomicMove(partial, path)
                document.noticeArrival()
            }
            return true
        }

        private fun strokePath(dataId: String) =
            directory / NoteStore.STROKES_DIRECTORY / "$dataId${NoteStore.STROKE_EXTENSION}"

        /** Written beside and moved into place: half a file must not have the name of a whole one. */
        private fun writeWhole(path: Path, bytes: ByteArray) {
            path.parent?.let { fileSystem.createDirectories(it) }
            val partial = path.parent!! / "${path.name}.part"
            fileSystem.write(partial) { write(bytes) }
            fileSystem.atomicMove(partial, path)
        }

        /**
         * Deletes point files nothing references any more.
         *
         * Stroke files are shared - duplicating a page reuses them rather than copying geometry -
         * so a file may only go once no object, live or deleted, names it. Also sweeps up orphans left by a
         * crash between writing geometry and committing the operation that referenced it.
         *
         * Undo and the note's earlier versions count too. Looking through the versions can take a
         * while, so it is done without holding the note, and only when there is a file to ask about.
         *
         * @return the number of files removed.
         */
        fun collectGarbage(): Int {
            val versions = versions ?: return 0
            // Without holding the note: in a full one it is a list of thousands, and the pen would wait for it. Whoever stores a stroke
            // names it before letting go of the note, so one that is in here and not named below is not about to be.
            val strokes = filesIn(STROKES_DIRECTORY) { it.name.removeSuffix(STROKE_EXTENSION) }
            val assets = filesIn(ASSETS_DIRECTORY) { it.name }
            // What a closed note does not know of may be in use by the same note, opened again.
            val asked = lock.withNoteLock { if (closed) emptySet() else unreferenced(strokes, assets).keys - neededByVersions }
            if (asked.isEmpty()) return 0
            val needed = versions.needed(asked)
            return lock.withNoteLock {
                if (closed) return 0
                neededByVersions += needed
                // Asked again: an undo or a merge may have brought one back meanwhile.
                val spare = unreferenced(strokes, assets).filterKeys { it in asked && it !in needed }
                spare.values.forEach { fileSystem.delete(it, mustExist = false) }
                spare.size
            }
        }

        /** One that is being sealed at this moment is about to become a file that is used. */
        private fun filesIn(folder: String, nameOf: (Path) -> String): Map<String, Path> =
            fileSystem.listOrNull(directory / folder).orEmpty().filterNot { it.name.endsWith(SealingFileSystem.PARTIAL) }.associateBy(nameOf)

        /** Those of the files nothing in the document names, or in what undo would bring back. */
        private fun unreferenced(strokes: Map<String, Path>, assets: Map<String, Path>): Map<String, Path> {
            val spare = strokes - state.referencedStrokeDataIds() + (assets - state.referencedAssetNames() - storedThisSession)
            return if (spare.isEmpty()) spare else spare - document.undoManager.mentionedTexts(spare.keys)
        }

        /**
         * Says that [name], stored a moment ago, is not going to be used after all, so the next
         * garbage collection may take it - unless something else in the note refers to it.
         */
        fun giveUpAsset(name: String): Unit = lock.withNoteLock { storedThisSession -= name }

        /**
         * Stores [bytes] as an asset and returns the name to reference it by.
         *
         * The name is the SHA-256 of the content plus [extension], so the same photo added twice is
         * one file, and a file can be checked against its own name. Written and flushed before this
         * returns, which is what lets the caller put the name in an operation: the same ordering
         * rule as [writeStrokeData], for the same reason - a crash may leave an unreferenced file,
         * never a reference to nothing.
         */
        fun writeAsset(bytes: ByteArray, extension: String): String = lock.withNoteLock {
            check(!closed) { "note ${noteId.value} is closed" }
            val name = AssetNames.nameFor(bytes, extension)
            storedThisSession += name
            val path = directory / ASSETS_DIRECTORY / name
            if (!fileSystem.exists(path)) {
                path.parent?.let { fileSystem.createDirectories(it) }
                // Written beside and moved into place, so a crash cannot leave a half-written file
                // under the name of a whole one: the next write of the same bytes would trust it.
                val partial = directory / ASSETS_DIRECTORY / "$name.part"
                fileSystem.write(partial) { write(bytes) }
                fileSystem.atomicMove(partial, path)
            }
            name
        }

        /** The bytes of an asset, or [NoteNotFoundException] if the name is bad or the file gone. */
        fun readAsset(name: String): ByteArray = lock.withNoteLock {
            if (!AssetNames.isValid(name)) {
                throw NoteNotFoundException("'$name' is not a valid asset name")
            }
            val path = directory / ASSETS_DIRECTORY / name
            if (!fileSystem.exists(path)) {
                throw NoteNotFoundException("asset '$name' is missing from ${noteId.value}")
            }
            fileSystem.read(path) { readByteArray() }
        }

        /**
         * Where an asset lives on disk, for a consumer that needs a real file - Android's PDF
         * renderer takes a file descriptor. Validated like [readAsset], so a name from an imported
         * package cannot point outside `assets/`.
         *
         * Of a locked note it is an opened copy in the app's own storage, made now if there is none
         * yet and gone when the note is closed. For a large file that takes a while.
         */
        fun assetPath(name: String): Path {
            if (!AssetNames.isValid(name)) throw NoteNotFoundException("'$name' is not a valid asset name")
            val path = directory / ASSETS_DIRECTORY / name
            return if (locks.isLocked(noteId) && fileSystem.exists(path)) locks.openedCopy(noteId, path) else path
        }

        /** Locks this note with [key], from here on. What is there already is sealed by [settleLock]. */
        fun lockWith(key: NoteLockKey): Unit = lock.withNoteLock {
            check(!closed && !isReadOnly) { "note ${noteId.value} is not open" }
            settle()
            locks.lock(noteId, key)
            pack?.destroy()
            snapshot()
        }

        /** Takes the lock off. What is sealed is opened by [settleLock]. */
        fun removeLock(): Unit = lock.withNoteLock {
            check(!closed && !isReadOnly) { "note ${noteId.value} is not open" }
            locks.removeLock(noteId)
            snapshot()
        }

        /**
         * Seals the files a lock found here, or opens them when it was taken off. The note can be
         * worked in meanwhile. Cut short, it goes on from there the next time it is called.
         *
         * @param go is told how many files of how many are done, and answers whether to go on.
         * @return whether every file is now as it should be.
         */
        fun settleLock(go: (done: Int, of: Int) -> Boolean = { _, _ -> true }): Boolean = settling.withNoteLock {
            val asOf = locks.recordOf(noteId) ?: return@withNoteLock true
            if (asOf.state == LockState.SEALED || asOf.state == LockState.REMOVED) return@withNoteLock true
            // Locked on another device, and the password has not been given here. What is there cannot
            // be sealed yet, and must not be taken for sealed. From here on the key stays with the note.
            if (asOf.inForce && asOf.current?.let { locks.keyOf(noteId, it.keyName) } == null) return@withNoteLock false
            lock.withNoteLock {
                check(!closed && !isReadOnly) { "note ${noteId.value} is not open" }
                snapshot()
            }
            if (asOf.inForce) {
                pack?.destroy()
                removeDerived()
            }
            val (cutShort, files) = fileSystem.listRecursively(directory)
                // The journal went with the snapshot, and one begun since is as it should be.
                .filter { it.name != JOURNAL_FILE && fileSystem.metadataOrNull(it)?.isRegularFile == true }
                .partition { it.name.endsWith(SealingFileSystem.PARTIAL) }
            cutShort.forEach { fileSystem.delete(it, mustExist = false) }
            files.forEachIndexed { index, path ->
                if (!go(index, files.size)) return@withNoteLock false
                try {
                    locks.settle(path)
                } catch (gone: FileNotFoundException) {
                    // Collected as garbage since the list was made.
                    if (fileSystem.exists(path)) throw gone
                }
            }
            locks.settled(noteId, asOf)
            true
        }

        fun assetExists(name: String): Boolean =
            AssetNames.isValid(name) && fileSystem.exists(directory / ASSETS_DIRECTORY / name)

        override fun close(): Unit = lock.withNoteLock {
            // In one piece. Between the last snapshot and being closed the autosave of this note could get its turn, and
            // write its files while the note is already opened anew: over the new one's, and deleting its journal.
            if (closed) return
            // Snapshot before releasing the journal so the next open starts from a short journal.
            // One that was only looked at is in there as it is.
            if (!isReadOnly && (journal.transactionsAppended > 0 || savedEdit != lastEdit.atMillis)) runCatching { snapshot() }
            // Also when that failed. What cannot be put there now is, when the note is opened again.
            if (!isReadOnly) runCatching { settle() }
            journal.close()
            closed = true
            // More that was erased than is left.
            if (pack != null && pack.size > MANY && pack.size > 2 * state.totalStrokeCount()) pack.destroy() else pack?.close()
            locks.release(noteId)
        }

        /**
         * Releases file handles *without* snapshotting.
         *
         * Everything committed is already in the journal, so this loses nothing - the next open
         * simply replays more. Use it when the document should not be written back: after a failed
         * import, before discarding a conflicted copy, and in tests that model the process being
         * killed outright.
         */
        fun releaseWithoutSnapshot(): Unit = lock.withNoteLock {
            if (closed) return
            journal.close()
            closed = true
            pack?.close()
            locks.release(noteId)
        }

        companion object {
            private const val MANY = 500
            private const val STROKE_DATA_ID_LENGTH = 14

            /** Names come from other devices and become file names here. */
            fun isSafeStrokeId(dataId: String): Boolean =
                dataId.length in 1..64 && dataId.all { it in Base62.DIGITS || it == '-' || it == '_' }
        }
    }
}
