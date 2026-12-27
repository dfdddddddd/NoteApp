package com.example.noteapp.core.assistant

import kotlinx.coroutines.flow.Flow

/** One question to a language model. [png] is a picture that goes with it. */
class AssistantQuestion(val role: String, val text: String, val png: ByteArray? = null)

enum class AssistantTrouble {
    NOT_REACHED,
    /** The key is missing, wrong or not allowed to do this. */
    KEY,
    /** The person has nothing left to spend there. */
    CREDIT,
    /** There is no such model there, or it cannot do what was asked, such as look at a picture. */
    MODEL,
    /** Too many questions at once, or it is overloaded. */
    BUSY,
    TOO_LONG,
    /** It declined to answer. */
    REFUSED,
    /** Something answered that is no language model, or not in the way it should. */
    NOT_UNDERSTOOD,
}

/** @param said what the service itself said of it, for whoever has to put it right. */
class AssistantFailed(val trouble: AssistantTrouble, val said: String? = null, cause: Throwable? = null) : Exception(said ?: trouble.name, cause)

/** What came so far. [isCutOff] when the end is missing because the answer became too long. */
data class AssistantAnswer(val text: String, val isDone: Boolean = false, val isCutOff: Boolean = false)

/** A language model, wherever it runs. Everything throws [AssistantFailed]. */
interface Assistant {
    /** The names of the models that can be chosen, the one to suggest first. */
    suspend fun models(): List<String>

    /** The answer as it grows. The last one is done. */
    fun ask(question: AssistantQuestion): Flow<AssistantAnswer>
}
