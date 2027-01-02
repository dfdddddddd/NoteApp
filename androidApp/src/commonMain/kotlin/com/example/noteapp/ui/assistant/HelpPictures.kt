package com.example.noteapp.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The pictures of the help. They are drawn from the app's own parts instead of being photographs of other people's
 * programs: they follow light and dark, stay sharp, and show only what matters. What those programs write on their own buttons is
 * not translated, so that it is found there.
 *
 * @property says the picture in words, for whoever does not see it.
 */
enum class HelpPicture(val says: StringResource) {
    WAY(Res.string.help_see_way),
    TRAY(Res.string.help_see_tray),
    DEVICES(Res.string.help_see_devices),
    ADDRESS(Res.string.help_see_address),
    PULL(Res.string.help_see_pull),
    VARIABLE(Res.string.help_see_variable),
    BROWSER(Res.string.help_see_browser),
    SEARCH(Res.string.help_see_search),
    SERVER(Res.string.help_see_server),
    SERVE(Res.string.help_see_serve),
    NOTEAPP(Res.string.help_see_noteapp),
}

private val Screen = RoundedCornerShape(12.dp)
internal val Part = RoundedCornerShape(8.dp)
internal val Good = Color(0xFF2E9E5B)

@Composable
fun HelpDrawing(picture: HelpPicture, program: HelpProgram) {
    val says = stringResource(picture.says)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(appColors.field).padding(14.dp).clearAndSetSemantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) {
        when (picture) {
            HelpPicture.WAY -> Way(program)
            HelpPicture.TRAY -> Tray()
            HelpPicture.DEVICES -> Phone { Devices(isAddressShown = false) }
            HelpPicture.ADDRESS -> Phone { Devices(isAddressShown = true) }
            HelpPicture.PULL -> Terminal("$ $OLLAMA_PULL", "pulling manifest", "pulling 4c27e0f5b5ad   100%", "success")
            HelpPicture.VARIABLE -> Variable()
            HelpPicture.BROWSER -> Window("http://$EXAMPLE_ADDRESS:11434") { Text("Ollama is running", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
            HelpPicture.SEARCH -> Search()
            HelpPicture.SERVER -> Server()
            HelpPicture.SERVE -> Terminal("$ tailscale serve status", "$EXAMPLE_NAME (tailnet only)", "|-- / proxy http://127.0.0.1:41873")
            HelpPicture.NOTEAPP -> InNoteApp(program)
        }
    }
}

// ---------------------------------------------------------------------------- parts

/** Says where to press, and in which order. */
@Composable
internal fun Mark(number: Int) = Box(Modifier.defaultMinSize(22.dp, 22.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
    Text("$number", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
internal fun Small(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface, isCode: Boolean = false) =
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodySmall, fontFamily = if (isCode) FontFamily.Monospace else null)

@Composable
internal fun Window(title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(Screen).background(appColors.card).border(1.dp, appColors.line, Screen)) {
    Row(Modifier.fillMaxWidth().background(appColors.strip).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { Box(Modifier.size(9.dp).background(MaterialTheme.colorScheme.outlineVariant, CircleShape)) }
        Text(title, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    content()
}

@Composable
internal fun Phone(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.widthIn(max = 320.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(appColors.card).border(3.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)).padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp), content = content,
)

@Composable
private fun Terminal(vararg lines: String) = Window("Terminal") {
    Column(Modifier.fillMaxWidth().background(Color(0xFF1B1E23)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in lines) Small(line, color = if (line.startsWith("$")) Color(0xFF8FD3A8) else Color(0xFFE4E7EB), isCode = true)
    }
}

@Composable
private fun Switch(isOn: Boolean) = Box(Modifier.size(34.dp, 20.dp).background(if (isOn) Good else MaterialTheme.colorScheme.outline, CircleShape).padding(3.dp), contentAlignment = if (isOn) Alignment.CenterEnd else Alignment.CenterStart) {
    Box(Modifier.size(14.dp).background(Color.White, CircleShape))
}

@Composable
internal fun Key(text: String) = Small(text, Modifier.clip(Part).background(appColors.selected).padding(horizontal = 12.dp, vertical = 6.dp), color = appColors.onSelected)

@Composable
internal fun Marked(number: Int?, content: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.widthIn(min = 22.dp)) { if (number != null) Mark(number) }
    content()
}

// ---------------------------------------------------------------------------- pictures

@Composable
private fun Way(program: HelpProgram) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(Res.drawable.ic_lock, null, tint = Good)
        Small("Tailscale")
    }
    WayBetween(program)
}

@Composable
private fun WayBetween(program: HelpProgram) = Row(Modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    @Composable
    fun end(name: String, runs: String, wide: Boolean) = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(if (wide) 104.dp else 76.dp, if (wide) 70.dp else 96.dp).clip(Part).background(appColors.card).border(3.dp, MaterialTheme.colorScheme.outline, Part), contentAlignment = Alignment.Center) {
            AppIcon(if (wide) Res.drawable.ic_auto_awesome else Res.drawable.ic_draw, null)
        }
        Small(name, color = MaterialTheme.colorScheme.onSurface)
        Small(runs, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end(stringResource(Res.string.help_this_device), "NoteApp", wide = false)
    Box(Modifier.weight(1f).padding(horizontal = 8.dp).height(3.dp).background(Good, CircleShape))
    end(stringResource(Res.string.help_the_computer), program.title, wide = true)
}

@Composable
private fun Tray() = Column(Modifier.widthIn(max = 460.dp).fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Column(Modifier.width(200.dp).clip(Part).background(appColors.card).border(1.dp, appColors.line, Part).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Small("Tailscale", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Marked(2) { Small("Log in…") }
        Marked(null) { Small("Exit") }
    }
    Row(Modifier.fillMaxWidth().clip(Part).background(appColors.strip).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(Res.drawable.ic_keyboard_arrow_up, null)
        Mark(1)
        // Its mark: nine dots.
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { repeat(3) { row -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { repeat(3) { Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (row == 1) 1f else 0.45f), CircleShape)) } } } }
        Small("12:00")
    }
}

