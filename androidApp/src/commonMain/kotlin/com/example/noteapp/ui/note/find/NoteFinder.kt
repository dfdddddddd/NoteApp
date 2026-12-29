package com.example.noteapp.ui.note.find

import com.example.noteapp.core.canvas.PlacedPage
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.PdfPageRef
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Replaced
import com.example.noteapp.core.doc.TextPlace
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.search.FindInNote
import com.example.noteapp.core.text.TextPosition
import com.example.noteapp.core.text.TextRange
import com.example.noteapp.language.appText
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.note.pdf.PdfTextLine
import com.example.noteapp.ui.note.pdf.PdfTextSource
import com.example.noteapp.ui.note.text.PlacedTextFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One place where the words are: its page, and what to mark there in the page's own points. */
data class FoundPlace(
    val page: ObjectId,
    val areas: List<RectPt>,
    /** Where in the typed text it is. Null for handwriting and PDFs, whose words cannot be replaced. */
    val typed: TextPlace? = null,
) {
    val bounds: RectPt get() = areas.reduce { a, b -> a.union(b) }
}

data class FindState(
    val open: Boolean = false,
    val query: String = "",
    /** In the order of the pages, and down each page. */
    val places: List<FoundPlace> = emptyList(),
    val current: Int = -1,
    /** Pages of PDFs are still being read. */
    val searching: Boolean = false,
    /** There is handwriting in the note and none of it has been read, so it cannot be found. */
    val unread: Boolean = false,
    /** Goes up when the view should go to the current place - not when the note merely changed. */
    val moves: Int = 0,
    /** The line for what to put in place of the words is shown. */
    val replacing: Boolean = false,
    /** Accents and case matter. Only while [replacing]: it is hidden otherwise. */
    val exact: Boolean = false,
    /** Words are being replaced, and [places] are where they were before. */
    val stale: Boolean = false,
) {
    val currentPlace: FoundPlace? get() = places.getOrNull(current)
    val canReplace: Boolean get() = !stale && currentPlace?.typed != null
    val canReplaceAll: Boolean get() = !stale && !searching && places.any { it.typed != null }
}

/**
 * Searching inside the open note: typed text wherever it is, handwriting that has been read, what
 * pictures are described as, and the text of imported PDFs.
 *
 * Text and handwriting are at hand and are there at once. A PDF has to be read page by page, so its
 * places are added as they turn up, and what was read is kept until the search is closed.
 */
