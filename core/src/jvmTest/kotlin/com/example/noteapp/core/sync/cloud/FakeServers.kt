package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.common.NoteJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** What both pretend services share: tokens, faults to inject, and a record of what was asked. */
abstract class FakeServer {
    var goodToken = "token-1"
    val requests = mutableListOf<HttpRequestData>()

    /** How much of a piece it keeps: a service may say it has less than it was sent. */
    var keepsAtMost = Int.MAX_VALUE

    /** Answers before anything else does; null to go on. May throw, for a connection that breaks. */
    var fault: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { null }

    val client = HttpClient(MockEngine { request ->
        requests += request
        fault(request)?.let { return@MockEngine it }
        if (needsToken(request) && request.headers[HttpHeaders.Authorization] != "Bearer $goodToken") {
            return@MockEngine respond("""{"error":{"code":401}}""", HttpStatusCode.Unauthorized)
        }
        answer(request)
    })

    /** Someone signed in, whose token goes stale and can be had anew. */
    inner class Access(var token: String = goodToken) : CloudAccess {
        var refreshes = 0
        override suspend fun token(refresh: Boolean): String {
            if (refresh) { refreshes += 1; token = goodToken }
            return token
        }
    }

    protected open fun needsToken(request: HttpRequestData) = true
    protected abstract suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData

    protected fun MockRequestHandleScope.json(value: JsonObject, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(value.toString(), status, headersOf(HttpHeaders.ContentType, "application/json"))

    fun count(method: HttpMethod, part: String) = requests.count { it.method == method && part in it.url.toString() }
}

class UploadInProgress(val size: Long, val name: String, val parent: String?) { var bytes = ByteArray(0) }

/** Takes a piece of an upload the way both services do. */
fun UploadInProgress.take(request: HttpRequestData, body: ByteArray, keepsAtMost: Int) {
    val range = request.headers[HttpHeaders.ContentRange]!!
    if (range.startsWith("bytes */")) return
    val from = range.removePrefix("bytes ").substringBefore('-').toInt()
    check(from == bytes.size) { "a piece from $from when ${bytes.size} are there" }
    check(range.substringAfter('/').toLong() == size)
    bytes += body.copyOf(minOf(body.size, keepsAtMost))
}

class FakeDrive : FakeServer() {
    class File(val id: String, var name: String, val folder: Boolean, val parent: String?, var bytes: ByteArray, var trashed: Boolean = false)

    val files = linkedMapOf<String, File>()
    private val log = mutableListOf<String>()
    private val uploads = mutableMapOf<String, UploadInProgress>()
    private var made = 0
    var pageSize = 1000

    fun add(name: String, folder: Boolean, parent: String?, bytes: ByteArray): File {
        if (parent != null) require(parent in files) { "no such folder" }
        return File("id${made++}", name, folder, parent, bytes).also { files[it.id] = it; log += it.id }
    }

    fun trash(id: String) {
        files.values.filter { it.id == id || it.parent == id }.forEach { it.trashed = true; log += it.id }
    }

    fun remove(id: String) { files.values.filter { it.id == id || it.parent == id }.forEach { files.remove(it.id); log += it.id } }

    private fun about(file: File) = buildJsonObject {
        put("id", file.id); put("name", file.name); put("trashed", file.trashed)
        put("mimeType", if (file.folder) "application/vnd.google-apps.folder" else "application/octet-stream")
        if (!file.folder) put("size", file.bytes.size.toString())
    }

    private fun MockRequestHandleScope.notFound() = respond("""{"error":{"code":404,"errors":[{"reason":"notFound"}]}}""", HttpStatusCode.NotFound)

