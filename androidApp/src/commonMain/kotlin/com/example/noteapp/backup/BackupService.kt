package com.example.noteapp.backup

import com.example.noteapp.core.backup.BackupCopy
import com.example.noteapp.core.backup.BackupEngine
import com.example.noteapp.core.backup.BackupMemory
import com.example.noteapp.core.backup.BackupReport
import com.example.noteapp.core.backup.BroughtBack
import com.example.noteapp.core.backup.KeptNote
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.sync.CloudProvider
import com.example.noteapp.sync.Connection
import com.example.noteapp.sync.NasProvider
import com.example.noteapp.sync.SignInAnswer
import com.example.noteapp.sync.SignInStep
import com.example.noteapp.sync.SyncService
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.SyncWaiting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BackupStatus(
    val service: CloudService = CloudService.NONE,
    val user: CloudUser? = null,
    val running: Boolean = false,
    val waiting: SyncWaiting? = null,
    val waitingFiles: Int = 0,
    val lockedNotes: Int = 0,
    /** Notes that were written in since they were copied a few minutes ago. */
    val putOff: Int = 0,
    val trouble: SyncTrouble? = null,
    /** When every note of this device was last known to be in the backup as it was then. */
    val lastGoodMillis: Long? = null,
    val signingIn: Boolean = false,
    val signInTrouble: SyncTrouble? = null,
) {
    val isOn: Boolean get() = service != CloudService.NONE
}

/**
 * Decides when to copy the notes to the second place, and says how it is going.
 *
 * It has its own sign-in, its own memory and its own runs, and shares nothing with sync that could
 * go wrong for both.
 */
