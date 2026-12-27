package com.example.noteapp.core.recognition

import com.example.noteapp.core.doc.RectPt
import kotlinx.serialization.Serializable

/**
 * One pen stroke as a recogniser wants it: points in page space, and when each was written.
 *
 * Times are relative to the stroke's own start (a recogniser wants the *shape and pace* of the
 * writing, not a wall clock), and are zero for a device that reported none.
 */
class InkStroke(
    val id: String,
    val x: FloatArray,
    val y: FloatArray,
    val timeMillis: LongArray,
) {
    init {
        require(x.size == y.size && x.size == timeMillis.size) { "channels differ in length" }
    }

    val bounds: RectPt get() = RectPt.ofPoints(x, y)
}

/** A set of strokes that were written together and should be read together. */
class StrokeGroup(val strokes: List<InkStroke>, val bounds: RectPt) {
    val strokeIds: List<String> get() = strokes.map { it.id }

    /**
     * The strokes as one piece of writing: measured from the group's own corner, and timed on one
     * clock that runs on from stroke to stroke.
     *
     * Each stroke is stored with its own clock starting at nothing, so as they stand every stroke
     * of a word claims to have been written at the same moment. A recogniser that uses time is told
     * the pen was in five places at once.
     */
    fun onOneClock(): List<InkStroke> {
        var start = 0L
        return strokes.map { stroke ->
            val from = start
            start += (stroke.timeMillis.lastOrNull() ?: 0L) + PEN_UP_MILLIS
            InkStroke(
                stroke.id,
                FloatArray(stroke.x.size) { stroke.x[it] - bounds.left },
                FloatArray(stroke.y.size) { stroke.y[it] - bounds.top },
                LongArray(stroke.timeMillis.size) { from + stroke.timeMillis[it] },
            )
        }
    }

    private companion object {
        /** About how long a pen is off the paper between two strokes of a word. */
        const val PEN_UP_MILLIS = 150L
    }
}

/** What a recogniser read from a group: the best reading first, then other likely readings. */
class RecognitionResult(val text: String, val alternatives: List<String> = emptyList())

/**
 * Reads handwriting. The one seam between this app and whatever does the reading.
 *
 * Isolated behind an interface because the engine on a given device - Google's on-device
 * recogniser, a server of your own, nothing at all - is a matter of what that device has, and
 * because everything around it (grouping strokes, remembering what was read, searching it) has to
 * be testable without one.
 */
interface HandwritingRecognizer {
    /** True when [language] can be recognised right now (its model is on the device). */
    suspend fun isReady(language: String): Boolean

    /** Reads [group]. Null when nothing could be read; throws only for a fault, not for scribbles. */
    suspend fun recognise(group: StrokeGroup, language: String): RecognitionResult?
}

/** One reading, kept with the strokes it came from so it can be shown where it was written. */
@Serializable
data class RecognisedBlock(
    val strokeIds: List<String>,
    val bounds: RectPt,
    val text: String,
    val alternatives: List<String> = emptyList(),
    val language: String,
    /** Identifies the strokes and language this was read from; a block is reread when it changes. */
    val stamp: String,
)

/** Everything read from one note, page by page. Stored in `index/recognised.json`. */
@Serializable
data class NoteRecognition(
    val version: Int = 1,
    val pages: Map<String, List<RecognisedBlock>> = emptyMap(),
    /**
     * What each page's ink was when it was read. A page whose ink is still that needs none of it
     * loaded to know that there is nothing new, which is what makes it cheap to look at a whole
     * note every time the pen rests.
     */
    val pageStamps: Map<String, String> = emptyMap(),
    /**
     * The lines that may be equations, read as maths and written as somebody would type them. Their strokes are in [pages] as well,
     * as whatever words were made of them. One without text turned out to be none.
     */
    val maths: Map<String, List<RecognisedBlock>> = emptyMap(),
) {
    /** The equations of the whole note, one to a line. For searching: they are not what [text] says. */
    fun equations(): String = maths.values.flatten().map { it.text }.filter { it.isNotEmpty() }.distinct().joinToString("\n")

    /**
     * The note's recognised handwriting as text, in reading order: page by page, and on each page
     * from the top. Lines level with each other - two columns, a word far out to the side - read
     * left to right.
     */
    fun text(): String = pages.values.joinToString("\n", transform = ::textOf).trim()

    /** The same for one page. */
    fun textOn(page: String): String = textOf(pages[page].orEmpty())

    private fun textOf(blocks: List<RecognisedBlock>): String =
        rows(blocks).flatten().map { it.text.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** Rows from the writing's own height: a fixed one would mix the lines of small writing. */
    private fun rows(blocks: List<RecognisedBlock>): List<List<RecognisedBlock>> {
        val rows = ArrayList<MutableList<RecognisedBlock>>()
        for (block in blocks.sortedBy { it.bounds.top }) {
            val first = rows.lastOrNull()?.first()
            if (first != null && isLevel(first.bounds, block.bounds)) rows.last() += block else rows += mutableListOf(block)
        }
        return rows.map { row -> row.sortedBy { it.bounds.left } }
    }

    private fun isLevel(a: RectPt, b: RectPt): Boolean {
        val small = if (a.height <= b.height) a else b
        val large = if (small === a) b else a
        return (small.top + small.bottom) / 2f in large.top..large.bottom
    }

    /**
     * What else the writing might say: the other likely readings of each line, one to a line, and
     * any reading with its spaces taken out - *Hi* written wide is easily read as *H i*.
     *
     * For searching only, never for showing as what was written. The best reading of clear
     * handwriting is often one letter off while the right word is second or third, and somebody
     * searching knows what they wrote.
     */
    fun otherReadings(): String = pages.values.flatten().flatMap { block ->
        val all = listOf(block.text.trim()) + block.alternatives.map { it.trim() }
        val joined = all.filter { reading -> reading.any { it.isWhitespace() } }.map { it.filterNot(Char::isWhitespace) }
        (all.drop(1) + joined).filter { it.isNotEmpty() && it != all.first() }.distinct()
    }.joinToString("\n")

    val isEmpty: Boolean get() = pages.values.all { it.isEmpty() }
}