@Composable
private fun Devices(isAddressShown: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Tailscale", style = MaterialTheme.typography.titleSmall)
        Switch(true)
    }
    @Composable
    fun device(name: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(Good, CircleShape)); Small(name)
    }
    if (!isAddressShown) { device("my-tablet"); device("my-pc"); return }
    Marked(1) { device("my-pc") }
    Marked(2) {
        Row(Modifier.clip(Part).background(appColors.field).padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Small(EXAMPLE_ADDRESS, isCode = true); AppIcon(Res.drawable.ic_content_copy, null, Modifier.size(16.dp))
        }
    }
}

@Composable
private fun Field(label: String, value: String) = Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Small(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Small(value, Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, Part).padding(horizontal = 10.dp, vertical = 7.dp), isCode = true)
}

@Composable
private fun Variable() = Window(stringResource(Res.string.help_variable_new)) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Marked(1) { Field(stringResource(Res.string.help_variable_name), "OLLAMA_HOST") }
        Marked(2) { Field(stringResource(Res.string.help_variable_value), "0.0.0.0") }
        Marked(3) { Key("OK") }
    }
}

/** The column of icons on LM Studio's left, with one of them pointed at. */
@Composable
private fun Side(isSearch: Boolean) = Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    AppIcon(Res.drawable.ic_sticky_note_2, null)
    if (!isSearch) Mark(1)
    Box(Modifier.clip(Part).background(if (isSearch) Color.Transparent else appColors.selected).padding(4.dp)) { AppIcon(Res.drawable.ic_code, null) }
    AppIcon(Res.drawable.ic_folder, null)
    if (isSearch) Mark(1)
    Box(Modifier.clip(Part).background(if (isSearch) appColors.selected else Color.Transparent).padding(4.dp)) { AppIcon(Res.drawable.ic_search, null) }
}

@Composable
private fun Search() = Window("LM Studio") {
    Row {
        Side(isSearch = true)
        Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Marked(2) { Small("qwen vl", Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, Part).padding(horizontal = 10.dp, vertical = 7.dp)) }
            Marked(null) { Small("Vision", Modifier.clip(Part).background(Color(0xFFFFE08A)).padding(horizontal = 8.dp, vertical = 3.dp), color = Color(0xFF3A2E00)) }
            Marked(3) { Key("Download") }
        }
    }
}

@Composable
private fun Server() = Window("LM Studio") {
    Row {
        Side(isSearch = false)
        Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable
            fun line(number: Int?, text: String, isOn: Boolean = true) = Marked(number) { Small(text, Modifier.weight(1f)); Switch(isOn) }
            line(2, "Status: Running")
            Marked(3) { Key("Server Settings") }
            line(4, "Serve on Local Network")
            line(5, "Require Authentication")
            Marked(6) { Key("Manage Tokens") }
            line(null, "Just-in-Time Model Loading")
        }
    }
}

@Composable
private fun InNoteApp(program: HelpProgram) = Window("NoteApp") {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Marked(1) {
            Box(Modifier.size(18.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            Small(stringResource(Res.string.assistant_own))
        }
        Marked(2) { Field(stringResource(Res.string.assistant_address), program.example) }
        if (program.hasKey) Marked(3) { Field(stringResource(Res.string.assistant_key_optional), "••••••••••••") }
        Marked(if (program.hasKey) 4 else 3) { Key(stringResource(Res.string.assistant_find_models)) }
    }
}
