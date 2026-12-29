package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteJson
import kotlinx.serialization.Serializable

/** The password of each server this device has begun a meeting on. One is never offered to another server. */
@Serializable
data class LivePasswords(private val byUrl: Map<String, String> = emptyMap()) {
    /** Empty when there is none. [server] in any way it can be written. */
    fun of(server: String): String = byUrl[key(server)].orEmpty()

    fun with(server: String, password: String): LivePasswords =
        LivePasswords(if (password.isBlank()) byUrl - key(server) else byUrl + (key(server) to password))

    /** Null when there is nothing to keep. */
    fun text(): String? = if (byUrl.isEmpty()) null else MARK + NoteJson.encodeToString(serializer(), this)

    companion object {
        /** No password begins with it: it cannot be typed. */
        private const val MARK = "\u0001"
        private fun key(server: String) = LiveInvite.urlOf(server).lowercase()

        /** [text] can be a single password from before there was one for each server. It was entered together with [server]. */
        fun read(text: String?, server: String): LivePasswords = when {
            text.isNullOrBlank() -> LivePasswords()
            text.startsWith(MARK) -> runCatching { NoteJson.decodeFromString(serializer(), text.removePrefix(MARK)) }.getOrElse { LivePasswords() }
            LiveInvite.isServer(server) -> LivePasswords().with(server, text)
            else -> LivePasswords()
        }
    }
}
