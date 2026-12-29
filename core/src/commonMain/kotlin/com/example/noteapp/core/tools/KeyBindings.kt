package com.example.noteapp.core.tools

import kotlinx.serialization.Serializable

/**
 * A key, named rather than numbered.
 *
 * Platform key codes differ and are not portable - Android's `KeyEvent`, Compose's `Key` and a
 * future desktop target all number things their own way. Naming the key means the binding table
 * below is shared, testable and serialisable, and each platform's translation is one `when` with
 * no logic in it.
 */
@Serializable
enum class KeyName {
    A, B, C, D, E, F, G, H, I, J, K, L, M,
    N, O, P, Q, R, S, T, U, V, W, X, Y, Z,
    DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4,
    DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9,
    LEFT, RIGHT, UP, DOWN,
    HOME, END, PAGE_UP, PAGE_DOWN,
    ENTER, TAB, BACKSPACE, DELETE, ESCAPE, SPACE,
    EQUALS, MINUS, PLUS, SLASH, BACKSLASH,
    COMMA, PERIOD, APOSTROPHE, SEMICOLON,
    BRACKET_LEFT, BRACKET_RIGHT,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,

    /** Anything this build has no name for. Never bound, so it falls through to typing. */
    UNKNOWN,
    ;

    /** Whether this key, unmodified, produces a character. */
    val isPrintable: Boolean
        get() = this in PRINTABLE

    companion object {
        private val PRINTABLE: Set<KeyName> = buildSet {
            addAll(listOf(A, B, C, D, E, F, G, H, I, J, K, L, M))
            addAll(listOf(N, O, P, Q, R, S, T, U, V, W, X, Y, Z))
            addAll(
                listOf(
                    DIGIT_0, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4,
                    DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9,
                ),
            )
            addAll(
                listOf(
                    SPACE, EQUALS, MINUS, PLUS, SLASH, BACKSLASH,
                    COMMA, PERIOD, APOSTROPHE, SEMICOLON,
                    BRACKET_LEFT, BRACKET_RIGHT,
                ),
            )
        }
    }
}

/** A key with its modifiers. */
@Serializable
data class KeyStroke(
    val key: KeyName,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
) {
    val hasModifier: Boolean get() = ctrl || alt

    companion object {
        fun of(key: KeyName) = KeyStroke(key)
        fun ctrl(key: KeyName) = KeyStroke(key, ctrl = true)
        fun ctrlShift(key: KeyName) = KeyStroke(key, ctrl = true, shift = true)
    }
}

/**
 * What a key does, named by intent rather than by key.
 *
 * Separating the two is what makes remapping possible later without touching any call site, and
 * what lets the same command be reached from a key, a menu and a toolbar button.
 */
@Serializable
enum class KeyCommand {
    UNDO,
    REDO,

    ZOOM_IN,
    ZOOM_OUT,
    ZOOM_RESET,
    ZOOM_TO_FIT,
    ZOOM_TO_WIDTH,

    FIND,

    /** The same search, with the line for what to put in place of the words. */
    REPLACE,

    COPY,
    CUT,
    PASTE,

    /** Ctrl-Shift-V: paste without the formatting, which is what most pastes want. */
    PASTE_PLAIN,
    SELECT_ALL,
    DELETE_FORWARD,
    DELETE_BACKWARD,
    DELETE_WORD_FORWARD,
    DELETE_WORD_BACKWARD,

    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKETHROUGH,
    SUPERSCRIPT,
    SUBSCRIPT,
    CLEAR_FORMATTING,

    ALIGN_START,
    ALIGN_CENTER,
    ALIGN_END,
    ALIGN_JUSTIFY,

    STYLE_BODY,
    STYLE_HEADING_1,
    STYLE_HEADING_2,
    STYLE_HEADING_3,

    BULLET_LIST,
    NUMBERED_LIST,
    CHECKLIST,
    INDENT,
    OUTDENT,

    MOVE_LEFT,
    MOVE_RIGHT,
    MOVE_UP,
    MOVE_DOWN,
    MOVE_WORD_LEFT,
    MOVE_WORD_RIGHT,
    MOVE_LINE_START,
    MOVE_LINE_END,
    MOVE_DOCUMENT_START,
    MOVE_DOCUMENT_END,
    MOVE_PAGE_UP,
    MOVE_PAGE_DOWN,

