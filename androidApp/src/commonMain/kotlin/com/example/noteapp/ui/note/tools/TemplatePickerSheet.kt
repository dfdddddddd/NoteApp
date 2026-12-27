package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.template.PageTemplate
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.SheetHeading
import com.example.noteapp.ui.components.SheetTitle
import com.example.noteapp.ui.note.PageSurface
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

const val TEMPLATE_LIST_TAG: String = "template-list"
const val TEMPLATE_SAVE_TAG: String = "template-save"
const val TEMPLATE_NAME_FIELD_TAG: String = "template-name"
const val TEMPLATE_CONFIRM_SAVE_TAG: String = "template-confirm-save"
fun templateRowTag(id: String): String = "template-row-$id"
const val TEMPLATE_HERE_TAG: String = "template-here"
const val TEMPLATE_NEW_PAGE_TAG: String = "template-new-page"
fun templateDeleteTag(id: String): String = "template-delete-$id"

/** Page templates as small pages: tap one to add a page made from it, or to put it on this page. */
@Composable
fun TemplatePickerSheet(
    templates: List<PageTemplate>,
    onAddPage: (PageTemplate) -> Unit,
    onApplyHere: (PageTemplate) -> Unit,
    onSaveCurrent: (name: String) -> Unit,
    onDelete: (PageTemplate) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismiss) {
        TemplatePickerContent(templates, onAddPage, onApplyHere, onSaveCurrent, onDelete)
    }
}

/**
 * The sheet's contents, apart from the sheet: a modal bottom sheet is composed in a window that
 * Robolectric does not put up, so a test can only reach it through this.
 */
@Composable
fun TemplatePickerContent(
    templates: List<PageTemplate>,
    onAddPage: (PageTemplate) -> Unit,
    onApplyHere: (PageTemplate) -> Unit,
    onSaveCurrent: (name: String) -> Unit,
    onDelete: (PageTemplate) -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    var here by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)) {
        SheetTitle(stringResource(Res.string.templates))
        ChoicePills(
            listOf(false to stringResource(Res.string.template_add_page), true to stringResource(Res.string.template_this_page)), here, { here = it },
            tagOf = { if (it) TEMPLATE_HERE_TAG else TEMPLATE_NEW_PAGE_TAG },
        )
        if (here) {
            Text(
                stringResource(Res.string.template_this_page_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(88.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.heightIn(max = 460.dp).testTag(TEMPLATE_LIST_TAG),
        ) {
            for ((group, members) in templateGroups(templates)) {
                item(key = group, span = { GridItemSpan(maxLineSpan) }) { SheetHeading(group) }
                items(members, key = { it.id }) { template ->
                    TemplateCard(
                        template = template,
                        onClick = { if (here) onApplyHere(template) else onAddPage(template) },
                        onDelete = if (template.isBuiltIn) null else ({ onDelete(template) }),
                    )
                }
            }
        }

        if (naming) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(PageTemplate.MAX_NAME_LENGTH) },
                label = { Text(stringResource(Res.string.template_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag(TEMPLATE_NAME_FIELD_TAG),
            )
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { naming = false; name = "" }) { Text(stringResource(Res.string.action_cancel)) }
                TextButton(
                    onClick = { onSaveCurrent(name); naming = false; name = "" },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.testTag(TEMPLATE_CONFIRM_SAVE_TAG),
                ) { Text(stringResource(Res.string.action_save)) }
            }
        } else {
            OutlinedButton(
                onClick = { naming = true },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp).testTag(TEMPLATE_SAVE_TAG),
            ) { Text(stringResource(Res.string.template_save_page)) }
        }
    }
}

/** Plain papers, the ones with something written on them already, and the person's own. */
internal fun templateGroups(templates: List<PageTemplate>): List<Pair<String, List<PageTemplate>>> = listOf(
    appText(Res.string.new_note_paper) to templates.filter { it.isBuiltIn && it.texts.isEmpty() },
    appText(Res.string.template_plans) to templates.filter { it.isBuiltIn && it.texts.isNotEmpty() },
    appText(Res.string.template_mine) to templates.filter { !it.isBuiltIn },
).filter { it.second.isNotEmpty() }

@Composable
private fun TemplateCard(template: PageTemplate, onClick: () -> Unit, onDelete: (() -> Unit)?) {
    val size = template.pageSize ?: PageSize.DEFAULT
    val ink = MaterialTheme.colorScheme.onSurfaceVariant
    Box {
        Column(
            Modifier
                .testTag(templateRowTag(template.id))
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClick = onClick, onClickLabel = template.description.ifBlank { null })
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).border(1.dp, appColors.line, RoundedCornerShape(6.dp))) {
                PageSurface(size, template.background, Modifier.fillMaxWidth())
                // Where the template writes something, as lines: at this size words are not read.
                Canvas(Modifier.matchParentSize()) {
                    val scale = this.size.width / size.paper.width
                    for (text in template.texts) {
                        val gap = (text.height / text.paragraphs.size.coerceAtLeast(1)).coerceIn(18f, 40f)
                        text.paragraphs.forEachIndexed { line, paragraph ->
                            if (paragraph.text.isBlank()) return@forEachIndexed
                            val y = (text.y + gap * (line + 0.6f)) * scale
                            val width = (paragraph.text.length * 11f).coerceIn(24f, text.width) * scale
                            val x = (text.x + size.spaceLeftPoints) * scale
                            drawLine(ink, Offset(x, y), Offset(x + width, y), 1.dp.toPx())
                        }
                    }
                }
            }
            Text(
                template.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (onDelete != null) {
            IconAction(
                Res.drawable.ic_delete, stringResource(Res.string.template_delete, template.name), onDelete,
                Modifier.align(Alignment.TopEnd).size(44.dp).testTag(templateDeleteTag(template.id)), tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}
