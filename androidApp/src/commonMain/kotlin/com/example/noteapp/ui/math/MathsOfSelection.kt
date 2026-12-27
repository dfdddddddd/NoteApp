package com.example.noteapp.ui.math

import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.MathsByAssistant
import com.example.noteapp.core.math.MathReading
import com.example.noteapp.core.math.NoteMaths
import com.example.noteapp.core.math.SignCorrection
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.Angles
import com.example.noteapp.core.math.check.ReadLine
import com.example.noteapp.core.math.check.Verdict
import com.example.noteapp.core.math.check.ReadWorking
import com.example.noteapp.core.math.check.SolvedStep
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.platform.ioDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What somebody wants to know about their working. */
enum class MathsAsked { CHECK, HINT, SOLUTION }

/** The answer to it. All of it is worked out on the device. */
data class MathsHelp(
    val asked: MathsAsked,
    /** Null while it is being worked out. */
    val lines: List<ReadLine>? = null,
    /** What to do next, from as far as it is right. */
    val hint: SolvedStep? = null,
    /** There is nothing left to do. */
    val isDone: Boolean = false,
    /** The whole way from the first line. Null when the app does not know it. */
    val solution: List<SolvedStep>? = null,
)

data class MathsState(
    val ink: List<InkStroke>,
    /** Null until it has been read, and when there is nothing in it that could be. */
    val reading: MathReading? = null,
    val busy: Boolean = true,
    /** Something went wrong, rather than that the writing could not be read. */
    val failed: Boolean = false,
    /** How much of this ink a person has already put right. */
    val corrected: Int = 0,
    val help: MathsHelp? = null,
    /** Whether there are angles in it, and which of the two choices is for them. */
    val angleUse: AngleUse = AngleUse.NONE,
    val angles: Angles = Angles(),
    /** The mistakes are shown on the page, and the sheet is out of the way. */
    val isOnPage: Boolean = false,
    /** Where it was read, when that was a language model's doing. */
    val readBy: String? = null,
    /** A language model has been asked, and has not answered. */
    val isAsking: Boolean = false,
    val askingFailed: AssistantFailed? = null,
    /** A language model was asked, and found nothing either. */
    val isNothingFound: Boolean = false,
) {
    val mistakes: List<ReadLine> get() = help?.lines.orEmpty().filter { it.check.verdict == Verdict.WRONG && it.marked.isNotEmpty() }
}

/**
 * The maths in some selected ink: read, shown, and put right. What is put right is kept with the note, by the strokes it
 * was said of, so it is there again however the equation is selected the next time.
 */
