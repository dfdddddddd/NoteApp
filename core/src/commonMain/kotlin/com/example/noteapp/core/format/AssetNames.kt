package com.example.noteapp.core.format

import okio.ByteString.Companion.toByteString

/**
 * How an asset is named, and which names are acceptable.
 *
 * A name is `<sha256 hex>.<extension>`. Content addressing gives two things for free: the same
 * photo pasted ten times is stored once, and a file can be checked against its own name.
 *
 * Names are validated on every read because they come out of the document, and the document can
 * come out of an imported package. A name like `../../settings` must never reach the filesystem.
 */
object AssetNames {
    private const val HASH_LENGTH = 64
    private const val MAX_EXTENSION = 8

    /** The extension, lower-cased, with anything but letters and digits refused. */
    fun cleanExtension(extension: String): String {
        val cleaned = extension.trimStart('.').lowercase()
        require(cleaned.isNotEmpty() && cleaned.length <= MAX_EXTENSION && cleaned.all { it in ALLOWED }) {
            "not a usable file extension: '$extension'"
        }
        return cleaned
    }

    fun nameFor(bytes: ByteArray, extension: String): String =
        bytes.toByteString().sha256().hex() + "." + cleanExtension(extension)

    fun isValid(name: String): Boolean {
        val dot = name.indexOf('.')
        if (dot != HASH_LENGTH) return false
        val hash = name.substring(0, dot)
        val extension = name.substring(dot + 1)
        return hash.all { it in HEX } &&
            extension.isNotEmpty() && extension.length <= MAX_EXTENSION && extension.all { it in ALLOWED }
    }

    private val HEX = ('0'..'9') + ('a'..'f')
    private val ALLOWED = ('a'..'z') + ('0'..'9')
}
