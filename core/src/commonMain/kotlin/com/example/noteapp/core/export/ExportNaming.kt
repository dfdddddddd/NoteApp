package com.example.noteapp.core.export

/**
 * File names for exports: legal, readable, and never two the same in one folder.
 *
 * Titles are free text and routinely contain characters that are illegal in a filename or that
 * confuse a path - `/`, `:`, a leading dot. Letters and digits of any script are kept, so German
 * and Czech titles survive intact; everything else becomes an underscore.
 */
object ExportNaming {

    const val DEFAULT_NAME: String = "Untitled note"
    private const val MAX_NAME_LENGTH = 80
    private const val KEPT_PUNCTUATION = " -_()[],"

    /** [title] as a file's base name, without an extension. */
    fun baseName(title: String): String {
        val cleaned = buildString {
            for (character in title) {
                append(if (character.isLetterOrDigit() || character in KEPT_PUNCTUATION) character else '_')
            }
        }
        return cleaned.trim().trim('.', '_').take(MAX_NAME_LENGTH).trim().ifBlank { DEFAULT_NAME }
    }

    fun fileName(title: String, extension: String, suffix: String = ""): String =
        "${baseName(title)}$suffix.$extension"

    /**
     * Names for one file per page: `Title-01.png`, `Title-02.png`. The number is padded to the
     * width of the largest so a folder sorts in page order. [numbers] are 1-based page numbers;
     * a page cut into several sheets passes a sheet number as well, which reads `Title-03-2.png`.
     */
    fun perPage(
        title: String,
        extension: String,
        pages: List<Pair<Int, Int?>>,
    ): List<String> {
        val base = baseName(title)
        val width = (pages.maxOfOrNull { it.first } ?: 1).toString().length
        return pages.map { (page, part) ->
            val number = page.toString().padStart(width, '0')
            val sheet = if (part != null) "-$part" else ""
            "$base-$number$sheet.$extension"
        }
    }

    /**
     * Makes every name distinct by numbering later duplicates - `Notes.pdf`, `Notes (2).pdf` -
     * without ever changing the first. File systems on Android and Windows compare names without
     * regard to case, so `Notes.pdf` and `notes.pdf` count as the same.
     */
    fun unique(names: List<String>): List<String> {
        val taken = HashSet<String>()
        return names.map { name ->
            var candidate = name
            var n = 2
            while (!taken.add(candidate.lowercase())) {
                val dot = name.lastIndexOf('.')
                candidate = if (dot > 0) {
                    "${name.substring(0, dot)} ($n)${name.substring(dot)}"
                } else {
                    "$name ($n)"
                }
                n++
            }
            candidate
        }
    }
}
