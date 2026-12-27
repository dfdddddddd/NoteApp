package com.example.noteapp.recognition

import com.example.noteapp.core.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** What can be said about handwriting being searchable, and in which language. */
data class HandwritingSearch(val status: Status, val language: String) {
    enum class Status {
        /** Read in the background, or nothing is known against it yet. */
        READING,

        /** The language's model is on its way. */
        GETTING_MODEL,

        /** The language's model is not here and nothing is fetching it. */
        NO_MODEL,

        /** Read only when asked to. */
        ONLY_WHEN_ASKED,
    }
}

/**
 * Whether handwriting is being read, and if not why not - for the places that would otherwise just
 * find nothing and leave somebody wondering.
 */
class HandwritingReadiness(
    private val settings: StateFlow<AppSettings>,
    private val models: RecognitionModelState,
) {
    val state: Flow<HandwritingSearch> = combine(settings, models.statuses) { now, statuses ->
        val status = when {
            now.readHandwritingOnlyWhenAsked -> HandwritingSearch.Status.ONLY_WHEN_ASKED
            else -> when (statuses[now.recognitionLanguage]) {
                ModelStatus.DOWNLOADING -> HandwritingSearch.Status.GETTING_MODEL
                ModelStatus.NOT_DOWNLOADED, ModelStatus.FAILED -> HandwritingSearch.Status.NO_MODEL
                else -> HandwritingSearch.Status.READING
            }
        }
        HandwritingSearch(status, now.recognitionLanguage)
    }.distinctUntilChanged()

    val language: String get() = settings.value.recognitionLanguage

    /** Gets the model if handwriting is read in the background and it costs nobody anything. */
    fun prepare() {
        if (!settings.value.readHandwritingOnlyWhenAsked) models.ensure(language)
    }

    /** Fetches the language's model because somebody pressed a button. */
    fun download() = models.download(language)

    /** Waits for the language's model, fetching it if need be; false when it cannot be had. */
    suspend fun obtain(): Boolean = models.obtain(language)
}
