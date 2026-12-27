package com.example.noteapp.ui.note.text

import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ListMarkerStyle
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.core.text.TextEditor

/**
 * What the formatting bar shows.
 *
 * A snapshot taken on every caret move rather than the editor itself, because the toolbar is
 * Compose state and the editor must not be: a recomposition per keystroke that read through to the
 * editor would make the toolbar the slowest thing on the typing path.
 *
 * The nullable fields are "mixed": a selection running from a heading into the body has no single
 * role, and a toolbar that picked one of the two would be lying about what pressing it would do.
 */
data class TextFormatState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val role: StyleRole? = StyleRole.BODY,
    val align: TextAlign? = TextAlign.START,
    val listKind: ListKind? = ListKind.NONE,
    /**
     * The marker style in force, resolved rather than as stored.
     *
     * Resolved because almost every item stores `AUTO`, and a menu that showed "automatic" would
     * be telling the user nothing - what they want to know is whether they are looking at numbers
     * or letters. Null when the selection disagrees.
     */
    val listMarker: ListMarkerStyle? = null,
    val hasSelection: Boolean = false,
    val inTable: Boolean = false,
) {
    companion object {
        fun of(editor: TextEditor?, inTable: Boolean = false): TextFormatState {
            if (editor == null) return TextFormatState()
            return TextFormatState(
                bold = editor.isBold,
                italic = editor.isItalic,
                underline = editor.isUnderlined,
                strikethrough = editor.isStruckThrough,
                role = editor.commonRole,
                align = editor.commonAlignment,
                listKind = editor.commonListKind,
                listMarker = editor.commonListMarker,
                hasSelection = editor.hasSelection,
                inTable = inTable,
            )
        }
    }
}
