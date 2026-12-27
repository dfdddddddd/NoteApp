package com.example.noteapp.core.text

/**
 * Rich text on the clipboard.
 *
 * Carries the paragraphs so that pasting inside the app keeps formatting, and [plainText] so that
 * pasting into another app gets something sensible. The platform clipboard holds the plain text;
 * this holds the formatting that the plain text cannot express, keyed by nothing - if the plain
 * text on the system clipboard no longer matches, the formatting is stale and is dropped.
 *
 * That last part is the reason this is not simply a list of paragraphs. A user who copies inside
 * the app, then copies something else in another app, then pastes, must get what they last copied
 * - not the app's own stale clipboard. Comparing the plain text is a cheap and reliable way to
 * tell, and it needs no platform clipboard-ownership API.
 */
class TextClipboard {

    private var content: List<RichParagraph> = emptyList()

    val isEmpty: Boolean get() = content.isEmpty()

    /** The plain text of what is held, which is what goes on the system clipboard. */
    val plainText: String get() = content.joinToString("\n") { it.text }

    fun put(paragraphs: List<RichParagraph>) {
        content = paragraphs.filter { true }.map { it.normalised() }
    }

    fun clear() {
        content = emptyList()
    }

    /**
     * The formatted paragraphs, if they still match [systemPlainText].
     *
     * Pass what the platform clipboard actually holds. A mismatch means something else was copied
     * since, so the formatting is discarded and the caller falls back to pasting the plain text.
     */
    fun contentFor(systemPlainText: String): List<RichParagraph>? {
        if (content.isEmpty()) return null
        return if (plainText == systemPlainText) content else null
    }

    /** Plain text as paragraphs, for pasting something that came from outside the app. */
    companion object {
        fun paragraphsOf(
            plainText: String,
            style: ParagraphStyle = ParagraphStyle.BODY,
        ): List<RichParagraph> {
            if (plainText.isEmpty()) return emptyList()
            // Normalise line endings first: text pasted from Windows or from a PDF arrives with
            // any of the three, and a stray carriage return would become a visible character.
            return plainText
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .split('\n')
                .map { RichParagraph(text = it, style = style) }
        }
    }
}
