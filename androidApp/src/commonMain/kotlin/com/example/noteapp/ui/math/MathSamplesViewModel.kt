package com.example.noteapp.ui.math

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.noteapp.core.math.MathPrompt
import com.example.noteapp.core.math.MathPrompts
import com.example.noteapp.core.math.MathSampleStore
import com.example.noteapp.core.recognition.InkStroke
import com.example.noteapp.platform.ioDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MathSamplesState(
    val index: Int = 0,
    /** What is on the paper now, in dp. */
    val strokes: List<InkStroke> = emptyList(),
    val written: Set<String> = emptySet(),
    val loading: Boolean = true,
    /** Something could not be kept: what it says is for the person. */
    val problem: String? = null,
) {
    val prompt: MathPrompt get() = MathPrompts.ALL[index]

    /** With what is on the paper now, kept already or not. */
    val done: Int get() = (written - prompt.id).size + if (strokes.isEmpty()) 0 else 1
}

/** Goes through the equations to be written. What is on the paper is kept as soon as it is left, in whichever way. */
class MathSamplesViewModel(
    private val store: MathSampleStore,
    /** One at a time, so that what is loaded is never older than what was saved. */
    private val files: CoroutineDispatcher = ioDispatcher.limitedParallelism(1),
) : ViewModel() {
    private val _state = MutableStateFlow(MathSamplesState())
    val state: StateFlow<MathSamplesState> = _state.asStateFlow()

    /** Whether the paper differs from what is kept. */
    private var changed = false

    init {
        viewModelScope.launch {
            val written = withContext(files) { store.written() }
            val first = MathPrompts.ALL.indexOfFirst { it.id !in written }
            show(if (first < 0) 0 else first, written)
        }
    }

    fun add(stroke: InkStroke) = paper { it + stroke }
    fun undo() = paper { it.dropLast(1) }
    fun clear() = paper { emptyList() }

    private fun paper(change: (List<InkStroke>) -> List<InkStroke>) {
        if (_state.value.loading) return
        changed = true
        _state.update { it.copy(strokes = change(it.strokes)) }
    }

    fun next() = go(1)
    fun previous() = go(-1)

    private fun go(by: Int) {
        val now = _state.value
        val to = now.index + by
        if (now.loading || to !in MathPrompts.ALL.indices) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            if (keep(now)) show(to, _state.value.written) else _state.update { it.copy(loading = false) }
        }
    }

    /** Called when the screen is left, in any way. */
    fun keepNow() {
        val now = _state.value
        if (!now.loading) viewModelScope.launch { keep(now) }
    }

    private suspend fun show(index: Int, written: Set<String>) {
        val strokes = withContext(files) { store.load(MathPrompts.ALL[index]) }?.ink().orEmpty()
        changed = false
        _state.value = MathSamplesState(index, strokes, written, loading = false)
    }

    private suspend fun keep(now: MathSamplesState): Boolean {
        if (!changed) return true
        changed = false
        val failure = withContext(files + NonCancellable) { runCatching { store.save(now.prompt, now.strokes) }.exceptionOrNull() }
        if (failure != null) changed = true
        _state.update {
            it.copy(
                written = if (failure != null) it.written else if (now.strokes.isEmpty()) it.written - now.prompt.id else it.written + now.prompt.id,
                problem = failure?.let { error -> error.message ?: error.toString() },
            )
        }
        return failure == null
    }

    fun dismissProblem() = _state.update { it.copy(problem = null) }

    /** All that was written, as the text of one file. */
    suspend fun file(): ByteArray {
        keep(_state.value)
        return withContext(files) { store.export().encodeToByteArray() }
    }

    fun deleteAll() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            withContext(files) { runCatching { store.deleteAll() } }
            show(0, withContext(files) { store.written() })
        }
    }
}
