package com.example.noteapp.core.template

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.Fields
import com.example.noteapp.core.doc.NoteDocument
import com.example.noteapp.core.doc.ObjectTypes
import com.example.noteapp.core.doc.Transform
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.createParagraph
import com.example.noteapp.core.doc.defaultBackground
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.setSpec
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.RichParagraph
import com.example.noteapp.core.text.TextFrameSpec

/** Adds a template's starter boxes to [page]. Inside an edit, so it joins the caller's transaction. */
private fun NoteDocument.Editor.addStarterText(page: ObjectId, template: PageTemplate) {
    for (text in template.texts) {
        val box = create(type = ObjectTypes.TEXT_BOX, parent = page)
        setSpec(
            box,
            Fields.TRANSFORM,
            Transform(x = text.x, y = text.y, width = text.width, height = text.height),
        )
        setSpec(box, Fields.TEXT_FRAME, text.fill?.let { TextFrameSpec.sticky(it) } ?: TextFrameSpec.BOX)
        val paragraphs = text.paragraphs.ifEmpty { listOf(TemplateParagraph()) }
        for (paragraph in paragraphs) {
            createParagraph(box, RichParagraph.of(paragraph.text, paragraph.style))
        }
    }
}

/** The template's ruling, on the colour of the [paper] already there unless the template has its own. */
private fun PageTemplate.backgroundOn(paper: BackgroundSpec): BackgroundSpec =
    if (background.paperColor != ArgbColor.WHITE) {
        background
    } else {
        background.copy(paperColor = paper.paperColor, invertInDarkTheme = paper.invertInDarkTheme)
    }

/**
 * Appends a new page made from [template], as one undo step. Its size is the template's, or
 * [fallbackSize] when the template does not set one.
 */
fun NoteDocument.addPageFromTemplate(
    template: PageTemplate,
    fallbackSize: com.example.noteapp.core.doc.PageSize? = null,
): ObjectId = edit("Add page from template") {
    val page = create(type = ObjectTypes.PAGE, parent = DocumentState.ROOT)
    (template.pageSize ?: fallbackSize)?.let { setSpec(page, Fields.PAGE_SIZE, it) }
    setSpec(page, Fields.BACKGROUND, template.backgroundOn(state.defaultBackground))
    addStarterText(page, template)
    page
}

/**
 * Re-sets an existing page to [template]: its paper, its size and - added to what is already there,
 * never replacing it - the template's starter text.
 *
 * Nothing the person wrote or drew is removed. Applying a template to a page with notes on it gives
 * the notes new paper, which is the useful thing; deleting them to make room would be the one
 * surprising thing.
 */
fun NoteDocument.applyTemplate(page: ObjectId, template: PageTemplate) {
    edit("Apply template") {
        // Space made at the sides may have been written on.
        template.pageSize?.let { setSpec(page, Fields.PAGE_SIZE, if (it.hasSideSpace) it else it.withSideSpaceOf(state.pageSize(page))) }
        setSpec(page, Fields.BACKGROUND, template.backgroundOn(state.background(page)))
        addStarterText(page, template)
    }
}
