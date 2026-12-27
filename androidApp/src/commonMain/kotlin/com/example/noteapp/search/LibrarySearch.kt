package com.example.noteapp.search

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.format.NoteSessions
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.ink.PageInkCache
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.recognition.NoteRecognition
import com.example.noteapp.core.search.NoteSearchText
import com.example.noteapp.core.search.SearchHit
import com.example.noteapp.core.search.SearchIndex
import com.example.noteapp.core.search.SearchIndexer
import com.example.noteapp.language.appText
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.ioDispatcher
import com.example.noteapp.recognition.HandwritingService
import com.example.noteapp.recognition.PenQuiet
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Search over every note in the library, instant because the text is held in memory.
 *
 * At start-up each note's stored text (`index/search.txt`) is loaded in the background - small
 * files, no note is opened - and notes whose text is missing or older than the note are rebuilt one
 * at a time, with a pause between, so a first run over a big library does not make the tablet
 * struggle while someone is writing. So are notes whose *handwriting* was not read when their text
 * was stored, once it can be: that is all of them on the day the language model arrives.
 *
 * A note that is open is read again whenever the pen has rested for a moment, and once more when it
 * is left. Until a note's text is rebuilt it is still found by its title and by what it said last
 * time.
 *
 * @param readingChanged emits whenever whether, or in which language, handwriting can be read does
 */
class LibrarySearch(
    private val sessions: NoteSessions,
    private val repository: LibraryRepository,
    store: NoteStore,
    private val handwriting: HandwritingService,
    private val scope: CoroutineScope,
    private val pauseBetweenRebuildsMs: Long = 150,
    private val quiet: PenQuiet = PenQuiet(),
    private val restBeforeReadingMs: Long = 2_500,
    private val readingChanged: Flow<Any?> = emptyFlow(),
) {
    private val locks = store.locks
    private val index = SearchIndex()
    private val indexer = SearchIndexer(store, index, { appText(Res.string.untitled_note) }) { id -> readNote(id, cache = null, asked = false).first }
    private val lock = Guard()
    private var job: Job? = null
    private var watching: Job? = null

    /** The notes waiting to be read, with the ink of the ones on screen. */
    private val waiting = HashMap<NoteId, PageInkCache?>()

    // Two readings of one note at once would do the work twice and could store the older one last.
    // A few locks shared by all notes, rather than one per note that is never let go.
    private val turns = List(8) { Mutex() }

    private val _changes = MutableStateFlow(0)

    /** Goes up whenever what [search] would say may have changed. */
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private val _reading = MutableStateFlow(0)

    /** How many notes are being read or are waiting to be. */
    val reading: StateFlow<Int> = _reading.asStateFlow()

    /** Loads what is stored, then rebuilds what is stale. Safe to call again: it restarts. */
    fun start() = lock.hold {
        if (watching == null) watching = scope.launch { readingChanged.drop(1).collect { restart() } }
        restart()
    }

    private fun restart() = lock.hold {
        job?.cancel()
        job = scope.launch(ioDispatcher) {
            val notes = runCatching { repository.allNotes() }.getOrDefault(emptyList())
            val method = handwriting.methodNow()
            val stale = lock.hold { indexer.load(notes, method) }
            changed()
            for (note in stale) {
                quiet.await(restBeforeReadingMs)
                counted { turnOf(note.id).withLock { rebuild(note) } }
                delay(pauseBetweenRebuildsMs)
            }
        }
    }

    /** A note was left or changed: read its text again. */
    fun noteLeft(id: NoteId) = readSoon(id, cache = null, afterMs = 0)

    /**
     * Something was written in a note that is open. It is read once the pen has rested, so that it
     * can be found without the note having to be closed first.
     */
    fun noteChanged(id: NoteId, cache: PageInkCache) {
        quiet.touched()
        readSoon(id, cache, afterMs = restBeforeReadingMs)
    }

    private fun readSoon(id: NoteId, cache: PageInkCache?, afterMs: Long) {
        lock.hold {
            val alreadyWaiting = id in waiting
            // The latest word on whose ink this is: a note that was left has none in memory.
            waiting[id] = cache
            if (alreadyWaiting) return
        }
        scope.launch(ioDispatcher) {
            quiet.await(afterMs)
            counted {
                turnOf(id).withLock {
                    val ink = lock.hold { waiting.remove(id) }
                    val note = runCatching { repository.note(id) }.getOrNull() ?: return@withLock
                    if (note.isTrashed) noteRemoved(id) else rebuild(note, ink)
                }
            }
        }
    }

    /**
     * Reads a note's handwriting because somebody asked, whatever the settings say about doing it
     * unasked. The language's model has to be here already.
     */
    suspend fun readNow(id: NoteId, cache: PageInkCache?): HandwritingService.Reading? = withContext(ioDispatcher) {
        counted {
            turnOf(id).withLock {
                val note = runCatching { repository.note(id) }.getOrNull() ?: return@withLock null
                rebuild(note, cache, asked = true)
            }
        }
    }

    private suspend fun <T> counted(block: suspend () -> T): T {
        _reading.update { it + 1 }
        try { return block() } finally { _reading.update { it - 1 } }
    }

    private fun turnOf(id: NoteId) = turns[id.hashCode().mod(turns.size)]

    /** Opens the note if it is not open, reads its handwriting, and puts all its text in one string. */
    private suspend fun readNote(id: NoteId, cache: PageInkCache?, asked: Boolean): Pair<SearchIndexer.NoteText, HandwritingService.Reading> {
        val note = sessions.acquire(id)
        try {
            val reading = handwriting.update(note, cache, asked, beforeEach = { if (!asked) quiet.await(BETWEEN_LINES_MS) })
            val recognised: NoteRecognition? = reading.recognition
            // The note may be open and being written in, and reading it fills caches it shares.
            val text = note.withDocumentLock { NoteSearchText.of(note.state, recognised) }
            return SearchIndexer.NoteText(text, reading.method) to reading
        } finally {
            sessions.release(id)
        }
    }

    // The slow half (opening the note) runs outside the lock; only the index update is under it.
    private suspend fun rebuild(note: NoteEntry, cache: PageInkCache? = null, asked: Boolean = false): HandwritingService.Reading? {
        var reading: HandwritingService.Reading? = null
        val text = indexer.fetch(note) { id ->
            val (text, how) = readNote(id, cache, asked)
            reading = how
            text
        }
        // Read all the same, when it is open, so that searching inside it finds handwriting.
        val locked = locks.isLocked(note.id)
        if (text == null && !locked) return null
        lock.hold {
            // Reading a long note takes a while, and it may have been thrown away meanwhile: asked
            // inside the lock, so a [noteRemoved] is either seen here or comes after and wins.
            val now = runCatching { repository.note(note.id) }.getOrNull()
            if (now == null || now.isTrashed) indexer.remove(note.id) else if (locked) indexer.applyLocked(now) else indexer.apply(now, text.orEmpty())
        }
        changed()
        return reading
    }

    /** A note was trashed or deleted: it stops being found. */
    fun noteRemoved(id: NoteId) {
        lock.hold { indexer.remove(id) }
        changed()
    }

    private fun changed() = _changes.update { it + 1 }

    fun search(query: String): List<SearchHit> = lock.hold { index.search(query) }

    private companion object {
        /** Long enough that the gaps between words do not count as having stopped. */
        const val BETWEEN_LINES_MS = 1_200L
    }
}
