package com.example.noteapp.core.sync

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.noteapp.core.FakeClock
import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.FolderId
import com.example.noteapp.core.common.Ids
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.addStroke
import com.example.noteapp.core.doc.pages
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.library.LibraryLookStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.PurgeLog
import com.example.noteapp.core.library.db.LibraryDatabase
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.core.lock.Vaults
import com.example.noteapp.core.lock.choosePassword
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.platform.JavaCrypto
import com.example.noteapp.core.platform.JavaDeflate
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath

/** A cloud in memory. Every device's [FakeStorage] is a view on one of these. */
class FakeCloud {
    val files = linkedMapOf<String, ByteString>()
    private val log = mutableListOf<String>()

    fun put(path: String, bytes: ByteString) { files[path] = bytes; log += path }
    fun remove(path: String) { if (files.remove(path) != null) log += path }

    fun since(cursor: String?): StorageChanges {
        val from = cursor?.toIntOrNull() ?: return StorageChanges(files.mapValues { it.value.size.toLong() }, emptySet(), "${log.size}", true)
        val touched = log.drop(from).toSet()
        return StorageChanges(
            files = touched.filter { it in files }.associateWith { files.getValue(it).size.toLong() },
            removed = touched.filterTo(mutableSetOf()) { it !in files },
            cursor = "${log.size}",
            isEverything = false,
        )
    }
}

class FakeStorage(val cloud: FakeCloud, private val fileSystem: FileSystem) : SyncStorage {
    var reads = 0
    var writes = mutableListOf<String>()

    /** Called before (`false`) and after (`true`) each call that does something; may throw. */
    var step: (what: String, done: Boolean) -> Unit = { _, _ -> }

    private fun <T> stepped(what: String, block: () -> T): T {
        step(what, false)
        return block().also { step(what, true) }
    }

    override suspend fun changes(cursor: String?) = stepped("changes") { cloud.since(cursor) }

    override suspend fun read(path: String, into: Path) = stepped("read $path") {
        val bytes = cloud.files[path] ?: throw SyncProblem.Gone(path)
        reads += 1
        fileSystem.write(into) { write(bytes) }
        Unit
    }

    override suspend fun write(path: String, from: Path) = stepped("write $path") {
        writes += path
        cloud.put(path, fileSystem.read(from) { readByteString() })
    }

    override suspend fun delete(path: String) = stepped("delete $path") { cloud.remove(path) }
}

/** One tablet or phone: its own files, its own library, the same cloud. */
class Device(
    val actor: ActorId,
    cloud: FakeCloud,
    private val scope: CoroutineScope,
    val clock: FakeClock,
    seed: Int = actor.value.hashCode(),
    /** Another storage than the cloud in memory, made on this device's files. */
    otherStorage: ((FileSystem) -> SyncStorage)? = null,
) {
    val files = newFakeFileSystem()
    val storage = FakeStorage(cloud, files)
    private val used: SyncStorage = otherStorage?.invoke(files) ?: storage
    val random = Random(seed)
    val removed = mutableListOf<NoteId>()

    private val root = "/library".toPath()
    private val private = "/private".toPath()

    var memory = SyncMemory(files, private / "sync.json")
        private set
    var store = newStore()
        private set
    val purges = PurgeLog(files, private / "purged.txt")
    var driver = newDriver()
        private set
    var repository = newRepository()
        private set
    var look = newLook()
        private set
    var sessions = newSessions()
        private set
    var engine = newEngine()
        private set

    val locks get() = store.locks

    private fun newStore() = NoteStore(
        files, root, clock, JavaDeflate, random, clockFloor = { memory.clockFloor(it) },
        locks = NoteLocks(files, root, JavaCrypto, Vaults(JavaCrypto, rounds = 3)),
        newInk = private / "new-ink",
    )
    private fun newDriver() = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { LibraryDatabase.Schema.create(it) }
    private fun newRepository() = LibraryRepository(LibraryDatabase(driver), clock, random, purges)
    private fun newLook() = LibraryLookStore(files, root / "library-look.json").also { it.load() }
    private fun newSessions() = NoteSessions(store, clock, { actor }, scope)

    private fun newEngine(): SyncEngine {
        memory.about("someone")
        val scratch = private / "scratch"
        val library = LibrarySync(
            repository, look, purges, store, sessions, used, memory, files, private / "library.json", scratch,
            JavaDeflate, clock, { actor }, random, onRemoved = { removed += it },
        )
        val notes = NoteSync(
            store, sessions, used, memory, files, scratch, JavaDeflate, { actor }, random,
        )
        return SyncEngine(store, used, memory, notes, library, files, clock)
    }

    /** The app was killed and started again: only what is in files, and the database, is left. */
    fun restart() {
        memory = SyncMemory(files, private / "sync.json")
        store = newStore()
        look = newLook()
        sessions = newSessions()
        engine = newEngine()
    }

    /** The database went, as it does when it is found damaged. The notes are found again. */
    fun loseDatabase() {
        driver.close()
        driver = newDriver()
        repository = newRepository()
        store.listNoteIds().forEach { repository.registerNote(store.readManifest(it)) }
        restart()
    }

    fun loseMemory() {
        files.delete(private / "sync.json")
        restart()
    }

    suspend fun sync(allowance: NetworkAllowance = NetworkAllowance.EVERYTHING): SyncReport {
        clock.advance(1_000)
        return engine.run(allowance)
    }

    fun newNote(title: String, folder: FolderId? = null): NoteId {
        clock.advance(10)
        val id = Ids.note(random)
        store.create(id, actor, title).close()
        repository.registerNote(store.readManifest(id), folder)
        return id
    }

    suspend fun edit(id: NoteId, block: NoteStore.OpenNote.() -> Unit) {
        clock.advance(10)
        sessions.withNote(id) { it.block() }
        repository.registerNote(store.readManifest(id))
    }

    /** Locks [id], choosing the password first if there is none yet. */
    suspend fun lock(id: NoteId, password: String = "pass") {
        if (!locks.hasPassword) locks.choosePassword(password, RecoveryWords.Language.ENGLISH, clock.nowMillis())
        sessions.withNote(id) { it.lockWith(locks.newKey()!!); it.settleLock() }
    }

    suspend fun removeLock(id: NoteId) = sessions.withNote(id) { it.removeLock(); it.settleLock(); Unit }

    suspend fun draw(id: NoteId) = edit(id) { drawStroke(random) }

    suspend fun <T> look(id: NoteId, block: NoteStore.OpenNote.() -> T): T = sessions.withNote(id) { it.block() }

    suspend fun contentHash(id: NoteId): Long = look(id) { state.contentHash() }

    fun deleteForever(id: NoteId) {
        store.deleteNoteDirectory(id)
        repository.deleteNoteRow(id)
    }
}

fun NoteStore.OpenNote.drawStroke(random: Random): ObjectId {
    val points = StrokePoints(
        x = FloatArray(12) { 40f + it * 3f + random.nextFloat() },
        y = FloatArray(12) { 60f + it * 2f + random.nextFloat() },
    )
    val data = writeStrokeData(points)
    return document.addStroke(state.pages().first(), data, BrushSpec(), points.bounds())
}

fun ByteArray.sha(): String = toByteString().sha256().hex()
