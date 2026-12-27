package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.sync.StorageChanges
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.SyncStorage
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okio.FileSystem
import okio.Path
import okio.buffer
import okio.use

/**
 * OneDrive, in the app's own folder (`Apps/<name of the app>`), which is all that the permission
 * asked for (`Files.ReadWrite.AppFolder`) opens.
 *
 * Everything lies flat in that folder, a file's name being its path with `~` for `/`: one listing
 * then has all of it, where a folder for each note would take a listing for each.
 */
class OneDriveStorage(
    client: HttpClient,
    access: CloudAccess,
    private val fileSystem: FileSystem,
    /** Which file ids are which paths: a deletion is reported by id alone. Can be lost. */
    private val indexFile: Path,
    private val wholeUpToBytes: Long = 4L * 1024 * 1024,
    /** Has to be a multiple of 320 KiB. */
    private val pieceBytes: Int = 32 * 320 * 1024,
) : SyncStorage {
    @Serializable
    private data class Index(val files: Map<String, String> = emptyMap(), val cursor: String? = null)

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

    override suspend fun changes(cursor: String?): StorageChanges {
        if (cursor != null && cursor == index.cursor) {
            try {
                return follow(cursor, index.files, isEverything = false)
            } catch (_: SyncProblem.Gone) {
                // It has forgotten that far back. Start over.
            }
        }
        return try {
            follow("$ROOT/delta", emptyMap(), isEverything = true)
        } catch (_: SyncProblem.Refused) {
            // Not every account's app folder can say what changed. All of them can say what is there.
            follow("$ROOT/children", emptyMap(), isEverything = true)
        }
    }

    private suspend fun follow(from: String, known: Map<String, String>, isEverything: Boolean): StorageChanges {
        val files = known.toMutableMap()
        val sizes = mutableMapOf<String, Long>()
        val touched = mutableSetOf<String>()
        var page: String? = from
        var next: String? = null
        while (page != null) {
            val address = page
            val answer = NoteJson.parseToJsonElement(http.text { url(address) }).jsonObject
            for (item in answer.array("value")) {
                val id = item.string("id") ?: continue
                val path = item.string("name")?.replace('~', '/')
                if ("deleted" in item) {
                    files.remove(id)?.let(touched::add)
                } else if ("file" in item && path != null) {
                    files.put(id, path)?.takeIf { it != path }?.let(touched::add)
                    touched += path
                    sizes[path] = item.string("size")?.toLongOrNull() ?: 0L
                }
            }
            page = answer.string("@odata.nextLink")
            next = answer.string("@odata.deltaLink") ?: next
        }
        val there = files.values.toSet()
        keep(Index(files, next))
        return StorageChanges(sizes.filterKeys { it in there }, if (isEverything) emptySet() else touched - there, next, isEverything)
    }

    override suspend fun read(path: String, into: Path) = http.send(request = { url(address(path) + "/content") }) { response ->
        fileSystem.sink(into).buffer().use { response.copyTo(it) }
    }

    override suspend fun write(path: String, from: Path) {
        val size = fileSystem.metadata(from).size ?: 0L
        val answer = if (size <= wholeUpToBytes) uploadWhole(path, from, size) else {
            try {
                uploadInPieces(path, from, size)
            } catch (refused: SyncProblem.Refused) {
                // Some accounts have been seen to refuse pieces for an app's own folder.
                if (size > LARGEST_WHOLE) throw refused
                uploadWhole(path, from, size)
            }
        }
        NoteJson.parseToJsonElement(answer).jsonObject.string("id")?.let { keep(index.copy(files = index.files + (it to path))) }
    }

    private suspend fun uploadWhole(path: String, from: Path, size: Long): String = http.text {
        method = HttpMethod.Put
        url(address(path) + "/content")
        setBody(FileContent(fileSystem, from, size))
    }

    private suspend fun uploadInPieces(path: String, from: Path, size: Long): String {
        val session = NoteJson.parseToJsonElement(
            http.text {
                method = HttpMethod.Post
                url(address(path) + "/createUploadSession")
                setBody(json(buildJsonObject { put("item", buildJsonObject { put("@microsoft.graph.conflictBehavior", "replace") }) }))
            },
        ).jsonObject.string("uploadUrl") ?: throw unexpected("no address to upload to")

        var sent = 0L
        var breaks = 0
        while (true) {
            val answer = try {
                val bytes = fileSystem.openReadOnly(from).use { handle ->
                    ByteArray(minOf(pieceBytes.toLong(), size - sent).toInt()).also { handle.read(sent, it, 0, it.size) }
                }
                http.send(withToken = false, request = {
                    method = HttpMethod.Put
                    url(session)
                    header(HttpHeaders.ContentRange, "bytes $sent-${sent + bytes.size - 1}/$size")
                    setBody(ByteArrayContent(bytes, ContentType.Application.OctetStream))
                }) { it.bodyAsText() }
            } catch (problem: SyncProblem) {
                if (problem !is SyncProblem.Offline && problem !is SyncProblem.TryLater || breaks++ >= MOST_BREAKS) throw problem
                http.send(withToken = false, request = { url(session) }) { it.bodyAsText() }
            }
            val said = NoteJson.parseToJsonElement(answer).jsonObject
            if (said.string("id") != null) return answer
            val received = (said["nextExpectedRanges"] as? JsonArray)?.firstOrNull()
                ?.let { (it as? JsonPrimitive)?.contentOrNull }?.substringBefore('-')?.toLongOrNull()
                ?: throw unexpected("no word of what is missing")
            if (received >= size) throw unexpected("a finished upload that is not a file")
            if (received <= sent && breaks++ >= MOST_BREAKS) throw SyncProblem.TryLater(CloudHttp.PAUSE_SECONDS)
            sent = received
        }
    }

    override suspend fun delete(path: String) {
        try {
            http.text { method = HttpMethod.Delete; url(address(path)) }
        } catch (_: SyncProblem.Gone) {
            // Already what was asked for.
        }
        keep(index.copy(files = index.files.filterValues { it != path }))
    }

    /** Whose OneDrive this is, as far as the app's own folder tells. Asking makes the folder. */
    suspend fun user(): CloudUser {
        val folder = NoteJson.parseToJsonElement(http.text { url(ROOT) }).jsonObject
        val drive = (folder["parentReference"] as? JsonObject)?.string("driveId") ?: throw unexpected("no account")
        val name = ((folder["createdBy"] as? JsonObject)?.get("user") as? JsonObject)?.string("displayName")
        return CloudUser(drive, name ?: "OneDrive")
    }

    /** Every character of a path here is one that needs no escaping. */
    private fun address(path: String) = "$ROOT:/${path.replace('/', '~')}:"

    private fun problemOf(no: CloudRefusal): SyncProblem {
        val error = runCatching { NoteJson.parseToJsonElement(no.body).jsonObject["error"] as JsonObject }.getOrNull()
        val code = error?.string("code").orEmpty()
        return when {
            no.status == 404 || no.status == 410 -> SyncProblem.Gone("file")
            no.status == 507 || code == "quotaLimitReached" -> SyncProblem.StorageFull()
            no.status == 509 || code == "activityLimitReached" -> SyncProblem.TryLater(no.retryAfterSeconds ?: CloudHttp.PAUSE_SECONDS)
            else -> SyncProblem.Refused("OneDrive: ${no.status} $code ${error?.string("message").orEmpty()}".trim())
        }
    }

    companion object {
        /** All the app asks for: its own folder, and to stay signed in. */
        val SCOPES = listOf("Files.ReadWrite.AppFolder", "offline_access")
        private const val ROOT = "https://graph.microsoft.com/v1.0/me/drive/special/approot"
        private const val LARGEST_WHOLE = 250L * 1000 * 1000
        private const val MOST_BREAKS = 5
    }
}

/** A file as a request's body, read as it is sent. */
internal class FileContent(private val fileSystem: FileSystem, private val path: Path, size: Long) : OutgoingContent.WriteChannelContent() {
    override val contentLength: Long = size
    override val contentType: ContentType = ContentType.Application.OctetStream

    override suspend fun writeTo(channel: ByteWriteChannel) {
        fileSystem.source(path).buffer().use { source ->
            val piece = ByteArray(64 * 1024)
            while (true) {
                val count = source.read(piece)
                if (count < 0) break
                channel.writeFully(piece, 0, count)
            }
        }
    }
}
