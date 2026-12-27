package com.example.noteapp.core.assistant

import com.example.noteapp.core.common.NoteJson
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.readUTF8Line
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.putJsonObject
import okio.ByteString.Companion.toByteString

/** What came in one event of an answer. */
internal class Piece(val text: String = "", val isEnd: Boolean = false, val isCutOff: Boolean = false)

/** Asks over the network, and reads an answer that comes piece by piece as server-sent events. */
abstract class HttpAssistant(client: HttpClient, private val model: String) : Assistant {
    // A model at home may be loaded from the disk first, and think for a while before it says a word.
    private val client = client.config {
        expectSuccess = false
        // What is asked, and the key, are for the address that was set up and no other.
        followRedirects = false
        install(HttpTimeout) { connectTimeoutMillis = 10_000; socketTimeoutMillis = 300_000; requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS }
    }

    protected abstract val modelsUrl: String
    protected abstract val askUrl: String
    protected abstract fun HttpRequestBuilder.identify()
    protected abstract fun body(question: AssistantQuestion, model: String): JsonObject
    /** Null for an event that says nothing of interest. */
    internal abstract fun piece(event: JsonObject): Piece?

    override suspend fun models(): List<String> = reaching {
        val response = client.get(modelsUrl) { identify() }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw failed(response, text)
        // Most put the list under a name, some send it as it is.
        val all = element(text)
        val found = (all as? JsonArray) ?: ((all as? JsonObject)?.get("data") as? JsonArray) ?: throw AssistantFailed(AssistantTrouble.NOT_UNDERSTOOD)
        found.mapNotNull { (it as? JsonObject)?.text("id") }
    }

    override fun ask(question: AssistantQuestion): Flow<AssistantAnswer> = flow {
        reaching {
            client.preparePost(askUrl) {
                identify()
                contentType(ContentType.Application.Json)
                accept(ContentType.Text.EventStream)
                setBody(NoteJson.encodeToString(JsonObject.serializer(), body(question, model)))
            }.execute { response ->
                if (!response.status.isSuccess()) throw failed(response, response.bodyAsText())
                val lines = response.bodyAsChannel()
                val all = StringBuilder()
                var isCutOff = false
                var isWhole = false
                while (true) {
                    val line = lines.readUTF8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") { isWhole = true; break }
                    val event = parsed(data) ?: continue
                    (event["error"] as? JsonObject)?.let { throw AssistantFailed(if (it.text("type") in OVERLOADED) AssistantTrouble.BUSY else AssistantTrouble.NOT_UNDERSTOOD, it.text("message")) }
                    val piece = piece(event) ?: continue
                    isCutOff = isCutOff || piece.isCutOff
                    if (piece.text.isNotEmpty()) { all.append(piece.text); emit(AssistantAnswer(all.toString())) }
                    if (piece.isEnd) isWhole = true
                }
                // The connection ended in the middle of a sentence. What came is still shown.
                if (!isWhole && all.isEmpty()) throw AssistantFailed(AssistantTrouble.NOT_UNDERSTOOD)
                emit(AssistantAnswer(all.toString(), isDone = true, isCutOff = isCutOff || !isWhole))
            }
        }
    }

    private suspend fun <T> reaching(action: suspend () -> T): T = try {
        action()
    } catch (stopped: CancellationException) {
        throw stopped
    } catch (known: AssistantFailed) {
        throw known
    } catch (other: Exception) {
        // Every platform has its own kinds of not getting through.
        throw AssistantFailed(AssistantTrouble.NOT_REACHED, other.message, other)
    }

    private fun failed(response: HttpResponse, text: String): AssistantFailed {
        val said = parsed(text)?.let { all -> (all["error"] as? JsonObject)?.text("message") ?: all.text("error") }?.take(300)
        val trouble = when (response.status.value) {
            401, 403 -> AssistantTrouble.KEY
            402 -> AssistantTrouble.CREDIT
            400, 404, 422 -> if (said == null) AssistantTrouble.NOT_UNDERSTOOD else AssistantTrouble.MODEL
            413 -> AssistantTrouble.TOO_LONG
            408, 429, in 500..599 -> AssistantTrouble.BUSY
            else -> AssistantTrouble.NOT_UNDERSTOOD
        }
        return AssistantFailed(trouble, said)
    }

