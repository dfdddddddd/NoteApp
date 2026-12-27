package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ListMarkerStyle
import com.example.noteapp.core.text.ListMarkers
import com.example.noteapp.core.text.StyleRole
import com.example.noteapp.core.text.TextAlign
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.note.NoteEditorViewModel
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The bar shown while text has the caret.
 *
 * Replaces the drawing toolbar rather than sitting beside it. Two toolbars at once would take a
 * third of a phone's screen, and the two sets of controls are mutually exclusive anyway: while the
 * caret is in a paragraph there is no pen to choose.
 *
 * Everything on it is reachable from the keyboard as well ([com.example.noteapp.core.tools.KeyBindings]);
 * this is the touch half of the same commands, which is why nothing here has its own logic.
 */
@Composable
fun TextFormatBar(
    state: NoteEditorViewModel.UiState,
    viewModel: NoteEditorViewModel,
    modifier: Modifier = Modifier,
) {
    val format = state.textFormat
    var styleMenuOpen by remember { mutableStateOf(false) }
    var tableMenuOpen by remember { mutableStateOf(false) }
    var markerMenuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = appColors.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                )
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    Box {
                        FormatButton(
                            glyph = format.role.shortLabel(),
                            label = stringResource(Res.string.text_style),
                            active = format.role?.isHeading == true,
                            onClick = { styleMenuOpen = true },
                        )
                        AppMenu(styleMenuOpen, { styleMenuOpen = false }) {
                            for (role in StyleRole.entries) {
                                MenuRow(
                                    role.label(), { viewModel.setTextRole(role); styleMenuOpen = false },
                                    trailing = if (format.role == role) Res.drawable.ic_check else null,
                                )
                            }
                        }
                    }
                }

                // Letterforms rather than icons, which is what a word processor uses for these
                // three and what makes them legible without a legend. It also keeps the app off
                // the extended Material icon set, which is a megabyte of vectors for nine
                // buttons.
                item {
                    FormatButton(
                        glyph = "B",
                        label = stringResource(Res.string.text_bold),
                        active = format.bold,
                        bold = true,
                        onClick = viewModel::toggleTextBold,
                    )
                }
                item {
                    FormatButton(
                        glyph = "I",
                        label = stringResource(Res.string.text_italic),
                        active = format.italic,
                        italic = true,
                        onClick = viewModel::toggleTextItalic,
                    )
                }
                item {
                    FormatButton(
                        glyph = "U",
                        label = stringResource(Res.string.text_underline),
                        active = format.underline,
                        decoration = TextDecoration.Underline,
                        onClick = viewModel::toggleTextUnderline,
                    )
                }
                item {
                    FormatButton(
                        glyph = "S",
                        label = stringResource(Res.string.text_strikethrough),
                        active = format.strikethrough,
                        decoration = TextDecoration.LineThrough,
                        onClick = viewModel::toggleTextStrikethrough,
                    )
                }

                item {
                    AlignButton(
                        align = TextAlign.START,
                        label = stringResource(Res.string.text_align_left),
                        active = format.align == TextAlign.START,
                        onClick = { viewModel.setTextAlignment(TextAlign.START) },
                    )
                }
                item {
                    AlignButton(
                        align = TextAlign.CENTER,
                        label = stringResource(Res.string.text_align_centre),
                        active = format.align == TextAlign.CENTER,
                        onClick = { viewModel.setTextAlignment(TextAlign.CENTER) },
                    )
                }
                item {
                    AlignButton(
                        align = TextAlign.END,
                        label = stringResource(Res.string.text_align_right),
                        active = format.align == TextAlign.END,
                        onClick = { viewModel.setTextAlignment(TextAlign.END) },
                    )
                }
                item {
                    AlignButton(
                        align = TextAlign.JUSTIFY,
                        label = stringResource(Res.string.text_justify),
                        active = format.align == TextAlign.JUSTIFY,
                        onClick = { viewModel.setTextAlignment(TextAlign.JUSTIFY) },
                    )
                }

                item {
                    FormatButton(
                        painter = painterResource(Res.drawable.ic_list_bulleted),
                        label = stringResource(Res.string.text_bullets),
                        active = format.listKind == ListKind.BULLET,
                        onClick = { viewModel.toggleTextList(ListKind.BULLET) },
                    )
                }
                item {
                    FormatButton(
                        painter = painterResource(Res.drawable.ic_list_numbered),
                        label = stringResource(Res.string.text_numbers),
                        active = format.listKind == ListKind.NUMBERED,
                        onClick = { viewModel.toggleTextList(ListKind.NUMBERED) },
                    )
                }
                item {
                    FormatButton(
                        painter = painterResource(Res.drawable.ic_list_checklist),
                        label = stringResource(Res.string.text_checklist),
                        active = format.listKind == ListKind.CHECKBOX,
                        onClick = { viewModel.toggleTextList(ListKind.CHECKBOX) },
                    )
                }

                // The marker gallery, shown only while the caret is in a list that has markers to
                // choose. A button of its own rather than a long press on the list buttons, for
                // two reasons: tapping those has to keep turning the list *off*, which is what a
                // toggle is for, and a hidden gesture is no way to find a feature. Its face is the
                // marker currently in force, so the bar says what the list looks like without
                // anyone having to open anything.
                val markerChoices = ListMarkers.choicesFor(format.listKind ?: ListKind.NONE)
                if (markerChoices.isNotEmpty()) {
                    item {
                        val kind = format.listKind ?: ListKind.NONE
                        Box {
                            FormatButton(
                                glyph = ListMarkers.sample(
                                    kind,
                                    format.listMarker ?: ListMarkerStyle.AUTO,
                                ),
                                label = stringResource(Res.string.text_list_markers),
                                active = markerMenuOpen,
                                onClick = { markerMenuOpen = true },
                            )
                            AppMenu(markerMenuOpen, { markerMenuOpen = false }) {
                                for (style in markerChoices) {
                                    MenuRow(
                                        ListMarkers.sample(kind, style) + "   " + style.label(),
                                        { viewModel.setTextListMarker(style); markerMenuOpen = false },
                                        trailing = if (format.listMarker == style) Res.drawable.ic_check else null,
                                    )
                                }
                            }
                        }
                    }
                }

                if (format.inTable) {
                    item {
                        Box {
                            FormatButton(
                                glyph = "\u229E",
                                label = stringResource(Res.string.table),
                                active = false,
                                onClick = { tableMenuOpen = true },
                            )
                            AppMenu(tableMenuOpen, { tableMenuOpen = false }) {
                                MenuRow(stringResource(Res.string.table_row_below), { viewModel.insertTableRowBelowCaret(); tableMenuOpen = false })
                                MenuRow(stringResource(Res.string.table_column_after), { viewModel.insertTableColumnAfterCaret(); tableMenuOpen = false })
                                MenuRow(stringResource(Res.string.table_delete_row), { viewModel.deleteTableRowAtCaret(); tableMenuOpen = false }, danger = true)
                                MenuRow(stringResource(Res.string.table_delete_column), { viewModel.deleteTableColumnAtCaret(); tableMenuOpen = false }, danger = true)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.width(4.dp))

            // The colour of the text, using the same picker the pen uses.
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(state.activeBrush.color.packed))
                    .semantics { contentDescription = appText(Res.string.text_colour) },
            )

            IconButton(
                onClick = viewModel::exitText,
                modifier = Modifier.semantics { contentDescription = appText(Res.string.text_done) },
            ) {
                AppIcon(Res.drawable.ic_close, null)
            }
        }
    }
}

