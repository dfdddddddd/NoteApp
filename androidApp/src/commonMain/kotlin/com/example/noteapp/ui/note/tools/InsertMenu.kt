package com.example.noteapp.ui.note.tools

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.MenuHeading
import com.example.noteapp.ui.components.MenuRow
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The two kinds of thing the Insert menu offers: made here, or already somewhere else. */
enum class InsertGroup(val label: StringResource) { WRITE(Res.string.insert_write), BRING_IN(Res.string.insert_bring_in) }

/** Something the editor's Insert button can put in the note. */
enum class InsertAction(val label: StringResource, val icon: DrawableResource, val group: InsertGroup?) {
    PASTE(Res.string.insert_paste, Res.drawable.ic_content_paste, null),
    PASTE_INK(Res.string.insert_paste_ink, Res.drawable.ic_tool_lasso, null),
    TEXT_BOX(Res.string.insert_text_box, Res.drawable.ic_title, InsertGroup.WRITE),
    STICKY_NOTE(Res.string.insert_sticky_note, Res.drawable.ic_sticky_note_2, InsertGroup.WRITE),
    TABLE(Res.string.table, Res.drawable.ic_table, InsertGroup.WRITE),
    GRAPH(Res.string.graph, Res.drawable.ic_graph, InsertGroup.WRITE),
    IMAGE(Res.string.picture, Res.drawable.ic_image, InsertGroup.BRING_IN),
    PDF(Res.string.insert_pdf, Res.drawable.ic_picture_as_pdf, InsertGroup.BRING_IN),
    SHEET(Res.string.insert_sheet, Res.drawable.ic_grid_view, InsertGroup.BRING_IN),
    SLIDES(Res.string.insert_slides, Res.drawable.ic_slideshow, InsertGroup.BRING_IN),
    SCAN_CAMERA(Res.string.insert_scan_camera, Res.drawable.ic_document_scanner, InsertGroup.BRING_IN),
    SCAN_PHOTO(Res.string.insert_scan_photo, Res.drawable.ic_add_photo_alternate, InsertGroup.BRING_IN),
    PAGE_FROM_TEMPLATE(Res.string.insert_template_page, Res.drawable.ic_dashboard, InsertGroup.BRING_IN),
}

fun insertMenuTag(action: InsertAction): String = "insert-${action.name}"

/**
 * What the Insert menu offers, in order.
 *
 * Paste leads while there is a picture to paste, because it is the one entry whose presence is the
 * news. A page from a template is paged-only - an endless note or an infinite canvas has one page,
 * so "add a page" has nowhere to go.
 */
fun insertMenuEntries(canPaste: Boolean, paged: Boolean, canPasteInk: Boolean = false, hasCamera: Boolean = true): List<InsertAction> = InsertAction.entries.filter {
    when (it) {
        InsertAction.PASTE -> canPaste
        InsertAction.PASTE_INK -> canPasteInk
        InsertAction.PAGE_FROM_TEMPLATE -> paged
        InsertAction.SCAN_CAMERA -> hasCamera
        else -> true
    }
}

@Composable
fun InsertMenu(
    expanded: Boolean,
    canPaste: Boolean,
    canPasteInk: Boolean,
    paged: Boolean,
    hasCamera: Boolean = true,
    onDismiss: () -> Unit,
    onInsert: (InsertAction) -> Unit,
) {
    AppMenu(expanded, onDismiss) {
        for ((group, actions) in insertMenuEntries(canPaste, paged, canPasteInk, hasCamera).groupBy { it.group }) {
            if (group != null) MenuHeading(stringResource(group.label))
            for (action in actions) {
                MenuRow(stringResource(action.label), { onDismiss(); onInsert(action) }, Modifier.testTag(insertMenuTag(action)), icon = action.icon)
            }
        }
    }
}
