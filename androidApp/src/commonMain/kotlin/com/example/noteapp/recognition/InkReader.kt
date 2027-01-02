@file:OptIn(ExperimentalObjCName::class)

package com.example.noteapp.recognition

import com.example.noteapp.core.recognition.HandwritingRecognizer
import com.example.noteapp.core.recognition.RecognitionResult
import com.example.noteapp.core.recognition.StrokeGroup
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.experimental.ExperimentalObjCName
import kotlin.native.ObjCName
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * What reads handwriting on an iPad. In Swift, under `iosApp`, because Google's library is put into the Xcode project and not into
 * this part. It is called on the main thread, and calls back exactly once, on any thread.
 */
@ObjCName("InkReader", exact = true)
interface InkReader {
    fun isThere(language: String): Boolean

    fun fetch(language: String, done: (Boolean) -> Unit)

    fun delete(language: String, done: () -> Unit)

    /** [done] is given the readings, the likeliest first, or none and what went wrong. */
    fun read(line: InkLine, language: String, done: (readings: List<String>, trouble: String?) -> Unit)
}

/** One line of writing as Google's reader wants it on every device: its own corner as the origin, one clock running through it. */
@ObjCName("InkLine", exact = true)
class InkLine(group: StrokeGroup) {
    private val all = group.onOneClock()

    /** How big the writing is, which is how a reader tells a capital from a small letter. */
    val width: Float = group.bounds.width.coerceAtLeast(1f)
    val height: Float = group.bounds.height.coerceAtLeast(1f)

    val strokes: Int get() = all.size
    fun points(stroke: Int): Int = all[stroke].x.size
    fun x(stroke: Int, point: Int): Float = all[stroke].x[point]
    fun y(stroke: Int, point: Int): Float = all[stroke].y[point]
    fun millis(stroke: Int, point: Int): Long = all[stroke].timeMillis[point]
}

/** Lets the rest of the app read handwriting with an [InkReader]. */
class InkReaderRecognizer(
    private val reader: InkReader,
    private val main: CoroutineDispatcher = Dispatchers.Main,
) : HandwritingRecognizer, RecognitionModels {

    override suspend fun isDownloaded(tag: String): Boolean = withContext(main) { reader.isThere(tag) }

    override suspend fun isReady(language: String): Boolean = isDownloaded(language)

    override suspend fun download(tag: String): Boolean = answer { done -> reader.fetch(tag) { done(Result.success(it)) } }

    override suspend fun delete(tag: String) = answer { done -> reader.delete(tag) { done(Result.success(Unit)) } }

    override suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult? {
        val line = InkLine(group)
        val readings = answer<List<String>> { done ->
            reader.read(line, language) { readings, trouble ->
                done(if (trouble == null) Result.success(readings) else Result.failure(IllegalStateException(trouble)))
            }
        }
        return readings.firstOrNull()?.let { RecognitionResult(it, readings.drop(1)) }
    }

    private suspend fun <T> answer(ask: (done: (Result<T>) -> Unit) -> Unit): T = withContext(main) {
        suspendCancellableCoroutine { waiting -> ask { it.fold(waiting::resume, waiting::resumeWithException) } }
    }
}
