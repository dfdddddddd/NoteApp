package com.example.noteapp.ui.lock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.language.appText
import com.example.noteapp.language.presentLanguage
import com.example.noteapp.language.reason
import com.example.noteapp.lock.FingerprintLock
import com.example.noteapp.lock.KeyCipher
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is asked at the moment, one thing after another. */
sealed interface LockStep {
    /** [toOpen] a note, rather than to change something about the lock. */
    data class Password(val toOpen: Boolean, val wrong: Boolean = false, val busy: Boolean = false, val fingerprint: Boolean = false) : LockStep

    /** The recovery code, instead of the password. */
    data class Code(val problem: String? = null, val busy: Boolean = false) : LockStep

    /** Choosing a password: the [first] one, or another. */
    data class NewPassword(val first: Boolean, val busy: Boolean = false) : LockStep

    data class ShowCode(val words: List<String>) : LockStep

    /** Two of the words, to see that they have been written down. [places] count from 0. */
    data class CheckCode(val words: List<String>, val places: List<Int>, val wrong: Boolean = false) : LockStep

    data class Working(val locking: Boolean, val done: Int = 0, val of: Int = 0) : LockStep
}

/** A fingerprint to be read, so that [cipher] can be used: to open notes, or [toTurnOn] opening them that way. */
class FingerprintAsk(val cipher: KeyCipher, val toTurnOn: Boolean)

/**
 * The questions around locked notes, whichever screen they come up on: the password, the first
 * password with its recovery code, and what follows once they are answered.
 */