@Composable
private fun FormatButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    glyph: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    painter: androidx.compose.ui.graphics.painter.Painter? = null,
    bold: Boolean = false,
    italic: Boolean = false,
    decoration: TextDecoration? = null,
) {
    val tint = if (active) {
        appColors.onSelected
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = label; if (active) selected = true },
        shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (active) appColors.selected else Color.Transparent),
    ) {
        if (painter != null) {
            Icon(painter = painter, contentDescription = null, tint = tint)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint)
        } else {
            Text(
                text = glyph.orEmpty(),
                color = tint,
                style = MaterialTheme.typography.titleMedium.copy(
                    // The letter is the picture of the button: it does not grow out of it.
                    fontSize = with(LocalDensity.current) { minOf(MaterialTheme.typography.titleMedium.fontSize.toPx(), 20.dp.toPx()).toSp() },
                    lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified,
                    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
                    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = decoration,
                ),
            )
        }
    }
}

/**
 * An alignment button, drawn as three lines arranged the way the text would be.
 *
 * Drawn rather than lettered because there is no letterform for "centred", and drawn rather than
 * imported because four shapes of three rectangles is cheaper than the icon set they come in.
 */
@Composable
private fun AlignButton(
    align: TextAlign,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) {
        appColors.onSelected
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = label; if (active) selected = true },
        shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = if (active) appColors.selected else Color.Transparent),
    ) {
        Canvas(Modifier.size(18.dp)) {
            val lineHeight = size.height / 7f
            val gap = lineHeight * 2f
            // The middle line is short, so the arrangement reads as ragged on one side.
            val widths = listOf(1f, 0.65f, 1f, 0.65f)
            for ((index, fraction) in widths.withIndex()) {
                val width = size.width * fraction
                val left = when (align) {
                    TextAlign.START, TextAlign.JUSTIFY -> 0f
                    TextAlign.CENTER -> (size.width - width) / 2f
                    TextAlign.END -> size.width - width
                }
                val lineWidth = if (align == TextAlign.JUSTIFY) size.width else width
                val lineLeft = if (align == TextAlign.JUSTIFY) 0f else left
                drawRect(
                    color = tint,
                    topLeft = androidx.compose.ui.geometry.Offset(lineLeft, index * gap),
                    size = androidx.compose.ui.geometry.Size(lineWidth, lineHeight),
                )
            }
        }
    }
}