class MathsOfSelection(
    private val scope: CoroutineScope,
    private val read: suspend (List<InkStroke>, List<SignCorrection>) -> MathReading?,
    private val kept: Kept,
    private val files: CoroutineDispatcher = ioDispatcher.limitedParallelism(1),
    private val work: CoroutineDispatcher = Dispatchers.Default,
    /** What was chosen for angles, and where a new choice is kept. */
    private val angles: () -> Angles = { Angles() },
    private val onAngles: (Angles) -> Unit = {},
    private val other: OtherReader? = null,
) {
    /** A language model that reads it from a picture, when the app itself cannot. */
    interface OtherReader {
        /** Where it is, or null while none has been set up. */
        val place: String?
        /** [own] is what the app read. Throws [AssistantFailed]. */
        suspend fun read(ink: List<InkStroke>, own: MathReading?): MathReading?
    }
    val otherPlace: String? get() = other?.place

    interface Kept {
        fun load(): NoteMaths
        fun save(maths: NoteMaths)
    }

    private val _state = MutableStateFlow<MathsState?>(null)
    val state: StateFlow<MathsState?> = _state.asStateFlow()

    private var job: Job? = null
    private var helping: Job? = null
    private var maths: NoteMaths? = null

    fun open(ink: List<InkStroke>) {
        if (ink.isEmpty()) return
        maths = null
        _state.value = MathsState(ink, angles = angles())
        readAgain()
    }

    fun close() {
        helping?.cancel()
        job?.cancel()
        job = null
        _state.value = null
    }

    /** These strokes are this [sign]. */
    fun correct(strokeIds: List<String>, sign: String) {
        val now = _state.value ?: return
        // Which strokes are which sign is only a guess there, and not one to keep with the note.
        if (now.readBy != null) now.reading?.let { show(MathsByAssistant.corrected(it, strokeIds, sign), now.readBy) } else change { it.with(SignCorrection(strokeIds, sign)) }
    }

    /** Sends a picture of the ink to the language model that is set up. */
    fun readByOther() {
        val now = _state.value ?: return
        val (reader, place) = (other ?: return) to (other.place ?: return)
        job?.cancel()
        _state.update { it?.copy(isAsking = true, askingFailed = null, isNothingFound = false) }
        job = scope.launch {
            try {
                val found = reader.read(now.ink, now.reading)
                if (found == null) _state.update { it?.copy(isAsking = false, isNothingFound = true) } else show(found, place)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failed: AssistantFailed) {
                _state.update { it?.copy(isAsking = false, askingFailed = failed) }
            }
        }
    }

    private fun show(reading: MathReading, by: String?) {
        val asked = _state.value?.help?.asked
        helping?.cancel()
        _state.update { it?.copy(reading = reading, readBy = by, isAsking = false, busy = false, failed = false, help = null, angleUse = ReadWorking(reading).angleUse) }
        if (asked != null) help(asked)
    }

    /** These strokes are not one sign but several. */
    fun takeApart(strokeIds: List<String>) = change { it.with(SignCorrection(strokeIds, apart = true)) }

    /** These strokes are one sign, whichever that is. */
    fun putTogether(strokeIds: List<String>) = change { it.with(SignCorrection(strokeIds)) }

    /** As it was read, with nothing put right. */
    fun forget() { _state.value?.let { now -> if (now.readBy != null) readAgain() else change { it.without(now.ink.map(InkStroke::id)) } } }

    /** Asked for the same thing twice, it is put away. */
    fun ask(what: MathsAsked) {
        val now = _state.value ?: return
        helping?.cancel()
        if (now.help?.asked == what) _state.update { it?.copy(help = null) } else help(what)
    }

    /** Marks the mistakes on the page. Where there are none the sheet stays, and says what was found. */
    fun showOnPage() {
        if (_state.value?.help?.let { it.asked == MathsAsked.CHECK && it.lines != null } == true) putOnPage() else help(MathsAsked.CHECK, ::putOnPage)
    }
    private fun putOnPage() = _state.update { it?.copy(isOnPage = it.mistakes.isNotEmpty()) }

    /** From the marks to what there is to say of them. */
    fun backToSheet() = _state.update { it?.copy(isOnPage = false) }

    /** Degrees or radians, for this kind of maths from now on. */
    fun chooseUnit(unit: AngleUnit) {
        val now = _state.value ?: return
        val chosen = now.angles.with(now.angleUse, unit)
        if (chosen == now.angles) return
        _state.update { it?.copy(angles = chosen) }
        onAngles(chosen)
        now.help?.asked?.let { help(it) }
    }

    private fun help(what: MathsAsked, then: () -> Unit = {}) {
        helping?.cancel()
        val (reading, angles) = _state.value?.let { (it.reading ?: return) to it.angles } ?: return
        _state.update { it?.copy(help = MathsHelp(what)) }
        helping = scope.launch {
            val help = withContext(work) {
                val working = ReadWorking(reading, angles)
                // Working out the hint and the solution takes a moment, and is only for whoever asks.
                val more = if (what == MathsAsked.CHECK) null else working.help()
                MathsHelp(what, working.checked(), if (what == MathsAsked.HINT) more?.hint() else null, more?.isDone == true, if (what == MathsAsked.SOLUTION) more?.solution() else null)
            }
            _state.update { if (it?.reading === reading && it.angles == angles) it.copy(help = help) else it }
            then()
        }
    }

    private fun change(edit: (NoteMaths) -> NoteMaths) {
        // What is not known yet cannot be changed without losing what is kept.
        val changed = edit(maths ?: return)
        maths = changed
        scope.launch(files) { withContext(NonCancellable) { runCatching { kept.save(changed) } } }
        readAgain()
    }

    private fun readAgain() {
        job?.cancel()
        val ink = (_state.value ?: return).ink
        _state.update { it?.copy(busy = true, failed = false, readBy = null, isAsking = false, askingFailed = null, isNothingFound = false) }
        job = scope.launch {
            try {
                val all = maths ?: withContext(files) { kept.load() }.also { maths = it }
                val about = all.about(ink.map { it.id })
                val reading = read(ink, about)
                val use = reading?.let { withContext(work) { ReadWorking(it).angleUse } } ?: AngleUse.NONE
                val asked = _state.value?.help?.asked
                _state.update { it?.copy(reading = reading, busy = false, corrected = about.size, angleUse = use) }
                // What was put right may be what was wrong.
                if (asked != null) help(asked)
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (_: Exception) {
                _state.update { it?.copy(busy = false, failed = true) }
            }
        }
    }
}
