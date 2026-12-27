package com.example.noteapp.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.library.FolderEntry
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppDialog
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.note.tools.ColorPicker
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The icons and colours a folder can be given. */
object FolderLooks {
    class Look(val icon: DrawableResource, val called: StringResource)

    /** Stored by name, so the order and the drawables can change. */
    val ICONS: Map<String, Look> = linkedMapOf(
        "school" to Look(Res.drawable.ic_school, Res.string.folder_icon_school),
        "book" to Look(Res.drawable.ic_book, Res.string.folder_icon_book),
        "science" to Look(Res.drawable.ic_science, Res.string.folder_icon_science),
        "calculate" to Look(Res.drawable.ic_calculate, Res.string.folder_icon_calculate),
        "translate" to Look(Res.drawable.ic_translate, Res.string.folder_icon_translate),
        "code" to Look(Res.drawable.ic_code, Res.string.folder_icon_code),
        "draw" to Look(Res.drawable.ic_draw, Res.string.folder_icon_draw),
        "music" to Look(Res.drawable.ic_music_note, Res.string.folder_icon_music),
        "sport" to Look(Res.drawable.ic_sports_soccer, Res.string.folder_icon_sport),
        "work" to Look(Res.drawable.ic_work, Res.string.folder_icon_work),
        "money" to Look(Res.drawable.ic_payments, Res.string.folder_icon_money),
        "shopping" to Look(Res.drawable.ic_shopping_cart, Res.string.folder_icon_shopping),
        "home" to Look(Res.drawable.ic_home, Res.string.folder_icon_home),
        "food" to Look(Res.drawable.ic_restaurant, Res.string.folder_icon_food),
        "travel" to Look(Res.drawable.ic_flight, Res.string.folder_icon_travel),
        "pets" to Look(Res.drawable.ic_pets, Res.string.folder_icon_pets),
        "favourite" to Look(Res.drawable.ic_favorite, Res.string.folder_icon_favourite),
    )

    val COLORS: List<Pair<StringResource, ArgbColor>> = listOf(
        Res.string.colour_blue to 0xFF2B7BC4,
        Res.string.colour_teal to 0xFF1F8A8A,
        Res.string.colour_green to 0xFF2F855F,
        Res.string.colour_yellow to 0xFFB98500,
        Res.string.colour_orange to 0xFFB6532B,
        Res.string.colour_red to 0xFFB3363F,
        Res.string.colour_purple to 0xFF8A5AB8,
        Res.string.colour_grey to 0xFF66717A,
    ).map { (name, packed) -> name to ArgbColor(packed.toInt()) }

    fun iconOf(name: String?): DrawableResource? = ICONS[name]?.icon
}

/** A folder's colour as it is drawn: lighter in a dark theme, where the chosen one would sink. */
@Composable
fun folderTint(folder: FolderEntry?): Color {
    val chosen = folder?.color?.let { Color(it.packed) } ?: return MaterialTheme.colorScheme.onSurfaceVariant
    return if (LocalIsDarkTheme.current) lerp(chosen, Color.White, 0.35f) else chosen
}

@Composable
fun FolderIcon(folder: FolderEntry, iconName: String?, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val tint = folderTint(folder)
    val chosen = FolderLooks.iconOf(iconName)
    val own = ownFolderIcon(iconName)
    Box(modifier.size(size), Alignment.Center) {
        if (own != null) {
            // In its own colours: a picture, not a shape to be filled in.
            Image(own, null, Modifier.size(size).clip(RoundedCornerShape(size / 6)))
        } else if (chosen != null) {
            Icon(painterResource(chosen), null, Modifier.size(size), tint)
        } else {
            Icon(painterResource(Res.drawable.ic_folder_fill), null, Modifier.size(size), tint.copy(alpha = 0.25f))
            Icon(painterResource(Res.drawable.ic_folder), null, Modifier.size(size), tint)
        }
    }
}

const val OWN_FOLDER_COLOUR_TAG: String = "folder-colour-own"
const val ADD_FOLDER_ICON_TAG: String = "folder-icon-add"
fun folderIconTag(name: String): String = "folder-icon-$name"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderLookDialog(
    folder: FolderEntry,
    iconName: String?,
    /** The person's own icons, which any folder can have. */
    ownIcons: List<String>,
    /** Asks for a picture, and hands back the name of the icon made of it. */
    onAddIcon: ((String) -> Unit) -> Unit,
    onRemoveIcon: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (ArgbColor?, String?) -> Unit,
) {
    var color by remember { mutableStateOf(folder.color) }
    var icon by remember { mutableStateOf(iconName) }
    val named = color == null || FolderLooks.COLORS.any { it.second == color }
    var picking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    AppDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.card,
        title = { Text(folder.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.colour), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((name, option) in listOf<Pair<StringResource, ArgbColor?>>(Res.string.colour_none to null) + FolderLooks.COLORS) {
                        Choice(stringResource(name), chosen = color == option, onClick = { color = option; picking = false }) {
                            Box(Modifier.size(24.dp).clip(CircleShape).background(folderTint(folder.copy(color = option))))
                        }
                    }
                    ColourSwatch(
                        stringResource(Res.string.paper_own_colour), color.takeIf { !named }, chosen = !named,
                        Modifier.testTag(OWN_FOLDER_COLOUR_TAG),
                    ) { picking = !picking }
                }
                if (picking) {
                    ColorPicker(
                        color = color ?: FolderLooks.COLORS.first().second, recentColors = emptyList(),
                        onColorChange = { color = it.withAlpha(0xFF) }, opaque = true,
                    )
                }
                Text(stringResource(Res.string.icon), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val plain = listOf<Pair<StringResource, String?>>(Res.string.folder_icon_plain to null)
                    for ((name, option) in plain + FolderLooks.ICONS.map { (key, look) -> look.called to key }) {
                        Choice(stringResource(Res.string.folder_icon_named, stringResource(name)), chosen = icon == option, onClick = { icon = option }) {
                            FolderIcon(folder.copy(color = color), option, size = 24.dp)
                        }
                    }
                    ownIcons.forEachIndexed { index, own ->
                        Choice(stringResource(Res.string.folder_icon_own, index + 1), chosen = icon == own, Modifier.testTag(folderIconTag(own)), onClick = { icon = own }) {
                            FolderIcon(folder, own, size = 28.dp)
                        }
                    }
                    Choice(stringResource(Res.string.folder_icon_add), chosen = false, Modifier.testTag(ADD_FOLDER_ICON_TAG), onClick = { onAddIcon { icon = it } }) {
                        Icon(painterResource(Res.drawable.ic_add), null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
                    }
                }
                val mine = icon?.takeIf { it in ownIcons }
                if (mine != null) {
                    TextButton(onClick = { deleting = mine }) {
                        Text(stringResource(Res.string.folder_icon_delete), color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    Text(stringResource(Res.string.folder_icon_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(color, icon) }) { Text(stringResource(Res.string.action_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_cancel)) } },
    )
    deleting?.let { name ->
        ConfirmDialog(
            title = stringResource(Res.string.folder_icon_delete_title),
            body = stringResource(Res.string.folder_icon_delete_body),
            confirmLabel = stringResource(Res.string.action_delete),
            onDismiss = { deleting = null },
            onConfirm = { onRemoveIcon(name); icon = null; deleting = null },
        )
    }
}

@Composable
private fun Choice(name: String, chosen: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .border(2.dp, if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name; selected = chosen },
        Alignment.Center,
    ) { content() }
}
