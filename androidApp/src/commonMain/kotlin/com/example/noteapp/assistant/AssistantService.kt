package com.example.noteapp.assistant

import com.example.noteapp.core.assistant.Assistant
import com.example.noteapp.core.assistant.AssistantKind
import com.example.noteapp.core.assistant.AssistantPlan
import com.example.noteapp.core.assistant.ClaudeAssistant
import com.example.noteapp.core.assistant.AssistantProvider
import com.example.noteapp.core.assistant.AssistantWay
import com.example.noteapp.core.assistant.OpenAiAssistant
import com.example.noteapp.platform.Guard
import com.example.noteapp.platform.hold
import com.example.noteapp.together.KeptSecret
import io.ktor.client.HttpClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.FileSystem
import okio.IOException
import okio.Path
import kotlin.random.Random

/** Makes a [KeptSecret] for each name. */
fun interface SecretKeeper { fun named(name: String): KeptSecret }

/** Which language model may be asked, and the keys to it. On this device only, in no backup and never synced. Off until somebody sets it up. */
class AssistantService(
    private val fileSystem: FileSystem,
    private val file: Path,
    private val secrets: SecretKeeper,
    private val connect: (AssistantPlan, key: String) -> Assistant,
) {
    private val guard = Guard()
    private val _plan = MutableStateFlow(AssistantPlan.readFrom(fileSystem, file))
    val plan: StateFlow<AssistantPlan> = _plan.asStateFlow()

    private val keys = HashMap<String, String>()

    fun update(change: (AssistantPlan) -> AssistantPlan) = guard.hold {
        val next = change(_plan.value)
        if (next != _plan.value) {
            _plan.value = next
            // On a full device it holds until the app is closed.
            try { next.writeTo(fileSystem, file) } catch (_: IOException) { }
        }
    }

    /** The key to whoever [plan] asks. Each has its own, and is never sent another's. */
    fun key(plan: AssistantPlan = _plan.value): String {
        val name = nameOf(plan) ?: return ""
        return guard.hold { keys.getOrPut(name) { runCatching { secrets.named(name).get() }.getOrNull().orEmpty() } }
    }
    fun setKey(key: String, plan: AssistantPlan = _plan.value) { nameOf(plan)?.let { keep(it, key.trim()) } }
    private fun keep(name: String, key: String) = guard.hold {
        keys[name] = key
        runCatching { secrets.named(name).put(key.ifEmpty { null }) }
        Unit
    }

    /** One more to choose from, and the one that is asked from now on. */
    fun add(provider: AssistantProvider) = update { plan ->
        plan.adding(provider.copy(id = generateSequence { Random.nextLong(Long.MAX_VALUE).toString(36) }.first { id -> plan.providers.none { it.id == id } }))
    }
    /** Its key goes with it. */
    fun remove(provider: AssistantProvider) {
        keep(PROVIDER_KEY + provider.id, "")
        update { it.without(provider.id) }
    }

    /** Whoever is to be asked now, though the model may not be chosen yet. */
    fun reach(): Assistant = _plan.value.let { connect(it, key(it)) }

    /** Null while it is off or not set up to the end. */
    fun ready(): Assistant? = _plan.value.takeIf { it.isReady && (it.kind == AssistantKind.OWN_COMPUTER || key(it).isNotEmpty()) }?.let { connect(it, key(it)) }

    companion object {
        private const val PROVIDER_KEY = "assistant-provider-"
        private fun nameOf(plan: AssistantPlan): String? = when (plan.kind) {
            AssistantKind.OFF -> null
            AssistantKind.OWN_COMPUTER -> "assistant-own"
            AssistantKind.CLAUDE -> "assistant-claude"
            AssistantKind.PROVIDER -> plan.provider?.let { PROVIDER_KEY + it.id }
        }

        fun over(client: HttpClient): (AssistantPlan, String) -> Assistant = { plan, key ->
            val provider = plan.provider
            when {
                plan.kind == AssistantKind.CLAUDE -> ClaudeAssistant(client, key, plan.claudeModel)
                provider == null -> OpenAiAssistant(client, AssistantPlan.baseOf(plan.address).orEmpty() + "/v1", key, plan.ownModel)
                provider.way == AssistantWay.CLAUDE -> ClaudeAssistant(client, key, provider.model, provider.api.orEmpty())
                else -> OpenAiAssistant(client, provider.api.orEmpty(), key, provider.model)
            }
        }
    }
}
