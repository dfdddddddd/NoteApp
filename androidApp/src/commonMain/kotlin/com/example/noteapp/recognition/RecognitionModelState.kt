package com.example.noteapp.recognition

import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ModelStatus { UNKNOWN, NOT_DOWNLOADED, DOWNLOADING, DOWNLOADED, FAILED }

/**
 * Which languages' models are on the device, for everything in the app that shows or needs one.
 *
 * One for the whole app: a download started in Settings goes on after Settings is closed, and the
 * library's search waits for the same one. A download is one at a time per language and its outcome
 * is shown - "failed" says no network or no Google Play services rather than leaving a switch that
 * is on and does nothing.
 *
 * @param mayDownloadUnasked whether a model may be fetched without anybody pressing a button: not
 *   over a connection that is paid for by the megabyte
 */
class RecognitionModelState(
    private val models: RecognitionModels,
    private val scope: CoroutineScope,
    private val languages: List<String> = RecognitionLanguages.SUPPORTED,
    private val mayDownloadUnasked: () -> Boolean = { true },
) {
    private val _statuses = MutableStateFlow(languages.associateWith { ModelStatus.UNKNOWN })
    val statuses: StateFlow<Map<String, ModelStatus>> = _statuses.asStateFlow()

    private val lock = Guard()
    private val downloads = HashMap<String, Deferred<Boolean>>()

    private fun set(tag: String, status: ModelStatus) = _statuses.update { it + (tag to status) }

    fun refresh() {
        scope.launch { languages.forEach { look(it) } }
    }

    private suspend fun look(tag: String): Boolean {
        val here = models.isDownloaded(tag)
        lock.hold {
            // A download underway knows better than an answer from before it finished, and why the
            // last one failed is worth more than that there is no model, which it implies.
            if (tag in downloads) return@hold
            if (here) set(tag, ModelStatus.DOWNLOADED)
            else if (_statuses.value[tag] != ModelStatus.FAILED) set(tag, ModelStatus.NOT_DOWNLOADED)
        }
        return here
    }

    /** Fetches the model because somebody asked for it. */
    fun download(tag: String) {
        if (_statuses.value[tag] == ModelStatus.DOWNLOADED) return
        begin(tag)
    }

    /** Fetches the model in the background if it is not here, when that costs nobody anything. */
    fun ensure(tag: String) {
        scope.launch { if (!look(tag) && mayDownloadUnasked()) begin(tag) }
    }

    /** Waits until the model is here, fetching it if need be. False when it cannot be had. */
    suspend fun obtain(tag: String): Boolean = look(tag) || begin(tag).await()

    private fun begin(tag: String): Deferred<Boolean> = lock.hold {
        downloads[tag]?.let { return it }
        set(tag, ModelStatus.DOWNLOADING)
        val download = scope.async(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            val here = models.download(tag)
            lock.hold {
                downloads.remove(tag)
                set(tag, if (here) ModelStatus.DOWNLOADED else ModelStatus.FAILED)
            }
            here
        }
        downloads[tag] = download
        download.start()
        download
    }

    fun delete(tag: String) {
        scope.launch {
            models.delete(tag)
            set(tag, ModelStatus.NOT_DOWNLOADED)
        }
    }
}
