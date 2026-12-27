package com.example.noteapp.core.assistant

import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path

/** Who answers. Nothing is asked of anybody until a person chooses one and presses a button. */
enum class AssistantKind { OFF, OWN_COMPUTER, CLAUDE, PROVIDER }

/** The two ways of asking that nearly everybody offers. */
enum class AssistantWay { OPENAI, CLAUDE }

/** A service on the internet that a person has a key to. */
@Serializable
data class AssistantProvider(
    val id: String,
    val name: String,
    /** As it was typed. */
    val address: String = "",
    val way: AssistantWay = AssistantWay.OPENAI,
    val model: String = "",
) {
    /** The beginning of every address there. Null when what was typed is none. */
    val api: String? get() = AssistantPlan.apiOf(address)
    val isReady: Boolean get() = api != null && model.isNotBlank()

    companion object {
        /** Services that are filled in already. Their addresses stay for years, unlike their models. */
        val KNOWN: List<AssistantProvider> = listOf(
            AssistantProvider("", "OpenAI", "https://api.openai.com/v1"),
            AssistantProvider("", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai"),
            AssistantProvider("", "OpenRouter", "https://openrouter.ai/api/v1"),
            AssistantProvider("", "Mistral", "https://api.mistral.ai/v1"),
            AssistantProvider("", "Groq", "https://api.groq.com/openai/v1"),
            AssistantProvider("", "xAI", "https://api.x.ai/v1"),
        )
    }
}

/** Which language model is asked, as one device keeps it. The keys are not in here. */
@Serializable
data class AssistantPlan(
    val kind: AssistantKind = AssistantKind.OFF,
    /** Where the person's own computer is, as they typed it. */
    val address: String = "",
    /** The model chosen for each. None is written into the app: they come and go, so the service is asked which it has. */
    val ownModel: String = "",
    val claudeModel: String = "",
    val providers: List<AssistantProvider> = emptyList(),
    /** Which of [providers] is asked when it is one of them. */
    val providerId: String = "",
) {
    val provider: AssistantProvider? get() = if (kind == AssistantKind.PROVIDER) providers.firstOrNull { it.id == providerId } else null

    val model: String get() = when (kind) {
        AssistantKind.OFF -> ""
        AssistantKind.OWN_COMPUTER -> ownModel
        AssistantKind.CLAUDE -> claudeModel
        AssistantKind.PROVIDER -> provider?.model.orEmpty()
    }
    fun withModel(model: String): AssistantPlan = when (kind) {
        AssistantKind.CLAUDE -> copy(claudeModel = model)
        AssistantKind.PROVIDER -> withProvider { it.copy(model = model) }
        else -> copy(ownModel = model)
    }

    /** The provider that is asked now, changed. */
    fun withProvider(change: (AssistantProvider) -> AssistantProvider): AssistantPlan =
        copy(providers = providers.map { if (it.id == providerId) change(it).copy(id = it.id) else it })
    fun adding(provider: AssistantProvider): AssistantPlan = copy(kind = AssistantKind.PROVIDER, providers = providers + provider, providerId = provider.id)
    /** Whoever was asked last is not followed by somebody nobody chose. */
    fun without(id: String): AssistantPlan =
        copy(kind = if (kind == AssistantKind.PROVIDER && providerId == id) AssistantKind.OFF else kind, providers = providers.filter { it.id != id }, providerId = providerId.takeIf { it != id }.orEmpty())

    val isReady: Boolean get() = when (kind) {
        AssistantKind.OFF -> false
        AssistantKind.OWN_COMPUTER -> baseOf(address) != null && ownModel.isNotBlank()
        AssistantKind.CLAUDE -> claudeModel.isNotBlank()
        AssistantKind.PROVIDER -> provider?.isReady == true
    }

    /** What a person would call the place that is asked. */
    val place: String get() = when (kind) {
        AssistantKind.CLAUDE -> CLAUDE_HOST
        AssistantKind.PROVIDER -> provider?.api?.substringAfter("://")?.substringBefore('/').orEmpty()
        else -> baseOf(address)?.substringAfter("://")?.substringBefore('/').orEmpty()
    }

    fun writeTo(fileSystem: FileSystem, file: Path) {
        val temporary = file.parent!! / "${file.name}.tmp"
        fileSystem.createDirectories(file.parent!!)
        fileSystem.write(temporary) { writeUtf8(NoteJson.encodeToString(serializer(), this@AssistantPlan)) }
        fileSystem.atomicMove(temporary, file)
    }

    companion object {
        const val CLAUDE_HOST: String = "api.anthropic.com"
        /** Where Ollama listens. */
        const val USUAL_PORT: Int = 11434

        fun readFrom(fileSystem: FileSystem, file: Path): AssistantPlan =
            runCatching { NoteJson.decodeFromString(serializer(), fileSystem.read(file) { readUtf8() }) }.getOrElse { AssistantPlan() }

        /**
         * `192.168.1.20`, `my-pc:1234` or `https://ai.example.org/v1` as the beginning of an address, without the `/v1`.
         * Null when it is none.
         */
        fun baseOf(typed: String): String? {
            val text = typed.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')
            val scheme = if ("://" in text) text.substringBefore("://").lowercase() else null
            if (scheme != null && scheme != "http" && scheme != "https") return null
            val rest = text.substringAfter("://")
            val host = rest.substringBefore('/')
            if (host.isEmpty() || rest.any { it.isWhitespace() || it in "?#@\\" }) return null
            val port = if (host.startsWith("[")) host.substringAfter(']', "").removePrefix(":") else host.substringAfter(':', "")
            if (host.endsWith(":") || port.isNotEmpty() && port.toIntOrNull()?.let { it in 1..65_535 } != true) return null
            // An address with a scheme is complete. One without is a computer at home.
            return if (scheme != null) "$scheme://$rest" else "http://" + if (port.isEmpty()) host + ":$USUAL_PORT" + rest.removePrefix(host) else rest
        }

        /**
         * What a provider writes into its instructions, in whichever form, as the beginning of its addresses:
         * `api.example.org`, `https://example.org/api/v1` and `https://example.org/api/v1/chat/completions` are the same to it.
         * Always encrypted, as a key goes there. Null when it is no address.
         */
        fun apiOf(typed: String): String? {
            var text = typed.trim().trimEnd('/')
            if ("://" in text) { if (!text.startsWith("https://", ignoreCase = true)) return null } else text = "https://$text"
            for (end in ENDS) text = text.removeSuffix(end).trimEnd('/')
            // It has a scheme now, so nothing is put in for it.
            val base = baseOf("$text/v1") ?: return null
            val host = base.substringAfter("://").substringBefore('/')
            if ('.' !in host && ':' !in host) return null
            return if (text.split('/').drop(3).any(VERSION::matches)) "https://" + text.substringAfter("://") else "$base/v1"
        }
        private val ENDS = listOf("/chat/completions", "/messages", "/models")
        private val VERSION = Regex("v[0-9][0-9a-z]*")
    }
}
