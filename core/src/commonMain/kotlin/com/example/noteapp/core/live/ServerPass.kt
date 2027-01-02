package com.example.noteapp.core.live

/**
 * What lets one person begin meetings on a server many use, in place of the one password of a server at home.
 *
 * [id] is said to the server, so that it knows whose it is. [secret] never is.
 */
data class ServerPass(val id: String, val secret: String) {
    fun text(): String = "$MARK$id-$secret"

    companion object {
        private const val MARK = "noteapp-pass-"
        private val WHOLE = Regex("$MARK([a-z2-9]{10})-([a-z2-9]{32})")

        /** Null for an ordinary password. */
        fun parse(text: String): ServerPass? = WHOLE.matchEntire(text.trim())?.let { ServerPass(it.groupValues[1], it.groupValues[2]) }
    }
}
