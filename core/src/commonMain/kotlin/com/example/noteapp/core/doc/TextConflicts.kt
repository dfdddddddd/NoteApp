package com.example.noteapp.core.doc

import com.example.noteapp.core.common.ActorId
import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.oplog.FieldValue
import com.example.noteapp.core.oplog.Operation
import com.example.noteapp.core.oplog.StructuralFields
import com.example.noteapp.core.oplog.VersionVector
import com.example.noteapp.core.oplog.stringOrNull
import com.example.noteapp.core.text.RichParagraph
import okio.ByteString.Companion.encodeUtf8

/**
 * Text that lost its place: a paragraph was rewritten on two devices before either heard of the
 * other, and a paragraph holds one text.
 *
 * Drawings never come to this, since two strokes are two objects. It is kept in the note, so it is
 * offered on every device and settling it on one settles it on all.
 */
data class TextConflict(
    val id: ObjectId,
    val paragraph: ObjectId,
    /** What the paragraph says now. */
    val text: String,
    /** What it says on the other device. */
    val otherText: String,
)

/** A text about to be replaced, or not to be taken, though its writer never saw the other one. */
data class OverwrittenText(val paragraph: ObjectId, val writer: ActorId, val text: String)

/**
 * What applying [operations] to this state would silently drop.
 *
 * @param seenHere what this copy had of the note before them.
 * @param seenThere what the device they come from had when it sent them.
 */
fun DocumentState.textsOverwrittenBy(
    operations: List<Operation>,
    seenHere: VersionVector,
    seenThere: VersionVector,
): List<OverwrittenText> {
    val found = mutableListOf<OverwrittenText>()
    for (op in operations) {
        if (op !is Operation.SetField || op.field != Fields.TEXT || typeOf(op.target) != ObjectTypes.PARAGRAPH) continue
        val here = register(op.target, Fields.TEXT) ?: continue
        val theirs = op.id
        val isNews = theirs != here.stamp && !seenHere.covers(theirs)
        val knewOfOurs = here.stamp.actor == theirs.actor || seenThere.covers(here.stamp)
        if (!isNews || knewOfOurs) continue
        val ourText = here.value.stringOrNull().orEmpty()
        val theirText = op.value.stringOrNull().orEmpty()
        val (winner, loser, writer) = if (theirs > here.stamp) Triple(theirText, ourText, here.stamp.actor) else Triple(ourText, theirText, theirs.actor)
        // Nothing is lost when what lost is still there to be read.
        if (loser.isNotBlank() && loser.trim() !in winner) found += OverwrittenText(op.target, writer, loser)
    }
    return found
}

/** Keeps [texts] in the note. Not undoable: the person did nothing that they could mean to undo. */
fun NoteDocument.keepOverwrittenTexts(texts: List<OverwrittenText>) {
    if (texts.isEmpty()) return
    edit("Keep both texts", undoable = false) {
        for (kept in texts) {
            val id = conflictId(kept)
            // One for each writer: as they go on typing, it is their latest text that is offered.
            if (!state.exists(id)) create(ObjectTypes.TEXT_CONFLICT, parent = kept.paragraph, id = id)
            if (state.field(id, Fields.TEXT).stringOrNull() != kept.text) setText(id, Fields.TEXT, kept.text)
            if (state.isDeleted(id)) set(id, StructuralFields.DELETED, FieldValue.Bool(false))
        }
    }
}

/** The same on every device that finds it, so that they do not each keep one of their own. */
private fun conflictId(text: OverwrittenText) =
    ObjectId("${text.paragraph.value}|${text.writer.value}".encodeUtf8().sha256().hex().take(20))

fun DocumentState.textConflicts(): List<TextConflict> = objectIds()
    .filter { typeOf(it) == ObjectTypes.TEXT_CONFLICT && !isDeleted(it) }
    .mapNotNull { id ->
        val paragraph = parentOf(id)?.takeIf { typeOf(it) == ObjectTypes.PARAGRAPH && !isDeleted(it) } ?: return@mapNotNull null
        val text = richParagraph(paragraph).text
        TextConflict(id, paragraph, text, field(id, Fields.TEXT).stringOrNull().orEmpty()).takeIf { it.otherText != text }
    }

/** Puts the other text in the paragraph. An edit like any other: undo brings the first one back. */
fun NoteDocument.useOtherText(conflict: TextConflict) = edit("Use other text") {
    writeParagraph(conflict.paragraph, RichParagraph(conflict.otherText, style = state.richParagraph(conflict.paragraph).style))
    delete(conflict.id)
}

/** Puts the other text after what is there. */
fun NoteDocument.addOtherText(conflict: TextConflict) = edit("Keep both texts") {
    val now = state.richParagraph(conflict.paragraph)
    writeParagraph(conflict.paragraph, now.copy(text = if (now.text.isBlank()) conflict.otherText else now.text.trimEnd() + " " + conflict.otherText))
    delete(conflict.id)
}

fun NoteDocument.dropOtherText(conflict: TextConflict) = edit("Discard other text") { delete(conflict.id) }
