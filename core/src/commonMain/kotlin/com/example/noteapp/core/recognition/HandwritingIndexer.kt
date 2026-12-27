package com.example.noteapp.core.recognition

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Brings a note's recognised handwriting up to date, reading only what changed.
 *
 * Recognition is the slow, battery-hungry step, and most of a note has not changed since it was
 * last read. Each block of writing is remembered with a *stamp* of the strokes and language it was
 * read from; when the strokes are regrouped, a group whose stamp matches a stored block keeps that
 * block's reading, and only the groups that are new or changed are sent to the recogniser.
 *
 * Nothing here can lose a reading by failing: a group the recogniser cannot read, or throws on, is
 * left out of the new result, and everything else still lands.
 */
object HandwritingIndexer {

    class Outcome(
        val recognition: NoteRecognition,
        /** Groups sent to the recogniser this time. */
        val recognised: Int,
        /** Groups whose earlier reading was kept. */
        val reused: Int,
        /** Groups the recogniser could not read. */
        val unreadable: Int,
        /** Of those, the ones it *failed* on rather than found nothing in: worth trying again. */
        val failed: Int = 0,
    )

    /** One page's writing: enough to know whether it changed, and how to get it if it did. */
    class PageInk(
        val id: String,
        /** Changes whenever anything about the page's writing does. See [pageStampOf]. */
        val stamp: String,
        /** Loads the writing. Called only when the page has to be read. */
        val load: suspend () -> Ink,
    ) {
        /**
         * @param strokes the writing strokes in the order they were written (no highlighter)
         * @param isWhole false when some of them could not be loaded, and may be there next time
         */
        class Ink(val strokes: List<InkStroke>, val isWhole: Boolean = true)
    }

    /**
     * @param previous what was read last time, or null for a first reading
     * @param beforeEach called before every line that has to be read: where a caller can wait for
     *   the pen to be put down, or give up by being cancelled
     * @param onProgress called with what is known so far after each page that had something to
     *   read, so that a long first reading cut short does not start again from nothing
     * @param equations reads what may be maths once more, as maths
     */
    suspend fun update(
        pages: List<PageInk>,
        previous: NoteRecognition?,
        recognizer: HandwritingRecognizer,
        language: String,
        beforeEach: suspend () -> Unit = {},
        onProgress: suspend (NoteRecognition) -> Unit = {},
        /** Null where maths is not read. */
        equations: EquationReader? = null,
    ): Outcome {
        var recognised = 0
        var reused = 0
        var unreadable = 0
        var failed = 0
        val read = LinkedHashMap<String, List<RecognisedBlock>>()
        val maths = LinkedHashMap<String, List<RecognisedBlock>>()
        val stamps = LinkedHashMap<String, String>()
        for ((position, page) in pages.withIndex()) {
            val before = previous?.pages?.get(page.id).orEmpty()
            val mathsBefore = previous?.maths?.get(page.id).orEmpty()
            val pageStamp = stampOf(page.stamp, language, equations)
            if (previous?.pageStamps?.get(page.id) == pageStamp) {
                if (before.isNotEmpty()) read[page.id] = before
                if (mathsBefore.isNotEmpty()) maths[page.id] = mathsBefore
                stamps[page.id] = pageStamp
                reused += before.size
                continue
            }
            val ink = page.load()
            val stored = before.associateBy { it.stamp }
            val blocks = ArrayList<RecognisedBlock>()
            var complete = ink.isWhole
            var newHere = 0
            val groups = StrokeGrouper.group(ink.strokes)
            val said = HashMap<StrokeGroup, List<String>>()
            for (group in groups) {
                val stamp = stampOf(group, language)
                val kept = stored[stamp]
                if (kept != null) {
                    blocks += kept
                    said[group] = listOf(kept.text) + kept.alternatives
                    reused++
                    continue
                }
                currentCoroutineContext().ensureActive()
                beforeEach()
                val result = try {
                    recognizer.recognise(group, language)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    failed++
                    complete = false
                    null
                }
                recognised++
                newHere++
                if (result == null || result.text.isBlank()) {
                    unreadable++
                    continue
                }
                said[group] = listOf(result.text) + result.alternatives
                blocks += RecognisedBlock(
                    strokeIds = group.strokeIds,
                    bounds = group.bounds,
                    text = result.text.trim(),
                    alternatives = result.alternatives.filter { it != result.text }.take(MAX_ALTERNATIVES),
                    language = language,
                    stamp = stamp,
                )
            }
            if (blocks.isNotEmpty()) read[page.id] = blocks
            if (equations != null) {
                val known = mathsBefore.associateBy { it.stamp }
                val found = EquationFinder.find(groups, groups.map { said[it].orEmpty() }).map { line ->
                    val stamp = stampOf(line, "$MATHS_METHOD ${equations.stampOf(line.strokeIds)}")
                    known[stamp] ?: run {
                        currentCoroutineContext().ensureActive()
                        beforeEach()
                        val text = try {
                            EquationFinder.textOf(equations.read(line.strokes))
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            failed++
                            complete = false
                            return@map null
                        }
                        newHere++
                        // One that is no equation is kept as well, so that it is not tried again and again.
                        RecognisedBlock(line.strokeIds, line.bounds, text, language = MATHS, stamp = stamp)
                    }
                }.filterNotNull()
                if (found.isNotEmpty()) maths[page.id] = found
            }
            // A page only half read is looked at again next time, not taken as done.
            if (complete) stamps[page.id] = pageStamp
            if (newHere > 0) {
                val rest = pages.drop(position + 1).mapNotNull { later ->
                    previous?.pages?.get(later.id)?.let { later.id to it }
                }
                val restStamps = pages.drop(position + 1).mapNotNull { later ->
                    previous?.pageStamps?.get(later.id)?.let { later.id to it }
                }
                val restMaths = pages.drop(position + 1).mapNotNull { later -> previous?.maths?.get(later.id)?.let { later.id to it } }
                onProgress(NoteRecognition(pages = read + rest, pageStamps = stamps + restStamps, maths = maths + restMaths))
            }
        }
        return Outcome(NoteRecognition(pages = read, pageStamps = stamps, maths = maths), recognised, reused, unreadable, failed)
    }

