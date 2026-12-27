package com.example.noteapp.core.assistant

import com.example.noteapp.core.common.NoteJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class HttpAssistantTest {
    private class Asked(val url: String, val headers: Map<String, String?>, val body: JsonObject?)

    private val asked = ArrayList<Asked>()
    private fun answering(text: String, status: HttpStatusCode = HttpStatusCode.OK) = HttpClient(MockEngine { request ->
        val body = request.body.toByteArray().decodeToString()
        asked += Asked(request.url.toString(), listOf("x-api-key", "anthropic-version", "Authorization").associateWith { request.headers[it] }, body.takeIf { it.isNotEmpty() }?.let { NoteJson.parseToJsonElement(it).jsonObject })
        respond(text, status)
    })
    private fun claude(text: String, status: HttpStatusCode = HttpStatusCode.OK) = ClaudeAssistant(answering(text, status), "my-key", "model-a")
    private fun own(text: String, status: HttpStatusCode = HttpStatusCode.OK, key: String = "") = OpenAiAssistant(answering(text, status), "http://pc:11434/v1", key, "model-b")
    private val question = AssistantQuestion("role", "what is it?", byteArrayOf(1, 2, 3))

    private fun claudeSays(vararg words: String, stop: String = "end_turn", isWhole: Boolean = true) = buildString {
        append("event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"m\"}}\n\n")
        append("data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"hm\"}}\n\n")
        append("event: ping\ndata: {\"type\":\"ping\"}\n\n")
        for (word in words) append("data: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"$word\"}}\n\n")
        if (isWhole) append("data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"$stop\"}}\n\ndata: {\"type\":\"message_stop\"}\n\n")
    }

    @Test
    fun claudeIsAskedWithTheKeyAndThePicture() = runTest {
        val answers = claude(claudeSays("Žluť ", "a voda")).ask(question).toList()
        assertEquals(listOf("Žluť ", "Žluť a voda", "Žluť a voda"), answers.map { it.text })
        assertEquals(listOf(false, false, true), answers.map { it.isDone })
        assertFalse(answers.last().isCutOff)
        val request = asked.single()
        assertEquals("https://api.anthropic.com/v1/messages", request.url)
        assertEquals("my-key", request.headers["x-api-key"])
        assertTrue(request.headers["anthropic-version"] != null)
        assertEquals("model-a", request.body!!.getValue("model").jsonPrimitive.content)
        assertEquals("true", request.body.getValue("stream").jsonPrimitive.content)
        val content = request.body.getValue("messages").jsonArray.single().jsonObject.getValue("content").jsonArray
        assertEquals("AQID", content[0].jsonObject.getValue("source").jsonObject.getValue("data").jsonPrimitive.content)
        assertEquals("what is it?", content[1].jsonObject.getValue("text").jsonPrimitive.content)
    }

    @Test
    fun anAnswerThatEndsEarlySaysSo() = runTest {
        assertTrue(claude(claudeSays("Long", stop = "max_tokens")).ask(question).toList().last().isCutOff)
        // The connection was lost.
        val lost = claude(claudeSays("Half a", isWhole = false)).ask(question).toList().last()
        assertEquals("Half a", lost.text)
        assertTrue(lost.isDone && lost.isCutOff)
    }

    @Test
    fun whatWentWrongIsToldApart() = runTest {
        suspend fun troubleOf(assistant: Assistant) = assertFailsWith<AssistantFailed> { assistant.ask(question).toList() }
        fun error(type: String, message: String) = "{\"type\":\"error\",\"error\":{\"type\":\"$type\",\"message\":\"$message\"}}"
        assertEquals(AssistantTrouble.KEY, troubleOf(claude(error("authentication_error", "invalid x-api-key"), HttpStatusCode.Unauthorized)).trouble)
        troubleOf(claude(error("invalid_request_error", "Your credit balance is too low"), HttpStatusCode.BadRequest)).let {
            assertEquals(AssistantTrouble.MODEL, it.trouble)
            assertEquals("Your credit balance is too low", it.said)
        }
        assertEquals(AssistantTrouble.BUSY, troubleOf(claude(error("rate_limit_error", "slow down"), HttpStatusCode.TooManyRequests)).trouble)
        assertEquals(AssistantTrouble.TOO_LONG, troubleOf(claude(error("request_too_large", "big"), HttpStatusCode.PayloadTooLarge)).trouble)
        assertEquals(AssistantTrouble.REFUSED, troubleOf(claude(claudeSays(stop = "refusal"))).trouble)
        assertEquals(AssistantTrouble.BUSY, troubleOf(claude("event: error\ndata: ${error("overloaded_error", "Overloaded")}\n\n")).trouble)
        assertEquals(AssistantTrouble.NOT_UNDERSTOOD, troubleOf(claude("<html>Sign in to the café's network</html>")).trouble)
        assertEquals(AssistantTrouble.MODEL, troubleOf(own("{\"error\":{\"message\":\"model not found\"}}", HttpStatusCode.NotFound)).trouble)
        assertEquals(AssistantTrouble.NOT_REACHED, troubleOf(ClaudeAssistant(HttpClient(MockEngine { throw IOException("no route") }), "k", "m")).trouble)
    }

    @Test
    fun nobodyIsSentOnToSomebodyElse() = runTest {
        val urls = ArrayList<String>()
        val client = HttpClient(MockEngine { request -> urls += request.url.toString(); respond("", HttpStatusCode.Found, headersOf("Location", "http://elsewhere/v1/models")) })
        val own = OpenAiAssistant(client, "http://pc:11434/v1", "secret", "model-b")
        assertEquals(AssistantTrouble.NOT_UNDERSTOOD, assertFailsWith<AssistantFailed> { own.models() }.trouble)
        assertEquals(listOf("http://pc:11434/v1/models"), urls)
    }

    @Test
    fun theOwnComputerIsAskedTheWayOthersAre() = runTest {
        val stream = "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"reasoning\":\"hm\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"x = 2\"}}]}\n\ndata: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: {\"choices\":[],\"usage\":{}}\n\ndata: [DONE]\n\n"
        val answers = own(stream).ask(question).toList()
        assertEquals("x = 2", answers.last().text)
        assertFalse(answers.last().isCutOff)
        val request = asked.single()
        assertEquals("http://pc:11434/v1/chat/completions", request.url)
        assertNull(request.headers["Authorization"], "no key, no header")
        val messages = request.body!!.getValue("messages").jsonArray.map { it.jsonObject }
        assertEquals(listOf("system", "user"), messages.map { it.getValue("role").jsonPrimitive.content })
        assertTrue("data:image/png;base64,AQID" in messages[1].toString())
        // Without a picture the text is only a text: not everybody takes a list.
        own(stream, key = "secret").ask(AssistantQuestion("role", "words")).toList()
        assertEquals("words", asked.last().body!!.getValue("messages").jsonArray[1].jsonObject.getValue("content").jsonPrimitive.content)
        assertEquals("Bearer secret", asked.last().headers["Authorization"])
        assertTrue(own("data: {\"choices\":[{\"delta\":{\"content\":\"x\"},\"finish_reason\":\"length\"}]}\n\n").ask(question).toList().last().isCutOff)
    }

    @Test
    fun theModelsAreAskedFor() = runTest {
        assertEquals(listOf("model-new", "model-old"), claude("{\"data\":[{\"id\":\"model-new\",\"display_name\":\"New\"},{\"id\":\"model-old\"}],\"has_more\":false}").models())
        assertEquals("http://pc:11434/v1/models", own("{\"object\":\"list\",\"data\":[]}").let { it.models(); asked.last().url })
        assertEquals(AssistantTrouble.KEY, assertFailsWith<AssistantFailed> { claude("{}", HttpStatusCode.Unauthorized).models() }.trouble)
        assertEquals(AssistantTrouble.NOT_UNDERSTOOD, assertFailsWith<AssistantFailed> { own("<html>a printer</html>").models() }.trouble)
    }

    @Test
    fun anotherProviderMayAnswerTheWayClaudeDoes() = runTest {
        val provider = ClaudeAssistant(answering(claudeSays("Yes")), "their-key", "model-c", "https://ai.example.org/api/v1")
        assertEquals("Yes", provider.ask(question).toList().last().text)
        val request = asked.single()
        assertEquals("https://ai.example.org/api/v1/messages", request.url)
        // Some look for the key here, some there.
        assertEquals("their-key", request.headers["x-api-key"])
        assertEquals("Bearer their-key", request.headers["Authorization"])
        assertEquals("2023-06-01", request.headers["anthropic-version"])
        ClaudeAssistant(answering("{\"data\":[]}"), "k", "m", "https://ai.example.org/api/v1").models()
        assertEquals("https://ai.example.org/api/v1/models", asked.last().url)
        claude("{\"data\":[]}").models()
        assertEquals("https://api.anthropic.com/v1/models?limit=100", asked.last().url)
        assertNull(asked.last().headers["Authorization"], "Anthropic takes one or the other")
    }

    @Test
    fun aListWithoutANameAndAnEmptyPurse() = runTest {
        assertEquals(listOf("a", "b"), own("[{\"id\":\"a\"},{\"id\":\"b\"}]").models())
        val failed = assertFailsWith<AssistantFailed> { own("{\"error\":{\"message\":\"Insufficient balance\"}}", HttpStatusCode.PaymentRequired).ask(question).toList() }
        assertEquals(AssistantTrouble.CREDIT, failed.trouble)
        assertEquals("Insufficient balance", failed.said)
    }
}
