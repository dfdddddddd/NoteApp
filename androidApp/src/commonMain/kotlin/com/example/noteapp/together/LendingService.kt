package com.example.noteapp.together

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.live.DeviceMessage
import com.example.noteapp.core.live.KnownDevice
import com.example.noteapp.core.live.LiveConnector
import com.example.noteapp.core.live.LiveInvite
import com.example.noteapp.core.live.LiveSession
import com.example.noteapp.core.live.MeetingKey
import com.example.noteapp.core.live.NoteAccess
import com.example.noteapp.core.lock.Crypto
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path

/** Somebody who is looking at the notes of this device. */
data class Visit(val deviceId: String, val name: String, /** What they have open. */ val notes: List<OpenNote> = emptyList()) {
    data class OpenNote(val id: NoteId, val title: String, val mayEdit: Boolean)
}

/**
 * Lends the notes of this device to remembered ones, as far as its owner allows.
 *
 * What is allowed is looked up here, each time and for each change that comes, never at the other end. A locked note is
 * as good as not there.
 */
class LendingService(
    private val book: TogetherBook,
    private val store: NoteStore,
    private val sessions: NoteSessions,
    private val repository: LibraryRepository,
    private val crypto: Crypto,
    private val connector: LiveConnector,
    private val fileSystem: FileSystem,
    private val scratch: Path,
    private val scope: CoroutineScope,
    /** Before a note can be changed from outside, and after. */
    private val before: suspend (NoteId) -> Unit = {},
    private val after: suspend (NoteId) -> Unit = {},
) : DeviceTalks {
    private class Loan(val talk: DeviceTalk, val note: NoteId, val secret: String, var mayEdit: Boolean) { lateinit var job: Job }

    private val guard = Guard()
    private val looking = LinkedHashSet<DeviceTalk>()
    private val loans = ArrayList<Loan>()
    /** What each was told last. */
    private val told = HashMap<DeviceTalk, NoteAccess>()

    private val current = MutableStateFlow<List<Visit>>(emptyList())
    /** Who is looking at this moment. */
    val visits: StateFlow<List<Visit>> = current.asStateFlow()

    init {
        scope.launch { book.content.map { it.devices.map { one -> one.id to one.access } to it.rules }.distinctUntilChanged().collect { settle() } }
    }

    private fun device(id: String): KnownDevice? = book.content.value.devices.firstOrNull { it.id == id }
    private fun access(id: String): NoteAccess = device(id)?.access ?: NoteAccess.NOTHING
    private fun mayEdit(deviceId: String, note: NoteId): Boolean = device(deviceId)?.let(book.ruleFor(note)::allows) == true
    private fun isLendable(note: NoteId): Boolean =
        !store.locks.isLocked(note) && store.exists(note) && store.hasContents(note) && repository.note(note)?.let { !it.isTrashed && !it.locked } == true

    override suspend fun met(talk: DeviceTalk) {
        val access = access(talk.deviceId)
        guard.hold { told[talk] = access }
        talk.say(DeviceMessage.Access(access))
    }

    override fun over(talk: DeviceTalk) {
        val gone = guard.hold {
            told -= talk
            looking -= talk
            loans.filter { it.talk === talk }.also { loans -= it.toSet() }
        }
        gone.forEach { it.job.cancel() }
        show()
    }

    override suspend fun said(talk: DeviceTalk, message: DeviceMessage) {
        when (message) {
            DeviceMessage.Look -> {
                if (access(talk.deviceId) == NoteAccess.NOTHING) return talk.say(DeviceMessage.Access(NoteAccess.NOTHING))
                guard.hold { looking += talk }
                show()
                talk.say(shelfFor(talk.deviceId))
            }
            DeviceMessage.Leave -> { guard.hold { looking -= talk }; show() }
            is DeviceMessage.Open -> lend(talk, message.note)
            is DeviceMessage.Returned -> {
                guard.hold { loans.filter { it.talk === talk && it.note.value == message.note }.also { loans -= it.toSet() } }.forEach { it.job.cancel() }
                show()
            }
            else -> Unit
        }
    }

    private fun shelfFor(deviceId: String): DeviceMessage.Shelf {
        val folders = repository.allFolders().filterNot { it.isTrashed }
        val notes = repository.allNotes().filter { isLendable(it.id) }
        return DeviceMessage.Shelf(
            folders.map { DeviceMessage.Shelf.Folder(it.id.value, it.name, it.parentId?.value) },
            notes.map { DeviceMessage.Shelf.Note(it.id.value, it.title, it.folderId?.value, it.modifiedAtMillis, mayEdit(deviceId, it.id)) },
        )
    }

    private suspend fun lend(talk: DeviceTalk, asked: String) {
        val note = runCatching { NoteId(asked).also { store.noteDirectory(it) } }.getOrNull()
        if (note == null || access(talk.deviceId) == NoteAccess.NOTHING || !isLendable(note)) return talk.say(DeviceMessage.Withheld(asked))
        val loan = Loan(talk, note, MeetingKey.newSecret(crypto), mayEdit(talk.deviceId, note))
        val old = guard.hold {
            loans.filter { it.talk === talk && it.note == note }.also { loans -= it.toSet(); loans += loan; loan.job = scope.launch(start = CoroutineStart.LAZY) { run(loan) } }
        }
        old.forEach { it.job.cancel() }
        loan.job.start()
        show()
        talk.say(DeviceMessage.Lent(asked, loan.secret, loan.mayEdit))
        // What is allowed may have changed since it was looked up.
        settle()
    }

    private suspend fun run(loan: Loan) {
        val live = LiveSession(
            LiveInvite(loan.talk.server, loan.note, loan.secret), book.content.value.name.ifBlank { "?" }, store, sessions, crypto, connector, fileSystem,
            scratch / "lent-${loan.secret}", mayChange = { mayEdit(loan.talk.deviceId, loan.note) },
        )
        var canChange = false
        try {
            if (loan.mayEdit) { canChange = true; runCatching { before(loan.note) } }
            live.run()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: NoteLockedException) {
            withhold(loan)
        } catch (_: Exception) {
            withhold(loan)
        } finally {
            if (canChange || loan.mayEdit) withContext(NonCancellable) { runCatching { after(loan.note) } }
        }
    }

    private suspend fun withhold(loan: Loan) {
        guard.hold { loans -= loan }
        show()
        loan.talk.say(DeviceMessage.Withheld(loan.note.value))
    }

    /** Has what is going on follow the settings. */
    private suspend fun settle() {
        val news = guard.hold {
            told.keys.filter { told[it] != access(it.deviceId) }.map { talk -> talk to access(talk.deviceId).also { told[talk] = it } }
        }
        for ((talk, access) in news) {
            if (access == NoteAccess.NOTHING) guard.hold { looking -= talk }
            talk.say(DeviceMessage.Access(access))
        }
        for (loan in guard.hold { loans.toList() }) {
            if (access(loan.talk.deviceId) == NoteAccess.NOTHING) { loan.job.cancel(); withhold(loan); continue }
            val may = mayEdit(loan.talk.deviceId, loan.note)
            if (may == loan.mayEdit) continue
            if (may) runCatching { before(loan.note) }
            loan.mayEdit = may
            loan.talk.say(DeviceMessage.Lent(loan.note.value, loan.secret, may))
        }
        show()
    }

    private fun show() {
        current.value = guard.hold {
            (looking + loans.map { it.talk }).distinctBy { it.deviceId }.mapNotNull { talk ->
                val device = device(talk.deviceId) ?: return@mapNotNull null
                Visit(device.id, device.name, loans.filter { it.talk.deviceId == device.id }.map { Visit.OpenNote(it.note, repository.note(it.note)?.title.orEmpty(), it.mayEdit) })
            }
        }
    }
}
