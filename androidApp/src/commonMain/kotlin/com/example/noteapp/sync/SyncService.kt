package com.example.noteapp.sync

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.sync.NewerSegmentException
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncEngine
import com.example.noteapp.core.sync.SyncMemory
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncReport
import com.example.noteapp.core.sync.SyncStorage
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.nowMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the person needs to be told, in the order of what they can do about it. */
sealed interface SyncTrouble {
    data object SignIn : SyncTrouble
    data object StorageFull : SyncTrouble
    data object NewerApp : SyncTrouble
    data object NotRegistered : SyncTrouble
    data object NotAllowed : SyncTrouble
    data object NoBrowser : SyncTrouble

    /** Only worth saying to someone who is waiting for an answer: signing in. */
    data object Offline : SyncTrouble

    /** Some notes could not be synced; the others were. */
    data class SomeNotes(val count: Int) : SyncTrouble

    /** A NAS did not take the name or the password. */
    data object WrongPassword : SyncTrouble

    /** Nothing answers at the address of a NAS. */
    data object NoAnswer : SyncTrouble

    /** The backup would be where sync keeps the notes already. */
    data object SamePlace : SyncTrouble

    /** Something about the person's own server that only they can put right. */
    data class Server(val fault: ServerFault, val detail: String = "") : SyncTrouble
    data class Said(val message: String) : SyncTrouble
}

enum class SyncWaiting { CONNECTION, WIFI, SERVICE }

data class SyncStatus(
    val service: CloudService = CloudService.NONE,
    val user: CloudUser? = null,
    val running: Boolean = false,
    /** Why nothing is happening, when that is nobody's fault. */
    val waiting: SyncWaiting? = null,
    val waitingFiles: Int = 0,
    val trouble: SyncTrouble? = null,
    val troubledNotes: Set<NoteId> = emptySet(),
    /** When everything was last in step. */
    val lastGoodMillis: Long? = null,
    /** Moves with every run, for whoever shows something that is worked out from sync's memory. */
    val runs: Int = 0,
    val signingIn: Boolean = false,
    val signInTrouble: SyncTrouble? = null,
) {
    val isOn: Boolean get() = service != CloudService.NONE
}

enum class NoteMark { WAITING, TROUBLE }

data class Connection(val connected: Boolean, val metered: Boolean)

/**
 * Decides when to sync, and says how it is going.
 *
 * Runs never overlap. A request during a run means one more after it, however many there were for
 * the same thing: everything, or one note.
 */