class NoteFinder(
    private val scope: CoroutineScope,
    private val note: Note,
    private val io: CoroutineDispatcher = ioDispatcher,
) {
    /** What there is to look through. Asked on the scope's own thread, but for the suspending part. */
    interface Note {
        fun pages(): List<PlacedPage>
        fun framesOn(page: ObjectId): List<PlacedTextFrame>

        /** The paragraphs a frame shows some of, in order. */
        fun paragraphsOf(container: ObjectId): List<ObjectId>
        suspend fun replace(places: List<TextPlace>, find: FindInNote, with: String): Replaced
        fun hasInk(): Boolean

        /** The typed text of [page], in the order it is read. */
        fun typedOn(page: PlacedPage): String = ""
        suspend fun recognition(): NoteRecognition?

        /** Around these strokes as they are now, or null when they have been erased. */
        fun boundsOf(page: ObjectId, strokes: List<ObjectId>): RectPt?

        /** What the pictures on [page] are described as, and where they are. */
        fun picturesOn(page: ObjectId): List<Pair<String, RectPt>> = emptyList()

        /** The PDF pages on [page], and where each one lies. */
        fun pdfsOn(page: PlacedPage): List<Pair<PdfPageRef, RectPt>>
        fun openPdfs(): PdfTextSource?
    }

    private val _state = MutableStateFlow(FindState())
    val state: StateFlow<FindState> = _state.asStateFlow()

    private var job: Job? = null
    private var startPage = 0

    /** What was just written in place of the current words, until the place after it has been gone to. */
    private var written: TextPlace? = null

    private val pdfTurn = Mutex()
    private val pdfLines = HashMap<PdfPageRef, List<PdfTextLine>>()

    /** Opens the search. The first place gone to is the first one from [fromPage] on. */
    fun open(fromPage: Int) {
        startPage = fromPage
        _state.update { it.copy(open = true) }
        if (_state.value.query.isNotBlank()) look(delayMillis = 0, fresh = true)
    }

    fun close() {
        job?.cancel()
        job = null
        written = null
        _state.value = FindState()
        scope.launch { pdfTurn.withLock { pdfLines.clear() } }
    }

    fun setQuery(query: String) {
        if (query == _state.value.query) return
        _state.update { it.copy(query = query) }
        look(delayMillis = TYPING_MILLIS, fresh = true)
    }

    /** The note changed, or more of its handwriting was read: look again, and stay where we are. */
    fun refresh() {
        if (_state.value.open && _state.value.query.isNotBlank()) look(delayMillis = if (_state.value.stale) 0 else CHANGED_MILLIS, fresh = false)
    }

    /** Shows or hides the line for what to put in place of the words. */
    fun setReplacing(on: Boolean) = lookIfOther { it.copy(replacing = on) }

    fun setExact(on: Boolean) = lookIfOther { it.copy(exact = on) }

    private fun lookIfOther(change: (FindState) -> FindState) {
        val before = _state.value
        _state.update(change)
        if (before.query.isNotBlank() && isExact(before) != isExact(_state.value)) look(delayMillis = 0, fresh = before.current < 0)
    }

    /** Puts [with] in place of the words at the current place, and goes on to the next. */
    fun replaceCurrent(with: String, done: (Replaced) -> Unit = {}) {
        val place = _state.value.takeIf { it.canReplace }?.currentPlace?.typed ?: return
        replace(listOf(place), with) { replaced ->
            if (replaced.count > 0) written = place.copy(to = place.from + with.length)
            done(replaced)
        }
    }

    /** Puts [with] in place of the words wherever they are typed. */
    fun replaceAll(with: String, done: (Replaced) -> Unit = {}) {
        val now = _state.value
        if (now.canReplaceAll) replace(now.places.mapNotNull { it.typed }, with, done)
    }

    private fun replace(places: List<TextPlace>, with: String, done: (Replaced) -> Unit) {
        val find = findFor(_state.value)
        _state.update { it.copy(stale = true) }
        scope.launch {
            done(note.replace(places, find, with))
            // Closed meanwhile, there is nothing left to show.
            if (_state.value.open) look(delayMillis = 0, fresh = false) else written = null
        }
    }

    private fun isExact(state: FindState) = state.replacing && state.exact

    private fun findFor(state: FindState) = FindInNote(state.query, exact = isExact(state))

    /** Every word on a page, for someone who hears it: what is printed in its PDF, then typed, then written. */
    suspend fun wordsOn(page: PlacedPage): String {
        val pdfs = note.pdfsOn(page)
        val printed = if (pdfs.isEmpty()) emptyList() else pdfTurn.withLock {
            val source = lazy { note.openPdfs() }
            try {
                pdfs.flatMap { (ref, _) -> pdfLines[ref] ?: withContext(io) { source.value?.linesOf(ref).orEmpty() }.also { pdfLines[ref] = it } }.map { it.text }
            } finally {
                if (source.isInitialized()) source.value?.close()
            }
        }
        val written = withContext(io) { note.recognition() }?.textOn(page.id.value).orEmpty()
        return (printed + note.typedOn(page) + note.picturesOn(page.id).map { appText(Res.string.picture_of, it.first) } + written).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    fun next() = step(1)

    fun previous() = step(-1)

    private fun step(by: Int) = _state.update { now ->
        if (now.places.isEmpty()) return@update now
        val from = if (now.current < 0 && by < 0) 0 else now.current
        now.copy(current = (from + by).mod(now.places.size), moves = now.moves + 1)
    }

    private fun look(delayMillis: Long, fresh: Boolean) {
        // A search that had yet to show its first place, cut short by the note changing, still owes it.
        val owed = fresh || job?.isActive == true && _state.value.current < 0
        job?.cancel()
        job = scope.launch {
            delay(delayMillis)
            val find = findFor(_state.value)
            if (find.isEmpty) {
                _state.update { it.copy(places = emptyList(), current = -1, searching = false, unread = false, stale = false) }
                return@launch
            }
            val recognition = withContext(io) { note.recognition() }
            val pages = note.pages()
            val found = pages.associate { it.id to (typedOn(it, find) + picturedOn(it, find) + writtenOn(it, find, recognition)).toMutableList() }
            val pdfs = pages.flatMap { page -> note.pdfsOn(page).map { page to it } }
            val unread = note.hasInk() && recognition?.isEmpty != false
            show(pages, found, owed, searching = pdfs.isNotEmpty(), unread)
            if (pdfs.isEmpty()) return@launch

            pdfTurn.withLock {
                val source = lazy { note.openPdfs() }
                try {
                    for ((page, pdf) in pdfs) {
                        val (ref, area) = pdf
                        val lines = pdfLines[ref] ?: withContext(io) { source.value?.linesOf(ref).orEmpty() }.also { pdfLines[ref] = it }
                        val places = lines.flatMap { line -> placesIn(page.id, line, area, find) }
                        if (places.isEmpty()) continue
                        found.getValue(page.id) += places
                        // After a change what was there stays until all of it is known again.
                        if (owed) show(pages, found, owed, searching = true, unread)
                    }
                } finally {
                    if (source.isInitialized()) source.value?.close()
                }
            }
            show(pages, found, owed, searching = false, unread)
        }
    }

    private fun show(pages: List<PlacedPage>, found: Map<ObjectId, List<FoundPlace>>, fresh: Boolean, searching: Boolean, unread: Boolean) {
        val places = pages.flatMap { page ->
            found.getValue(page.id).sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        }
        if (!fresh && searching) return _state.update { it.copy(searching = true, unread = unread) }
        _state.update { now ->
            val stood = now.currentPlace?.takeIf { !fresh || it in places }
            val after = written.takeIf { !fresh }
            val first = places.indexOfFirst { place -> pages.indexOfFirst { it.id == place.page } >= startPage }
            val current = when {
                places.isEmpty() -> -1
                after != null -> placeAfter(after, places, now.current)
                stood != null -> places.indexOf(stood).takeIf { it >= 0 } ?: now.current.coerceAtMost(places.size - 1)
                first >= 0 -> first
                // Only earlier pages have it - but the later ones are not all read yet.
                searching -> -1
                else -> 0
            }
            val moved = current >= 0 && (after != null || fresh && places[current] != now.currentPlace)
            now.copy(places = places, current = current, searching = searching, unread = unread, stale = false, moves = if (moved) now.moves + 1 else now.moves)
        }
        written = null
    }

    /**
     * The place after what was written at [at]. The places before it are where they were, so it is the
     * [index]th - unless the new words have the old ones in them, as `laws` has `law`, and would be replaced for ever.
     */
    private fun placeAfter(at: TextPlace, places: List<FoundPlace>, index: Int): Int {
        val next = (index.coerceAtLeast(0) until places.size).firstOrNull { i ->
            val typed = places[i].typed
            typed == null || typed.paragraph != at.paragraph || typed.from !in at.from until at.to
        }
        return next ?: 0
    }

    private fun typedOn(page: PlacedPage, find: FindInNote): List<FoundPlace> = note.framesOn(page.id).flatMap { frame ->
        val ids = note.paragraphsOf(frame.container)
        frame.layout.paragraphs.flatMapIndexed { index, paragraph ->
            find.placesIn(paragraph.text).mapNotNull { place ->
                val areas = frame.layout.selectionRects(TextRange(TextPosition(index, place.first), TextPosition(index, place.last + 1)))
                    .map { it.movedBy(frame.textOriginX, frame.textOriginY) }
                // None for words that went on to the next page's frame, which has them too.
                if (areas.isEmpty()) return@mapNotNull null
                val at = frame.toContainerPosition(TextPosition(index, place.first))
                FoundPlace(page.id, areas, ids.getOrNull(at.paragraph)?.let { TextPlace(it, at.offset, at.offset + place.last + 1 - place.first) })
            }
        }
    }

    private fun picturedOn(page: PlacedPage, find: FindInNote): List<FoundPlace> =
        note.picturesOn(page.id).filter { find.placesIn(it.first).isNotEmpty() }.map { FoundPlace(page.id, listOf(it.second)) }

    private fun writtenOn(page: PlacedPage, find: FindInNote, recognition: NoteRecognition?): List<FoundPlace> {
        val equations = recognition?.maths?.get(page.id.value).orEmpty().filter(find::isIn)
        // The same strokes were read as words too, and are not to be found twice.
        val taken = equations.flatMapTo(HashSet()) { it.strokeIds }
        val marked = equations.mapNotNull { line -> note.boundsOf(page.id, line.strokeIds.map(::ObjectId))?.let { FoundPlace(page.id, listOf(it)) } }
        return marked + recognition?.pages?.get(page.id.value).orEmpty().flatMap { line ->
            val places = find.placesIn(line)
            if (places.isEmpty() || line.strokeIds.any(taken::contains)) return@flatMap emptyList()
            val bounds = note.boundsOf(page.id, line.strokeIds.map(::ObjectId)) ?: return@flatMap emptyList()
            places.map { FoundPlace(page.id, listOf(RectPt(bounds.left + it.start * bounds.width, bounds.top, bounds.left + it.endInclusive * bounds.width, bounds.bottom))) }
        }
    }

    private fun placesIn(page: ObjectId, line: PdfTextLine, area: RectPt, find: FindInNote): List<FoundPlace> =
        find.placesIn(line.text).map { place ->
            FoundPlace(
                page,
                listOf(
                    RectPt(
                        area.left + line.left[place.first] * area.width, area.top + line.top * area.height,
                        area.left + line.right[place.last] * area.width, area.top + line.bottom * area.height,
                    ),
                ),
            )
        }

    private fun RectPt.movedBy(dx: Float, dy: Float) = RectPt(left + dx, top + dy, right + dx, bottom + dy)

    private companion object {
        const val TYPING_MILLIS = 150L
        const val CHANGED_MILLIS = 400L
    }
}