    NEW_PARAGRAPH,
    NEXT_CELL,
    PREVIOUS_CELL,

    /**
     * Opens the note picker so the chosen note lands in a new tab.
     *
     * Not "a blank tab": a tab is a note, and a tab with no note would mean a nullable note id
     * running through the whole workspace model to represent a browser's new-tab page. Asking
     * which note instead gets to the same place with one gesture fewer.
     */
    NEW_TAB,
    CLOSE_TAB,
    REOPEN_CLOSED_TAB,
    NEXT_TAB,
    PREVIOUS_TAB,

    /** Put this note's tab in a second pane beside this one, or below it. */
    SPLIT_BESIDE,
    SPLIT_BELOW,
    CLOSE_PANE,
    FOCUS_NEXT_PANE,
    FOCUS_PREVIOUS_PANE,

    SELECT_PEN,
    SELECT_ERASER,
    SELECT_LASSO,
    SELECT_TEXT,
    SELECT_PAN,

    TOGGLE_RULER,
    INSERT_TABLE,
    INSERT_TEXT_BOX,
    NEW_PAGE,

    /** Leaves whatever mode is current: a text frame, a selection, a tool. */
    ESCAPE,
    ;

    /** Whether this command only means anything while text is being edited. */
    val isTextCommand: Boolean get() = this in TEXT_ONLY

    /**
     * Whether this command belongs to the workspace rather than to a note.
     *
     * The editor is handed every resolved command and has to know which ones are not its to run:
     * closing a tab is about the window, not about the document, and routing it into the note
     * would be how Ctrl-W comes to delete something.
     */
    val isWorkspaceCommand: Boolean get() = this in WORKSPACE

    companion object {
        private val TEXT_ONLY: Set<KeyCommand> = setOf(
            BOLD, ITALIC, UNDERLINE, STRIKETHROUGH, SUPERSCRIPT, SUBSCRIPT, CLEAR_FORMATTING,
            ALIGN_START, ALIGN_CENTER, ALIGN_END, ALIGN_JUSTIFY,
            STYLE_BODY, STYLE_HEADING_1, STYLE_HEADING_2, STYLE_HEADING_3,
            BULLET_LIST, NUMBERED_LIST, CHECKLIST, INDENT, OUTDENT,
            MOVE_LEFT, MOVE_RIGHT, MOVE_UP, MOVE_DOWN,
            MOVE_WORD_LEFT, MOVE_WORD_RIGHT, MOVE_LINE_START, MOVE_LINE_END,
            MOVE_DOCUMENT_START, MOVE_DOCUMENT_END, MOVE_PAGE_UP, MOVE_PAGE_DOWN,
            NEW_PARAGRAPH, NEXT_CELL, PREVIOUS_CELL,
            DELETE_WORD_FORWARD, DELETE_WORD_BACKWARD,
        )

        private val WORKSPACE: Set<KeyCommand> = setOf(
            NEW_TAB, CLOSE_TAB, REOPEN_CLOSED_TAB, NEXT_TAB, PREVIOUS_TAB,
            SPLIT_BESIDE, SPLIT_BELOW, CLOSE_PANE, FOCUS_NEXT_PANE, FOCUS_PREVIOUS_PANE,
        )
    }
}

/** Where the keyboard focus is, which decides what a bare key means. */
@Serializable
enum class KeyContext {
    /** Drawing, selecting, navigating. Bare letters are tool shortcuts. */
    CANVAS,

    /** Inside a text frame. Bare printable keys type characters. */
    TEXT,

    /** Inside a table cell: as [TEXT], but Tab moves between cells. */
    TABLE_CELL,
}

/** A resolved key press: the command, and whether it should extend the selection. */
data class KeyAction(
    val command: KeyCommand,
    /**
     * Whether Shift was held on a movement.
     *
     * Carried separately rather than doubling every movement command, because Shift means
     * "extend" for all twelve of them and means something else entirely for everything else.
     */
    val extendSelection: Boolean = false,
)