/** Human-readable style names, shared by the bar and any menu that lists them. */
fun StyleRole.label(): String = when (this) {
    StyleRole.BODY -> appText(Res.string.style_body)
    StyleRole.TITLE -> appText(Res.string.style_title)
    StyleRole.HEADING_1 -> appText(Res.string.style_heading_1)
    StyleRole.HEADING_2 -> appText(Res.string.style_heading_2)
    StyleRole.HEADING_3 -> appText(Res.string.style_heading_3)
    StyleRole.QUOTE -> appText(Res.string.style_quote)
    StyleRole.CODE -> appText(Res.string.style_code)
    StyleRole.CAPTION -> appText(Res.string.style_caption)
}

/** A two-character label for the style button, so the bar says what the paragraph is. */
fun StyleRole?.shortLabel(): String = when (this) {
    null -> "\u2014"
    StyleRole.BODY -> "Aa"
    StyleRole.TITLE -> "T"
    StyleRole.HEADING_1 -> "H1"
    StyleRole.HEADING_2 -> "H2"
    StyleRole.HEADING_3 -> "H3"
    StyleRole.QUOTE -> "\u201C"
    StyleRole.CODE -> "{}"
    StyleRole.CAPTION -> "aa"
}

/**
 * What each marker style is called in the menu.
 *
 * Named as well as shown: "a." tells you what it looks like, not what it is, and someone after
 * roman numerals is looking for the words.
 */
private fun ListMarkerStyle.label(): String = when (this) {
    ListMarkerStyle.AUTO -> appText(Res.string.marker_auto)
    ListMarkerStyle.DISC -> appText(Res.string.marker_disc)
    ListMarkerStyle.CIRCLE -> appText(Res.string.marker_circle)
    ListMarkerStyle.SQUARE -> appText(Res.string.square)
    ListMarkerStyle.DASH -> appText(Res.string.marker_dash)
    ListMarkerStyle.DECIMAL -> appText(Res.string.marker_numbers)
    ListMarkerStyle.LOWER_ALPHA -> appText(Res.string.marker_letters)
    ListMarkerStyle.UPPER_ALPHA -> appText(Res.string.marker_capitals)
    ListMarkerStyle.LOWER_ROMAN -> appText(Res.string.marker_roman)
    ListMarkerStyle.UPPER_ROMAN -> appText(Res.string.marker_roman_capitals)
    ListMarkerStyle.CIRCLED_DECIMAL -> appText(Res.string.marker_circled)
}
