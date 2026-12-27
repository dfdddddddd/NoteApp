package com.example.noteapp.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors
import kotlinx.coroutines.CompletableDeferred

/**
 * Waits for the browser to come back from signing in: it is sent to an address that only this computer can
 * reach, with a code in it. [state] is what the answer has to repeat, so that no other page can give one.
 */
class BrowserAnswer(
    host: String,
    private val state: String,
    private val page: (allowed: Boolean) -> String,
    /** Opens an address in the browser; false when there is none. */
    private val browse: (String) -> Boolean = { false },
) : SignInDoor {
    private val said = CompletableDeferred<BrowserSaid>()
    private val threads = Executors.newCachedThreadPool { work -> Thread(work, "sign-in").apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = threads
        createContext("/", ::answer)
        start()
    }
    override val address: String = "http://$host:${server.address.port}"

    override fun open(page: String): Boolean = browse(page)
    override suspend fun await(): BrowserSaid = said.await()

    private fun answer(exchange: HttpExchange) {
        val given = parameters(exchange.requestURI.rawQuery)
        val answer = BrowserSaid(given["code"], given["error"])
        // Browsers also ask for an icon.
        val isOurs = exchange.requestMethod == "GET" && exchange.requestURI.path == "/" && given["state"] == state && (answer.code != null || answer.error != null)
        val text = if (isOurs) page(answer.code != null).encodeToByteArray() else ByteArray(0)
        exchange.responseHeaders["Content-Type"] = "text/html; charset=utf-8"
        exchange.responseHeaders["Cache-Control"] = "no-store"
        exchange.sendResponseHeaders(if (isOurs) 200 else 404, if (text.isEmpty()) -1 else text.size.toLong())
        exchange.responseBody.use { it.write(text) }
        if (isOurs) said.complete(answer)
    }

    private fun parameters(query: String?): Map<String, String> = query.orEmpty().split('&').filter { '=' in it }.associate {
        it.substringBefore('=') to runCatching { URLDecoder.decode(it.substringAfter('='), "UTF-8") }.getOrDefault("")
    }

    override fun close() {
        server.stop(0)
        threads.shutdown()
    }
}