class SyncService(
    val providers: List<CloudProvider>,
    private val settings: SettingsStore,
    private val memory: SyncMemory,
    /** Given the storage, and whom to tell of a note that was deleted on another device. */
    private val engineFor: (SyncStorage, (NoteId) -> Unit) -> SyncEngine,
    private val connection: () -> Connection,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = ::nowMillis,
) {
    private val guard = Guard()
    private val state = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = state.asStateFlow()

    private val finished = MutableSharedFlow<SyncReport>(extraBufferCapacity = 4)

    /** After each run, for the library to look again. */
    val reports: SharedFlow<SyncReport> = finished.asSharedFlow()

    private val gone = MutableSharedFlow<NoteId>(extraBufferCapacity = 64)

    /** Notes that were deleted on another device, and so here. */
    val removed: SharedFlow<NoteId> = gone.asSharedFlow()

    /** Something to run for, and where to say how it went. */
    private class Wish(val only: NoteId?) {
        val outcome = CompletableDeferred<SyncStatus>()
    }

    private var run: Job? = null
    private val wishes = ArrayDeque<Wish>()
    private var regular: Job? = null
    private var notBefore = 0L

    /** What the run under way, or the last one, came to; null when it never got that far. */
    private var lastReport: SyncReport? = null
    private var engine: Pair<CloudProvider, SyncEngine>? = null

    init {
        refreshStatus()
    }

    private fun current(): CloudProvider? = providers.find { it.service == settings.current.sync.service && it.isAvailable }

    private fun refreshStatus() {
        val provider = current()
        state.update {
            val same = it.service == (provider?.service ?: CloudService.NONE) && it.user == provider?.user?.value
            if (same) it.copy(lastGoodMillis = memory.content.lastRunMillis)
            else SyncStatus(
                service = provider?.service ?: CloudService.NONE,
                user = provider?.user?.value,
                lastGoodMillis = memory.content.lastRunMillis.takeIf { provider != null && memory.content.account == provider.key() },
                runs = it.runs + 1,
            )
        }
    }

    private fun CloudProvider.key(): String = "$service:${user.value?.id}"

    /** [byPerson]: asked for with the button, so not put off because the service wanted a pause. */
    fun request(byPerson: Boolean = false): Job? {
        guard.hold {
            return wish(null, byPerson)?.first
        }
    }

    /**
     * Asked for by the person: syncs everything, or [only] one note, and answers how that went.
     * Null when sync is off.
     */
    suspend fun now(only: NoteId? = null): SyncStatus? = wish(only, byPerson = true)?.second?.outcome?.await()

    private fun wish(only: NoteId?, byPerson: Boolean): Pair<Job, Wish>? {
        guard.hold {
            if (current() == null) return null
            if (byPerson) notBefore = 0L
            val wish = wishes.find { it.only == only } ?: Wish(only).also { wishes += it }
            val job = run?.takeIf { it.isActive } ?: scope.launch {
                while (true) {
                    val next = nextWish() ?: break
                    try { runOnce(next.only) } finally { next.outcome.complete(outcome(next.only)) }
                }
            }.also { run = it }
            return job to wish
        }
    }

    /** One note first: somebody is waiting for it, and it is quick. */
    private fun nextWish(): Wish? {
        guard.hold {
            val next = wishes.find { it.only != null } ?: wishes.firstOrNull()
            if (next == null) run = null else wishes.remove(next)
            return next
        }
    }

    /** How the run that just ended went, for whoever asked for [only] that note. */
    private fun outcome(only: NoteId?): SyncStatus {
        val now = state.value
        if (only == null) return now
        // It never began. What was wrong with some notes earlier is not why.
        val report = lastReport ?: return if (now.waiting != null && now.trouble is SyncTrouble.SomeNotes) now.copy(trouble = null) else now
        return now.copy(trouble = troubleOf(report), waitingFiles = report.waitingFiles, lastGoodMillis = nowMillis())
    }

    /** While the app is on screen: now, and every few minutes for what others wrote. */
    fun appShown() {
        guard.hold {
            regular?.cancel()
            regular = scope.launch {
                while (true) {
                    request()
                    delay(EVERY_MILLIS)
                }
            }
        }
    }

    fun appHidden() {
        guard.hold {
            regular?.cancel()
            regular = null
        }
    }

    /** The connection came back or changed to another kind. */
    fun connectionChanged() {
        val now = state.value
        if (now.waiting == SyncWaiting.CONNECTION || now.waiting == SyncWaiting.WIFI || now.waitingFiles > 0) request()
    }

    /**
     * Signs in to [service], asking the person through [ask] when they have to be.
     *
     * Not in the screen's own scope: the answer comes from another app's window, and what follows
     * it must not be lost because the settings were left meanwhile.
     */
    fun signIn(service: CloudService, ask: (SignInStep.Ask) -> Unit): Job = signing(service) { provider ->
        when (val step = provider.signIn()) {
            SignInStep.Done -> signedIn(provider)
            SignInStep.Cancelled -> Unit
            is SignInStep.Ask -> withContext(Dispatchers.Main) { ask(step) }
        }
    }

    /** The NAS that can be connected to with [connectNas], where there is such a thing. */
    val nas: NasProvider? get() = providers.firstNotNullOfOrNull { it as? NasProvider }

    fun connectNas(account: NasAccount): Job = signing(CloudService.NAS) { provider ->
        (provider as NasProvider).connect(account)
        signedIn(provider)
    }

    /** What went wrong while signing in was read, and is over. */
    fun forgetSignInTrouble() = state.update { it.copy(signInTrouble = null) }

    fun finishSignIn(service: CloudService, answer: SignInAnswer?): Job = signing(service) { provider ->
        if (provider.finishSignIn(answer)) signedIn(provider)
    }

    /** Stops waiting for an answer that will not come, because the browser was closed. */
    fun cancelSignIn() { signing?.cancel() }

    private var signing: Job? = null

    private fun signing(service: CloudService, block: suspend (CloudProvider) -> Unit): Job = scope.launch {
        val provider = providers.first { it.service == service }
        state.update { it.copy(signingIn = true, signInTrouble = null) }
        try {
            block(provider)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            state.update { it.copy(signInTrouble = signInTroubleOf(service, failure)) }
        } finally {
            state.update { it.copy(signingIn = false) }
        }
    }.also { signing = it }

    private suspend fun signedIn(provider: CloudProvider) {
        settings.update { it.copy(sync = it.sync.copy(service = provider.service)) }
        notBefore = 0L
        engine = null
        refreshStatus()
        request()
    }

    /** Stops syncing. Nothing is removed on either side. */
    suspend fun signOut() {
        val provider = current() ?: return
        guard.hold {
            // Whoever waits for one that will not come is told how things are instead.
            wishes.forEach { it.outcome.complete(state.value) }
            wishes.clear()
            run
        }?.let { it.cancel(); it.join() }
        settings.update { it.copy(sync = it.sync.copy(service = CloudService.NONE)) }
        provider.signOut()
        engine = null
        refreshStatus()
    }

    fun markOf(note: NoteEntry): NoteMark? {
        val now = state.value
        return when {
            !now.isOn || note.isTrashed -> null
            note.id in now.troubledNotes -> NoteMark.TROUBLE
            memory.content.inStep[note.id.value] == note.modifiedAtMillis -> null
            else -> NoteMark.WAITING
        }
    }

    private suspend fun runOnce(only: NoteId?) {
        lastReport = null
        val provider = current() ?: return
        refreshStatus()
        if (provider.user.value == null) {
            state.update { it.copy(trouble = SyncTrouble.SignIn, running = false) }
            return
        }
        val now = connection()
        val allowance = settings.current.sync.network.allowance(now.connected, now.metered)
        if (allowance == null) {
            state.update { it.copy(waiting = if (now.connected) SyncWaiting.WIFI else SyncWaiting.CONNECTION) }
            return
        }
        if (nowMillis() < notBefore) return

        state.update { it.copy(running = true, waiting = null) }
        try {
            memory.about(provider.key())
            val engine = engine?.takeIf { it.first === provider }?.second ?: engineFor(provider.storage()) { gone.tryEmit(it) }.also { engine = provider to it }
            val report = engine.run(allowance, only)
            lastReport = report
            (report.stoppedBy as? SyncProblem.TryLater)?.let { notBefore = nowMillis() + it.seconds * 1000 }
            state.update {
                val troubledNow = report.troubles.filter { t -> (t.cause as? SyncProblem)?.stopsEverything != true }.mapNotNullTo(mutableSetOf()) { t -> t.note }
                // A run for one note has nothing to say about the others: what was wrong with them still is.
                val troubled = if (only == null) troubledNow else it.troubledNotes - only + troubledNow
                it.copy(
                    waiting = when (report.stoppedBy) {
                        is SyncProblem.Offline -> SyncWaiting.CONNECTION
                        is SyncProblem.TryLater -> SyncWaiting.SERVICE
                        else -> null
                    },
                    waitingFiles = if (only == null) report.waitingFiles else maxOf(it.waitingFiles, report.waitingFiles),
                    trouble = troubleOf(report).let { trouble ->
                        when {
                            only == null || trouble != null && trouble !is SyncTrouble.SomeNotes -> trouble
                            troubled.isEmpty() -> null
                            it.trouble == SyncTrouble.NewerApp && troubled != troubledNow -> SyncTrouble.NewerApp
                            else -> SyncTrouble.SomeNotes(troubled.size)
                        }
                    },
                    troubledNotes = troubled,
                    lastGoodMillis = memory.content.lastRunMillis,
                )
            }
            finished.tryEmit(report)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // The engine reports what goes wrong inside it; this is for what goes wrong around it.
            state.update { it.copy(trouble = troubleOf(failure)) }
        } finally {
            state.update { it.copy(running = false, runs = it.runs + 1) }
        }
    }

    private fun troubleOf(report: SyncReport): SyncTrouble? {
        val causes = report.troubles.map { it.cause }
        report.troubles.firstOrNull { it.note == null }?.cause?.let { first -> troubleOf(first)?.let { return it } }
        return when {
            causes.any { it is SyncProblem.SignInNeeded } -> SyncTrouble.SignIn
            causes.any { it is SyncProblem.StorageFull } -> SyncTrouble.StorageFull
            causes.any { it is SyncProblem.ServerNotReady } -> troubleOf(causes.first { it is SyncProblem.ServerNotReady })
            causes.any { it is NewerSegmentException } -> SyncTrouble.NewerApp
            else -> report.troubles.count { it.note != null && (it.cause as? SyncProblem)?.stopsEverything != true }.takeIf { it > 0 }?.let(SyncTrouble::SomeNotes)
        }
    }

    companion object {
        const val EVERY_MILLIS = 3 * 60 * 1000L

        /** The same for somebody who is waiting to be signed in, and for whom nothing passes by itself. */
        fun signInTroubleOf(service: CloudService, failure: Exception): SyncTrouble? {
            val isNas = service == CloudService.NAS
            return when (failure) {
                is SyncProblem.Offline -> if (isNas) SyncTrouble.NoAnswer else SyncTrouble.Offline
                is SyncProblem.TryLater -> if (isNas) SyncTrouble.NoAnswer else null
                is SyncProblem.SignInNeeded -> if (isNas) SyncTrouble.WrongPassword else SyncTrouble.SignIn
                else -> troubleOf(failure)
            }
        }

        /** Null for what passes by itself. */
        fun troubleOf(cause: Exception): SyncTrouble? = when (cause) {
            is SyncProblem.Offline, is SyncProblem.TryLater -> null
            is SyncProblem.SignInNeeded -> SyncTrouble.SignIn
            is SyncProblem.StorageFull -> SyncTrouble.StorageFull
            is SyncProblem.ServerNotReady -> SyncTrouble.Server(cause.fault, cause.detail)
            is NewerSegmentException -> SyncTrouble.NewerApp
            is AppNotRegistered -> SyncTrouble.NotRegistered
            is NotAllowed -> SyncTrouble.NotAllowed
            is NoBrowser -> SyncTrouble.NoBrowser
            else -> SyncTrouble.Said(cause.message ?: cause.toString())
        }
    }
}
