package com.example.noteapp.watch

/** One page as the watch has it: which it is, what it looked like when it was drawn, and how large the picture is. */
data class WatchPage(
    val id: String,
    /** Changes when the picture does. */
    val mark: String,
    val widthPx: Int,
    val heightPx: Int,
    /** How much of the paper a pixel is: with it, writing is shown equally large whatever the size of the page. */
    val pxPerPoint: Float,
)

/** What the watch is told of a note. The pictures come by themselves: see [WatchPlace.Page]. */
data class WatchNote(
    val id: String,
    /** Empty for a note without a title; the watch says so in its own language. */
    val title: String,
    val modifiedAtMillis: Long,
    val pages: List<WatchPage>,
    /** False while something on a page could not be drawn yet, such as a picture that is still on its way here. */
    val isWhole: Boolean = true,
) {
    /** One line for the note and one for each page. A later version may add to the end of a line. */
    fun encode(): String = buildString {
        append(listOf(VERSION, modifiedAtMillis, if (isWhole) 1 else 0, title.escaped()).joinToString("\t"))
        for (page in pages) append('\n').append(listOf(page.id, page.mark, page.widthPx, page.heightPx, page.pxPerPoint).joinToString("\t"))
    }

    companion object {
        /** Null when it is not something this version can read. */
        fun decode(id: String, text: String): WatchNote? {
            val lines = text.split('\n').map { it.split('\t') }
            val head = lines.first()
            if (head.size < 4 || head[0] != VERSION) return null
            return WatchNote(
                id = id, title = head[3].unescaped(), modifiedAtMillis = head[1].toLongOrNull() ?: return null, isWhole = head[2] == "1",
                pages = lines.drop(1).map { page(it) ?: return null },
            )
        }

        private fun page(line: List<String>): WatchPage? {
            if (line.size < 5) return null
            return WatchPage(
                id = line[0], mark = line[1],
                widthPx = line[2].toIntOrNull()?.takeIf { it > 0 } ?: return null,
                heightPx = line[3].toIntOrNull()?.takeIf { it > 0 } ?: return null,
                pxPerPoint = line[4].toFloatOrNull()?.takeIf { it > 0f } ?: return null,
            )
        }

        private const val VERSION = "1"

        // Only a title can hold what stands between two parts or two lines.
        private fun String.escaped() = replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")
        private fun String.unescaped() = Regex("""\\(.)""").replace(this) { mark ->
            when (val letter = mark.groupValues[1]) { "t" -> "\t"; "n" -> "\n"; else -> letter }
        }
    }
}

/** Where things are in the Data Layer, which the system keeps the same on the phone and on the watch. */
sealed interface WatchPlace {
    data class Note(val note: String) : WatchPlace
    data class Page(val note: String, val page: String) : WatchPlace

    val path: String
        get() = when (this) {
            is Note -> "$ROOT/$note"
            is Page -> "$ROOT/$note/$page"
        }

    companion object {
        const val ROOT: String = "/notes"

        /** The watch asks the phone to look whether there is something new. */
        const val PLEASE: String = "/please"

        /** What the watch app says it is, by which the phone knows that it is there. See wear.xml of the watch app. */
        const val CAPABILITY: String = "noteapp_watch"

        const val NOTE_KEY: String = "note"
        const val MARK_KEY: String = "mark"
        const val PICTURE_KEY: String = "picture"

        /** The parts become names of files on the watch, so nothing is taken that is more than a name. */
        fun parse(path: String): WatchPlace? {
            if (!path.startsWith("$ROOT/")) return null
            val parts = path.removePrefix("$ROOT/").split('/')
            if (parts.any { !NAME.matches(it) }) return null
            return when (parts.size) { 1 -> Note(parts[0]); 2 -> Page(parts[0], parts[1]); else -> null }
        }

        private val NAME = Regex("[A-Za-z0-9_-]+")
    }
}