/**
 * The keyboard, as a table.
 *
 * ## Why this is shared code
 *
 * Shortcuts are the part of a keyboard interface that is wrong in a way nobody notices until it
 * matters: Ctrl-B typing a letter B into the document, Tab indenting instead of moving to the next
 * table cell, a bare P selecting the pen while the user is typing the word "page". Every one of
 * those is a decision over a key, three modifiers and a focus context, with no platform API
 * involved - so it belongs here, where each combination is a test, rather than in a `when` inside
 * a key handler where it is not.
 *
 * ## The rules
 *
 * * **Context decides what a bare key means.** On the canvas, P, E and L pick tools. In a text
 *   frame they type letters, because a shortcut that eats typing is worse than no shortcut.
 * * **A modifier makes a chord context-independent.** Ctrl-C copies wherever the focus is.
 * * **Shift extends a movement** and is otherwise part of the chord.
 * * **Tab belongs to the innermost thing that wants it.** In a table cell it moves to the next
 *   cell; in ordinary text it indents; on the canvas it is unbound.
 * * **An unrecognised printable key in a text context is not a command**, so it reaches the editor
 *   and is typed. That is the default this table exists to protect.
 * * **Tabs and panes keep the browser's chords**, because that is what the user will try: Ctrl-T,
 *   Ctrl-W, Ctrl-Shift-T, Ctrl-Tab and Ctrl-PageUp/Down mean what they mean in a browser, and
 *   they work while typing as well, because closing a tab is not an edit to a note.
 *
 * ## What the numbers are not
 *
 * A browser puts Ctrl-1 to Ctrl-9 on its tabs. Here those keys were already spoken for by the
 * heading styles (Ctrl-1 to Ctrl-3) and the zoom commands (Ctrl-0, Ctrl-8, Ctrl-9), both of which a
 * note app reaches for far more often than "the sixth tab". Making them mean one thing while
 * typing and another on the canvas would be worse than not binding them, so tab switching is on
 * Ctrl-Tab and Ctrl-PageUp/Down only - and `Workspace.activateTabAt` exists for the strip's own
 * taps and for a remap later. [KeyCommand.INSERT_TABLE] moved off Ctrl-T to make room for the new
 * tab, and is on Ctrl-Alt-T.
 */
object KeyBindings {

    fun resolve(stroke: KeyStroke, context: KeyContext): KeyAction? {
        val editingText = context == KeyContext.TEXT || context == KeyContext.TABLE_CELL

        chord(stroke, editingText)?.let { return it }
        if (stroke.ctrl || stroke.alt) return null
        return bare(stroke, context, editingText)
    }

    /** Whether a key press should be typed as a character rather than acted on. */
    fun isTyping(stroke: KeyStroke, context: KeyContext): Boolean {
        if (context == KeyContext.CANVAS) return false
        if (stroke.ctrl || stroke.alt) return false
        return stroke.key.isPrintable
    }

