package com.example.noteapp.core.sync.cloud

import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import io.ktor.http.URLBuilder
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import io.ktor.http.encodedPath

/** A folder on a server of the person's own: [base] is where WebDAV begins, [folder] is below it. */
class WebDavPlace private constructor(val base: Url, val folder: List<String>) {
    val isEncrypted: Boolean get() = base.protocol == URLProtocol.HTTPS

    /** The first [depth] of the folders, with the `/` at the end that some servers insist on. */
    fun folderAddress(depth: Int = folder.size): String = URLBuilder(base).apply {
        appendPathSegments(folder.take(depth))
        encodedPath = encodedPath.trimEnd('/') + "/"
    }.buildString()

    /** Every character of a [name] here is one that needs no escaping. */
    fun fileAddress(name: String): String = folderAddress() + name

    companion object {
        /**
         * Understands what a person types. Without a scheme it is `https`, never quietly the other one.
         *
         * Plain `http` is taken only within somebody's own network, where many a NAS has no certificate.
         * Outside it the password and the notes could be read on the way.
         */
        fun of(address: String, folder: String): WebDavPlace {
            fun bad(): Nothing = throw SyncProblem.ServerNotReady(ServerFault.BAD_ADDRESS)
            val typed = address.trim()
            if (typed.isEmpty() || typed.any { it.isWhitespace() }) bad()
            val scheme = typed.substringBefore("://", "").lowercase()
            val whole = when (scheme) {
                "" -> "https://$typed"
                "http", "https" -> typed
                // As some servers and programs write it.
                "dav" -> "http" + typed.drop(scheme.length)
                "davs", "webdav", "webdavs" -> "https" + typed.drop(scheme.length)
                else -> bad()
            }
            val base = runCatching {
                URLBuilder(whole).apply {
                    user = null; password = null; fragment = ""; parameters.clear()
                    encodedPath = encodedPath.trimEnd('/')
                }.build()
            }.getOrNull() ?: bad()
            // An address with nothing where the server's name belongs is filled in by the parser.
            if (base.host.isEmpty() || whole.substringAfter("://").substringBefore('/').substringAfterLast('@').substringBefore(':').isEmpty()) bad()
            val names = folder.split('/', '\\').map { it.trim() }.filter { it.isNotEmpty() }
            // The notes get a folder of their own, and `..` would be somebody else's.
            if (names.isEmpty() || names.any { it == "." || it == ".." }) throw SyncProblem.ServerNotReady(ServerFault.NO_FOLDER)
            if (base.protocol != URLProtocol.HTTPS && !isAtHome(base.host)) throw SyncProblem.ServerNotReady(ServerFault.NOT_PRIVATE)
            return WebDavPlace(base, names)
        }

        /** Whether [host] can only be in a network of one's own. */
        fun isAtHome(host: String): Boolean {
            val name = host.trim('[', ']').trimEnd('.').lowercase()
            if (':' in name) {
                val first = name.substringBefore(':').toIntOrNull(16)
                return name == "::1" || first != null && (first and 0xfe00 == 0xfc00 || first and 0xffc0 == 0xfe80)
            }
            val numbers = name.split('.').map { it.toIntOrNull() }
            if (numbers.size == 4 && numbers.all { it in 0..255 }) {
                val (a, b) = numbers.map { it!! }
                return a == 10 || a == 127 || a == 192 && b == 168 || a == 172 && b in 16..31 || a == 169 && b == 254 ||
                    // What VPNs between one's own devices give out.
                    a == 100 && b in 64..127
            }
            // Nothing that is only digits is a name: 3232235777 is an address too.
            if (name.isEmpty() || name.substringAfterLast('.').all { it.isDigit() } || name.startsWith("0x")) return false
            return '.' !in name || HOME_NAMES.any { name.endsWith(it) }
        }

        private val HOME_NAMES = listOf(".local", ".lan", ".home.arpa", ".internal")
    }
}
