package com.example.noteapp.server

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.Instant
import okio.ByteString.Companion.encodeUtf8

/** One person's right to begin meetings here. [note] is for whoever runs the server, such as an order number. */
data class Pass(val id: String, val validUntil: Instant, val isStopped: Boolean = false, val note: String = "")

/**
 * Who has paid, in a file of one line each. It holds no secret: what somebody enters in the app is made from the id
 * and [key], so whoever gets hold of the file alone can begin nothing.
 *
 * The program that adds a pass and the server that reads it are two, so the file is read again when it has changed
 * and only ever replaced as a whole.
 */
class PassBook(private val file: File, private val key: String) {
    init { require(key.length >= MIN_KEY) { "the key needs at least $MIN_KEY letters" } }

    private var readAt = 0L to 0L
    private var passes: Map<String, Pass> = emptyMap()

    @Synchronized
    fun all(): List<Pass> { refresh(); return passes.values.toList() }

    @Synchronized
    fun find(id: String): Pass? { refresh(); return passes[id] }

    /** Answers what the person enters in the app. It is not kept, but [textOf] makes it again. */
    fun add(lasts: Duration, note: String, now: Instant = Instant.now()): String {
        val id = letters(ID_LETTERS)
        change { it + (id to Pass(id, now + lasts, note = note.replace(Regex("\\s+"), " ").trim())) }
        return textOf(id)
    }

    /** From today where it has run out, otherwise from its end. False when there is none. */
    fun extend(id: String, by: Duration, now: Instant = Instant.now()): Boolean = edit(id) { it.copy(validUntil = maxOf(it.validUntil, now) + by, isStopped = false) }

    fun stop(id: String): Boolean = edit(id) { it.copy(isStopped = true) }

    fun textOf(id: String): String = "noteapp-pass-$id-${secretOf(id)}"

    internal fun secretOf(id: String): String {
        val made = "pass $id".encodeUtf8().hmacSha256(key.encodeUtf8())
        return (0 until SECRET_LETTERS).joinToString("") { LETTERS[made[it].toInt() and 31].toString() }
    }

    private fun edit(id: String, how: (Pass) -> Pass): Boolean {
        var isThere = false
        change { all -> all[id]?.let { isThere = true; all + (id to how(it)) } ?: all }
        return isThere
    }

    @Synchronized
    private fun change(how: (Map<String, Pass>) -> Map<String, Pass>) {
        file.absoluteFile.parentFile.mkdirs()
        // Two programs at once would otherwise each lose what the other wrote.
        java.io.RandomAccessFile(File(file.path + ".lock"), "rw").use { guard ->
            guard.channel.lock().use {
                readAt = 0L to 0L
                refresh()
                val after = how(passes)
                val next = File.createTempFile("passes", null, file.absoluteFile.parentFile)
                runCatching { Files.setPosixFilePermissions(next.toPath(), PosixFilePermissions.fromString("rw-r-----")) }
                next.writeText(after.values.joinToString("") { "${it.id}\t${it.validUntil}\t${if (it.isStopped) "stopped" else "on"}\t${it.note}\n" })
                try {
                    Files.move(next.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(next.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                passes = after
                readAt = stamp()
            }
        }
    }

    private fun stamp() = file.lastModified() to file.length()

    private fun refresh() {
        val now = stamp()
        if (now == readAt) return
        passes = if (!file.exists()) emptyMap() else file.readLines().filter { it.isNotBlank() }.associate { line ->
            val (id, until, state, note) = line.split('\t', limit = 4).also { require(it.size == 4) { "${file.path} has a line that cannot be read: $line" } }
            id to Pass(id, Instant.parse(until), state == "stopped", note)
        }
        readAt = now
    }

    companion object {
        const val MIN_KEY = 32
        private const val ID_LETTERS = 10
        private const val SECRET_LETTERS = 32
        private const val LETTERS = "abcdefghijkmnpqrstuvwxyz23456789"
        fun letters(count: Int): String = secureBytes(count).joinToString("") { LETTERS[it.toInt() and 31].toString() }
    }
}

/**
 * Lets those begin a meeting who have a pass, and as many at once as [roomsEach]. Those they invite need none.
 * A meeting that has begun goes on when the pass runs out meanwhile.
 */
class PassDoor(private val book: PassBook, private val roomsEach: Int = 5, private val now: () -> Instant = Instant::now) : Doorkeeper {
    private val open = HashMap<String, Int>()
    override val isOpenToAll: Boolean get() = false

    override suspend fun begins(room: String, challenge: String, proof: String): Doorkeeper.Entry? {
        val id = proof.substringBefore(':', "")
        // Made whether or not there is such a pass, so that the time it takes tells nothing.
        val isRight = sameText(proof.substringAfter(':'), Relay.proofOf(book.secretOf(id), room, challenge))
        val pass = book.find(id) ?: return null
        if (!isRight || pass.isStopped || pass.validUntil <= now()) return null
        synchronized(open) {
            val has = open[id] ?: 0
            if (has >= roomsEach) return Doorkeeper.Entry.NotNow("full")
            open[id] = has + 1
        }
        return Doorkeeper.Entry.Welcome {
            synchronized(open) { val left = (open[id] ?: 1) - 1; if (left > 0) open[id] = left else open -= id }
        }
    }
}

/** How many connections one address may have, and how often it may come: a server on the internet is knocked at. */
class VisitorLimits(
    private val atOnce: Int = 40,
    private val perMinute: Int = 120,
    /** Only behind a proxy of one's own. Otherwise anybody could say they were somebody else. */
    private val isBehindProxy: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) : RelayServer.Visitors {
    private class Count { var here = 0; var came = 0; var since = 0L }
    private val counts = HashMap<String, Count>()

    /** The last one is what the proxy itself saw. What stands before it was said by the visitor. */
    override fun nameOf(address: String, forwardedFor: String?): String =
        forwardedFor?.takeIf { isBehindProxy }?.substringAfterLast(',')?.trim()?.takeIf { it.isNotEmpty() } ?: address

    @Synchronized
    override fun comes(who: String): Boolean {
        val at = now()
        if (counts.size > MANY) counts.values.removeIf { it.here == 0 && at - it.since >= MINUTE }
        val count = counts.getOrPut(who, ::Count)
        if (at - count.since >= MINUTE) { count.since = at; count.came = 0 }
        if (count.here >= atOnce || count.came >= perMinute) return false
        count.here++; count.came++
        return true
    }

    @Synchronized
    override fun goes(who: String) { counts[who]?.let { it.here-- } }

    private companion object { const val MINUTE = 60_000L; const val MANY = 10_000 }
}