    private fun chord(stroke: KeyStroke, editingText: Boolean): KeyAction? {
        if (!stroke.ctrl) return null
        // Ctrl-Alt is its own small table. Without this branch Ctrl-Alt-Right would resolve as
        // Ctrl-Right and move the caret a word instead of changing pane.
        if (stroke.alt) return altChord(stroke)
        val shift = stroke.shift
        return when (stroke.key) {
            KeyName.Z -> if (shift) action(KeyCommand.REDO) else action(KeyCommand.UNDO)
            KeyName.Y -> action(KeyCommand.REDO)
            KeyName.C -> action(KeyCommand.COPY)
            KeyName.X -> action(KeyCommand.CUT)
            KeyName.V -> if (shift) {
                action(KeyCommand.PASTE_PLAIN)
            } else {
                action(KeyCommand.PASTE)
            }
            KeyName.A -> action(KeyCommand.SELECT_ALL)

            KeyName.EQUALS, KeyName.PLUS -> action(KeyCommand.ZOOM_IN)
            KeyName.MINUS -> action(KeyCommand.ZOOM_OUT)
            KeyName.DIGIT_0 -> action(KeyCommand.ZOOM_RESET)
            KeyName.DIGIT_9 -> action(KeyCommand.ZOOM_TO_FIT)
            KeyName.DIGIT_8 -> action(KeyCommand.ZOOM_TO_WIDTH)
            KeyName.F -> if (shift) null else action(KeyCommand.FIND)
            KeyName.H -> if (shift) null else action(KeyCommand.REPLACE)

            // Formatting chords are only bound while text is being edited. On the canvas Ctrl-B
            // should do nothing rather than silently formatting a text frame the user is not in.
            KeyName.B -> textAction(KeyCommand.BOLD, editingText)
            KeyName.I -> textAction(KeyCommand.ITALIC, editingText)
            KeyName.U -> textAction(KeyCommand.UNDERLINE, editingText)
            KeyName.D -> textAction(KeyCommand.STRIKETHROUGH, editingText)
            KeyName.SPACE -> textAction(KeyCommand.CLEAR_FORMATTING, editingText)
            KeyName.PERIOD -> textAction(KeyCommand.SUPERSCRIPT, editingText)
            KeyName.COMMA -> textAction(KeyCommand.SUBSCRIPT, editingText)

            KeyName.L -> if (shift) {
                textAction(KeyCommand.ALIGN_START, editingText)
            } else {
                textAction(KeyCommand.BULLET_LIST, editingText)
            }
            KeyName.E -> textAction(KeyCommand.ALIGN_CENTER, editingText)
            KeyName.R -> textAction(KeyCommand.ALIGN_END, editingText)
            KeyName.J -> textAction(KeyCommand.ALIGN_JUSTIFY, editingText)
            KeyName.SEMICOLON -> textAction(KeyCommand.NUMBERED_LIST, editingText)
            KeyName.APOSTROPHE -> textAction(KeyCommand.CHECKLIST, editingText)

            KeyName.DIGIT_1 -> textAction(KeyCommand.STYLE_HEADING_1, editingText)
            KeyName.DIGIT_2 -> textAction(KeyCommand.STYLE_HEADING_2, editingText)
            KeyName.DIGIT_3 -> textAction(KeyCommand.STYLE_HEADING_3, editingText)

            KeyName.BRACKET_RIGHT -> textAction(KeyCommand.INDENT, editingText)
            KeyName.BRACKET_LEFT -> textAction(KeyCommand.OUTDENT, editingText)

            KeyName.T -> if (shift) {
                action(KeyCommand.REOPEN_CLOSED_TAB)
            } else {
                action(KeyCommand.NEW_TAB)
            }
            KeyName.W -> if (shift) action(KeyCommand.CLOSE_PANE) else action(KeyCommand.CLOSE_TAB)
            KeyName.TAB -> if (shift) {
                action(KeyCommand.PREVIOUS_TAB)
            } else {
                action(KeyCommand.NEXT_TAB)
            }
            KeyName.PAGE_DOWN -> action(KeyCommand.NEXT_TAB)
            KeyName.PAGE_UP -> action(KeyCommand.PREVIOUS_TAB)
            KeyName.BACKSLASH -> if (shift) {
                action(KeyCommand.SPLIT_BELOW)
            } else {
                action(KeyCommand.SPLIT_BESIDE)
            }

            KeyName.N -> action(KeyCommand.NEW_PAGE)

            // Word-wise movement and deletion.
            KeyName.LEFT -> action(KeyCommand.MOVE_WORD_LEFT, extend = shift)
            KeyName.RIGHT -> action(KeyCommand.MOVE_WORD_RIGHT, extend = shift)
            KeyName.HOME -> action(KeyCommand.MOVE_DOCUMENT_START, extend = shift)
            KeyName.END -> action(KeyCommand.MOVE_DOCUMENT_END, extend = shift)
            KeyName.BACKSPACE -> action(KeyCommand.DELETE_WORD_BACKWARD)
            KeyName.DELETE -> action(KeyCommand.DELETE_WORD_FORWARD)

            else -> null
        }
    }

    /**
     * The Ctrl-Alt chords: moving between panes, and the one binding Ctrl-T gave up.
     *
     * Deliberately short. Three modifiers is already more than a tablet keyboard user wants to
     * hold down, so this is for things that had nowhere else to go rather than a second tier of
     * shortcuts.
     */
    private fun altChord(stroke: KeyStroke): KeyAction? = when (stroke.key) {
        KeyName.RIGHT -> action(KeyCommand.FOCUS_NEXT_PANE)
        KeyName.LEFT -> action(KeyCommand.FOCUS_PREVIOUS_PANE)
        KeyName.T -> action(KeyCommand.INSERT_TABLE)
        else -> null
    }

