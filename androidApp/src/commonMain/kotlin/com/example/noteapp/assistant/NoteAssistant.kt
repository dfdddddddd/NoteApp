package com.example.noteapp.assistant

import com.example.noteapp.core.assistant.AssistantAnswer
import com.example.noteapp.core.assistant.AssistantFailed
import com.example.noteapp.core.assistant.AssistantMaterial
import com.example.noteapp.core.assistant.AssistantTask
import com.example.noteapp.core.assistant.AssistantTasks
import com.example.noteapp.core.assistant.AssistantTrouble
import com.example.noteapp.core.assistant.WordProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What of a note a question is about. */
enum class AssistantAbout { SELECTION, PAGE, NOTE }

data class AssistantState(
    val about: AssistantAbout,
    /** What there is to choose from. */
    val choices: List<AssistantAbout>,
    /** Where it would go. */
    val place: String,
    /** Exactly what is sent with a question. Null while it is being made. */
    val material: AssistantMaterial? = null,
    val isEmpty: Boolean = false,
    val asked: AssistantTask? = null,
    val answer: AssistantAnswer? = null,
    val problem: WordProblem? = null,
    /** Asked for equations, it said something else. */
    val isNoProblem: Boolean = false,
    val failed: AssistantFailed? = null,
) {
    val isBusy: Boolean get() = asked != null && answer?.isDone != true && failed == null
    val isTooLong: Boolean get() = (material?.text?.length ?: 0) > AssistantTasks.LONGEST_TEXT
}

/** Questions about one note. Nothing leaves the device before [ask], and then what is in [AssistantState.material] and the question. */
class NoteAssistant(
    private val scope: CoroutineScope,
    private val service: AssistantService,
    private val material: suspend (AssistantAbout) -> AssistantMaterial?,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow<AssistantState?>(null)
    val state: StateFlow<AssistantState?> = _state.asStateFlow()
    private var preparing: Job? = null
    private var asking: Job? = null

    fun open(about: AssistantAbout, choices: List<AssistantAbout>) {
        close()
        _state.value = AssistantState(about, choices, service.plan.value.place)
        prepare(about)
    }

    fun close() {
        preparing?.cancel(); asking?.cancel()
        _state.value = null
    }

    /** An answer that is there stays: it is still about what it was about. */
    fun choose(about: AssistantAbout) {
        if (_state.value?.about == about) return
        asking?.cancel()
        _state.update { it?.copy(about = about, material = null, isEmpty = false, asked = null, answer = null, problem = null, isNoProblem = false, failed = null) }
        prepare(about)
    }

    private fun prepare(about: AssistantAbout) {
        preparing?.cancel()
        preparing = scope.launch {
            val made = try { material(about) } catch (stopped: CancellationException) { throw stopped } catch (_: Exception) { null }
            _state.update { if (it?.about == about) it.copy(material = made, isEmpty = made == null) else it }
        }
    }

    fun ask(task: AssistantTask, words: String = "") {
        val now = _state.value ?: return
        val about = now.material ?: return
        if (now.isTooLong || task == AssistantTask.ASK && words.isBlank()) return
        asking?.cancel()
        _state.update { it?.copy(asked = task, answer = null, problem = null, isNoProblem = false, failed = null) }
        asking = scope.launch {
            try {
                val assistant = service.ready() ?: throw AssistantFailed(AssistantTrouble.KEY)
                assistant.ask(AssistantTasks.question(task, about, words)).collect { answer ->
                    if (task != AssistantTask.WORD_PROBLEM) _state.update { it?.copy(answer = answer) }
                    else if (answer.isDone) {
                        val problem = withContext(work) { WordProblem.read(answer.text) }
                        _state.update { it?.copy(answer = answer, problem = problem, isNoProblem = problem == null) }
                    }
                }
            } catch (stopped: CancellationException) {
                throw stopped
            } catch (failed: AssistantFailed) {
                _state.update { it?.copy(failed = failed) }
            }
        }
    }

    /** What came so far is kept. */
    fun stop() {
        asking?.cancel()
        _state.update { now -> now?.answer?.takeIf { it.text.isNotEmpty() }?.let { now.copy(answer = it.copy(isDone = true, isCutOff = true)) } ?: now?.copy(asked = null, answer = null) }
    }
}
