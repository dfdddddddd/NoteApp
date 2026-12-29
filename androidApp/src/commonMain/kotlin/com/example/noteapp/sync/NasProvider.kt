package com.example.noteapp.sync

import com.example.noteapp.core.common.Base62
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.core.sync.cloud.WebDavPlace
import com.example.noteapp.core.sync.cloud.WebDavStorage
import com.example.noteapp.core.sync.cloud.WebDavUser
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.together.KeptSecret
import io.ktor.client.HttpClient
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

/** A way to one server. */
interface NasLine : AutoCloseable {
    /** Must not follow a server that sends it elsewhere: it would take the password along. */
    val client: HttpClient

    /** The fingerprint of the certificate that was turned down since this was last asked, if one was. */
    fun takeTurnedDown(): String?
}

fun interface NasLines {
    /**
     * Trusts what the system trusts, and besides that the one certificate with the fingerprint [agreed]:
     * a NAS makes its own, which nobody but the person can vouch for.
     */
    fun to(agreed: String?): NasLine
}

/** A NAS, or another server of the person's own. There is nobody to ask who they are: they type it in. */
class NasProvider(
    private val lines: NasLines,
    private val secret: KeptSecret,
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val nowMillis: () -> Long = ::nowMillis,
) : CloudProvider {
    override val service = CloudService.NAS

    @Volatile private var kept: NasAccount? = runCatching { secret.get() }.getOrNull()?.let(NasAccount::from)
    @Volatile private var line: NasLine? = null
    @Volatile private var refusedAt: Long? = null
    private val state = MutableStateFlow(kept?.let(::userOf))
    override val user: StateFlow<CloudUser?> = state.asStateFlow()

    /** What was typed the last time, to begin with when it is asked for again. */
    val last: NasAccount? get() = kept

    /**
     * Tries out [typed] and keeps it when all is well. Until then everything stays as it was.
     * An empty password stands for the one that is kept, if it is for the same person on the same server.
     */
    suspend fun connect(typed: NasAccount) = withContext(ioDispatcher) {
        val before = kept
        val same = before != null && before.user == typed.user && before.address == typed.address
        val account = typed.copy(
            password = typed.password.ifEmpty { before?.password?.takeIf { same }.orEmpty() },
            device = Base62.random(DEVICE_LENGTH, Random.Default),
        )
        // Said before anything is sent anywhere.
        WebDavPlace.of(account.address, account.folder)
        val fresh = lines.to(account.certificate)
        try {
            storageOn(fresh, account).prepare(scratch)
            secret.put(account.toText())
        } catch (failure: Throwable) {
            fresh.close()
            throw failure
        }
        kept = account
        refusedAt = null
        // The one from before is left to end by itself: a run may still be sending over it.
        line = fresh
        state.value = userOf(account)
    }

    /** All of it happens in [connect]. */
    override suspend fun signIn(): SignInStep = SignInStep.Cancelled
    override suspend fun finishSignIn(answer: SignInAnswer?): Boolean = false

    override suspend fun signOut() {
        withContext(ioDispatcher) { secret.put(null) }
        kept = null
        line?.close()
        line = null
        state.value = null
    }

    override fun storage(): SyncStorage {
        val account = kept ?: throw SyncProblem.SignInNeeded()
        return Careful(storageOn(line ?: lines.to(account.certificate).also { line = it }, account))
    }

    private fun storageOn(line: NasLine, account: NasAccount) = WebDavStorage(
        line.client, WebDavPlace.of(account.address, account.folder), WebDavUser(account.user, account.password),
        fileSystem, account.device, nowMillis,
        whyBroken = { line.takeTurnedDown()?.let { SyncProblem.ServerNotReady(ServerFault.CERTIFICATE, it) } },
    )

    /** Many a NAS shuts out for good who comes with a wrong password too often. The app comes every three minutes. */
    private inner class Careful(private val storage: SyncStorage) : SyncStorage by storage {
        override suspend fun changes(cursor: String?): StorageChanges {
            refusedAt?.let { if (nowMillis() - it in 0 until PAUSE_MILLIS) throw SyncProblem.SignInNeeded() }
            return try {
                storage.changes(cursor).also { refusedAt = null }
            } catch (refused: SyncProblem.SignInNeeded) {
                refusedAt = nowMillis()
                throw refused
            }
        }
    }

    private fun userOf(account: NasAccount): CloudUser? = runCatching {
        val place = WebDavPlace.of(account.address, account.folder)
        CloudUser("${account.user}@${place.folderAddress()}", (listOf(place.base.host) + place.folder).joinToString("/"))
    }.getOrNull()

    private companion object {
        const val DEVICE_LENGTH = 12
        const val PAUSE_MILLIS = 15 * 60 * 1000L
    }
}
