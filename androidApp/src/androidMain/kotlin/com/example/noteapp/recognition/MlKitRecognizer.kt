package com.example.noteapp.recognition

import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.RecognitionResult
import com.example.noteapp.core.recognition.StrokeGroup
import com.example.noteapp.language.AppLanguages
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.Ink
import com.google.mlkit.vision.digitalink.RecognitionContext
import com.google.mlkit.vision.digitalink.WritingArea
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Google's on-device handwriting recogniser (ML Kit Digital Ink Recognition).
 *
 * **Proprietary and unverified here.** The library is Google's, covered by the ML Kit terms, and it
 * needs Google Play services; this class is the only place the app touches it, behind
 * [HandwritingRecognizer], so a build without it is a matter of swapping this one file. What is
 * handed to the library is tested against the library's real classes; the reading itself is not,
 * because there is no device in the build environment and the model is a download from Google.
 *
 * Each language has its own model, fetched once (about 20 MB) and kept on the device; reading
 * handwriting afterwards sends nothing anywhere.
 */
class MlKitRecognizer : HandwritingRecognizer, RecognitionModels {

    private val manager get() = RemoteModelManager.getInstance()
    private val clients = HashMap<String, DigitalInkRecognizer>()

    private fun model(tag: String): DigitalInkRecognitionModel? = runCatching {
        DigitalInkRecognitionModel.builder(
            checkNotNull(DigitalInkRecognitionModelIdentifier.fromLanguageTag(tag)) { "no model for $tag" },
        ).build()
    }.getOrNull()

    override suspend fun isDownloaded(tag: String): Boolean {
        val model = model(tag) ?: return false
        return runCatching { manager.isModelDownloaded(model).await() }.getOrDefault(false)
    }

    override suspend fun isReady(language: String): Boolean = isDownloaded(language)

    override suspend fun download(tag: String): Boolean {
        val model = model(tag) ?: return false
        return runCatching {
            manager.download(model, DownloadConditions.Builder().build()).await()
            true
        }.getOrDefault(false)
    }

    override suspend fun delete(tag: String) {
        val model = model(tag) ?: return
        synchronized(clients) { clients.remove(tag)?.close() }
        runCatching { manager.deleteDownloadedModel(model).await() }
    }

    override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? {
        val client = client(language) ?: return null
        val candidates = client.recognize(inkOf(group), contextOf(group)).await().candidates.map { it.text }
        val best = candidates.firstOrNull() ?: return null
        return RecognitionResult(best, candidates.drop(1))
    }

    /** The line as the library wants it: its own corner as the origin, one clock running through it. */
    internal fun inkOf(group: StrokeGroup): Ink = Ink.builder().apply {
        for (stroke in group.onOneClock()) {
            addStroke(
                Ink.Stroke.builder().apply {
                    for (i in stroke.x.indices) {
                        addPoint(Ink.Point.create(stroke.x[i], stroke.y[i], stroke.timeMillis[i]))
                    }
                }.build(),
            )
        }
    }.build()

    /**
     * How big the writing is, which is how the library tells a capital from a small letter. It
     * expects the height of *one line*, and that is what a [StrokeGroup] is.
     *
     * The pre-context - what was written just before - is empty but must be **set**: the library
     * calls it optional and throws when it is left out.
     */
    internal fun contextOf(group: StrokeGroup): RecognitionContext = RecognitionContext.builder()
        .setPreContext("")
        .setWritingArea(WritingArea(group.bounds.width.coerceAtLeast(1f), group.bounds.height.coerceAtLeast(1f)))
        .build()

    private fun client(tag: String): DigitalInkRecognizer? = synchronized(clients) {
        clients[tag] ?: model(tag)?.let { m ->
            DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build()).also { clients[tag] = it }
        }
    }

    fun close() = synchronized(clients) {
        clients.values.forEach { runCatching { it.close() } }
        clients.clear()
    }
}

/** Waits for a Google Play services task without blocking a thread. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.cancel() }
}