class BackupService(
    val providers: List<CloudProvider>,
    private val settings: SettingsStore,
    private val memory: BackupMemory,
    private val engineFor: (SyncStorage) -> BackupEngine,
    /** Where sync keeps the notes now, if it is on. */
    private val syncPlace: () -> Pair<CloudService, CloudUser>?,
    private val connection: () -> Connection,
    /** After a note came back, for everything that wants to know of a new note. */
    private val onBroughtBack: (NoteId) -> Unit,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = ::nowMillis,
) {
    private val guard = Guard()
    private val state = MutableStateFlow(BackupStatus())
    val status: StateFlow<BackupStatus> = state.asStateFlow()

    private var run: Job? = null

    /** What is to be done after the run under way, or null for nothing: whether all of it. */
    private var wanted: Boolean? = null
    private var regular: Job? = null
    private var notBefore = 0L
    private var engine: Pair<CloudProvider, BackupEngine>? = null
    private var signing: Job? = null

    init { refreshStatus() }

    private fun current(): CloudProvider? = providers.find { it.service == settings.current.sync.backup && it.isAvailable }

    private fun CloudProvider.key(): String = "$service:${user.value?.id}"

    private fun refreshStatus() {
        val provider = current()
        val good = memory.content.lastGoodMillis.takeIf { provider != null && memory.content.account == provider.key() }
        state.update {
            if (it.service == (provider?.service ?: CloudService.NONE) && it.user == provider?.user?.value) it.copy(lastGoodMillis = good)
            else BackupStatus(provider?.service ?: CloudService.NONE, provider?.user?.value, lastGoodMillis = good, signingIn = it.signingIn)
        }
    }

    /**
     * Copies what is new. With [all] also what was copied only a few minutes ago: the person asked ([byPerson]), or is leaving.
     * Null when there is no backup.
     */
    fun request(all: Boolean = false, byPerson: Boolean = false): Job? {
        guard.hold {
            if (current() == null) return null
            if (byPerson) notBefore = 0L
            wanted = wanted == true || all
            return run?.takeIf { it.isActive } ?: scope.launch {
                while (true) runOnce(next() ?: break)
            }.also { run = it }
        }
    }

    private fun next(): Boolean? {
        guard.hold { return wanted.also { wanted = null; if (it == null) run = null } }
    }

    fun appShown() {
        guard.hold {
            regular?.cancel()
            regular = scope.launch {
                // Sync goes first: it is what somebody who opens the app waits for.
                delay(AFTER_START_MILLIS)
                while (true) { request(); delay(EVERY_MILLIS) }
            }
        }
    }

    fun appHidden() {
        guard.hold { regular?.cancel(); regular = null }
    }

    fun connectionChanged() {
        val now = state.value
        if (now.waiting == SyncWaiting.CONNECTION || now.waiting == SyncWaiting.WIFI || now.waitingFiles > 0) request()
    }

    private fun isWhereSyncIs(provider: CloudProvider): Boolean {
        val (service, user) = syncPlace() ?: return false
        val own = provider.user.value ?: return false
        if (service != provider.service) return false
        // One folder on a NAS is one place, whoever the person is there.
        return if (service == CloudService.NAS) user.label == own.label else user.id == own.id
    }

    private fun engine(provider: CloudProvider): BackupEngine {
        memory.about(provider.key())
        return guard.hold { engine?.takeIf { it.first === provider }?.second ?: engineFor(provider.storage()).also { engine = provider to it } }
    }

    private suspend fun runOnce(all: Boolean) {
        val provider = current() ?: return
        refreshStatus()
        if (provider.user.value == null) return state.update { it.copy(trouble = SyncTrouble.SignIn) }
        if (isWhereSyncIs(provider)) return state.update { it.copy(trouble = SyncTrouble.SamePlace) }
        val now = connection()
        val allowance = settings.current.sync.network.allowance(now.connected, now.metered)
            ?: return state.update { it.copy(waiting = if (now.connected) SyncWaiting.WIFI else SyncWaiting.CONNECTION) }
        if (nowMillis() < notBefore) return

        state.update { it.copy(running = true, waiting = null) }
        try {
            val report = engine(provider).run(allowance, all)
            (report.stoppedBy as? SyncProblem.TryLater)?.let { notBefore = nowMillis() + it.seconds * 1000 }
            state.update {
                it.copy(
                    waiting = when (report.stoppedBy) {
                        is SyncProblem.Offline -> SyncWaiting.CONNECTION
                        is SyncProblem.TryLater -> SyncWaiting.SERVICE
                        else -> null
                    },
                    waitingFiles = report.waitingFiles, lockedNotes = report.locked.size, putOff = report.putOff,
                    trouble = troubleOf(report), lastGoodMillis = memory.content.lastGoodMillis,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.update { it.copy(trouble = SyncService.troubleOf(failure)) }
        } finally {
            state.update { it.copy(running = false) }
        }
    }

    private fun troubleOf(report: BackupReport): SyncTrouble? {
        val whole = report.troubles.firstOrNull { it.note == null || (it.cause as? SyncProblem)?.stopsEverything == true }
        return if (whole != null) SyncService.troubleOf(whole.cause) else report.troubles.size.takeIf { it > 0 }?.let(SyncTrouble::SomeNotes)
    }

    // ------------------------------------------------------------- where it is

    val nas: NasProvider? get() = providers.firstNotNullOfOrNull { it as? NasProvider }

    /** As `SyncService.signIn`. */
    fun signIn(service: CloudService, ask: (SignInStep.Ask) -> Unit): Job = signing(service) { provider ->
        when (val step = provider.signIn()) {
            SignInStep.Done -> signedIn(provider)
            SignInStep.Cancelled -> Unit
            is SignInStep.Ask -> withContext(Dispatchers.Main) { ask(step) }
        }
    }

    fun finishSignIn(service: CloudService, answer: SignInAnswer?): Job = signing(service) { provider ->
        if (provider.finishSignIn(answer)) signedIn(provider)
    }

    fun connectNas(account: NasAccount): Job = signing(CloudService.NAS) { provider ->
        (provider as NasProvider).connect(account)
        signedIn(provider)
    }

    fun cancelSignIn() { signing?.cancel() }
    fun forgetSignInTrouble() = state.update { it.copy(signInTrouble = null) }

    private fun signing(service: CloudService, block: suspend (CloudProvider) -> Unit): Job = scope.launch {
        state.update { it.copy(signingIn = true, signInTrouble = null) }
        try {
            block(providers.first { it.service == service })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.update { it.copy(signInTrouble = SyncService.signInTroubleOf(service, failure)) }
        } finally {
            state.update { it.copy(signingIn = false) }
        }
    }.also { signing = it }

    private suspend fun signedIn(provider: CloudProvider) {
        if (isWhereSyncIs(provider)) {
            leave(provider)
            return state.update { it.copy(signInTrouble = SyncTrouble.SamePlace) }
        }
        stopRun()
        settings.update { it.copy(sync = it.sync.copy(backup = provider.service)) }
        notBefore = 0L
        guard.hold { engine = null }
        state.update { it.copy(trouble = null, waiting = null) }
        refreshStatus()
        request()
    }

    private suspend fun stopRun() {
        val running = guard.hold { wanted = null; run }
        running?.cancel()
        running?.join()
    }

    private suspend fun leave(provider: CloudProvider) {
        stopRun()
        settings.update { it.copy(sync = it.sync.copy(backup = CloudService.NONE)) }
        provider.signOut()
        guard.hold { engine = null }
        refreshStatus()
    }

    /** No more copies are made. Those that are there stay there. */
    suspend fun stop() { current()?.let { leave(it) } }

    // --------------------------------------------------------- what is in it

    private fun engineNow(): BackupEngine = engine(current()?.takeIf { it.user.value != null } ?: throw SyncProblem.SignInNeeded())

    /** Every note there is a copy of, from any device. Throws when the place cannot be reached. */
    suspend fun notes(): List<KeptNote> = scope.async { engineNow().notes() }.await()

    /** Not in the screen's own scope: a note that is on its way back arrives though the settings were left. */
    suspend fun bringBack(kept: KeptNote, copy: BackupCopy, titleOfCopy: (String) -> String): BroughtBack =
        scope.async { engineNow().bringBack(kept, copy, titleOfCopy).also { onBroughtBack(it.id) } }.await()

    suspend fun forget(kept: KeptNote) = scope.async { engineNow().forget(kept) }.await()

    private companion object {
        const val AFTER_START_MILLIS = 20_000L
        const val EVERY_MILLIS = 5 * 60 * 1000L
    }
}
