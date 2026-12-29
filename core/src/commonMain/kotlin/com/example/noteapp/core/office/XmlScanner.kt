package com.example.noteapp.core.office

/**
 * Reads XML from front to back, one tag or stretch of text at a time.
 *
 * Kotlin has no XML reader that is the same on every platform, and what an Office file needs of one is
 * small: tags, attributes, text. A document type is skipped and never acted on, so no file can make the
 * app open another file or blow up an entity into gigabytes. Names come without their prefix, because
 * programs choose their own; attributes keep theirs, for `id` and `r:id` stand side by side.
 */
class XmlScanner(private val source: String) {
    enum class Event { START, END, TEXT, DONE }

    /** The tag of the last [Event.START] or [Event.END], without a prefix. */
    var name: String = ""
        private set

    /** The words of the last [Event.TEXT]. */
    var text: String = ""
        private set

    var attributes: Map<String, String> = emptyMap()
        private set

    private var at = 0
    private var endsAtOnce = false

    fun next(): Event {
        if (endsAtOnce) {
            endsAtOnce = false
            return Event.END
        }
        while (at < source.length) {
            if (source[at] != '<') {
                val end = source.indexOf('<', at).let { if (it < 0) source.length else it }
                text = unescaped(source.substring(at, end))
                at = end
                return Event.TEXT
            }
            when {
                source.startsWith("<!--", at) -> skipPast("-->")
                source.startsWith("<![CDATA[", at) -> {
                    val start = at + 9
                    skipPast("]]>")
                    text = source.substring(start, at - 3)
                    return Event.TEXT
                }
                source.startsWith("<?", at) -> skipPast("?>")
                source.startsWith("<!", at) -> skipDocumentType()
                source.startsWith("</", at) -> {
                    val end = positionOf('>', at)
                    name = source.substring(at + 2, end).trim().substringAfter(':')
                    at = end + 1
                    return Event.END
                }
                else -> return tag()
            }
        }
        return Event.DONE
    }

    private fun tag(): Event {
        var i = at + 1
        val from = i
        while (i < source.length && source[i] != '>' && source[i] != '/' && !source[i].isWhitespace()) i++
        name = source.substring(from, i).substringAfter(':')
        var found: HashMap<String, String>? = null
        while (true) {
            while (i < source.length && source[i].isWhitespace()) i++
            if (i >= source.length) broken("a tag that does not end")
            if (source[i] == '>') { i++; break }
            if (source[i] == '/') { endsAtOnce = true; i++; continue }
            val equals = positionOf('=', i)
            val key = source.substring(i, equals).trim()
            i = equals + 1
            while (i < source.length && source[i].isWhitespace()) i++
            val quote = source.getOrNull(i)
            if (quote != '"' && quote != '\'') broken("an attribute without quotes")
            val end = positionOf(quote, i + 1)
            (found ?: HashMap<String, String>().also { found = it })[key] = unescaped(source.substring(i + 1, end))
            i = end + 1
        }
        attributes = found ?: emptyMap()
        at = i
        return Event.START
    }

    private fun skipPast(end: String) {
        val found = source.indexOf(end, at)
        if (found < 0) broken("something that does not end")
        at = found + end.length
    }

    private fun skipDocumentType() {
        var depth = 0
        while (at < source.length) {
            when (source[at++]) {
                '<' -> depth++
                '>' -> if (--depth == 0) return
            }
        }
        broken("a document type that does not end")
    }

    private fun positionOf(char: Char, from: Int): Int = source.indexOf(char, from).also { if (it < 0) broken("no $char") }

    private fun broken(what: String): Nothing = throw OfficeException(OfficeProblem.DAMAGED, "XML with $what at $at")

    private fun unescaped(raw: String): String {
        if ('&' !in raw) return raw
        return buildString(raw.length) {
            var i = 0
            while (i < raw.length) {
                val end = if (raw[i] == '&') raw.indexOf(';', i) else -1
                val sign = if (end > i) signOf(raw.substring(i + 1, end)) else null
                if (sign == null) { append(raw[i++]); continue }
                append(sign)
                i = end + 1
            }
        }
    }

    private fun signOf(entity: String): String? = when (entity) {
        "lt" -> "<"
        "gt" -> ">"
        "amp" -> "&"
        "quot" -> "\""
        "apos" -> "'"
        else -> when {
            entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)
            entity.startsWith("#") -> entity.drop(1).toIntOrNull()
            else -> null
        }?.let(::ofCodePoint)
    }

    private fun ofCodePoint(code: Int): String? = when (code) {
        in 0..0xFFFF -> code.toChar().toString()
        in 0x10000..0x10FFFF -> charArrayOf(((code - 0x10000 shr 10) + 0xD800).toChar(), ((code - 0x10000 and 0x3FF) + 0xDC00).toChar()).concatToString()
        else -> null
    }
}

/** One element with everything in it, for the parts of a file that are small enough to hold whole. */
class XmlNode(val name: String, val attributes: Map<String, String>) {
    val children: MutableList<XmlNode> = ArrayList()
    private val words = StringBuilder()

    /** What is written in this element itself, not in those inside it. */
    val text: String get() = words.toString()

    internal fun write(more: String) {
        words.append(more)
    }

    operator fun get(attribute: String): String? = attributes[attribute]

    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }

    /** From child to child: `path("spPr", "xfrm")`. */
    fun path(vararg names: String): XmlNode? = names.fold<String, XmlNode?>(this) { node, name -> node?.child(name) }

    fun all(name: String): List<XmlNode> = children.filter { it.name == name }

    /** The first element of this name anywhere below. */
    fun find(name: String): XmlNode? {
        for (child in children) {
            if (child.name == name) return child
            child.find(name)?.let { return it }
        }
        return null
    }

    /** An attribute of the relationships namespace, whatever prefix the program gave it. */
    fun relation(name: String): String? = attributes.entries.firstOrNull { it.key.endsWith(":$name") }?.value

    fun int(attribute: String): Int? = attributes[attribute]?.trim()?.let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() }

    /** Yes or no, for which there are several spellings. */
    fun flag(attribute: String): Boolean? = attributes[attribute]?.let { it == "1" || it == "true" || it == "on" }

    companion object {
        /** Deeper than any program nests, and shallow enough to walk. */
        private const val MOST_LEVELS = 200

        fun parse(source: String): XmlNode {
            val scanner = XmlScanner(source)
            val open = ArrayList<XmlNode>()
            var root: XmlNode? = null
            while (true) {
                when (scanner.next()) {
                    XmlScanner.Event.START -> {
                        val node = XmlNode(scanner.name, scanner.attributes)
                        if (open.size >= MOST_LEVELS) throw OfficeException(OfficeProblem.DAMAGED, "XML too deep")
                        open.lastOrNull()?.children?.add(node) ?: run { if (root == null) root = node }
                        open += node
                    }
                    XmlScanner.Event.END -> open.removeLastOrNull()
                    XmlScanner.Event.TEXT -> open.lastOrNull()?.write(scanner.text)
                    XmlScanner.Event.DONE -> break
                }
            }
            return root ?: throw OfficeException(OfficeProblem.DAMAGED, "XML with nothing in it")
        }
    }
}
