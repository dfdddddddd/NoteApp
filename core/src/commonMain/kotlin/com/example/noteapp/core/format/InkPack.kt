package com.example.noteapp.core.format

import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.common.withNoteLock
import com.example.noteapp.core.common.Crc32
import okio.Buffer
import okio.FileHandle
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * The strokes of one note once more, all in one file that only this app sees.
 *
 * In the note every stroke is a file of its own, which is what makes writing and syncing them safe, and what makes a full page slow to
 * open: on Android each file in a folder the user can see is asked for by way of another program. Here a page is a few reads of one file.
 *
 * What a stroke's name stands for never changes, so nothing in here can be out of date, only missing. It is never the only copy: it may be
 * deleted at any time, and anything wrong with it means that the note's own files are read as before. A locked note has none.
 */
internal class InkPack(private val fileSystem: FileSystem, private val path: Path, private val lock: NoteLock) {
    private class Place(val at: Long, val size: Int, val crc: Int)

    private var handle: FileHandle? = null
    private val places = HashMap<String, Place>()
    private var end = 0L
    private val waiting = LinkedHashMap<String, ByteArray>()
    private var waitingBytes = 0L
    /** Closed, or nothing that can be used: what is asked of it from now on does nothing. */
    private var isOver = false

    val size: Int get() = lock.withNoteLock { places.size + waiting.size }

    fun read(name: String): ByteArray? = lock.withNoteLock {
        waiting[name]?.let { return@withNoteLock it }
        tried {
            val from = opened()
            val place = places[name] ?: return@tried null
            val bytes = piece(from, place)
            // Written over by a crash, perhaps. The note's own file is asked instead, and put in here anew.
            if (Crc32.compute(bytes) == place.crc) bytes else null.also { places.remove(name) }
        }
    }

    /** A page's strokes lie one behind the other, mostly, so a good deal is read at once. */
    private fun piece(from: FileHandle, place: Place): ByteArray {
        val into = window ?: ByteArray(WINDOW).also { window = it }
        if (place.size > into.size) return ByteArray(place.size).also { if (fill(from, place.at, it) < it.size) throw okio.EOFException() }
        if (place.at < windowAt || place.at + place.size > windowAt + windowSize) {
            windowSize = 0
            windowAt = place.at
            windowSize = fill(from, place.at, into)
            if (windowSize < place.size) throw okio.EOFException()
        }
        val start = (place.at - windowAt).toInt()
        return into.copyOfRange(start, start + place.size)
    }

    private fun fill(from: FileHandle, at: Long, into: ByteArray): Int {
        var read = 0
        while (read < into.size) read += from.read(at + read, into, read, into.size - read).also { if (it <= 0) return read }
        return read
    }
    private var window: ByteArray? = null
    private var windowAt = 0L
    private var windowSize = 0

    /** Remembers [bytes] for the next [flush]. Touches no file, unless a great deal is waiting. */
    fun add(name: String, bytes: ByteArray): Unit = lock.withNoteLock {
        if (isOver || name in places || name in waiting || !NoteStore.OpenNote.isSafeStrokeId(name)) return@withNoteLock
        waiting[name] = bytes
        waitingBytes += bytes.size
        if (waitingBytes > AT_MOST_WAITING) flush()
    }

    fun flush(): Unit = lock.withNoteLock {
        if (waiting.isEmpty()) return@withNoteLock
        tried {
            val into = opened()
            val out = Buffer()
            val new = ArrayList<Pair<String, Place>>()
            for ((name, bytes) in waiting) {
                if (name in places) continue
                val crc = Crc32.compute(bytes)
                out.writeInt(bytes.size).writeInt(crc).writeByte(name.length).writeUtf8(name)
                new += name to Place(end + out.size, bytes.size, crc)
                out.write(bytes)
            }
            val length = out.size
            into.write(end, out, length)
            // The end of the file may be in it, as it was.
            window = null
            windowSize = 0
            end += length
            places += new
            waiting.clear()
            waitingBytes = 0
        }
    }

    fun close(): Unit = lock.withNoteLock {
        flush()
        over()
    }

    /** Closes it and takes it away, with all that is in it. */
    fun destroy(): Unit = lock.withNoteLock {
        over()
        runCatching { fileSystem.delete(path, mustExist = false) }
    }

    private fun over() {
        isOver = true
        waiting.clear()
        waitingBytes = 0
        places.clear()
        window = null
        windowSize = 0
        runCatching { handle?.close() }
        handle = null
    }

    /** Null, and never again anything, once something fails: a full storage, a file that is no pack. */
    private inline fun <T> tried(block: () -> T?): T? = if (isOver) null else try { block() } catch (_: Exception) { destroy(); null }

    private fun opened(): FileHandle = handle ?: run {
        fileSystem.createDirectories(path.parent!!)
        val file = fileSystem.openReadWrite(path)
        handle = file
        val whole = file.size()
        if (whole < MAGIC.length || file.source(0).buffer().use { it.readUtf8(MAGIC.length.toLong()) } != MAGIC) {
            file.resize(0)
            file.write(0, Buffer().writeUtf8(MAGIC), MAGIC.length.toLong())
            end = MAGIC.length.toLong()
            return@run file
        }
        end = MAGIC.length.toLong()
        file.source(end).buffer().use { from ->
            while (from.request(HEADER_BYTES)) {
                val size = from.readInt()
                val crc = from.readInt()
                val nameLength = from.readByte().toInt()
                if (size < 0 || nameLength !in 1..64 || end + HEADER_BYTES + nameLength + size > whole) break
                val name = from.readUtf8(nameLength.toLong())
                if (!NoteStore.OpenNote.isSafeStrokeId(name)) break
                val at = end + HEADER_BYTES + nameLength
                from.skip(size.toLong())
                places[name] = Place(at, size, crc)
                end = at + size
            }
        }
        // Cut short by the app being killed: what comes next is written over it.
        if (end < whole) file.resize(end)
        file
    }

    companion object {
        const val EXTENSION: String = ".ink"
        private const val MAGIC = "NOTEINK1"
        private const val HEADER_BYTES = 9L
        private const val WINDOW = 128 * 1024
        private const val AT_MOST_WAITING = 1L shl 20
    }
}
