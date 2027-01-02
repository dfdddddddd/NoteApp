package com.example.noteapp.ui.note.canvas

import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.bytes
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.platform.mapByUse
import com.example.noteapp.platform.memoryBytes
import com.example.noteapp.platform.threadMark
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The bitmaps behind PDF pages and pictures: loaded in the background, each at one of a few sizes,
 * within a fixed amount of memory.
 *
 * ## What is on screen is planned as a whole
 *
 * A plain least-recently-used cache breaks down when the things on screen need more memory than it
 * has: each one that loads pushes out another that is also on screen, which is then asked for
 * again, and the canvas flickers for as long as it is looked at. So the canvas draws inside
 * [frame], and only when the frame is over, and everything on it is known, is it decided how sharp
 * its pictures can be. If they do not all fit at the size they want, all of them are held to the
 * largest size at which they do. What a frame shows is never evicted while that frame stands.
 *
 * [SCREEN_SHARE] of the memory is for the screen; the rest is left for thumbnails and for what was
 * just scrolled past, which are kept by recency as usual.
 *
 * Drawing never waits: [picture] returns the best size held so far.
 *
 * @param edges the sizes a picture can be held at, by its longer side in pixels.
 * @param oneAtATime true when the source can load only one picture at a time.
 */
internal class ScreenPictures(
    private val memoryBytes: Int,
    edges: List<Int>,
    private val scope: CoroutineScope,
    private val loading: CoroutineDispatcher,
    private val onReady: () -> Unit,
    oneAtATime: Boolean,
) {
    /**
     * One picture wanted at [edge]. [bytesAt] estimates its cost at a given size and [load] makes
     * it. Until it is there a [standIn] of a smaller size is loaded first, if nothing else is held.
     */
    class Request(
        val id: String,
        val edge: Int,
        val standIn: Int? = null,
        val bytesAt: (Int) -> Long,
        val load: suspend (Int) -> Bitmap?,
    )

    private data class Key(val id: String, val edge: Int)
    private class Shown(val wanted: Int, val target: Int)

    private val sizes = edges.sortedDescending()
    private val gate = if (oneAtATime) Mutex() else null

    /** Guards everything below. Never held while a picture loads. */
    private val lock = Guard()
    private val held = mapByUse<Key, Bitmap>()
    private var heldBytes = 0L
    private val failed = HashSet<String>()

    /** What is loading, and whether it must be finished even if the canvas has moved on. */
    private val inFlight = HashMap<Key, Boolean>()

    /** What the last frame showed, and the size decided for each. */
    private var onScreen: Map<String, Shown> = emptyMap()
    private var closed = false

    /** The frame being drawn, and the thread drawing it. */
    private var recording: LinkedHashMap<String, Request>? = null
    private var recordingOn: Any? = null

    /** True while the calling thread is drawing the canvas. */
    val inFrame: Boolean get() = lock.hold { recording != null && recordingOn === threadMark() }

    /** Draws the whole canvas once; what [draw] asks for is what is on screen until the next frame. */
    inline fun frame(draw: () -> Unit) {
        beginFrame()
        try {
            draw()
        } finally {
            endFrame()
        }
    }

    fun beginFrame() = lock.hold {
        recording = LinkedHashMap()
        recordingOn = threadMark()
    }

    fun endFrame() {
        val missing = lock.hold {
            val asked = recording.orEmpty().filterKeys { it !in failed }
            recording = null
            recordingOn = null
            onScreen = plan(asked)
            trim()
            val sharp = asked.values.filter { heldAt(Key(it.id, onScreen.getValue(it.id).target)) == null }
            val standIns = sharp.mapNotNull { request ->
                request.standIn
                    ?.takeIf { it < onScreen.getValue(request.id).target && bestHeld(request.id, request.edge) == null }
                    ?.let { request to it }
            }
            standIns + sharp.map { it to onScreen.getValue(it.id).target }
        }
        for ((request, edge) in missing) load(request, edge, mustFinish = false)
    }

    /**
     * The best bitmap held for [request], or null. Inside [frame] what is missing is asked for when
     * the frame ends; elsewhere - a thumbnail - at once.
     */
    fun picture(request: Request): Bitmap? {
        var best: Bitmap? = null
        var enough = false
        lock.hold {
            val key = bestHeld(request.id, request.edge)
            best = key?.let { held[it] } // counts as a use
            if (recording != null && recordingOn === threadMark()) {
                val same = recording!![request.id]
                if (same == null || same.edge < request.edge) recording!![request.id] = request
                return best
            }
            enough = isEnough(request.id, key, request.edge)
        }
        if (!enough) {
            if (best == null && request.standIn != null && request.standIn < request.edge) {
                load(request, request.standIn, mustFinish = true)
            }
            load(request, request.edge, mustFinish = true)
        }
        return best
    }

    /** What is held of [id] at [edge] or more, or the best there is going to be of it. Asks for nothing. */
    fun held(id: String, edge: Int): Bitmap? = lock.hold {
        val best = bestHeld(id, edge)
        if (isEnough(id, best, edge)) best?.let { held[it] } else null
    }

    /** True when loading will not make [id] any better at [edge]: it is held, or cannot be read. */
    fun isReady(id: String, edge: Int): Boolean = lock.hold {
        id in failed || isEnough(id, bestHeld(id, edge), edge)
    }

    /** True when [id] cannot be read. */
    fun isFailed(id: String): Boolean = lock.hold { id in failed }

    /** What could not be read may be there now: it is tried again when it is next drawn. */
    fun retry(ids: Set<String>) = lock.hold { failed -= ids }

    fun bytes(): Int = lock.hold { heldBytes.toInt() }

    fun close() = lock.hold {
        closed = true
        held.clear()
        heldBytes = 0
        onScreen = emptyMap()
    }

    // ------------------------------------------------------------------ under the lock

    /** Looks without counting as a use. */
    private fun heldAt(key: Key): Key? = key.takeIf { it in held }

    /** The smallest size held that is large enough, or else the largest there is. */
    private fun bestHeld(id: String, edge: Int): Key? {
        val there = sizes.filter { Key(id, it) in held }
        return (there.lastOrNull { it >= edge } ?: there.firstOrNull())?.let { Key(id, it) }
    }

    private fun isEnough(id: String, best: Key?, edge: Int): Boolean {
        if (best == null) return false
        // What the canvas settled for is as good as it gets while it is on screen.
        return best.edge >= minOf(edge, onScreen[id]?.target ?: edge)
    }

    private fun plan(asked: Map<String, Request>): Map<String, Shown> {
        val room = (memoryBytes * SCREEN_SHARE).toLong()
        fun fits(targets: Map<String, Int>) = targets.entries.sumOf { (id, edge) -> asked.getValue(id).bytesAt(edge) } <= room

        // Something held larger than needed is good enough, as long as there is room for it.
        val asHeld = asked.mapValues { (id, request) ->
            bestHeld(id, request.edge)?.edge?.takeIf { it >= request.edge } ?: request.edge
        }
        val targets = if (fits(asHeld)) asHeld else {
            val capped = sizes.asSequence().map { most -> asked.mapValues { minOf(it.value.edge, most) } }
            capped.firstOrNull(::fits) ?: capped.last()
        }
        return targets.mapValues { (id, target) -> Shown(asked.getValue(id).edge, target) }
    }

    /** Drops what was used longest ago, but nothing that is on screen. */
    private fun trim() {
        if (heldBytes <= memoryBytes) return
        val kept = onScreen.mapNotNullTo(HashSet()) { (id, shown) ->
            heldAt(Key(id, shown.target)) ?: bestHeld(id, shown.wanted)
        }
        val oldestFirst = held.entries.iterator()
        while (heldBytes > memoryBytes && oldestFirst.hasNext()) {
            val (key, bitmap) = oldestFirst.next()
            if (key in kept) continue
            heldBytes -= bitmap.bytes
            oldestFirst.remove()
        }
    }

    // ------------------------------------------------------------------ loading

    private fun load(request: Request, edge: Int, mustFinish: Boolean) {
        val key = Key(request.id, edge)
        lock.hold {
            if (closed || request.id in failed || key in held) return
            val running = inFlight[key]
            inFlight[key] = mustFinish || running == true
            if (running != null) return
        }
        scope.launch(loading) {
            if (gate == null) run(request, key) else gate.withLock { run(request, key) }
        }
    }

    private suspend fun run(request: Request, key: Key) {
        lock.hold {
            // Scrolled or zoomed past while it waited its turn.
            if (closed || (inFlight[key] == false && !isStillShown(request, key))) {
                inFlight -= key
                return
            }
        }
        val bitmap = runCatching { request.load(key.edge) }.getOrNull()
        lock.hold {
            inFlight -= key
            when {
                closed -> return
                bitmap == null -> failed += key.id
                else -> {
                    held.put(key, bitmap)?.let { heldBytes -= it.bytes }
                    heldBytes += bitmap.bytes
                    trim()
                }
            }
        }
        onReady()
    }

    private fun isStillShown(request: Request, key: Key): Boolean {
        val shown = onScreen[key.id] ?: return false
        return key.edge == shown.target || (key.edge == request.standIn && bestHeld(key.id, shown.wanted) == null)
    }

    companion object {
        /** How much of the memory the pictures on screen may take. */
        const val SCREEN_SHARE: Float = 0.75f

        private const val MB = 1024 * 1024
        private const val LARGE_DEVICE_BYTES = 5L * 1024 * MB

        /** The memory for one note's PDF pages: enough for four sharp A4 pages where there is plenty. */
        val pdfMemoryBytes: Int by lazy {
            if (memoryBytes() > LARGE_DEVICE_BYTES) 160 * MB else 96 * MB
        }
    }
}
