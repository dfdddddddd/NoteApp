package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What you can do with a selection, shown only while there is one.
 *
 * A floating bar rather than entries in the main toolbar, for the reason selections exist at all:
 * these actions are meaningless the rest of the time, and a toolbar whose buttons are usually
 * greyed out teaches people to ignore it. It appears beside what is selected and goes away with it:
 * see [SelectionMenuHost].
 */
@Composable
fun SelectionBar(
    count: Int,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    /** Null while nothing has been copied. */
    onPaste: (() -> Unit)?,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onStraighten: () -> Unit,
    onRecolour: () -> Unit,
    /** Null where nothing can read maths. */
    onReadMaths: (() -> Unit)?,
    /** Null while no language model has been set up. */
    onAssistant: (() -> Unit)?,
    onBringToFront: () -> Unit,
    onSendToBack: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** Pictures, boxes and the like among what is selected. Alone they have no colour and are not copied. */
    objects: Int = 0,
    /** Null where there is nothing to group, or no group. */
    onGroup: (() -> Unit)? = null,
    onUngroup: (() -> Unit)? = null,
    /** Null where handwriting is not read: anywhere but on Android. */
    onType: (() -> Unit)? = null,
) {
    var more by remember { mutableStateOf(false) }
    // An outline, as it is mostly over the paper now and is as white as that.
    Surface(modifier = modifier, shape = RoundedCornerShape(20.dp), color = appColors.card, shadowElevation = 6.dp, border = BorderStroke(1.dp, appColors.line)) {
        // Scrolls where a phone, or large text, leaves too little room for all of it.
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = listOfNotNull(
                    pluralStringResource(Res.plurals.note_stroke_count, count, count).takeIf { count > 0 || objects == 0 },
                    pluralStringResource(Res.plurals.selection_objects, objects, objects).takeIf { objects > 0 },
                ).joinToString(" + "),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, end = 4.dp),
            )
            val size = Modifier.size(44.dp)
            // A palette, not a pencil: this recolours what is selected, and a pencil is what the
            // user reaches for to draw.
            // In the bar and not under More: with pictures it is what the loop was drawn for.
            if (onGroup != null) IconAction(Res.drawable.ic_ad_group, stringResource(Res.string.selection_group), onGroup, size.testTag(GROUP_TAG))
            if (onUngroup != null) IconAction(Res.drawable.ic_ad_group_off, stringResource(Res.string.selection_ungroup), onUngroup, size.testTag(UNGROUP_TAG))
            if (count > 0) IconAction(Res.drawable.ic_action_palette, stringResource(Res.string.selection_recolour), onRecolour, size)
            if (count > 0) IconAction(Res.drawable.ic_content_copy, stringResource(Res.string.selection_copy), onCopy, size)
            if (count > 0) IconAction(Res.drawable.ic_content_cut, stringResource(Res.string.selection_cut), onCut, size)
            if (onPaste != null) IconAction(Res.drawable.ic_content_paste, stringResource(Res.string.selection_paste), onPaste, size.testTag(PASTE_INK_TAG))
            IconAction(Res.drawable.ic_delete, stringResource(Res.string.selection_delete), onDelete, size, tint = MaterialTheme.colorScheme.error)
            if (count > 0 || objects > 0) Box {
                IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.selection_more), { more = true }, size)
                AppMenu(more, { more = false }) {
                    fun act(action: () -> Unit): () -> Unit = { more = false; action() }
                    if (count > 0 && onType != null) MenuRow(stringResource(Res.string.typing_menu), act(onType), Modifier.testTag(TYPE_WRITING_TAG), icon = Res.drawable.ic_match_case)
                    if (count > 0 && onReadMaths != null) MenuRow(stringResource(Res.string.maths_read), act(onReadMaths), Modifier.testTag(READ_MATHS_TAG), icon = Res.drawable.ic_calculate)
                    if (count > 0 && onAssistant != null) MenuRow(stringResource(Res.string.assistant_menu), act(onAssistant), Modifier.testTag(ASK_ASSISTANT_TAG), icon = Res.drawable.ic_auto_awesome)
                    if (count > 0) MenuRow(stringResource(Res.string.selection_duplicate), act(onDuplicate), icon = Res.drawable.ic_library_add)
                    if (count > 0) MenuRow(stringResource(Res.string.selection_straighten), act(onStraighten), icon = Res.drawable.ic_horizontal_rule)
                    MenuRow(stringResource(Res.string.selection_to_front), act(onBringToFront), icon = Res.drawable.ic_flip_to_front)
                    MenuRow(stringResource(Res.string.selection_to_back), act(onSendToBack), icon = Res.drawable.ic_flip_to_back)
                }
            }
            IconAction(Res.drawable.ic_close, stringResource(Res.string.selection_clear), onDismiss, size)
        }
    }
}

const val SELECTION_MENU_TAG = "selection-menu"
const val TYPE_WRITING_TAG = "type-writing"
const val GROUP_TAG = "group"
const val UNGROUP_TAG = "ungroup"
const val PASTE_INK_TAG = "paste-ink"
const val READ_MATHS_TAG = "read-maths"
const val ASK_ASSISTANT_TAG = "ask-assistant"

/** Where the selection's bar would be, while the lasso is in hand and what it copied can be pasted. */
@Composable
fun PasteInkButton(count: Int, onPaste: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(20.dp), color = appColors.card, shadowElevation = 6.dp) {
        TextButton(onPaste, Modifier.testTag(PASTE_INK_TAG)) {
            AppIcon(Res.drawable.ic_content_paste, null)
            Text(pluralStringResource(Res.plurals.paste_strokes, count, count), Modifier.padding(start = 8.dp), maxLines = 1)
        }
    }
}
