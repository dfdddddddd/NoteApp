package com.example.noteapp.sync

import android.content.Intent
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import okio.ByteString
import okio.FileSystem
import okio.Path

/** A cloud held in memory, for several devices to share. */
class MapStorage(private val files: MutableMap<String, ByteString> = ConcurrentHashMap()) : SyncStorage {
    /** Runs at the start of every run; throwing from it is the service failing. */
    var onRun: suspend () -> Unit = {}
    /** Before a file is stored; throwing from it is that one file failing. */
    var onWrite: (String) -> Unit = {}
    val runs = AtomicInteger()
    var trustsCursors = false
    val paths: Set<String> get() = files.keys.toSet()
    private val inside = AtomicInteger()

    @Volatile var overlapped = false

    override suspend fun changes(cursor: String?): StorageChanges {
        runs.incrementAndGet()
        if (inside.incrementAndGet() > 1) overlapped = true
        try { onRun() } finally { inside.decrementAndGet() }
        // Like a real one, it only tells somebody who has a cursor what is new since: here, nothing.
        if (cursor != null && trustsCursors) return StorageChanges(emptyMap(), emptySet(), cursor, isEverything = false)
        return StorageChanges(files.mapValues { it.value.size.toLong() }, emptySet(), "now", isEverything = true)
    }

    override suspend fun read(path: String, into: Path) {
        val bytes = files[path] ?: throw SyncProblem.Gone(path)
        FileSystem.SYSTEM.write(into) { write(bytes) }
    }

    override suspend fun write(path: String, from: Path) { onWrite(path); files[path] = FileSystem.SYSTEM.read(from) { readByteString() } }
    override suspend fun delete(path: String) { files.remove(path) }

    /** The same files, seen from another device. */
    fun alsoFor() = MapStorage(files)
}

class FakeCloudProvider(var cloud: MapStorage, signedInAs: String? = "me") : CloudProvider {
    override val service = CloudService.GOOGLE_DRIVE
    override val user = MutableStateFlow(signedInAs?.let { CloudUser(it, "$it@example.com") })
    var next: suspend () -> SignInStep = { user.value = CloudUser("me", "me@example.com"); SignInStep.Done }
    var answer: () -> Boolean = { user.value = CloudUser("me", "me@example.com"); true }

    override suspend fun signIn(): SignInStep = next()
    override suspend fun finishSignIn(answer: Intent?): Boolean = this.answer()
    override suspend fun signOut() { user.value = null }
    var broken: Exception? = null
    override fun storage(): SyncStorage = broken?.let { throw it } ?: cloud
}
