package com.example.noteapp.core.text

import com.example.noteapp.core.common.Clock
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.chainHeadOf
import com.example.noteapp.core.doc.deleteTextRange
import com.example.noteapp.core.doc.insertText
import com.example.noteapp.core.doc.mergeParagraphs
import com.example.noteapp.core.doc.paragraphIdsOf
import com.example.noteapp.core.doc.replaceRangeWithParagraphs
import com.example.noteapp.core.doc.replaceTextRange
import com.example.noteapp.core.doc.restyleParagraphsIn
import com.example.noteapp.core.doc.restyleTextRange
import com.example.noteapp.core.doc.richParagraph
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.splitParagraph
import com.example.noteapp.core.doc.textIn

/**
 * One text frame being edited: the caret, the selection, and every operation a key can perform.
 *
 * ## Why this exists as a session rather than as functions
 *
 * Three pieces of state have to live somewhere between keystrokes and none of them belongs in the
 * document: where the caret is, which column a run of arrow keys is aiming for, and the style the
 * next character typed should take when the user has pressed Bold with nothing selected. Putting
 * them in a session mirrors [com.example.noteapp.core.ink.SelectionSession] and keeps the
 * Android layer to translating key events.
 *
 * ## Typing bursts
 *
 * Every keystroke is its own transaction, so the journal is flushed per letter and a crash loses
 * at most the one in flight. Undo, though, goes back a *burst* at a time - see
 * [com.example.noteapp.core.undo.RecordedTransaction.coalesceKey]. This class decides where a
 * burst ends: a pause longer than [BURST_IDLE_MILLIS], a caret move, a selection, a styling
 * change, a paragraph split, or any edit that is not a plain insertion all begin a new one. That
 * is why the coalesce key carries a counter rather than a timestamp.
 */
