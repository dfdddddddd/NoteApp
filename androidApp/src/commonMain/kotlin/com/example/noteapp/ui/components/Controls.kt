package com.example.noteapp.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.system.KeepFullscreen
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * The app's controls: every menu, choice, setting and card on every screen is one of these.
 *
 * They exist so that a look is decided once. Before them each screen spaced and coloured its own,
 * and no two menus in the app quite matched.
 */

val CardShape = RoundedCornerShape(22.dp)
private val MenuShape = RoundedCornerShape(18.dp)

/** An icon from the app's one icon family. */
@Composable
fun AppIcon(
    icon: DrawableResource,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) = Icon(painterResource(icon), contentDescription, modifier.size(22.dp), tint)

/** A button that is only an icon. [active] lights it, for a tool or a mode that is on. */
@Composable
fun IconAction(
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        // Lit is a colour, which TalkBack does not see.
        modifier = modifier.semantics { if (active) selected = true },
        shape = RoundedCornerShape(14.dp),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (active) appColors.selected else Color.Transparent,
            contentColor = tint ?: if (active) appColors.onSelected else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Icon(painterResource(icon), label, Modifier.size(22.dp)) }
}

// ---------------------------------------------------------------------------- menus

/** A menu. Fill it with [MenuHeading], [MenuRow] and [MenuDivider]; what deletes goes last. */
@Composable
fun AppMenu(expanded: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = modifier.widthIn(min = 232.dp).padding(horizontal = 6.dp),
        shape = MenuShape,
        containerColor = appColors.card,
    ) {
        KeepFullscreen()
        content()
    }
}

@Composable
fun MenuHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp).semantics { heading() },
    )
}

@Composable
fun MenuRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    /** For what cannot simply be done again: clearing, deleting. */
    danger: Boolean = false,
    /** Drawn at the end: a tick on the chosen one, an arrow on one that opens another menu. */
    trailing: DrawableResource? = null,
) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (trailing == Res.drawable.ic_check) selected = true }
            .heightIn(min = 44.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) AppIcon(icon, null, tint = if (danger) color else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, color = color, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (trailing != null) AppIcon(trailing, null, Modifier.size(18.dp))
    }
}

@Composable
fun MenuDivider() = HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = appColors.line)

// ---------------------------------------------------------------------------- choices

/** One of several, all in sight. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoicePills(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    tagOf: (T) -> String? = { null },
) {
    FlowRow(modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((value, label) in options) {
            Pill(
                label = label,
                active = value == selected,
                modifier = Modifier
                    .clip(CircleShape)
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .then(tagOf(value)?.let { Modifier.testTag(it) } ?: Modifier),
            )
        }
    }
}

/** A pill that does something when tapped: opens a menu, goes to a folder. */
@Composable
fun PillButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
    active: Boolean = false,
    iconTint: Color? = null,
    onCard: Boolean = false,
    /** Drawn in place of [icon], when it is not one of the app's own. */
    picture: (@Composable () -> Unit)? = null,
) = Pill(
    label, active,
    modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
    icon, iconTint, if (onCard) null else appColors.card, picture,
)

@Composable
private fun Pill(
    label: String,
    active: Boolean,
    modifier: Modifier,
    icon: DrawableResource? = null,
    iconTint: Color? = null,
    rest: Color? = null,
    picture: (@Composable () -> Unit)? = null,
) {
    val content = if (active) appColors.onSelected else MaterialTheme.colorScheme.onSurface
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (active) appColors.selected else rest ?: appColors.field,
        contentColor = content,
    ) {
        Row(
            Modifier.heightIn(min = 38.dp).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (picture != null) picture() else if (icon != null) Icon(painterResource(icon), null, Modifier.size(18.dp), tint = iconTint ?: content)
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------------------------------------------------------------------- cards and rows

/** A group of rows that belong together. */
@Composable
fun CardGroup(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = CardShape, color = appColors.card) {
        Column(Modifier.padding(padding), content = content)
    }
}

/** The small heading above a [CardGroup]. */
@Composable
fun GroupHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
    )
}

/** What a setting is, and the control for it: beside it, or below when it needs the width. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    below: (@Composable () -> Unit)? = null,
    control: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (detail != null) {
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (control != null) {
                Spacer(Modifier.width(16.dp))
                control()
            }
        }
        if (below != null) Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) { below() }
    }
}

/** A setting that is on or off. The whole row is the switch. */
@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null, enabled: Boolean = true) {
    SettingRow(
        title = title,
        detail = detail,
        modifier = modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) { Switch(checked = checked, onCheckedChange = null, enabled = enabled) }
}

@Composable
fun RowLine() = HorizontalDivider(color = appColors.line)

/** A slider with its name before it and its value after it. */
@Composable
fun LabelledSlider(
    label: String,
    valueText: String,
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    sliderModifier: Modifier = Modifier,
    onFinished: (() -> Unit)? = null,
) {
    val name = @Composable { modifier: Modifier -> Text(label, style = MaterialTheme.typography.bodyMedium, modifier = modifier) }
    val shown = @Composable { modifier: Modifier ->
        Text(
            valueText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = modifier,
        )
    }
    val slider = @Composable { modifier: Modifier ->
        Slider(
            value = value, onValueChange = onChange, valueRange = range, steps = steps, enabled = enabled, onValueChangeFinished = onFinished,
            // Said as it is shown, not as how far along the slider is.
            modifier = sliderModifier.then(modifier).semantics { contentDescription = label; stateDescription = valueText },
        )
    }
    if (LocalDensity.current.fontScale > LARGE_TEXT) {
        // The name and the value need the width the slider would have.
        Column(modifier.fillMaxWidth()) {
            Row { name(Modifier.weight(1f)); shown(Modifier) }
            slider(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            name(Modifier.width(104.dp)); slider(Modifier.weight(1f)); shown(Modifier.width(72.dp))
        }
    }
}

/** From here on what is laid out side by side in measured widths goes one below the other. */
const val LARGE_TEXT: Float = 1.3f

/** A bottom sheet, on the same card as everything else. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = appColors.card,
    contentColor = MaterialTheme.colorScheme.onSurface,
) {
    KeepFullscreen()
    content()
}

/** A question or a small form in the middle of the screen. */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = AlertDialogDefaults.containerColor,
) = AlertDialog(
    onDismissRequest = onDismissRequest,
    confirmButton = {
        KeepFullscreen()
        confirmButton()
    },
    dismissButton = dismissButton,
    title = title,
    text = text,
    containerColor = containerColor,
)

/** The small heading of one part of a sheet. */
@Composable
fun SheetHeading(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.labelLarge,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier.padding(top = 12.dp, bottom = 6.dp).semantics { heading() },
)

/** The top of a bottom sheet: what it is for, and anything that shows the result. */
@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        trailing?.invoke()
    }
}

/** Where something is looked for by name. [label] is in it while it is empty. */
@Composable
fun SearchField(query: String, onQuery: (String) -> Unit, label: String, clearLabel: String, tag: String, modifier: Modifier = Modifier) = androidx.compose.foundation.text.BasicTextField(
    value = query,
    onValueChange = onQuery,
    singleLine = true,
    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
    modifier = modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label },
    decorationBox = { field ->
        Row(
            Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(appColors.card).heightIn(min = 44.dp).padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppIcon(Res.drawable.ic_search, null)
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
                field()
            }
            if (query.isNotEmpty()) IconAction(Res.drawable.ic_close, clearLabel, { onQuery("") }, Modifier.size(40.dp))
        }
    },
)
