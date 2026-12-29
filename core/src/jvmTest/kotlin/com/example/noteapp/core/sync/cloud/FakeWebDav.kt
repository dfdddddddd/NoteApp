package com.example.noteapp.core.sync.cloud

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.headersOf
import io.ktor.util.date.GMTDate
import io.ktor.http.toHttpDate
import java.net.URLDecoder

/** A server that speaks WebDAV the way RFC 4918 has it, with the oddities real ones have to be switched on. */
class FakeWebDav {
    /** By path, without the `/` at the end. */
    val folders = mutableSetOf("", "/dav", "/dav/home")
    val files = linkedMapOf<String, ByteArray>()
    val requests = mutableListOf<HttpRequestData>()
    var authorization = "Basic bWU6c2VjcmV0" // me:secret
    var nowMillis = 1_800_000_000_000L
    private val changedAt = mutableMapOf<String, Long>()

    /** What its folders' dates are worth. */
    var datesFolders = true

    /** Which addresses it takes for its own. Behind something that does the encrypting, not the one the app has. */
    var isItsOwn: (String) -> Boolean = { true }
    var canMove = true

    /** Keeps only so much of what it is sent, and says that all is well. */
    var keepsAtMost = Int.MAX_VALUE

    /** Before anything is done. May answer, or throw for a connection that breaks. */
    var fault: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData? = { null }

    /** After it was done, when the answer can still get lost. */
    var after: (HttpRequestData) -> Unit = {}

    val client = HttpClient(MockEngine { request ->
        requests += request
        fault(request)?.let { return@MockEngine it }
        if (request.headers["Authorization"] != authorization) {
            return@MockEngine respond("", HttpStatusCode.Unauthorized, headersOf("WWW-Authenticate", "Basic realm=\"nas\""))
        }
        answer(request).also { after(request) }
    }) { followRedirects = false }

    fun touch(path: String) { changedAt[path.substringBeforeLast('/')] = nowMillis }
    fun put(path: String, bytes: ByteArray) { files[path] = bytes; touch(path) }
    fun count(verb: String, depth: String? = null) = requests.count { it.method.value == verb && (depth == null || it.headers["Depth"] == depth) }

    private fun nowhere(path: String) = path.substringBeforeLast('/') !in folders

    private suspend fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val path = URLDecoder.decode(request.url.encodedPath, "UTF-8").trimEnd('/')
        fun say(status: Int) = respond("", HttpStatusCode.fromValue(status))
        return when (request.method.value) {
            "PROPFIND" -> when (path) {
                in folders -> list(listOf(path) + if (request.headers["Depth"] == "1") (folders + files.keys).filter { it != path && it.substringBeforeLast('/') == path && it.isNotEmpty() } else emptyList())
                in files -> list(listOf(path))
                else -> say(404)
            }
            "MKCOL" -> if (path in folders || path in files) say(405) else if (nowhere(path)) say(409) else { folders += path; touch(path); say(201) }
            "PUT" -> if (nowhere(path)) say(409) else {
                val body = request.body.toByteArray()
                check(body.size.toLong() == request.body.contentLength)
                put(path, body.copyOf(minOf(body.size, keepsAtMost))); say(201)
            }
            "GET" -> files[path]?.let { respond(it) } ?: say(404)
            "DELETE" -> { check(path !in folders) { "a whole folder" }; if (files.remove(path) == null) say(404) else { touch(path); say(204) } }
            "MOVE" -> {
                val to = request.headers["Destination"]!!
                if (!canMove) return say(405)
                if (!isItsOwn(to)) return say(502)
                val target = URLDecoder.decode(if (to.startsWith("/")) to else Url(to).encodedPath, "UTF-8")
                val bytes = files.remove(path) ?: return say(404)
                val status = if (target in files) 204 else 201
                put(target, bytes); touch(path)
                say(status)
            }
            else -> error("not something it knows: ${request.method}")
        }
    }

    private fun MockRequestHandleScope.list(paths: List<String>): HttpResponseData {
        val text = paths.joinToString("", """<?xml version="1.0" encoding="utf-8"?><D:multistatus xmlns:D="DAV:">""", "</D:multistatus>") { path ->
            val date = GMTDate(if (datesFolders) changedAt[path] ?: 0L else 0L).toHttpDate()
            val about = if (path in folders) "<D:resourcetype><D:collection/></D:resourcetype><D:getlastmodified>$date</D:getlastmodified>"
            else "<D:resourcetype/><D:getcontentlength>${files.getValue(path).size}</D:getcontentlength>"
            "<D:response><D:href>$path${if (path in folders) "/" else ""}</D:href><D:propstat><D:prop>$about</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"
        }
        return respond(text, HttpStatusCode.MultiStatus, headersOf("Date", GMTDate(nowMillis).toHttpDate()))
    }
}

val HttpRequestData.verb: String get() = method.value
