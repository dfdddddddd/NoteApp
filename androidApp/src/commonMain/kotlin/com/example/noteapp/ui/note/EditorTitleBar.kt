package com.example.noteapp.ui.note

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

const val PAGES_BUTTON_TAG: String = "editor-pages"

/**
 * The bar above a note: its pages, its name, and its two menus.
 *
 * On a window with tabs above it there is no back arrow, because the library is the first tab. A
 * phone has no tabs, so there it is back, the name over the page, the open notes and undo - and a
 * tap on the name shows the pages, which have no room to be open all the time.
 */
@Composable
fun EditorTitleBar(
    title: String,
    where: String,
    /** Whether the row of pages is showing, or null when the note has no pages to list. */
    pagesShown: Boolean?,
    onTogglePages: () -> Unit,
    onBack: () -> Unit,
    canUndo: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
    /** The open-notes button. Where there is one there are no tabs, and this is a phone. */
    openNotes: (@Composable () -> Unit)? = null,
    menus: @Composable RowScope.() -> Unit,
) {
    val name = title.ifBlank { stringResource(Res.string.untitled_note) }
    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface, modifier = modifier) {
        Row(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .fillMaxWidth()
                .heightIn(min = if (openNotes == null) 52.dp else 56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (openNotes == null) {
                if (pagesShown != null) {
                    IconAction(
                        Res.drawable.ic_side_navigation, if (pagesShown) stringResource(Res.string.pages_hide) else stringResource(Res.string.pages_show), onTogglePages,
                        Modifier.testTag(PAGES_BUTTON_TAG), active = pagesShown,
                    )
                }
                Row(
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Title(name, Modifier.weight(1f, fill = false))
                    Where(where)
                }
            } else {
                IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .then(
                            if (pagesShown == null) Modifier
                            else Modifier.testTag(PAGES_BUTTON_TAG)
                                .clickable(role = Role.Button, onClickLabel = if (pagesShown) stringResource(Res.string.pages_hide) else stringResource(Res.string.pages_show), onClick = onTogglePages),
                        )
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    Title(name)
                    Where(where)
                }
                openNotes()
                IconAction(Res.drawable.ic_action_undo, stringResource(Res.string.action_undo), onUndo, enabled = canUndo)
            }
            menus()
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier,
    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
    maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Where(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
)