    override suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath
        val query = request.url.parameters
        return when {
            path == "/drive/v3/changes/startPageToken" -> json(buildJsonObject { put("startPageToken", "${log.size}") })
            path == "/drive/v3/about" -> json(buildJsonObject { put("user", buildJsonObject { put("permissionId", "42"); put("emailAddress", "someone@example.com") }) })
            path == "/drive/v3/files" && request.method == HttpMethod.Get -> {
                check(query["q"] == "trashed = false")
                val from = query["pageToken"]?.toInt() ?: 0
                val all = files.values.filter { !it.trashed }
                json(buildJsonObject {
                    put("files", buildJsonArray { all.drop(from).take(pageSize).forEach { add(about(it)) } })
                    if (from + pageSize < all.size) put("nextPageToken", "${from + pageSize}")
                })
            }
            path == "/drive/v3/files" && request.method == HttpMethod.Post -> {
                val asked = NoteJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                json(about(add(asked["name"]!!.jsonPrimitive.content, true, null, ByteArray(0))))
            }
            path == "/drive/v3/changes" -> {
                val from = query["pageToken"]!!.toInt()
                json(buildJsonObject {
                    put("changes", buildJsonArray {
                        for (id in log.drop(from).take(pageSize)) add(buildJsonObject {
                            put("fileId", id); put("removed", id !in files)
                            files[id]?.let { put("file", about(it)) }
                        })
                    })
                    if (from + pageSize < log.size) put("nextPageToken", "${from + pageSize}") else put("newStartPageToken", "${log.size}")
                })
            }
            path.startsWith("/drive/v3/files/") -> {
                val file = files[path.substringAfterLast('/')] ?: return notFound()
                if (request.method == HttpMethod.Delete) { remove(file.id); respond("", HttpStatusCode.NoContent) } else { check(query["alt"] == "media"); respond(file.bytes) }
            }
            path == "/upload/drive/v3/files" && query["uploadType"] == "multipart" -> {
                val text = request.body.toByteArray().toString(Charsets.ISO_8859_1)
                val boundary = "--" + request.body.contentType!!.parameter("boundary")!!
                val parts = text.split(boundary).drop(1).dropLast(1).map { it.substringAfter("\r\n\r\n").removeSuffix("\r\n") }
                create(NoteJson.parseToJsonElement(parts[0]).jsonObject, parts[1].toByteArray(Charsets.ISO_8859_1)) ?: notFound()
            }
            path == "/upload/drive/v3/files" -> {
                val asked = NoteJson.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                val parent = asked["parents"]!!.jsonArray.single().jsonPrimitive.content
                if (parent !in files) return notFound()
                val id = "u${uploads.size}"
                uploads[id] = UploadInProgress(request.headers["X-Upload-Content-Length"]!!.toLong(), asked["name"]!!.jsonPrimitive.content, parent)
                respond("", HttpStatusCode.OK, headersOf(HttpHeaders.Location, "https://www.googleapis.com/upload/session/$id"))
            }
            path.startsWith("/upload/session/") -> {
                val upload = uploads.getValue(path.substringAfterLast('/'))
                upload.take(request, request.body.toByteArray(), keepsAtMost)
                if (upload.bytes.size.toLong() == upload.size) return json(about(add(upload.name, false, upload.parent, upload.bytes)))
                val range = if (upload.bytes.isEmpty()) headersOf() else headersOf(HttpHeaders.Range, "bytes=0-${upload.bytes.size - 1}")
                respond("", HttpStatusCode(308, "Resume Incomplete"), range)
            }
            else -> error("not something Drive knows: ${request.method} ${request.url}")
        }
    }

    private fun MockRequestHandleScope.create(asked: JsonObject, bytes: ByteArray): HttpResponseData? {
        val parent = asked["parents"]!!.jsonArray.single().jsonPrimitive.content
        if (parent !in files) return null
        return json(about(add(asked["name"]!!.jsonPrimitive.content, false, parent, bytes)))
    }
}

class FakeOneDrive : FakeServer() {
    class File(val id: String, val name: String, val bytes: ByteArray)

    val files = linkedMapOf<String, File>()
    private val log = mutableListOf<String>()
    private val uploads = mutableMapOf<String, UploadInProgress>()
    private var made = 0
    var pageSize = 1000
    var forgetsBefore = 0