    private fun bare(
        stroke: KeyStroke,
        context: KeyContext,
        editingText: Boolean,
    ): KeyAction? {
        val shift = stroke.shift
        return when (stroke.key) {
            KeyName.LEFT -> action(KeyCommand.MOVE_LEFT, extend = shift)
            KeyName.RIGHT -> action(KeyCommand.MOVE_RIGHT, extend = shift)
            KeyName.UP -> action(KeyCommand.MOVE_UP, extend = shift)
            KeyName.DOWN -> action(KeyCommand.MOVE_DOWN, extend = shift)
            KeyName.HOME -> action(KeyCommand.MOVE_LINE_START, extend = shift)
            KeyName.END -> action(KeyCommand.MOVE_LINE_END, extend = shift)
            KeyName.PAGE_UP -> action(KeyCommand.MOVE_PAGE_UP, extend = shift)
            KeyName.PAGE_DOWN -> action(KeyCommand.MOVE_PAGE_DOWN, extend = shift)

            KeyName.ENTER -> if (editingText) action(KeyCommand.NEW_PARAGRAPH) else null
            KeyName.BACKSPACE ->
                if (editingText) action(KeyCommand.DELETE_BACKWARD) else action(KeyCommand.DELETE_FORWARD)
            KeyName.DELETE -> action(KeyCommand.DELETE_FORWARD)
            KeyName.ESCAPE -> action(KeyCommand.ESCAPE)

            // Tab belongs to the innermost thing that wants it.
            KeyName.TAB -> when (context) {
                KeyContext.TABLE_CELL ->
                    if (shift) action(KeyCommand.PREVIOUS_CELL) else action(KeyCommand.NEXT_CELL)
                KeyContext.TEXT ->
                    if (shift) action(KeyCommand.OUTDENT) else action(KeyCommand.INDENT)
                KeyContext.CANVAS -> null
            }

            // Bare letters pick tools, and only where they cannot be typing.
            KeyName.P -> canvasAction(KeyCommand.SELECT_PEN, context, shift)
            KeyName.E -> canvasAction(KeyCommand.SELECT_ERASER, context, shift)
            KeyName.L -> canvasAction(KeyCommand.SELECT_LASSO, context, shift)
            KeyName.T -> canvasAction(KeyCommand.SELECT_TEXT, context, shift)
            KeyName.H -> canvasAction(KeyCommand.SELECT_PAN, context, shift)
            KeyName.R -> canvasAction(KeyCommand.TOGGLE_RULER, context, shift)

            else -> null
        }
    }

    private fun action(command: KeyCommand, extend: Boolean = false) =
        KeyAction(command, extendSelection = extend)

    private fun textAction(command: KeyCommand, editingText: Boolean) =
        if (editingText) KeyAction(command) else null

    private fun canvasAction(
        command: KeyCommand,
        context: KeyContext,
        shift: Boolean,
    ): KeyAction? {
        if (context != KeyContext.CANVAS) return null
        // Shift plus a letter is a capital letter, not a tool, even on the canvas - it keeps the
        // door open for shifted shortcuts without breaking one now.
        if (shift) return null
        return KeyAction(command)
    }

    /**
     * The shortcuts worth showing the user, as a help sheet would list them.
     *
     * Derived from the table rather than written beside it: a list that can drift from the
     * bindings is worse than no list, because it teaches the wrong thing.
     */
    fun documented(context: KeyContext): List<Pair<KeyStroke, KeyCommand>> {
        val strokes = mutableListOf<KeyStroke>()
        for (key in KeyName.entries) {
            if (key == KeyName.UNKNOWN) continue
            strokes += KeyStroke(key)
            strokes += KeyStroke(key, shift = true)
            strokes += KeyStroke(key, ctrl = true)
            strokes += KeyStroke(key, ctrl = true, shift = true)
            // Ctrl-Alt too, or the help sheet would omit the pane chords and the table binding
            // that moved there - which is exactly the drift this function exists to prevent.
            strokes += KeyStroke(key, ctrl = true, alt = true)
        }
        return strokes.mapNotNull { stroke ->
            resolve(stroke, context)?.let { action ->
                // Shift-extended movements are the same shortcut; list the plain form only.
                if (action.extendSelection) null else stroke to action.command
            }
        }
    }
}