class TextEditor(
    private val document: NoteDocument,
    /** The frame being edited. May be a continuation; its chain head owns the paragraphs. */
    val frame: ObjectId,
    private val clock: Clock,
    /** Called after anything changes, so a UI can re-lay-out and redraw. */
    private val onChanged: () -> Unit = {},
) {
    /** The object that actually holds the paragraphs. See [chainHeadOf]. */
    val container: ObjectId = document.state.chainHeadOf(frame)

    var selection: TextRange = TextRange.EMPTY
        private set

    /**
     * The IME's composing region, or null.
     *
     * Marked-but-uncommitted text: what a soft keyboard shows underlined while it decides what
     * word is being typed. It is inserted into the document as ordinary characters, because the
     * alternative - holding it outside the document - means a crash mid-word loses it and the
     * layout cannot show it. The region is tracked so that the next composition replaces it rather
     * than appending to it.
     */
    var composing: TextRange? = null
        private set

    /**
     * The column a run of vertical movement is aiming for.
     *
     * Null when the last movement was not vertical. See [TextNavigation.up].
     */
    var desiredX: Float? = null
        private set

    /**
     * Formatting to apply to the next characters typed.
     *
     * Set by pressing Bold with nothing selected, which has to affect what is typed next rather
     * than doing nothing. Cleared as soon as the caret moves, because a pending style that
     * survived a click would apply somewhere the user never asked for.
     */
    var pendingStyle: CharacterStyle = CharacterStyle.NONE
        private set

    private var burst: Int = 0
    private var lastTypedAtMillis: Long = 0
    private var lastTypedAt: TextPosition? = null

    val paragraphs: List<RichParagraph> get() = document.state.richParagraphsOf(container)

    val paragraphIds: List<ObjectId> get() = document.state.paragraphIdsOf(container)

    val caret: TextPosition get() = selection.focus

    val hasSelection: Boolean get() = !selection.isEmpty

    // --- caret and selection ---

    /** Puts the caret somewhere, optionally extending the selection to it. */
    fun moveTo(position: TextPosition, extend: Boolean = false) {
        val clamped = position.coercedInto(paragraphs)
        selection = if (extend) selection.extendedTo(clamped) else TextRange.collapsed(clamped)
        endBurst()
        desiredX = null
        pendingStyle = CharacterStyle.NONE
        onChanged()
    }

    fun select(range: TextRange) {
        selection = range.coercedInto(paragraphs)
        endBurst()
        desiredX = null
        pendingStyle = CharacterStyle.NONE
        onChanged()
    }

    fun selectAll() = select(TextRange.all(paragraphs))

    fun collapseToStart() = moveTo(selection.start)

    fun collapseToEnd() = moveTo(selection.end)

    fun moveLeft(extend: Boolean = false) =
        moveTo(TextNavigation.left(paragraphs, caret), extend)

    fun moveRight(extend: Boolean = false) =
        moveTo(TextNavigation.right(paragraphs, caret), extend)

    fun moveWordLeft(extend: Boolean = false) =
        moveTo(TextNavigation.wordLeft(paragraphs, caret), extend)

    fun moveWordRight(extend: Boolean = false) =
        moveTo(TextNavigation.wordRight(paragraphs, caret), extend)

    fun moveToLineStart(layout: TextLayout, extend: Boolean = false) =
        moveTo(TextNavigation.lineStart(layout, caret), extend)

    fun moveToLineEnd(layout: TextLayout, extend: Boolean = false) =
        moveTo(TextNavigation.lineEnd(layout, caret), extend)

    fun moveToDocumentStart(extend: Boolean = false) =
        moveTo(TextNavigation.documentStart(), extend)

    fun moveToDocumentEnd(extend: Boolean = false) =
        moveTo(TextNavigation.documentEnd(paragraphs), extend)

    /** Up arrow. Keeps the aimed-for column across a run of them. */
    fun moveUp(layout: TextLayout, extend: Boolean = false) =
        moveVertically(TextNavigation.up(layout, caret, desiredX), extend)

    fun moveDown(layout: TextLayout, extend: Boolean = false) =
        moveVertically(TextNavigation.down(layout, caret, desiredX), extend)

    fun movePage(layout: TextLayout, heightPoints: Float, down: Boolean, extend: Boolean = false) =
        moveVertically(
            TextNavigation.page(layout, caret, heightPoints, desiredX, down),
            extend,
        )

    private fun moveVertically(move: TextNavigation.VerticalMove, extend: Boolean) {
        val clamped = move.position.coercedInto(paragraphs)
        selection = if (extend) selection.extendedTo(clamped) else TextRange.collapsed(clamped)
        endBurst()
        // Set after the move, since moveTo would have cleared it.
        desiredX = move.desiredX
        pendingStyle = CharacterStyle.NONE
        onChanged()
    }

    /** A click: the caret goes where the point is. */
    fun clickAt(layout: TextLayout, x: Float, y: Float, extend: Boolean = false) =
        moveTo(layout.positionAt(x, y), extend)

    fun selectWordAt(layout: TextLayout, x: Float, y: Float) = select(layout.wordAt(x, y))

    fun selectParagraphAt(layout: TextLayout, x: Float, y: Float) =
        select(layout.paragraphAt(x, y))

    // --- typing ---

    /**
     * Inserts [text] at the caret, replacing the selection.
     *
     * The single hot path. Replacing a selection is one transaction rather than a delete and an
     * insert, so typing over selected text takes one press of undo to get back.
     */
    fun insert(text: String) {
        if (text.isEmpty()) return
        val style = pendingStyle.takeIf { !it.isEmpty }
        val key = burstKey(continuing = !hasSelection && text.none { it == '\n' })
        val landed = if (hasSelection) {
            document.replaceTextRange(container, selection, text, style, coalesceKey = key)
        } else {
            document.insertText(container, caret, text, style, coalesceKey = key)
        }
        selection = TextRange.collapsed(landed)
        composing = null
        desiredX = null
        noteTyped(landed)
        onChanged()
    }

    /** Backspace. Joins with the previous paragraph when the caret is at the start of one. */
    fun backspace() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val here = caret
        if (here.offset > 0) {
            val text = paragraphs.getOrNull(here.paragraph)?.text.orEmpty()
            val from = GraphemeBreaker.previous(text, here.offset)
            replaceRange(TextRange(here.withOffset(from), here), "", "Delete")
            return
        }
        if (here.paragraph == 0) return
        val ids = paragraphIds
        val previous = ids.getOrNull(here.paragraph - 1) ?: return
        val current = ids.getOrNull(here.paragraph) ?: return
        val caretOffset = document.mergeParagraphs(previous, current)
        selection = TextRange.collapsed(TextPosition(here.paragraph - 1, caretOffset))
        endBurst()
        onChanged()
    }

    /** Delete. Joins with the next paragraph when the caret is at the end of one. */
    fun deleteForward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val here = caret
        val content = paragraphs.getOrNull(here.paragraph) ?: return
        if (here.offset < content.length) {
            val to = GraphemeBreaker.next(content.text, here.offset)
            replaceRange(TextRange(here, here.withOffset(to)), "", "Delete")
            return
        }
        val ids = paragraphIds
        val next = ids.getOrNull(here.paragraph + 1) ?: return
        val current = ids.getOrNull(here.paragraph) ?: return
        document.mergeParagraphs(current, next)
        selection = TextRange.collapsed(here)
        endBurst()
        onChanged()
    }

    /** Ctrl-Backspace. */
    fun deleteWordBackward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val target = TextNavigation.wordLeft(paragraphs, caret)
        if (target == caret) {
            backspace()
            return
        }
        replaceRange(TextRange(target, caret), "", "Delete word")
    }

    /** Ctrl-Delete. */
    fun deleteWordForward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val target = TextNavigation.wordRight(paragraphs, caret)
        if (target == caret) {
            deleteForward()
            return
        }
        replaceRange(TextRange(caret, target), "", "Delete word")
    }

    fun deleteSelection() {
        if (!hasSelection) return
        val landed = document.deleteTextRange(container, selection)
        selection = TextRange.collapsed(landed)
        composing = null
        endBurst()
        onChanged()
    }

    /**
     * Return. Splits the paragraph, replacing the selection if there is one.
     *
     * With a selection this goes through [replaceTextRange] with a newline rather than deleting
     * and then splitting, so that pressing Return over selected text is one undo step.
     */
    fun splitParagraph() {
        if (hasSelection) {
            val landed = document.replaceTextRange(container, selection, "\n", label = "New paragraph")
            selection = TextRange.collapsed(landed)
            composing = null
            endBurst()
            onChanged()
            return
        }
        val ids = paragraphIds
        val id = ids.getOrNull(caret.paragraph) ?: return
        document.splitParagraph(container, id, caret.offset)
        selection = TextRange.collapsed(TextPosition(caret.paragraph + 1, 0))
        endBurst()
        onChanged()
    }

    // --- IME ---

    /**
     * Sets the composing text, replacing any previous composing region.
     *
     * Composing text goes into the document as ordinary characters. The alternative - keeping it
     * outside until the IME commits - means the layout cannot show it and a crash mid-word loses
     * it, and it is the source of the classic "autocorrect ate my sentence" bug, where the
     * editor's idea of the composing region drifts from the keyboard's.
     */
    fun setComposing(text: String) {
        val replacing = composing ?: selection
        val landed = document.replaceTextRange(
            container = container,
            range = replacing,
            text = text,
            style = pendingStyle.takeIf { !it.isEmpty },
            label = "Type",
            coalesceKey = burstKey(continuing = true),
        )
        composing = if (text.isEmpty()) {
            null
        } else {
            TextRange(
                anchor = TextPosition(landed.paragraph, landed.offset - text.length),
                focus = landed,
            )
        }
        selection = TextRange.collapsed(landed)
        noteTyped(landed)
        onChanged()
    }

    /**
     * Marks text already in the document as being composed again, without changing it or moving
     * the caret: what a keyboard does to a word it may be about to correct.
     *
     * Not the same as selecting it. The keyboard is free to do nothing further, and the next space
     * typed over a selection would replace the word.
     */
    fun markComposing(range: TextRange) {
        composing = range.coercedInto(paragraphs)
            .takeIf { !it.isEmpty && it.start.paragraph == it.end.paragraph }
            ?.let { TextRange(it.start, it.end) }
        onChanged()
    }

    /**
     * Deletes [range], which lies beside the selection, and leaves the selection on the text it
     * was on. Widened to whole characters, so a keyboard counting in UTF-16 cannot leave half an
     * emoji behind.
     */
    fun deleteBeside(range: TextRange) {
        val within = range.coercedInto(paragraphs)
        val target = TextRange(wholeCharacter(within.start, down = true), wholeCharacter(within.end, down = false))
        if (target.isEmpty) return
        val before = selection
        document.replaceTextRange(container, target, "", label = "Delete")
        selection = TextRange(shiftedBy(target, before.anchor), shiftedBy(target, before.focus))
        composing = null
        endBurst()
        onChanged()
    }

    private fun wholeCharacter(at: TextPosition, down: Boolean): TextPosition {
        val text = paragraphs.getOrNull(at.paragraph)?.text.orEmpty()
        if (at.offset <= 0 || at.offset >= text.length) return at
        val start = GraphemeBreaker.previous(text, at.offset)
        val end = GraphemeBreaker.next(text, start)
        return if (end == at.offset) at else at.withOffset(if (down) start else end)
    }

    /** Where [position] is once [removed] has gone. */
    private fun shiftedBy(removed: TextRange, position: TextPosition): TextPosition = when {
        position <= removed.start -> position
        position <= removed.end -> removed.start
        position.paragraph == removed.end.paragraph -> TextPosition(
            removed.start.paragraph,
            removed.start.offset + position.offset - removed.end.offset,
        )
        else -> TextPosition(
            position.paragraph - (removed.end.paragraph - removed.start.paragraph),
            position.offset,
        )
    }

    /** The IME has finished with this word; the next composition starts fresh. */
    fun finishComposing() {
        composing = null
        onChanged()
    }

    /** Where the IME's composing region currently is, for it to underline. */
    val composingRange: TextRange? get() = composing

    // --- character formatting ---

    /**
     * Toggles a character property over the selection, or arms it for the next characters typed.
     *
     * Three lambdas, and each earns its place.
     *
     * [read] gives the toggle its direction. A *partly* bold selection becomes fully bold rather
     * than alternating per character, which is what every word processor does and what a user
     * pressing Bold on a mixed selection means.
     *
     * Applied to the paragraph's role alone, the same lambda also decides how "off" is stored,
     * and getting that wrong leaves litter in the file.
     * A character style is a set of *overrides*, so turning bold off on body text should remove the
     * override rather than store `bold = false` - otherwise a user who presses Bold twice leaves
     * a run behind, and that run would stop following the body style if the body style later
     * became bold. But in a *heading*, which the role already makes bold, an explicit `false` is
     * the only way to say "not this word". So the off value is null where the role is already off
     * and false where it is on.
     *
     * [write] applies the decision, since there is no generic way to set a named property.
     */
    fun toggleCharacterStyle(
        read: (ResolvedCharacterStyle) -> Boolean,
        write: (CharacterStyle, Boolean?) -> CharacterStyle,
        label: String = "Format",
    ) {
        val turningOn = !isUniformly(read)
        if (!hasSelection) {
            // At a caret there is nothing to rewrite, so the answer is stored as an override on
            // what comes next - and "off" has to be *explicit* whenever the text the caret sits
            // against is already on.
            //
            // This is the bug reported from a device as "I cannot turn bold off". Turn bold on,
            // type a word, press bold again: the override was cleared to null, null means inherit,
            // and what it inherited from was the bold word just typed. So the button went dark and
            // the next letter came out bold anyway. Nothing was wrong with the button or with the
            // document - only with what "off" meant here.
            val inherited = inheritedAtCaret(read)
            val value: Boolean? = when {
                // Already on by inheritance: no override is needed to be on.
                turningOn -> if (inherited) null else true
                // Off against text that is on: say so, or it will be inherited straight back.
                else -> if (inherited) false else null
            }
            pendingStyle = write(pendingStyle, value)
            onChanged()
            return
        }
        // Over a selection the runs themselves are rewritten, so clearing an override is enough:
        // what it falls back to is the paragraph's own style, which [offValueFor] accounts for.
        val value: Boolean? = if (turningOn) true else offValueFor(read)
        document.restyleTextRange(container, selection, label) { write(it, value) }
        endBurst()
        onChanged()
    }

    /**
     * What the caret would be, with no pending override at all.
     *
     * The character before it, falling back to the one after at the start of a paragraph - the
     * rule [RichParagraph.continuedStyleAt] states - resolved against the paragraph's own style.
     * This is what the next letter typed would inherit, and therefore what "off" has to overcome.
     */
    private fun inheritedAtCaret(read: (ResolvedCharacterStyle) -> Boolean): Boolean {
        val paragraph = paragraphs.getOrNull(caret.paragraph) ?: return false
        val base = paragraph.style.resolvedCharacter()
        return read(paragraph.continuedStyleAt(caret.offset).resolveAgainst(base))
    }

    /**
     * How to store "off": null to inherit, or false to override a role that says otherwise.
     *
     * Looks at every selected paragraph, because a selection running from a heading into the body
     * needs the explicit form to work in the heading half.
     */
    private fun offValueFor(roleDefault: (ResolvedCharacterStyle) -> Boolean): Boolean? {
        val paragraphs = selectedParagraphs().ifEmpty {
            this.paragraphs.getOrNull(caret.paragraph)?.let { listOf(it) } ?: emptyList()
        }
        return if (paragraphs.any { roleDefault(it.style.resolvedCharacter()) }) false else null
    }

    fun toggleBold() = toggleCharacterStyle(
        read = { it.bold },
        write = { style, on -> style.copy(bold = on) },
        label = "Bold",
    )

    fun toggleItalic() = toggleCharacterStyle(
        read = { it.italic },
        write = { style, on -> style.copy(italic = on) },
        label = "Italic",
    )

    fun toggleUnderline() = toggleCharacterStyle(
        read = { it.underline },
        write = { style, on -> style.copy(underline = on) },
        label = "Underline",
    )

    fun toggleStrikethrough() = toggleCharacterStyle(
        read = { it.strikethrough },
        write = { style, on -> style.copy(strikethrough = on) },
        label = "Strikethrough",
    )

    /** Applies formatting that is a value rather than a toggle: a colour, a size, a font. */
    fun applyCharacterStyle(overrides: CharacterStyle, label: String = "Format") {
        if (!hasSelection) {
            pendingStyle = overrides.over(pendingStyle)
            onChanged()
            return
        }
        document.restyleTextRange(container, selection, label) { overrides.over(it) }
        endBurst()
        onChanged()
    }

    /** Strips every character override from the selection, back to the paragraph's role. */
    fun clearCharacterStyle() {
        if (!hasSelection) {
            pendingStyle = CharacterStyle.NONE
            onChanged()
            return
        }
        document.restyleTextRange(container, selection, "Clear formatting") { CharacterStyle.NONE }
        endBurst()
        onChanged()
    }

    /**
     * Whether a character property holds throughout the selection, as drawn.
     *
     * Resolved rather than read off the overrides, which is the difference between a toolbar that
     * tells the truth and one that does not: a heading is bold because its *role* is bold, with no
     * override anywhere, and the Bold button has to show as on while the caret is in it.
     *
     * With nothing selected this layers the pending style on top, so pressing Bold lights the
     * button immediately rather than only once something has been typed.
     */
    fun isUniformly(read: (ResolvedCharacterStyle) -> Boolean): Boolean {
        val content = paragraphs
        if (content.isEmpty()) return false
        if (!hasSelection) {
            val paragraph = content.getOrNull(caret.paragraph) ?: return false
            val here = pendingStyle.over(paragraph.continuedStyleAt(caret.offset))
            return read(here.resolveAgainst(paragraph.style.resolvedCharacter()))
        }
        val from = selection.start
        val to = selection.end
        var examined = false
        for (index in from.paragraph..to.paragraph) {
            val paragraph = content.getOrNull(index) ?: continue
            val base = paragraph.style.resolvedCharacter()
            val lower = if (index == from.paragraph) from.offset else 0
            val upper = if (index == to.paragraph) to.offset else paragraph.length
            for (offset in lower until upper) {
                examined = true
                if (!read(paragraph.styleAt(offset).resolveAgainst(base))) return false
            }
        }
        // A selection of nothing but blank lines has no characters to ask, so the role answers.
        if (!examined) {
            val paragraph = content.getOrNull(from.paragraph) ?: return false
            return read(paragraph.style.resolvedCharacter())
        }
        return true
    }

    val isBold: Boolean get() = isUniformly { it.bold }
    val isItalic: Boolean get() = isUniformly { it.italic }
    val isUnderlined: Boolean get() = isUniformly { it.underline }
    val isStruckThrough: Boolean get() = isUniformly { it.strikethrough }

    // --- paragraph formatting ---

    fun setRole(role: StyleRole) = restyleParagraphs("Change style") { it.copy(role = role) }

    fun setAlignment(align: TextAlign) = restyleParagraphs("Align") { it.copy(align = align) }

    /**
     * Turns a list on or off over the selection.
     *
     * Pressing the bullet button on paragraphs that are already bullets turns them back into
     * prose, which is what a toggle means - and is why this reads the current state rather than
     * taking a value.
     */
    fun toggleList(kind: ListKind, marker: ListMarkerStyle = ListMarkerStyle.AUTO) {
        val selected = selectedParagraphs()
        // Asking for the style already in force is how the button turns the list off again. A
        // *different* marker style for the same kind is not that - it is a restyle - or choosing
        // "letters" on a numbered list would silently unmake the list.
        val allAlready = selected.isNotEmpty() && selected.all {
            it.style.listKind == kind && (marker == ListMarkerStyle.AUTO || it.style.listMarker == marker)
        }
        val target = if (allAlready) ListKind.NONE else kind
        restyleParagraphs(if (target == ListKind.NONE) "Remove list" else "Make list") {
            it.copy(
                listKind = target,
                listLevel = if (target == ListKind.NONE) 0 else it.listLevel,
                // The marker is cleared along with the list, so turning a list back on does not
                // resurrect a style chosen for the one before it.
                listMarker = if (target == ListKind.NONE) ListMarkerStyle.AUTO else marker,
            )
        }
    }

    /**
     * Changes what the markers look like without changing what the list is.
     *
     * Separate from [toggleList] because it is a different intent and a different undo step: "make
     * these letters instead of numbers" is not "make this a list", and merging the two would mean
     * one undo could not get back to the list you had.
     *
     * A style that does not apply to the kind is refused rather than stored - squares on a
     * numbered list is not a thing to persist. [ListMarkers.resolve] would fall back at layout
     * time anyway, but storing it would leave the formatting bar showing a choice the document
     * does not really have.
     */
    fun setListMarker(marker: ListMarkerStyle) {
        val selected = selectedParagraphs()
        if (selected.isEmpty()) return
        if (selected.none { marker.appliesTo(it.style.listKind) }) return
        restyleParagraphs("Change list markers") { style ->
            if (marker.appliesTo(style.listKind)) style.copy(listMarker = marker) else style
        }
    }

    /** Tab inside a list, or on a paragraph. */
    fun indent() = restyleParagraphs("Indent") { style ->
        if (style.listKind != ListKind.NONE) {
            style.copy(
                listLevel = (style.listLevel + 1).coerceAtMost(ParagraphStyle.MAX_LIST_LEVEL),
            )
        } else {
            style.copy(
                indentPoints = (style.indentPoints ?: style.role.paragraphDefaults().indentPoints) +
                    ParagraphStyle.INDENT_STEP_POINTS,
            )
        }
    }

    fun outdent() = restyleParagraphs("Outdent") { style ->
        if (style.listKind != ListKind.NONE && style.listLevel > 0) {
            style.copy(listLevel = style.listLevel - 1)
        } else if (style.listKind != ListKind.NONE) {
            // Outdenting a top-level list item leaves the list, which is what the key does in
            // every editor and saves reaching for the bullet button to undo one Tab.
            style.copy(listKind = ListKind.NONE, listLevel = 0)
        } else {
            val current = style.indentPoints ?: style.role.paragraphDefaults().indentPoints
            style.copy(
                indentPoints = (current - ParagraphStyle.INDENT_STEP_POINTS).coerceAtLeast(0f),
            )
        }
    }

    /** Ticks or unticks a checkbox item. */
    fun toggleChecked() {
        val allChecked = selectedParagraphs().isNotEmpty() &&
            selectedParagraphs().all { it.style.checked }
        restyleParagraphs("Tick") { style ->
            if (style.listKind == ListKind.CHECKBOX) style.copy(checked = !allChecked) else style
        }
    }

    fun setLineHeight(multiple: Float) =
        restyleParagraphs("Line spacing") { it.copy(lineHeightMultiple = multiple) }

    /** The paragraphs the selection touches, for a toolbar showing their shared state. */
    fun selectedParagraphs(): List<RichParagraph> {
        val content = paragraphs
        if (content.isEmpty()) return emptyList()
        val from = selection.start.coercedInto(content)
        val to = selection.end.coercedInto(content)
        return content.subList(from.paragraph, (to.paragraph + 1).coerceAtMost(content.size))
    }

    /** The role shared by every selected paragraph, or null when they differ. */
    val commonRole: StyleRole?
        get() = selectedParagraphs().map { it.style.role }.distinct().singleOrNull()

    val commonAlignment: TextAlign?
        get() = selectedParagraphs().map { it.style.resolvedAlign }.distinct().singleOrNull()

    val commonListKind: ListKind?
        get() = selectedParagraphs().map { it.style.listKind }.distinct().singleOrNull()

    /**
     * The marker style in force across the selection, resolved rather than as stored.
     *
     * Resolved, because `AUTO` is what almost every item stores and showing the formatting bar
     * "automatic" tells the user nothing - they want to know whether they are looking at letters
     * or numbers. Null when the selection disagrees, so a menu can show nothing selected.
     */
    val commonListMarker: ListMarkerStyle?
        get() = selectedParagraphs()
            .map { ListMarkers.resolve(it.style.listKind, it.style.listMarker, it.style.listLevel) }
            .distinct()
            .singleOrNull()

    private fun restyleParagraphs(label: String, transform: (ParagraphStyle) -> ParagraphStyle) {
        document.restyleParagraphsIn(container, selection, label, transform)
        endBurst()
        onChanged()
    }

    // --- clipboard ---

    /** The selection as paragraphs, for the clipboard. Null when nothing is selected. */
    fun copy(): List<RichParagraph>? {
        if (!hasSelection) return null
        return document.state.textIn(container, selection)
    }

    fun cut(): List<RichParagraph>? {
        val content = copy() ?: return null
        deleteSelection()
        return content
    }

    /**
     * Pastes formatted paragraphs, replacing the selection.
     *
     * One transaction including the replacement, so pasting over a selection takes one press of
     * undo to get back. The first pasted paragraph merges into the one the caret is in, which is
     * why pasting a phrase into the middle of a sentence keeps it a sentence.
     */
    fun paste(content: List<RichParagraph>) {
        if (content.isEmpty()) return
        val landed = document.replaceRangeWithParagraphs(container, selection, content)
        selection = TextRange.collapsed(landed)
        composing = null
        endBurst()
        onChanged()
    }

    /** Pastes plain text from outside the app, which becomes body paragraphs. */
    fun pastePlainText(text: String) = paste(TextClipboard.paragraphsOf(text))

    // --- internals ---

    private fun replaceRange(range: TextRange, text: String, label: String) {
        val landed = document.replaceTextRange(container, range, text, label = label)
        selection = TextRange.collapsed(landed)
        composing = null
        endBurst()
        onChanged()
    }

    /**
     * The key that groups this edit with the previous one for undo, or null to stand alone.
     *
     * A burst continues while the user is typing plain characters into the same place without
     * pausing. Anything else - a selection, a newline, a style change, a gap - starts a new one.
     */
    private fun burstKey(continuing: Boolean): String? {
        if (!continuing) {
            endBurst()
            return null
        }
        val now = clock.nowMillis()
        val idle = now - lastTypedAtMillis > BURST_IDLE_MILLIS
        val moved = lastTypedAt?.let { it != caret } ?: true
        if (idle || moved) burst += 1
        return "type:$container:$burst"
    }

    private fun noteTyped(position: TextPosition) {
        lastTypedAtMillis = clock.nowMillis()
        lastTypedAt = position
    }

    /** Ends the current typing burst, so the next keystroke is a new undo step. */
    fun endBurst() {
        burst += 1
        lastTypedAt = null
    }

    companion object {
        /**
         * A pause longer than this ends a typing burst.
         *
         * Long enough that typing a sentence is one undo step, short enough that coming back to a
         * note after a thought does not merge the two. Word uses something similar and nobody
         * notices it, which is the goal.
         */
        const val BURST_IDLE_MILLIS: Long = 1_500
    }
}