    fun put(name: String, bytes: ByteArray): File {
        val id = files.values.find { it.name == name }?.id ?: "od${made++}"
        return File(id, name, bytes).also { files[id] = it; log += id }
    }

    fun remove(name: String) { files.values.find { it.name == name }?.let { files.remove(it.id); log += it.id } }

    private fun about(file: File) = buildJsonObject {
        put("id", file.id); put("name", file.name); put("size", file.bytes.size); put("file", buildJsonObject {})
    }

    override fun needsToken(request: HttpRequestData): Boolean {
        val open = request.url.host != "graph.microsoft.com"
        if (open) check(request.headers[HttpHeaders.Authorization] == null) { "the token was told to ${request.url.host}" }
        return !open
    }

    override suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath
        val root = "/v1.0/me/drive/special/approot"
        if (path.startsWith("/session/")) {
            val upload = uploads.getValue(path.substringAfterLast('/'))
            if (request.method == HttpMethod.Put) upload.take(request, request.body.toByteArray(), keepsAtMost)
            if (upload.bytes.size.toLong() == upload.size) return json(about(put(upload.name, upload.bytes)), HttpStatusCode.Created)
            return json(buildJsonObject { put("nextExpectedRanges", buildJsonArray { add(JsonPrimitive("${upload.bytes.size}-")) }) }, HttpStatusCode.Accepted)
        }
        if (path.startsWith("/blob/")) return respond(files.getValue(path.substringAfterLast('/')).bytes)
        if (path == "$root/delta") {
            val token = request.url.parameters["token"]
            if (token != null && !token.startsWith("all") && token.toInt() < forgetsBefore) return respond("""{"error":{"code":"resyncRequired"}}""", HttpStatusCode.Gone)
            val everything = token == null || token.startsWith("all")
            val from = token?.removePrefix("all")?.toInt() ?: 0
            val ids = if (everything) files.keys.toList() else log.toList()
            return json(buildJsonObject {
                put("value", buildJsonArray {
                    if (from == 0) add(buildJsonObject { put("id", "root"); put("name", "NoteApp"); put("folder", buildJsonObject {}) })
                    for (id in ids.drop(from).take(pageSize)) add(files[id]?.let(::about) ?: buildJsonObject { put("id", id); put("deleted", buildJsonObject {}) })
                })
                val address = "https://graph.microsoft.com$root/delta?token="
                if (from + pageSize < ids.size) put("@odata.nextLink", address + (if (everything) "all" else "") + (from + pageSize)) else put("@odata.deltaLink", address + log.size)
            })
        }
        if (path == "$root/children") return json(buildJsonObject { put("value", buildJsonArray { files.values.forEach { add(about(it)) } }) })
        if (path == root) return json(buildJsonObject { put("id", "root"); put("parentReference", buildJsonObject { put("driveId", "d42") }) })
        val name = path.removePrefix("$root:/").substringBefore(':')
        val action = path.substringAfterLast(':')
        val file = files.values.find { it.name == name }
        fun missing() = respond("""{"error":{"code":"itemNotFound"}}""", HttpStatusCode.NotFound)
        return when {
            action == "/content" && request.method == HttpMethod.Put -> json(about(put(name, request.body.toByteArray())), HttpStatusCode.Created)
            action == "/content" -> if (file == null) missing() else respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://files.example/blob/${file.id}"))
            action == "/createUploadSession" -> {
                val id = "s${uploads.size}"
                uploads[id] = UploadInProgress(sizeOfNext, name, null)
                json(buildJsonObject { put("uploadUrl", "https://upload.example/session/$id") })
            }
            request.method == HttpMethod.Delete -> if (file == null) missing() else { remove(name); respond("", HttpStatusCode.NoContent) }
            else -> error("not something OneDrive knows: ${request.method} ${request.url}")
        }
    }

    /** OneDrive learns the size from the first piece; this one is told by the test. */
    var sizeOfNext = 0L
}

fun broken(): Nothing = throw IOException("connection reset")
