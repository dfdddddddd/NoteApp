package com.example.noteapp.core.sync.cloud

/** One thing a server lists. */
internal data class DavEntry(
    /** The last part of its address, with nothing escaped. */
    val name: String,
    val isFolder: Boolean,
    /** Null when the server does not say. */
    val size: Long?,
    /** What changes when it does, as far as the server says. */
    val stamp: String?,
    val modified: String?,
)

/**
 * Reads the answer to a `PROPFIND`.
 *
 * Only as much XML as such an answer has. Names are taken without their prefix, which every server
 * chooses for itself. An answer that is cut short is not a shorter list but no answer: what is
 * missing in a list counts as gone from the server.
 */
internal object DavListing {
    class NotOne(why: String) : Exception(why)

    fun read(text: String): List<DavEntry> {
        val entries = mutableListOf<DavEntry>()
        val open = ArrayDeque<String>()
        val value = StringBuilder()
        var root: String? = null
        var ended = false

        var href = ""
        var found = Properties()
        var good = Properties()
        var status = ""

        fun begin(name: String) {
            if (root == null) root = name
            open.addLast(name)
            value.clear()
            when (name) {
                "response" -> { href = ""; good = Properties() }
                "propstat" -> { found = Properties(); status = "" }
                "collection" -> if (open.getOrNull(open.size - 2) == "resourcetype") found.isFolder = true
            }
        }

        fun end(name: String) {
            if (open.removeLastOrNull() != name) throw NotOne("<$name> ends where it did not begin")
            val said = value.toString().trim()
            val within = open.lastOrNull()
            when {
                name == "href" && within == "response" -> href = said
                name == "status" && within == "propstat" -> status = said
                within != "prop" -> Unit
                name == "getcontentlength" -> found.size = said.toLongOrNull()
                name == "getetag" -> found.stamp = said.ifEmpty { null }
                name == "getlastmodified" -> found.modified = said.ifEmpty { null }
            }
            // What it could not find is listed as well, under another status.
            if (name == "propstat" && status.split(' ').getOrNull(1) == "200") good = found
            if (name == "response") {
                val last = nameIn(href)
                if (last != null) entries += DavEntry(last, good.isFolder, good.size, good.stamp, good.modified)
            }
            value.clear()
            if (open.isEmpty()) ended = true
        }

        var at = 0
        while (at < text.length) {
            if (text[at] != '<') {
                val next = text.indexOf('<', at).let { if (it < 0) text.length else it }
                if (open.isNotEmpty()) unescape(text, at, next, value)
                at = next
                continue
            }
            fun upTo(mark: String, from: Int): Int = text.indexOf(mark, from).also { if (it < 0) throw NotOne("cut short") }
            when {
                text.startsWith("<!--", at) -> at = upTo("-->", at + 4) + 3
                text.startsWith("<![CDATA[", at) -> { val stop = upTo("]]>", at + 9); value.append(text, at + 9, stop); at = stop + 3 }
                text.startsWith("<?", at) -> at = upTo("?>", at + 2) + 2
                // No server needs one, and it is where the traps in XML are. A web page begins with one.
                text.startsWith("<!", at) -> throw NotOne("a document type")
                else -> {
                    val stop = endOfTag(text, at)
                    val closing = text[at + 1] == '/'
                    val alone = !closing && text[stop - 1] == '/'
                    val from = if (closing) at + 2 else at + 1
                    var to = from
                    while (to < stop && !text[to].isWhitespace() && text[to] != '/') to++
                    val name = text.substring(from, to).substringAfter(':').lowercase()
                    if (closing) end(name) else { begin(name); if (alone) end(name) }
                    at = stop + 1
                }
            }
        }
        if (root != "multistatus") throw NotOne("not a list")
        if (!ended || open.isNotEmpty()) throw NotOne("cut short")
        return entries
    }

    private class Properties(var isFolder: Boolean = false, var size: Long? = null, var stamp: String? = null, var modified: String? = null)

    /** A `>` within quotes does not end a tag. */
    private fun endOfTag(text: String, from: Int): Int {
        var quote: Char? = null
        for (at in from + 1 until text.length) {
            val c = text[at]
            if (quote != null) { if (c == quote) quote = null } else if (c == '"' || c == '\'') quote = c else if (c == '>') return at
        }
        throw NotOne("cut short")
    }

    private fun unescape(text: String, from: Int, to: Int, into: StringBuilder) {
        var at = from
        while (at < to) {
            val stop = if (text[at] == '&') text.indexOf(';', at) else -1
            if (stop < 0 || stop >= to) { into.append(text[at++]); continue }
            val name = text.substring(at + 1, stop)
            val said = when (name) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> {
                    val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else if (name.startsWith("#")) name.drop(1).toIntOrNull() else null
                    if (code != null && code in 1..0xffff) code.toChar().toString() else "&$name;"
                }
            }
            into.append(said)
            at = stop + 1
        }
    }

    /**
     * Only the last part counts. What is before it differs when something between here and the server
     * gives it another address.
     */
    private fun nameIn(href: String): String? {
        val last = href.substringBefore('?').trimEnd('/').substringAfterLast('/')
        return last.takeIf { it.isNotEmpty() }?.let { runCatching { it.decode() }.getOrNull() }
    }

    private fun String.decode(): String {
        if ('%' !in this) return this
        val bytes = ArrayList<Byte>(length)
        var at = 0
        while (at < length) {
            if (this[at] == '%') { bytes += substring(at + 1, at + 3).toInt(16).toByte(); at += 3 } else { this[at++].toString().encodeToByteArray().forEach { bytes += it } }
        }
        return bytes.toByteArray().decodeToString()
    }
}