    /** A fingerprint of a page's writing, from what the document says of each stroke in turn. */
    fun pageStampOf(strokes: Iterable<String>): String = fingerprint { mix -> strokes.forEach(mix) }

    private fun stampOf(page: String, language: String, equations: EquationReader?): String = fingerprint { mix ->
        mix(METHOD)
        mix(language)
        mix(page)
        if (equations != null) { mix(MATHS_METHOD); mix(equations.stamp) }
    }

    private inline fun fingerprint(parts: ((String) -> Unit) -> Unit): String {
        var hash = FNV_OFFSET
        parts { text ->
            for (c in text) { hash = (hash xor c.code.toLong()) * FNV_PRIME }
            hash = (hash xor SEPARATOR) * FNV_PRIME
        }
        return hash.toULong().toString(16)
    }

    /**
     * A short fingerprint of a group: which strokes, how many samples each, and the language.
     *
     * The sample counts are what notice a stroke that was *changed* - moved, reshaped, split by the
     * eraser - without being re-created under a new id.
     */
    fun stampOf(group: StrokeGroup, language: String): String = fingerprint { mix ->
        mix(METHOD)
        mix(language)
        for (stroke in group.strokes) {
            mix(stroke.id)
            mix(stroke.x.size.toString())
            // Position, quantised to whole points: a moved stroke is a changed reading.
            mix(stroke.x.firstOrNull()?.toInt()?.toString().orEmpty())
            mix(stroke.y.firstOrNull()?.toInt()?.toString().orEmpty())
        }
    }

    /**
     * Which way of reading a stored reading came from. Changing how strokes are grouped or handed
     * over changes this, so that what the old way misread is read again.
     */
    const val METHOD = "lines-1"

    /** The same for what was read as maths. */
    const val MATHS_METHOD = "maths-1"

    /** Stands for the language of what is maths. */
    const val MATHS = "maths"

    private const val MAX_ALTERNATIVES = 9
    private const val FNV_OFFSET = -3750763034362895579L // 0xcbf29ce484222325
    private const val FNV_PRIME = 1099511628211L
    private const val SEPARATOR = 0xFFL
}
