package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.ColourSwatch
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.spokenNames
import com.example.noteapp.ui.note.tools.ColorPicker
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource

const val TEXT_COLOUR_OWN_TAG: String = "text-colour-own"

/** [index] of one of [TEXT_COLOURS], or -1 for the usual one. */
fun textColourTag(index: Int): String = "text-colour-$index"

/** Ready colours for the app's text. Each is shown in a shade that can be read, so these need only be told apart. */
val TEXT_COLOURS: List<ArgbColor> = listOf("#7B1FA2", "#3949AB", "#1565C0", "#00796B", "#2E7D32", "#8D5524", "#C2410C", "#C2185B").map(ArgbColor::parse)

/** What the app's own words are written in: as usual, one of the ready colours, or one of one's own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TextColourRow(color: ArgbColor?, onPick: (ArgbColor?) -> Unit) {
    // What the picker shows while a finger drags over it. The whole app changes colour, so only where it rests counts.
    var draft by remember { mutableStateOf<ArgbColor?>(null) }
    var picking by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onPick)
    LaunchedEffect(draft) {
        val wanted = draft ?: return@LaunchedEffect
        delay(SETTLE_MILLIS)
        latest(wanted)
        draft = null
    }
    val unsent by rememberUpdatedState(draft)
    DisposableEffect(Unit) { onDispose { unsent?.let { latest(it) } } }

    val shown = draft ?: color
    val isOwn = shown != null && shown !in TEXT_COLOURS
    val names = remember { TEXT_COLOURS.spokenNames() }
    val pick = { picked: ArgbColor? -> draft = null; onPick(picked) }
    SettingRow(stringResource(Res.string.settings_text_colour), detail = stringResource(Res.string.settings_text_colour_detail), below = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val usual = ArgbColor.parse(if (LocalIsDarkTheme.current) "#E2E2E6" else "#191C1E")
            ColourSwatch(stringResource(Res.string.text_colour_usual), usual, shown == null, Modifier.testTag(textColourTag(-1))) { pick(null) }
            TEXT_COLOURS.forEachIndexed { index, ready ->
                ColourSwatch(names[index], ready, shown == ready, Modifier.testTag(textColourTag(index))) { pick(ready) }
            }
            ColourSwatch(stringResource(Res.string.paper_own_colour), shown.takeIf { isOwn }, isOwn, Modifier.testTag(TEXT_COLOUR_OWN_TAG)) { picking = !picking }
        }
        if (picking) ColorPicker(
            color = shown ?: TEXT_COLOURS.first(), recentColors = emptyList(), onColorChange = { draft = it.withAlpha(0xFF) },
            modifier = Modifier.padding(top = 12.dp), opaque = true,
        )
    })
}

private const val SETTLE_MILLIS = 300L
