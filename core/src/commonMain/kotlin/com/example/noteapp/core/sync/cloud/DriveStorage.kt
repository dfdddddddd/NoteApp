package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okio.Buffer
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * Google Drive, in a folder called `NoteApp` that the person can see.
 *
 * With the permission the app asks for (`drive.file`) Google shows it nothing but the files it made
 * itself, so everything it can list is its own. A file's name is its whole path: Drive has folders,
 * but finding and making one for each note would take several requests where one does.
 *
 * Drive knows files by id and lets two have one name, so which ids go with which path is kept in
 * [indexFile]. It can be lost: the next [changes] then lists everything.
 */
class DriveStorage(
    client: HttpClient,
    access: CloudAccess,
    private val fileSystem: FileSystem,
    private val indexFile: Path,
    /** Files above this go up in pieces of [pieceBytes], and a broken connection costs one piece. */
    private val wholeUpToBytes: Long = 5L * 1024 * 1024,
    private val pieceBytes: Int = 8 * 1024 * 1024,
) : SyncStorage {
    @Serializable
    private data class Index(
        val folder: String? = null,
        /** File ids to paths. */
        val files: Map<String, String> = emptyMap(),
        /** The cursor this goes with. */
        val cursor: String? = null,
    )

    private val http = CloudHttp(client, access, ::problemOf)
    private var index: Index = runCatching {
        NoteJson.decodeFromString(Index.serializer(), fileSystem.read(indexFile) { readUtf8() })
    }.getOrElse { Index() }

    private fun keep(changed: Index) {
        index = changed
        indexFile.parent?.let { fileSystem.createDirectories(it) }
        val temporary = indexFile.parent!! / "${indexFile.name}.tmp"
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(Index.serializer(), changed)) }
        fileSystem.atomicMove(temporary, indexFile)
    }

    private fun idsOf(path: String) = index.files.filterValues { it == path }.keys

    override suspend fun changes(cursor: String?): StorageChanges =
        if (cursor != null && cursor == index.cursor) since(cursor) else everything()

    private suspend fun everything(): StorageChanges {
        // Asked for before listing: what changes during the listing is then seen twice, not never.
        val start = get("$API/changes/startPageToken") {}.string("startPageToken") ?: throw unexpected("no page token")
        val files = mutableMapOf<String, String>()
        val sizes = mutableMapOf<String, Long>()
        var folder: String? = null
        var page: String? = null
        do {
            val answer = get("$API/files") {
                parameter("q", "trashed = false")
                parameter("fields", "nextPageToken, files($FILE_FIELDS)")
                parameter("orderBy", "createdTime")
                parameter("pageSize", "1000")
                page?.let { parameter("pageToken", it) }
            }
            for (file in answer.array("files")) {
                val id = file.string("id") ?: continue
                val name = file.string("name") ?: continue
                if (file.string("mimeType") == FOLDER_TYPE) {
                    if (name == FOLDER_NAME && folder == null) folder = id
                } else {
                    files[id] = name
                    sizes[name] = file.string("size")?.toLongOrNull() ?: 0L
                }
            }
            page = answer.string("nextPageToken")
        } while (page != null)
        keep(Index(folder, files, start))
        return StorageChanges(sizes, emptySet(), start, isEverything = true)
    }

    private suspend fun since(cursor: String): StorageChanges {
        val files = index.files.toMutableMap()
        var folder = index.folder
        val sizes = mutableMapOf<String, Long>()
        val touched = mutableSetOf<String>()
        var page: String? = cursor
        var next: String? = null
        while (page != null) {
            val answer = get("$API/changes") {
                parameter("pageToken", page)
                parameter("pageSize", "1000")
                parameter("fields", "nextPageToken, newStartPageToken, changes(fileId, removed, file($FILE_FIELDS, trashed))")
            }
            for (change in answer.array("changes")) {
                val id = change.string("fileId") ?: continue
                val file = change["file"] as? JsonObject
                val gone = change.string("removed") == "true" || file == null || file.string("trashed") == "true"
                if (gone) {
                    if (id == folder) folder = null
                    files.remove(id)?.let(touched::add)
                } else if (file!!.string("mimeType") != FOLDER_TYPE) {
                    val name = file.string("name") ?: continue
                    // Renamed by hand: gone from where it was.
                    files.put(id, name)?.takeIf { it != name }?.let(touched::add)
                    touched += name
                    sizes[name] = file.string("size")?.toLongOrNull() ?: 0L
                }
            }
            page = answer.string("nextPageToken")
            next = answer.string("newStartPageToken") ?: next
        }
        val there = files.values.toSet()
        keep(Index(folder, files, next ?: cursor))
        return StorageChanges(
            files = sizes.filterKeys { it in there },
            removed = touched - there,
            cursor = next ?: cursor,
            isEverything = false,
        )
    }

    override suspend fun read(path: String, into: Path) {
        for (id in idsOf(path)) {
            try {
                http.send(request = { url("$API/files/$id"); parameter("alt", "media") }) { response ->
                    fileSystem.sink(into).buffer().use { response.copyTo(it) }
                }
                return
            } catch (_: SyncProblem.Gone) {
                keep(index.copy(files = index.files - id))
            }
        }
        throw SyncProblem.Gone(path)
    }

    override suspend fun write(path: String, from: Path) {
        val id = try {
            upload(path, from, folder())
        } catch (_: SyncProblem.Gone) {
            // The folder is not there any more.
            keep(index.copy(folder = null))
            upload(path, from, folder())
        }
        keep(index.copy(files = index.files + (id to path)))
    }

    private suspend fun folder(): String {
        index.folder?.let { return it }
        val made = NoteJson.parseToJsonElement(
            http.text {
                method = HttpMethod.Post
                url("$API/files")
                parameter("fields", "id")
                setBody(json(buildJsonObject { put("name", FOLDER_NAME); put("mimeType", FOLDER_TYPE) }))
            },
        ).jsonObject.string("id") ?: throw unexpected("a folder without an id")
        keep(index.copy(folder = made))
        return made
    }

    private suspend fun upload(path: String, from: Path, folder: String): String {
        val size = fileSystem.metadata(from).size ?: 0L
        val about = buildJsonObject {
            put("name", path)
            put("parents", buildJsonArray { add(JsonPrimitive(folder)) })
        }
        val answer = if (size <= wholeUpToBytes) uploadWhole(about, from) else uploadInPieces(about, from, size)
        return NoteJson.parseToJsonElement(answer).jsonObject.string("id") ?: throw unexpected("a file without an id")
    }

    private suspend fun uploadWhole(about: JsonObject, from: Path): String {
        val body = Buffer()
            .writeUtf8("--$BOUNDARY\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
            .writeUtf8(about.toString())
            .writeUtf8("\r\n--$BOUNDARY\r\nContent-Type: application/octet-stream\r\n\r\n")
        fileSystem.source(from).use { body.writeAll(it) }
        val bytes = body.writeUtf8("\r\n--$BOUNDARY--\r\n").readByteArray()
        return http.text {
            method = HttpMethod.Post
            url("$UPLOAD/files")
            parameter("uploadType", "multipart")
            parameter("fields", "id")
            setBody(ByteArrayContent(bytes, ContentType("multipart", "related").withParameter("boundary", BOUNDARY)))
        }
    }

    private suspend fun uploadInPieces(about: JsonObject, from: Path, size: Long): String {
        val session = http.send(request = {
            method = HttpMethod.Post
            url("$UPLOAD/files")
            parameter("uploadType", "resumable")
            parameter("fields", "id")
            header("X-Upload-Content-Length", size.toString())
            setBody(json(about))
        }) { it.headers[HttpHeaders.Location] } ?: throw unexpected("no address to upload to")

        var sent = 0L
        var breaks = 0
        while (true) {
            val bytes = if (sent >= size) ByteArray(0) else fileSystem.openReadOnly(from).use { handle ->
                ByteArray(minOf(pieceBytes.toLong(), size - sent).toInt()).also { handle.read(sent, it, 0, it.size) }
            }
            try {
                val done = piece(session, bytes, if (bytes.isEmpty()) "bytes */$size" else "bytes $sent-${sent + bytes.size - 1}/$size")
                done.body?.let { return it }
                // Answering without taking anything must not go on for ever.
                if (done.received <= sent && breaks++ >= MOST_BREAKS) throw SyncProblem.TryLater(CloudHttp.PAUSE_SECONDS)
                sent = done.received
            } catch (problem: SyncProblem) {
                if (problem !is SyncProblem.Offline && problem !is SyncProblem.TryLater || breaks++ >= MOST_BREAKS) throw problem
                val state = piece(session, ByteArray(0), "bytes */$size")
                state.body?.let { return it }
                sent = state.received
            }
        }
    }

    /** [body] once it is all there, before that how much of it is. */
    private class Piece(val body: String?, val received: Long)

    private suspend fun piece(session: String, bytes: ByteArray, range: String): Piece =
        http.send(accept = setOf(RESUME_INCOMPLETE), request = {
            method = HttpMethod.Put
            url(session)
            header(HttpHeaders.ContentRange, range)
            setBody(ByteArrayContent(bytes))
        }) { response ->
            if (response.status.value == RESUME_INCOMPLETE) {
                // No range at all means that nothing has arrived.
                Piece(null, response.headers[HttpHeaders.Range]?.substringAfterLast('-')?.toLongOrNull()?.plus(1) ?: 0L)
            } else {
                Piece(response.bodyAsText(), 0L)
            }
        }

    override suspend fun delete(path: String) {
        for (id in idsOf(path)) {
            try {
                http.text { method = HttpMethod.Delete; url("$API/files/$id") }
            } catch (_: SyncProblem.Gone) {
                // Already what was asked for.
            }
            keep(index.copy(files = index.files - id))
        }
    }

    private suspend fun get(address: String, more: io.ktor.client.request.HttpRequestBuilder.() -> Unit): JsonObject =
        NoteJson.parseToJsonElement(http.text { url(address); more() }).jsonObject

    private fun problemOf(no: CloudRefusal): SyncProblem {
        val error = runCatching { NoteJson.parseToJsonElement(no.body).jsonObject["error"]!!.jsonObject }.getOrNull()
        val reason = error?.array("errors")?.firstOrNull()?.string("reason").orEmpty()
        return when {
            no.status == 404 || no.status == 410 -> SyncProblem.Gone("file")
            reason in TOO_FAST -> SyncProblem.TryLater(no.retryAfterSeconds ?: CloudHttp.PAUSE_SECONDS)
            reason == "storageQuotaExceeded" -> SyncProblem.StorageFull()
            else -> SyncProblem.Refused("Google Drive: ${no.status} $reason ${error?.string("message").orEmpty()}".trim())
        }
    }

    /** Whose Drive this is. */
    suspend fun user(): CloudUser {
        val user = get("$API/about") { parameter("fields", "user(emailAddress, permissionId)") }["user"] as? JsonObject
        val id = user?.string("permissionId") ?: throw unexpected("no account")
        return CloudUser(id, user.string("emailAddress") ?: "Google Drive")
    }

    companion object {
        const val FOLDER_NAME = "NoteApp"

        /** All the app asks for: the files it makes itself. */
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"

        private const val API = "https://www.googleapis.com/drive/v3"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_TYPE = "application/vnd.google-apps.folder"
        private const val FILE_FIELDS = "id, name, mimeType, size"
        private const val BOUNDARY = "noteapp-7f3a9c51e2"
        private const val RESUME_INCOMPLETE = 308
        private const val MOST_BREAKS = 5
        private val TOO_FAST = setOf("userRateLimitExceeded", "rateLimitExceeded", "sharingRateLimitExceeded", "dailyLimitExceeded", "quotaExceeded")
    }
}

internal fun json(value: JsonObject) = ByteArrayContent(value.toString().encodeToByteArray(), ContentType.Application.Json)

internal fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

internal fun JsonObject.array(name: String): List<JsonObject> = (this[name] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

internal fun unexpected(what: String) = SyncProblem.Refused("the service answered with $what")
