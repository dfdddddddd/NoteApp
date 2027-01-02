package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.backup.BackupPaths
import com.example.noteapp.core.sync.AssetPath
import com.example.noteapp.core.sync.IconPath
import com.example.noteapp.core.sync.SegmentName
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.fromHttpToGmtDate
import kotlin.random.Random
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/** Whoever the person is to their own server. */
class WebDavUser(name: String, password: String) {
    /** As the server is told, which is why it only goes over a connection that nobody else can read. */
    internal val authorization: String = "Basic " + "$name:$password".encodeUtf8().base64()
}

/**
 * A folder on a server of the person's own, over WebDAV (RFC 4918): a NAS of any make, or Nextcloud.
 *
 * Everything lies flat in that folder, a file's name being its path with `~` for `/`: one listing
 * then has all of it. Nothing in the folder that the app would not have put there is looked at, let
 * alone changed.
 *
 * A server may show a file while it is still arriving, or keep half of one whose sender went away.
 * So a file arrives under a name that nobody reads, is measured there, and is then renamed, which a
 * server does at once or not at all.
 */
class WebDavStorage(
    private val client: HttpClient,
    private val place: WebDavPlace,
    private val user: WebDavUser,
    private val fileSystem: FileSystem,
    /** This device's own, letters and digits: marks files of its that never got their name. */
    private val device: String,
    private val nowMillis: () -> Long,
    /** Why a connection did not come about, when more is known than that. */
    private val whyBroken: () -> SyncProblem? = { null },
) : SyncStorage {
    /** How the folder was when all of it was last listed. Kept in memory only: a new start looks for itself. */
    private class Seen(val files: Map<String, Long>, val stamp: String?, val settled: Boolean, val atMillis: Long)

    private var seen: Seen? = null

    /** Whether the folder's own date has been seen to move when what is in it did. */
    private var stampTells = false

    private val sizes = mutableMapOf<String, Long>()
    private var arrivals = 0
    private val run = Random.nextInt(1_000_000)
    private var destination = Destination.WHOLE

    /**
     * How the server is told where a renamed file goes. Behind something that does the encrypting for it,
     * it does not know its own address: some then want only the path, and Apache the one it believes it has.
     */
    private enum class Destination { WHOLE, PATH, UNENCRYPTED }

    private class Answer(val status: Int, val body: String, val headers: (String) -> String?) {
        val isGood get() = status in 200..299 && status != MULTI_STATUS
    }

    private suspend fun ask(verb: HttpMethod, address: String, request: HttpRequestBuilder.() -> Unit = {}): Answer =
        ask(verb, address, request) { response -> Answer(response.status.value, response.bodyAsText()) { response.headers[it] } }

    /** Makes a request. What concerns the server as a whole is dealt with here, and the rest is for [use] to judge. */
    private suspend fun <T> ask(verb: HttpMethod, address: String, request: HttpRequestBuilder.() -> Unit, use: suspend (HttpResponse) -> T): T = try {
        client.prepareRequest {
            method = verb
            url(address)
            header(HttpHeaders.Authorization, user.authorization)
            request()
        }.execute { response ->
            when (val status = response.status.value) {
                401 -> {
                    val ways = response.headers.getAll(HttpHeaders.WWWAuthenticate).orEmpty()
                    if (ways.isNotEmpty() && ways.none { it.contains("basic", ignoreCase = true) }) notReady(ServerFault.SIGN_IN_KIND)
                    throw SyncProblem.SignInNeeded("the server did not take the name and password")
                }
                // Never followed: it would be told the password.
                in 300..399 -> notReady(ServerFault.ELSEWHERE, response.headers[HttpHeaders.Location].orEmpty())
                429, 503, 504 -> throw SyncProblem.TryLater(response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.coerceIn(1, LONGEST_PAUSE_SECONDS) ?: PAUSE_SECONDS)
                507 -> throw SyncProblem.StorageFull()
                // Something in between says that the server behind it does not answer. To a renaming it says something else.
                502 -> if (verb != MOVE) throw SyncProblem.TryLater(PAUSE_SECONDS) else use(response)
                else -> { check(status > 0); use(response) }
            }
        }
    } catch (broken: Exception) {
        if (!isBrokenConnection(broken)) throw broken
        throw whyBroken() ?: SyncProblem.Offline(broken)
    }

    private fun notReady(fault: ServerFault, detail: String = ""): Nothing = throw SyncProblem.ServerNotReady(fault, detail)

    private fun refused(what: String, answer: Answer): Nothing = refused(what, answer.status)
    private fun refused(what: String, status: Int): Nothing = throw SyncProblem.Refused("$what: $status")

    /** Lists [address]: itself, and with [deep] what is in it. Null when it is not there. */
    private suspend fun list(address: String, deep: Boolean): Pair<List<DavEntry>, Answer>? {
        val answer = ask(PROPFIND, address) {
            header("Depth", if (deep) "1" else "0")
            setBody(TextContent(WANTED, ContentType.Application.Xml))
        }
        if (answer.status == 404) return null
        if (answer.status == 403) notReady(ServerFault.NOT_ALLOWED)
        if (answer.status == 200 || answer.status == 405 || answer.status == 501) notReady(ServerFault.NOT_WEBDAV)
        if (answer.status != MULTI_STATUS) refused("PROPFIND", answer)
        return try {
            DavListing.read(answer.body) to answer
        } catch (_: DavListing.NotOne) {
            // Cut short on the way, most likely. To take it for the whole would be to take the rest for gone.
            throw SyncProblem.TryLater(PAUSE_SECONDS)
        }
    }

    /**
     * Everything that is there. WebDAV has no way to ask what is new, so all of it is listed, unless the
     * folder's own date says that nothing happened: on a mobile connection that list is worth sparing.
     */
    override suspend fun changes(cursor: String?): StorageChanges {
        val last = seen
        if (cursor == CURSOR && last != null && stampTells && last.settled && last.stamp != null && nowMillis() - last.atMillis in 0 until TRUST_MILLIS) {
            val itself = list(place.folderAddress(), deep = false)?.first?.singleOrNull()
            if (itself != null && itself.isFolder && stampOf(itself) == last.stamp) return StorageChanges(emptyMap(), emptySet(), CURSOR, isEverything = false)
        }
        seen = null
        // Asked for before the list: what happens in between is then found the next time.
        val (itself, first) = list(place.folderAddress(), deep = false) ?: notReady(ServerFault.NO_FOLDER)
        val stamp = itself.singleOrNull()?.let(::stampOf)
        val settled = isSettled(itself.singleOrNull()?.modified, first.headers(HttpHeaders.Date))
        val (entries, _) = list(place.folderAddress(), deep = true) ?: notReady(ServerFault.NO_FOLDER)
        // A server that names something else than a folder has not understood the question.
        if (entries.none { it.isFolder }) notReady(ServerFault.NOT_WEBDAV)

        val files = mutableMapOf<String, Long>()
        for (entry in entries) {
            if (entry.isFolder) continue
            val path = entry.name.replace('~', '/')
            if (isOurs(path)) files[path] = entry.size ?: SIZE_UNKNOWN
        }
        entries.filter { !it.isFolder && it.name.startsWith(ownArrivals) }.forEach { runCatchingProblems { remove(it.name) } }

        if (last != null && last.settled && files != last.files) stampTells = stamp != null && stamp != last.stamp
        seen = Seen(files.toMap(), stamp, settled, nowMillis())
        sizes.clear()
        sizes += files
        return StorageChanges(files, emptySet(), CURSOR, isEverything = true)
    }

    private fun stampOf(folder: DavEntry): String? = if (folder.stamp == null && folder.modified == null) null else "${folder.stamp} ${folder.modified}"

    /** Whether the folder's date is old enough that another change would have to show in it: it counts in seconds. */
    private fun isSettled(modified: String?, now: String?): Boolean = runCatching {
        now!!.fromHttpToGmtDate().timestamp - modified!!.fromHttpToGmtDate().timestamp >= SETTLED_MILLIS
    }.getOrDefault(false)

    private fun isOurs(path: String) = SegmentName.parse(path) != null || AssetPath.parse(path) != null || IconPath.parse(path) != null || BackupPaths.isOurs(path)

    override suspend fun read(path: String, into: Path) {
        ask(HttpMethod.Get, addressOf(path), {}) { response ->
            when (val status = response.status.value) {
                200 -> fileSystem.sink(into).buffer().use { response.copyTo(it) }
                404, 410 -> throw SyncProblem.Gone(path)
                else -> refused("GET", status)
            }
        }
        val expected = sizes[path] ?: SIZE_UNKNOWN
        val size = fileSystem.metadata(into).size
        // A picture that is cut short looks like a picture. Better none yet than half of one for good.
        if (expected != SIZE_UNKNOWN && size != expected) throw SyncProblem.Refused("GET: $size bytes of $expected")
    }

    override suspend fun write(path: String, from: Path) {
        store(nameOf(path), from)
        sizes[path] = fileSystem.metadata(from).size ?: SIZE_UNKNOWN
    }

    private suspend fun store(name: String, from: Path) {
        val size = fileSystem.metadata(from).size ?: 0L
        val arrival = "$ownArrivals$run-${arrivals++}"
        try {
            val put = ask(HttpMethod.Put, place.fileAddress(arrival)) { setBody(FileContent(fileSystem, from, size)) }
            if (put.status == 404 || put.status == 409) notReady(ServerFault.NO_FOLDER)
            if (!put.isGood) refused("PUT", put)
            val arrived = sizeOf(arrival)
            if (arrived != size) throw SyncProblem.Refused("PUT: $arrived bytes of $size arrived")
            rename(arrival, name, size)
        } catch (problem: SyncProblem) {
            // When this does not work either, the next listing finds it.
            if (problem !is SyncProblem.Offline) runCatchingProblems { remove(arrival) }
            throw problem
        }
    }

    private suspend fun sizeOf(name: String): Long? = list(place.fileAddress(name), deep = false)?.first?.singleOrNull()?.takeIf { !it.isFolder }?.size

    private suspend fun rename(from: String, to: String, size: Long) {
        suspend fun move(way: Destination): Answer = ask(MOVE, place.fileAddress(from)) {
            val whole = place.fileAddress(to)
            header("Destination", when (way) {
                Destination.WHOLE -> whole
                Destination.PATH -> Url(whole).encodedPath
                Destination.UNENCRYPTED -> whole.replaceFirst("https://", "http://")
            })
            // It only ever stands in the way of itself: a name is never used for two different files.
            header("Overwrite", "T")
        }
        var answer = move(destination)
        for (other in Destination.entries - destination) {
            if (answer.isGood || answer.status == 404) break
            answer = move(other)
            if (answer.isGood) destination = other
        }
        // Done already, and asked again because the first answer was lost on the way.
        if (answer.status == 404 && sizeOf(to) == size) return
        if (!answer.isGood) refused("MOVE", answer)
    }

    override suspend fun delete(path: String) {
        remove(nameOf(path))
        sizes -= path
    }

    private suspend fun remove(name: String) {
        check(name.isNotEmpty() && '/' !in name)
        val answer = ask(HttpMethod.Delete, place.fileAddress(name))
        if (!answer.isGood && answer.status != 404 && answer.status != 410) refused("DELETE", answer)
    }

    /**
     * Makes the folder if it is not there, and tries out with a small file whether the server can do all
     * that is needed. Only while the person signs in: later, a folder that is gone is something to be told of.
     */
    suspend fun prepare(scratch: Path) {
        if (!isThere(place.folder.size)) {
            // A shared folder that nobody may list is no reason to give up; a wrong address is.
            try {
                if (list(place.folderAddress(0), deep = false) == null) notReady(ServerFault.NOT_WEBDAV)
            } catch (no: SyncProblem.ServerNotReady) {
                if (no.fault != ServerFault.NOT_ALLOWED) throw no
            }
            // Those that are there already say so in many ways. What counts is whether the last one is there after.
            var said = 0
            for (depth in 1..place.folder.size) said = ask(MKCOL, place.folderAddress(depth)).status
            if (!isThere(place.folder.size)) notReady(if (said == 403) ServerFault.NOT_ALLOWED else ServerFault.NO_FOLDER)
        }
        val trial = "${ownArrivals}trial"
        val (there, back) = scratch / "trial.out" to scratch / "trial.in"
        try {
            fileSystem.createDirectories(scratch)
            fileSystem.write(there) { writeUtf8("NoteApp ".repeat(200)) }
            try {
                store(trial, there)
                ask(HttpMethod.Get, place.fileAddress(trial), {}) { response ->
                    if (response.status.value != 200) refused("GET", response.status.value)
                    fileSystem.sink(back).buffer().use { response.copyTo(it) }
                }
                remove(trial)
                if (sizeOf(trial) != null) throw SyncProblem.Refused("DELETE: still there")
            } catch (no: SyncProblem.Refused) {
                notReady(if (no.message.orEmpty().endsWith(": 403")) ServerFault.NOT_ALLOWED else ServerFault.NOT_RELIABLE, no.message.orEmpty())
            }
            if (fileSystem.read(there) { readByteString() } != fileSystem.read(back) { readByteString() }) notReady(ServerFault.NOT_RELIABLE, "GET")
        } finally {
            fileSystem.delete(there, mustExist = false)
            fileSystem.delete(back, mustExist = false)
        }
    }

    private suspend fun isThere(depth: Int): Boolean {
        val found = list(place.folderAddress(depth), deep = false)?.first ?: return false
        if (found.singleOrNull()?.isFolder != true) notReady(ServerFault.NOT_WEBDAV)
        return true
    }

    private suspend fun runCatchingProblems(block: suspend () -> Unit) {
        try { block() } catch (_: SyncProblem) { }
    }

    private val ownArrivals = "arriving~$device~"
    private fun nameOf(path: String) = path.replace('/', '~')
    private fun addressOf(path: String) = place.fileAddress(nameOf(path))

    private companion object {
        val PROPFIND = HttpMethod("PROPFIND")
        val MKCOL = HttpMethod("MKCOL")
        val MOVE = HttpMethod("MOVE")
        const val MULTI_STATUS = 207
        const val SIZE_UNKNOWN = -1L

        /** There is nothing to go on from, only a list that was read before. */
        const val CURSOR = "listed"
        const val PAUSE_SECONDS = 60L
        const val LONGEST_PAUSE_SECONDS = 3600L
        const val SETTLED_MILLIS = 5_000L

        /** For no longer than this is the folder's date believed. */
        const val TRUST_MILLIS = 15 * 60 * 1000L
        const val WANTED = """<?xml version="1.0" encoding="utf-8"?>""" +
            """<D:propfind xmlns:D="DAV:"><D:prop><D:resourcetype/><D:getcontentlength/><D:getetag/><D:getlastmodified/></D:prop></D:propfind>"""
    }
}
