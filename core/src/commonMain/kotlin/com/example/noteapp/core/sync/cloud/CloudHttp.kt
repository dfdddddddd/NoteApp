package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.sync.SyncProblem
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import okio.BufferedSink

/** Whoever the person signed in as. */
interface CloudAccess {
    /**
     * A token to make requests with, a new one when [refresh] says the last was turned down.
     * Throws [SyncProblem.SignInNeeded] when it takes the person to get one.
     */
    suspend fun token(refresh: Boolean): String
}

/** Someone's account at a service: [id] to tell it from another, [label] to show. */
data class CloudUser(val id: String, val label: String)

/** An answer that says no: its status, and its body for whoever knows how that service puts it. */
class CloudRefusal(val status: Int, val body: String, val retryAfterSeconds: Long?)

/** What Drive and OneDrive have in common: a token, one second try with a new one, and errors. */
internal class CloudHttp(
    private val client: HttpClient,
    private val access: CloudAccess,
    /** What the service means by a refusal. 401 and server errors are dealt with here. */
    private val problemOf: (CloudRefusal) -> SyncProblem,
) {
    /** Makes a request and hands a good answer to [use]. */
    suspend fun <T> send(
        /** Statuses besides the 2xx ones that [use] wants to see. */
        accept: Set<Int> = emptySet(),
        /** False for an address that is itself the permission, and must not be told the token. */
        withToken: Boolean = true,
        request: HttpRequestBuilder.() -> Unit,
        use: suspend (HttpResponse) -> T,
    ): T {
        var again = false
        while (true) {
            val token = if (withToken) access.token(refresh = again) else ""
            var refusal: CloudRefusal? = null
            val answer = try {
                client.prepareRequest {
                    request()
                    if (withToken) header(HttpHeaders.Authorization, "Bearer $token")
                }.execute { response ->
                    if (response.status.isSuccess() || response.status.value in accept) {
                        listOf(use(response))
                    } else {
                        refusal = CloudRefusal(
                            status = response.status.value,
                            body = response.bodyAsText().take(LONGEST_ERROR),
                            retryAfterSeconds = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull(),
                        )
                        emptyList()
                    }
                }
            } catch (broken: Exception) {
                if (!isBrokenConnection(broken)) throw broken
                throw SyncProblem.Offline(broken)
            }
            val no = refusal ?: return answer.single()
            if (no.status == HttpStatusCode.Unauthorized.value) {
                if (!withToken) throw SyncProblem.TryLater(CloudHttp.PAUSE_SECONDS)
                if (again) throw SyncProblem.SignInNeeded("the new token was turned down as well")
                again = true
                continue
            }
            if (no.status == HttpStatusCode.TooManyRequests.value || no.status >= 500 && no.status != HttpStatusCode.InsufficientStorage.value) {
                throw SyncProblem.TryLater(no.retryAfterSeconds ?: PAUSE_SECONDS)
            }
            throw problemOf(no)
        }
    }

    suspend fun text(request: HttpRequestBuilder.() -> Unit): String = send(request = request) { it.bodyAsText() }

    companion object {
        const val PAUSE_SECONDS = 60L
        private const val LONGEST_ERROR = 4_000
    }
}

/** Java has one kind of exception for this. On an iPad the network's is another than the files'. */
internal fun isBrokenConnection(what: Throwable): Boolean = what is okio.IOException || what is kotlinx.io.IOException

/** Copies the body to [sink] piece by piece: a recording need not fit in memory. */
internal suspend fun HttpResponse.copyTo(sink: BufferedSink) {
    val channel = bodyAsChannel()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val count = channel.readAvailable(buffer, 0, buffer.size)
        if (count < 0) break
        sink.write(buffer, 0, count)
    }
}
