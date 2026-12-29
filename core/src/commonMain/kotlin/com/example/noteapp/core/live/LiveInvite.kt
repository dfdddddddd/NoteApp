package com.example.noteapp.core.live

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.lock.Crypto

/**
 * What somebody needs to write in a note together with others: where they meet, which note, and the secret.
 *
 * Whoever has it can read and change the note while others are there. The server cannot: it is given a name for the
 * meeting made from the secret, never the secret.
 */
data class LiveInvite(
    /** `host`, `host:port`, or either with `ws://` or `wss://` before it. */
    val server: String,
    val noteId: NoteId,
    /** [SECRET_LENGTH] letters and digits. */
    val secret: String,
) {
    /** As it is sent to somebody. */
    fun text(): String = "$SCHEME${address(server)}/${noteId.value}/$secret"

    fun meeting(crypto: Crypto): MeetingKey = MeetingKey.of(secret, crypto)

    /** Where the server listens. Without encryption of its own unless asked for: what is sent is sealed already. */
    val url: String get() = urlOf(server)

    companion object {
        /** The same for every way of writing down one server. */
        fun urlOf(server: String): String {
            val secure = server.trim().startsWith("wss://", ignoreCase = true) || server.trim().startsWith("https://", ignoreCase = true)
            val at = address(server).removePrefix("wss:")
            return if (secure) "wss://$at$PATH" else "ws://${if (hasPort(at)) at else "$at:$DEFAULT_PORT"}$PATH"
        }

        const val SCHEME: String = "noteapp-live://"
        const val PATH: String = "/live/1"
        const val DEFAULT_PORT: Int = 8474
        const val SECRET_LENGTH: Int = MeetingKey.SECRET_LENGTH

        fun new(server: String, noteId: NoteId, crypto: Crypto): LiveInvite {
            require(isServer(server)) { "'$server' is not the address of a server" }
            return LiveInvite(server.trim(), noteId, MeetingKey.newSecret(crypto))
        }

        /** Finds an invitation in [text], which may be the whole message it came in. */
        fun parse(text: String): LiveInvite? {
            val found = PATTERN.find(text) ?: return null
            val (server, note, secret) = found.destructured
            val noteId = runCatching { NoteId(note) }.getOrNull() ?: return null
            val address = if (server.startsWith("wss:")) "wss://" + server.removePrefix("wss:") else server
            return LiveInvite(address, noteId, secret).takeIf { isServer(address) }
        }

        fun isServer(text: String): Boolean = SERVER.matches(address(text).removePrefix("wss:"))

        internal fun withoutScheme(server: String): String = address(server)

        /** Without what is before the name, except that an encrypted connection is wanted. */
        private fun address(server: String): String {
            val at = server.trim().trimEnd('/').removeSuffix(PATH)
            val name = at.substringAfter("://")
            return if (at.startsWith("wss://", ignoreCase = true) || at.startsWith("https://", ignoreCase = true)) "wss:$name" else name
        }

        private fun hasPort(address: String) = address.substringAfterLast(']').contains(':')

        private val SERVER = Regex("""(\[[0-9A-Fa-f:.]+]|[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?)(:\d{1,5})?""")
        private val PATTERN = Regex("""noteapp-live://([A-Za-z0-9.:\[\]-]+)/([A-Za-z0-9]{6,40})/([a-km-np-z2-9]{26})""")
    }
}

internal fun ByteArray.toHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