class LockViewModel(
    private val locking: NoteLocking,
    private val fingerprint: FingerprintLock? = null,
    private val random: Random = Random.Default,
    /** Working out a key takes most of a second, on purpose. */
    private val work: CoroutineScope? = null,
) : ViewModel() {
    private val _step = MutableStateFlow<LockStep?>(null)
    val step: StateFlow<LockStep?> = _step.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _reading = MutableStateFlow<FingerprintAsk?>(null)

    /** The fingerprint that is asked for now, over [step] or by itself. */
    val reading: StateFlow<FingerprintAsk?> = _reading.asStateFlow()

    /** Whether a fingerprint opens locked notes. */
    val fingerprintOn: StateFlow<Boolean> = fingerprint?.isOn ?: MutableStateFlow(false)

    /** Moves whenever [isLocked] or [canOpen] may answer differently. */
    val changes: StateFlow<Int> get() = locking.changes
    val hasPassword: Boolean get() = locking.hasPassword
    val isUnlocked: Boolean get() = locking.isUnlocked

    fun isLocked(id: NoteId): Boolean = locking.isLocked(id)
    fun canOpen(id: NoteId): Boolean = locking.canOpen(id)

    /** The note the password is asked for, when it is for one. */
    private var note: NoteId? = null
    private var then: () -> Unit = {}
    private var prepared: NoteLocks.Prepared? = null

    /** Does [then] with [id], once the password has been given if it is needed. */
    fun withOpen(id: NoteId, then: () -> Unit) {
        if (locking.canOpen(id)) return then()
        ask(id, toOpen = true, then = then)
        readFingerprint()
    }

    fun lock(id: NoteId) = when {
        !locking.hasPassword -> {
            then = { put(id, lock = true) }
            _step.value = LockStep.NewPassword(first = true)
        }
        !locking.isUnlocked -> {
            ask(null, toOpen = false, fingerprint = fingerprintOn.value) { put(id, lock = true) }
            readFingerprint()
        }
        else -> put(id, lock = true)
    }

    fun removeLock(id: NoteId) = withOpen(id) { put(id, lock = false) }

    /**
     * Asked for even when notes are open: whoever holds the tablet now need not be who opened them.
     * And the password itself, not a fingerprint: it is what the notes in the cloud are safe behind.
     */
    fun changePassword() = ask(null, toOpen = false) {
        then = {}
        _step.value = LockStep.NewPassword(first = false)
    }

    fun newCode() = ask(null, toOpen = false) { showCode { locking.prepareCode(language()) } }

    fun lockNow() = locking.lockNow()

    private fun ask(id: NoteId?, toOpen: Boolean, fingerprint: Boolean = toOpen && fingerprintOn.value, then: () -> Unit) {
        note = id
        this.then = then
        _step.value = LockStep.Password(toOpen, fingerprint = fingerprint)
    }

    fun dismiss() {
        if (_step.value is LockStep.Working) return
        _step.value = null
        _reading.value = null
        prepared = null
        then = {}
    }

    fun dismissMessage() { _message.value = null }

    // -------------------------------------------------------------- the answers

    fun password(typed: String) {
        val asked = _step.value as? LockStep.Password ?: return
        if (asked.busy || typed.isEmpty()) return
        _step.value = asked.copy(busy = true, wrong = false)
        slowly(
            { locking.unlock(typed, note) },
            { right -> if (right) goOn() else _step.value = asked.copy(wrong = true, busy = false) },
        )
    }

    // ---------------------------------------------------------- the fingerprint

    /** Instead of the password that is being asked for. */
    fun readFingerprint() {
        val keys = fingerprint ?: return
        val asked = _step.value as? LockStep.Password ?: return
        if (!asked.fingerprint || asked.busy) return
        slowly({ keys.toOpen() }) { cipher ->
            val now = _step.value as? LockStep.Password ?: return@slowly
            if (cipher != null) { _reading.value = FingerprintAsk(cipher, toTurnOn = false); return@slowly }
            _step.value = now.copy(fingerprint = false)
            _message.value = appText(Res.string.lock_fingerprint_changed)
        }
    }

    /** Needs the password: a fingerprint must not let in whoever happens to hold a tablet with open notes. */
    fun turnOnFingerprint() {
        val keys = fingerprint ?: return
        ask(null, toOpen = false) { slowly({ keys.toClose() }) { _reading.value = FingerprintAsk(it, toTurnOn = true) } }
    }

    fun turnOffFingerprint() { fingerprint?.turnOff() }

    /** [problem] is null when it was read, and empty when the person did not want it to be. */
    fun fingerprintRead(ask: FingerprintAsk, problem: String?) {
        if (_reading.value !== ask) return
        _reading.value = null
        val keys = fingerprint ?: return
        if (problem != null) {
            if (ask.toTurnOn) keys.turnOff()
            if (problem.isNotEmpty()) _message.value = problem
            return
        }
        if (ask.toTurnOn) {
            slowly({ locking.unlockedKeys().also { check(it.isNotEmpty()) }.let { keys.close(ask.cipher, it) } }) {
                _message.value = appText(Res.string.lock_fingerprint_is_on)
            }
            return
        }
        val asked = _step.value as? LockStep.Password ?: return
        _step.value = asked.copy(busy = true, wrong = false)
        slowly({ runCatching { locking.unlockWithKeys(keys.open(ask.cipher), note) }.getOrDefault(false) }) { right ->
            if (right) return@slowly goOn()
            // Locked with a password that came from another device after this was turned on.
            _step.value = asked.copy(busy = false, fingerprint = false)
            _message.value = appText(Res.string.lock_fingerprint_not_this)
        }
    }

    fun forgotten() { _step.value = LockStep.Code() }

    fun code(typed: String) {
        val asked = _step.value as? LockStep.Code ?: return
        if (asked.busy) return
        val entropy = when (val read = RecoveryWords.read(typed)) {
            is RecoveryWords.Reading.Good -> read.entropy
            is RecoveryWords.Reading.WrongCount -> return problem(appText(Res.string.lock_code_count, read.count))
            is RecoveryWords.Reading.UnknownWord -> return problem(appText(Res.string.lock_code_unknown, read.word))
            RecoveryWords.Reading.DoesNotAddUp -> return problem(appText(Res.string.lock_code_does_not_add_up))
        }
        _step.value = LockStep.Code(busy = true)
        slowly({ locking.unlockWithCode(entropy, note) }) { right ->
            // The password was forgotten, so another is chosen before anything else.
            if (right) _step.value = LockStep.NewPassword(first = false) else problem(appText(Res.string.lock_code_of_something_else))
        }
    }

    private fun problem(text: String) { _step.value = LockStep.Code(problem = text) }

    fun newPassword(typed: String) {
        val asked = _step.value as? LockStep.NewPassword ?: return
        if (asked.busy || typed.length < LEAST_LENGTH) return
        _step.value = asked.copy(busy = true)
        if (asked.first) return showCode { locking.preparePassword(typed, language()) }
        slowly({ locking.changePassword(typed) }) {
            _message.value = appText(Res.string.lock_password_changed)
            goOn()
        }
    }

    private fun showCode(make: () -> NoteLocks.Prepared) = slowly(make) {
        prepared = it
        _step.value = LockStep.ShowCode(it.words)
    }

    /** The code has been written down, so it is said. */
    fun codeKept() {
        val words = prepared?.words ?: return
        _step.value = LockStep.CheckCode(words, words.indices.shuffled(random).take(2).sorted())
    }

    fun showCodeAgain() { prepared?.let { _step.value = LockStep.ShowCode(it.words) } }

    fun words(first: String, second: String) {
        val asked = _step.value as? LockStep.CheckCode ?: return
        val right = listOf(first, second).zip(asked.places).all { (typed, place) -> RecoveryWords.split(typed).singleOrNull() == asked.words[place] }
        if (!right) { _step.value = asked.copy(wrong = true); return }
        val new = prepared ?: return
        slowly({ locking.keep(new) }) {
            _message.value = appText(Res.string.lock_code_kept)
            goOn()
        }
    }

    private fun goOn() {
        val next = then
        _step.value = null
        prepared = null
        then = {}
        next()
    }

    private fun put(id: NoteId, lock: Boolean) {
        _step.value = LockStep.Working(lock)
        val progress = { done: Int, of: Int ->
            _step.update { if (it is LockStep.Working) it.copy(done = done, of = of) else it }
        }
        scope.launch {
            val failure = try {
                if (lock) locking.lock(id, progress) else locking.removeLock(id, progress)
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error
            }
            _step.value = null
            _message.value = when {
                failure != null -> appText(Res.string.lock_failed, failure.reason())
                lock -> appText(Res.string.lock_locked)
                else -> appText(Res.string.lock_removed)
            }
        }
    }

    private val scope get() = work ?: viewModelScope

    private fun <T> slowly(work: () -> T, then: (T) -> Unit) {
        scope.launch {
            val result = try {
                withContext(Dispatchers.Default) { work() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // The app was left and came back, so the password has to be given anew.
                _message.value = if (error is NoteLockedException || error is IllegalStateException) appText(Res.string.lock_start_again) else appText(Res.string.lock_failed, error.reason())
                dismiss()
                return@launch
            }
            then(result)
        }
    }

    private fun language() = RecoveryWords.Language.of(presentLanguage())

    companion object {
        const val LEAST_LENGTH = 6

        /** One that somebody who has the files could find by trying them all. */
        fun isWeak(password: String): Boolean = password.length < 10 || password.all { it.isDigit() } || password.toSet().size < 5
    }
}