    private fun element(text: String): JsonElement? = runCatching { NoteJson.parseToJsonElement(text) }.getOrNull()
    internal fun parsed(text: String): JsonObject? = element(text) as? JsonObject
    internal fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull
    internal fun JsonElement?.obj(name: String): JsonObject? = (this as? JsonObject)?.get(name) as? JsonObject

    protected fun ByteArray.base64(): String = toByteString().base64()

    protected companion object {
        /** Room for thinking as well as for what is said. */
        const val LONGEST_ANSWER = 16_000
        private val OVERLOADED = setOf("overloaded_error", "rate_limit_error", "api_error")
    }
}

/**
 * Claude, with the person's own key, or whoever answers the way Claude does.
 *
 * @param api where another provider is, `/v1` and all. Null for Anthropic itself.
 */
class ClaudeAssistant(client: HttpClient, private val key: String, model: String, private val api: String? = null) : HttpAssistant(client, model) {
    override val modelsUrl get() = if (api == null) "https://${AssistantPlan.CLAUDE_HOST}/v1/models?limit=100" else "$api/models"
    override val askUrl get() = (api ?: "https://${AssistantPlan.CLAUDE_HOST}/v1") + "/messages"

    override fun HttpRequestBuilder.identify() {
        header("x-api-key", key)
        // Others look for the key in either place, and know the version that has been there from the start.
        if (api != null) header("Authorization", "Bearer $key")
        header("anthropic-version", if (api == null) "2026-10-21" else "2023-06-01")
    }

    override fun body(question: AssistantQuestion, model: String) = buildJsonObject {
        put("model", model)
        put("max_tokens", LONGEST_ANSWER)
        put("stream", true)
        put("system", question.role)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                putJsonArray("content") {
                    question.png?.let { png ->
                        addJsonObject {
                            put("type", "image")
                            putJsonObject("source") { put("type", "base64"); put("media_type", "image/png"); put("data", png.base64()) }
                        }
                    }
                    addJsonObject { put("type", "text"); put("text", question.text) }
                }
            }
        }
    }

    override fun piece(event: JsonObject): Piece? = when (event.text("type")) {
        "content_block_delta" -> event.obj("delta")?.takeIf { it.text("type") == "text_delta" }?.text("text")?.let { Piece(it) }
        "message_delta" -> when (event.obj("delta")?.text("stop_reason")) {
            "refusal" -> throw AssistantFailed(AssistantTrouble.REFUSED)
            "max_tokens", "model_context_window_exceeded" -> Piece(isCutOff = true)
            else -> null
        }
        "message_stop" -> Piece(isEnd = true)
        else -> null
    }
}

/**
 * The interface that OpenAI began and most others share: Ollama, LM Studio and llama.cpp on the person's own computer,
 * and nearly every service on the internet.
 *
 * @param api the beginning of its addresses, `/v1` and all.
 */
class OpenAiAssistant(client: HttpClient, private val api: String, private val key: String, model: String) : HttpAssistant(client, model) {
    override val modelsUrl get() = "$api/models"
    override val askUrl get() = "$api/chat/completions"

    override fun HttpRequestBuilder.identify() { if (key.isNotBlank()) header("Authorization", "Bearer $key") }

    override fun body(question: AssistantQuestion, model: String) = buildJsonObject {
        put("model", model)
        put("stream", true)
        putJsonArray("messages") {
            addJsonObject { put("role", "system"); put("content", question.role) }
            addJsonObject {
                put("role", "user")
                val png = question.png
                // Many take a list only when there is a picture in it.
                if (png == null) put("content", question.text) else putJsonArray("content") {
                    addJsonObject { put("type", "text"); put("text", question.text) }
                    addJsonObject { put("type", "image_url"); putJsonObject("image_url") { put("url", "data:image/png;base64,${png.base64()}") } }
                }
            }
        }
    }

    override fun piece(event: JsonObject): Piece? {
        val choice = (event["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val end = choice.text("finish_reason")
        if (end == "content_filter") throw AssistantFailed(AssistantTrouble.REFUSED)
        return Piece(choice.obj("delta")?.text("content").orEmpty(), isEnd = end != null, isCutOff = end == "length")
    }
}
