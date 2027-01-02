package com.example.noteapp.ui.help

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.assistant.Good
import com.example.noteapp.ui.assistant.Key
import com.example.noteapp.ui.assistant.Mark
import com.example.noteapp.ui.assistant.Marked
import com.example.noteapp.ui.assistant.Part
import com.example.noteapp.ui.assistant.Small
import com.example.noteapp.ui.assistant.Window
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.theme.appColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * The pictures of the help and of the tour, drawn from the app's own icons and words: they follow its theme and its
 * language, and stay right when a button gets another name.
 *
 * @property says the picture in words, for whoever does not see it.
 */
enum class GuidePicture(val says: StringResource) {
    WELCOME(Res.string.guide_see_welcome),
    NEW_NOTE(Res.string.guide_see_new_note),
    ZOOM(Res.string.guide_see_zoom),
    TABS(Res.string.guide_see_tabs),
    LOOK(Res.string.guide_see_look),
    PENS(Res.string.guide_see_pens),
    ERASE(Res.string.guide_see_erase),
    SHAPES(Res.string.guide_see_shapes),
    SELECT(Res.string.guide_see_select),
    TAPE(Res.string.guide_see_tape),
    TEXT(Res.string.guide_see_text),
    INSERT(Res.string.guide_see_insert),
    PAPER(Res.string.guide_see_paper),
    CANVASES(Res.string.guide_see_canvases),
    FOLDERS(Res.string.guide_see_folders),
    SEARCH(Res.string.guide_see_search),
    SEARCH_HELP(Res.string.guide_see_search_help),
    TRASH(Res.string.guide_see_trash),
    HOST(Res.string.guide_see_host),
    JOIN(Res.string.guide_see_join),
    SERVER(Res.string.guide_see_server),
    INTERNET(Res.string.guide_see_internet),
    DEVICES(Res.string.guide_see_devices),
    CLOUD(Res.string.guide_see_cloud),
    NAS(Res.string.guide_see_nas),
    LOCK(Res.string.guide_see_lock),
    HISTORY(Res.string.guide_see_history),
    EXPORT(Res.string.guide_see_export),
    READ(Res.string.guide_see_read),
    MATHS(Res.string.guide_see_maths),
    AUDIO(Res.string.guide_see_audio),
    AI(Res.string.guide_see_ai),
}

@Composable
fun GuideDrawing(picture: GuidePicture, modifier: Modifier = Modifier) {
    val says = stringResource(picture.says)
    Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(appColors.field).padding(16.dp).clearAndSetSemantics { contentDescription = says },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.widthIn(max = 440.dp).fillMaxWidth(), contentAlignment = Alignment.Center) { Drawn(picture) } }
}

@Composable
private fun Drawn(picture: GuidePicture) {
    when (picture) {
        GuidePicture.WELCOME -> Paper(190.dp) { ink -> lined(); words(ink, 0.08f, 0.2f, 0.62f); words(ink, 0.08f, 0.4f, 0.5f); words(Blue, 0.08f, 0.6f, 0.4f); circle(Red, 0.78f, 0.62f, 0.14f); line(Red, 0.78f, 0.62f, 0.9f, 0.35f) }
        GuidePicture.NEW_NOTE -> Steps {
            Marked(1) { Row(Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Res.drawable.ic_add, null, tint = MaterialTheme.colorScheme.onPrimary); Small(stringResource(Res.string.action_new_note), color = MaterialTheme.colorScheme.onPrimary)
            } }
            Marked(2) { Key(stringResource(Res.string.action_create)) }
            Marked(3) { Paper(90.dp) { ink -> lined(); words(ink, 0.06f, 0.35f, 0.5f) } }
        }
        GuidePicture.ZOOM -> Paper(170.dp) { ink ->
            words(ink, 0.3f, 0.42f, 0.4f, 1.7f)
            for ((x, y, dx, dy) in listOf(listOf(0.2f, 0.78f, -0.1f, 0.12f), listOf(0.8f, 0.22f, 0.1f, -0.12f))) { touch(x, y); arrow(Accent, x, y, x + dx, y + dy) }
        }
        GuidePicture.TABS -> Window(stringResource(Res.string.app_name)) {
            Row(Modifier.fillMaxWidth().background(appColors.strip).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Tab(stringResource(Res.string.sample_note_1), true); Tab(stringResource(Res.string.sample_note_2), true)
            }
            Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Paper(110.dp, Modifier.weight(1f)) { ink -> lined(); words(ink, 0.1f, 0.3f, 0.6f); words(ink, 0.1f, 0.6f, 0.4f) }
                Box(Modifier.width(3.dp).height(110.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                Paper(110.dp, Modifier.weight(1f)) { ink -> squares(); words(Blue, 0.1f, 0.3f, 0.7f) }
            }
        }
        GuidePicture.LOOK -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (isDark in listOf(false, true)) Column(Modifier.weight(1f).clip(Part).background(if (isDark) Color(0xFF1E2126) else Color(0xFFFBFBFD)).border(1.dp, appColors.line, Part).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val on = if (isDark) Color(0xFFE8EAED) else Color(0xFF202124)
                Small(stringResource(if (isDark) Res.string.theme_dark else Res.string.theme_light), color = on)
                for (part in listOf(0.9f, 0.7f, 0.8f)) Box(Modifier.fillMaxWidth(part).height(8.dp).background(on.copy(alpha = 0.35f), CircleShape))
            }
        }
        GuidePicture.PENS -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Bar(0, Res.drawable.ic_edit, Res.drawable.ic_draw, Res.drawable.ic_tool_eraser, Res.drawable.ic_tool_lasso, Res.drawable.ic_add)
            Paper(120.dp) { ink -> wave(ink, 0.2f, 2f); wave(Blue, 0.42f, 5f); wave(Color(0xFFFFD84D).copy(alpha = 0.7f), 0.65f, 13f); wave(Red, 0.86f, 3f, PathEffect.dashPathEffect(floatArrayOf(14f, 12f))) }
        }
        GuidePicture.ERASE -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Bar(0, Res.drawable.ic_tool_eraser, Res.drawable.ic_action_undo)
            Box(contentAlignment = Alignment.Center) {
                Paper(100.dp) { ink -> wave(ink, 0.5f, 4f); drawCircle(PaperWhite, 24.dp.toPx()) }
                AppIcon(Res.drawable.ic_tool_eraser, null, tint = Accent)
            }
        }
        GuidePicture.SHAPES -> Paper(150.dp) { ink ->
            rough(ink, 0.24f, 0.5f, 0.3f); arrow(Accent, 0.44f, 0.5f, 0.56f, 0.5f); circle(ink, 0.76f, 0.5f, 0.3f)
        }
        GuidePicture.SELECT -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Paper(170.dp) { ink ->
                words(ink, 0.3f, 0.62f, 0.4f, 1.5f)
                drawOval(Accent, Offset(size.width * 0.22f, size.height * 0.4f), Size(size.width * 0.56f, size.height * 0.46f), style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f))))
            }
            Box(Modifier.padding(top = 10.dp)) { Bar(null, Res.drawable.ic_content_copy, Res.drawable.ic_action_palette, Res.drawable.ic_delete, Res.drawable.ic_more_vert) }
        }
        GuidePicture.TAPE -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Paper(100.dp, Modifier.weight(1f)) { ink -> words(ink, 0.12f, 0.3f, 0.5f); box(Color(0xFFF2A65A), 0.1f, 0.5f, 0.75f, 0.28f); touch(0.7f, 0.66f) }
            Paper(100.dp, Modifier.weight(1f)) { ink -> words(ink, 0.12f, 0.3f, 0.5f); words(Blue, 0.14f, 0.66f, 0.6f); frame(Color(0xFFF2A65A), 0.1f, 0.5f, 0.75f, 0.28f) }
        }
        GuidePicture.TEXT -> Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Bar(0, Res.drawable.ic_title, Res.drawable.ic_list_bulleted, Res.drawable.ic_list_numbered, Res.drawable.ic_list_checklist, Res.drawable.ic_action_palette)
            Column(Modifier.fillMaxWidth().clip(Part).background(PaperWhite).border(1.dp, appColors.line, Part).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.sample_note_1), color = InkBlack, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                for (part in listOf(0.7f, 0.5f, 0.6f)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(6.dp).background(InkBlack, CircleShape)); Box(Modifier.fillMaxWidth(part).height(7.dp).background(InkBlack.copy(alpha = 0.3f), CircleShape))
                }
            }
        }
        GuidePicture.INSERT -> Steps {
            Marked(1) { Bar(0, Res.drawable.ic_add) }
            Marked(2) { Menu(
                Res.drawable.ic_picture_as_pdf to Res.string.insert_pdf, Res.drawable.ic_slideshow to Res.string.insert_slides,
                Res.drawable.ic_grid_view to Res.string.insert_sheet, Res.drawable.ic_title to Res.string.insert_text_box,
            ) }
        }
        GuidePicture.PAPER -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Paper(120.dp, Modifier.weight(1f)) { lined() }
            Paper(120.dp, Modifier.weight(1f), Color(0xFFFFF6DC)) { squares() }
            Paper(120.dp, Modifier.weight(1f), Color(0xFFE3F4EA)) { dots() }
        }
        GuidePicture.CANVASES -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Named(Res.string.canvas_paged) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { repeat(2) { Paper(56.dp) { ink -> words(ink, 0.15f, 0.5f, 0.6f, 0.7f) } } } }
            Named(Res.string.canvas_infinite_scroll) { Paper(118.dp) { ink -> for (y in listOf(0.2f, 0.45f)) words(ink, 0.15f, y, 0.6f, 0.7f); arrow(Accent, 0.5f, 0.62f, 0.5f, 0.92f) } }
            Named(Res.string.canvas_infinite_canvas) { Paper(118.dp) { ink -> circle(ink, 0.5f, 0.5f, 0.12f); for ((x, y) in listOf(0f to -1f, 0f to 1f, 1f to 0f, -1f to 0f)) arrow(Accent, 0.5f + x * 0.2f, 0.5f + y * 0.2f, 0.5f + x * 0.42f, 0.5f + y * 0.42f) } }
        }
        GuidePicture.FOLDERS -> Window(stringResource(Res.string.library_title)) {
            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Line(Res.drawable.ic_folder_fill, stringResource(Res.string.folder_icon_school), Blue)
                    Line(Res.drawable.ic_folder_fill, stringResource(Res.string.folder_icon_music), Color(0xFF8E5BD0))
                    Line(Res.drawable.ic_folder_fill, stringResource(Res.string.folder_icon_travel), Good)
                    Line(Res.drawable.ic_delete, stringResource(Res.string.library_trash))
                }
                Column(Modifier.weight(1.3f), verticalArrangement = Arrangement.spacedBy(8.dp)) { Note(Res.string.sample_note_1); Note(Res.string.sample_note_2) }
            }
        }
        GuidePicture.SEARCH -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SearchBox(stringResource(Res.string.sample_note_1))
            Box(Modifier.fillMaxWidth().clip(Part).background(PaperWhite).border(1.dp, appColors.line, Part).padding(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.8f).height(7.dp).background(InkBlack.copy(alpha = 0.3f), CircleShape))
                    Small(stringResource(Res.string.sample_note_1), Modifier.background(Color(0xFFFFE08A), Part).padding(horizontal = 6.dp, vertical = 2.dp), color = InkBlack)
                    Box(Modifier.fillMaxWidth(0.6f).height(7.dp).background(InkBlack.copy(alpha = 0.3f), CircleShape))
                }
            }
        }
        GuidePicture.SEARCH_HELP -> Window(stringResource(Res.string.guide_title)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchBox("")
                for (row in listOf(GuideFolder.FIRST to GuideFolder.WRITE, GuideFolder.LIBRARY to GuideFolder.TOGETHER)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (folder in row.toList()) Box(Modifier.weight(1f).clip(Part).background(appColors.field).padding(10.dp)) { Line(folder.icon, stringResource(folder.label)) }
                }
            }
        }
        GuidePicture.TRASH -> Window(stringResource(Res.string.library_trash)) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Note(Res.string.sample_note_1) }
                AppIcon(Res.drawable.ic_restore_from_trash, null, tint = Good); Key(stringResource(Res.string.action_restore))
            }
        }
        GuidePicture.HOST -> Meeting(Modifier.size(96.dp, 116.dp), Good) { Code(64.dp) }
        GuidePicture.SERVER -> Meeting(Modifier.size(120.dp, 84.dp), Good) { AppIcon(Res.drawable.ic_hard_drive, null) }
        GuidePicture.INTERNET -> Meeting(null, MaterialTheme.colorScheme.outline, isDashed = true) { Column(horizontalAlignment = Alignment.CenterHorizontally) { AppIcon(Res.drawable.ic_cloud_upload, null, Modifier.size(44.dp)); Key(stringResource(Res.string.coming_soon)) } }
        GuidePicture.JOIN -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Device(Modifier.size(104.dp, 128.dp)) { Box(contentAlignment = Alignment.Center) { Code(60.dp); Canvas(Modifier.size(84.dp)) { frame(Accent, 0f, 0f, 1f, 1f) } } }
            Ways(Good)
            Device(Modifier.size(104.dp, 128.dp)) { Paper(104.dp) { ink -> lined(); words(ink, 0.15f, 0.3f, 0.6f, 0.8f); words(Blue, 0.15f, 0.6f, 0.5f, 0.8f) } }
        }
        GuidePicture.DEVICES -> Window(stringResource(Res.string.devices_title)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (name in listOf("Anna", "Petr")) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).background(Good, CircleShape)); Small(name, Modifier.weight(1f)); Key(stringResource(Res.string.devices_invite))
                }
            }
        }
        GuidePicture.CLOUD -> Meeting(null, Good, hasPhone = true) { AppIcon(Res.drawable.ic_cloud_done, null, Modifier.size(56.dp), tint = Good) }
        GuidePicture.NAS -> Meeting(Modifier.size(84.dp, 96.dp), Good) { Column(horizontalAlignment = Alignment.CenterHorizontally) { AppIcon(Res.drawable.ic_hard_drive, null); Small("NAS") } }
        GuidePicture.LOCK -> Box(contentAlignment = Alignment.Center) {
            Paper(130.dp) { ink -> for (y in 1..4) box(ink.copy(alpha = 0.13f), 0.1f, y * 0.19f, if (y % 2 == 0) 0.6f else 0.8f, 0.09f) }
            Box(Modifier.size(56.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) { AppIcon(Res.drawable.ic_lock, null, tint = MaterialTheme.colorScheme.onPrimary) }
        }
        GuidePicture.HISTORY -> Window(stringResource(Res.string.history_title)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Line(Res.drawable.ic_check, stringResource(Res.string.history_now))
                Row(Modifier.fillMaxWidth().clip(Part).background(appColors.selected).padding(8.dp)) { Line(Res.drawable.ic_history, "${stringResource(Res.string.history_yesterday)} 18:20", appColors.onSelected) }
                Key(stringResource(Res.string.history_restore))
            }
        }
        GuidePicture.EXPORT -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Paper(120.dp, Modifier.weight(1f)) { ink -> lined(); words(ink, 0.1f, 0.3f, 0.7f); words(Blue, 0.1f, 0.6f, 0.5f) }
            Ways(Accent)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((name, colour) in listOf("PDF" to Red, "DOCX" to Blue, "PNG" to Good)) Small(name, Modifier.clip(Part).background(colour).padding(horizontal = 14.dp, vertical = 7.dp), color = Color.White) }
        }
        GuidePicture.READ -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Paper(80.dp) { ink -> words(ink, 0.15f, 0.5f, 0.7f, 1.6f) }
            AppIcon(Res.drawable.ic_keyboard_arrow_down, null, tint = Accent)
            Text(stringResource(Res.string.sample_note_1), Modifier.fillMaxWidth().clip(Part).background(PaperWhite).border(1.dp, appColors.line, Part).padding(14.dp), color = InkBlack, style = MaterialTheme.typography.titleMedium)
        }
        GuidePicture.MATHS -> Column(Modifier.fillMaxWidth().clip(Part).background(PaperWhite).border(1.dp, appColors.line, Part).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((step, isRight) in listOf("2x + 3 = 11" to true, "2x = 14" to false, "x = 7" to true)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(step, if (isRight) Modifier.padding(horizontal = 8.dp, vertical = 4.dp) else Modifier.border(2.dp, Red, Part).padding(horizontal = 8.dp, vertical = 4.dp), color = InkBlack, style = MaterialTheme.typography.titleMedium)
                if (!isRight) Small("11 \u2212 3 = 8", color = Red)
            }
        }
        GuidePicture.AUDIO -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(appColors.card).border(1.dp, appColors.line, CircleShape).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppIcon(Res.drawable.ic_mic, null, tint = Red)
                Canvas(Modifier.weight(1f).height(26.dp)) { for (i in 0 until 30) { val h = size.height * (0.25f + 0.7f * kotlin.math.abs(sin(i * 1.3f))); drawLine(if (i < 12) Accent else Color.Gray, Offset(size.width * (i + 0.5f) / 30, (size.height - h) / 2), Offset(size.width * (i + 0.5f) / 30, (size.height + h) / 2), 3.dp.toPx(), StrokeCap.Round) } }
                Small("0:42")
            }
            Paper(90.dp) { ink -> words(ink, 0.1f, 0.3f, 0.7f); box(Accent.copy(alpha = 0.2f), 0.08f, 0.5f, 0.4f, 0.3f); words(ink, 0.1f, 0.65f, 0.35f); touch(0.42f, 0.7f) }
        }
        GuidePicture.AI -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Small(stringResource(Res.string.assistant_summary), Modifier.align(Alignment.End).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 14.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppIcon(Res.drawable.ic_auto_awesome, null, tint = Accent)
                Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(appColors.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (part in listOf(0.95f, 0.8f, 0.5f)) Box(Modifier.fillMaxWidth(part).height(7.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f), CircleShape)) }
            }
        }
    }
}

// ---------------------------------------------------------------------------- parts

private val PaperWhite = Color(0xFFFEFEFC)
private val InkBlack = Color(0xFF22252B)
private val Blue = Color(0xFF2563C9)
private val Red = Color(0xFFCC3B33)
private val Accent = Color(0xFF3B7DD8)

@Composable
private fun Steps(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** A sheet of paper. It is light in a dark theme too, as most paper is. */
@Composable
private fun Paper(height: Dp, modifier: Modifier = Modifier, colour: Color = PaperWhite, draw: DrawScope.(ink: Color) -> Unit) =
    Canvas(modifier.fillMaxWidth().height(height).clip(Part).background(colour).border(1.dp, appColors.line, Part)) { draw(InkBlack) }

/** Tools beside each other, the one with the number [chosen] in hand. */
@Composable
private fun Bar(chosen: Int?, vararg icons: DrawableResource) = Row(Modifier.clip(RoundedCornerShape(14.dp)).background(appColors.card).border(1.dp, appColors.line, RoundedCornerShape(14.dp)).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    icons.forEachIndexed { i, icon ->
        Box(Modifier.size(38.dp).clip(Part).background(if (i == chosen) appColors.selected else Color.Transparent), contentAlignment = Alignment.Center) { AppIcon(icon, null, tint = if (i == chosen) appColors.onSelected else MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun Line(icon: DrawableResource, text: String, tint: Color = MaterialTheme.colorScheme.onSurface) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    AppIcon(icon, null, Modifier.size(20.dp), tint = tint)
    Text(text, color = if (tint == appColors.onSelected) tint else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Menu(vararg rows: Pair<DrawableResource, StringResource>) = Column(Modifier.widthIn(max = 260.dp).fillMaxWidth().clip(Part).background(appColors.card).border(1.dp, appColors.line, Part).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    for ((icon, text) in rows) Line(icon, stringResource(text))
}

@Composable
private fun RowScope.Tab(text: String, isOpen: Boolean) = Text(
    text, Modifier.weight(1f).clip(Part).background(if (isOpen) appColors.card else Color.Transparent).padding(horizontal = 10.dp, vertical = 6.dp),
    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Note(title: StringResource) = Row(Modifier.fillMaxWidth().clip(Part).background(appColors.field).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.size(28.dp, 36.dp)) { Paper(36.dp) { ink -> words(ink, 0.15f, 0.35f, 0.7f, 0.3f); words(ink, 0.15f, 0.65f, 0.5f, 0.3f) } }
    Text(stringResource(title), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SearchBox(text: String) = Row(Modifier.fillMaxWidth().clip(CircleShape).background(appColors.card).border(1.dp, appColors.line, CircleShape).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    AppIcon(Res.drawable.ic_search, null); Small(text)
}

@Composable
private fun RowScope.Named(name: StringResource, content: @Composable () -> Unit) = Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    content()
    Text(stringResource(name), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

@Composable
private fun Device(modifier: Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(appColors.card).border(3.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)).padding(8.dp), contentAlignment = Alignment.Center, content = content)

@Composable
private fun RowScope.Ways(colour: Color, isDashed: Boolean = false) = Canvas(Modifier.weight(1f).height(12.dp).widthIn(min = 20.dp)) {
    drawLine(colour, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 3.dp.toPx(), StrokeCap.Round, if (isDashed) PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(), 8.dp.toPx())) else null)
}

/** Two who meet at what is in the middle: a device of that size, or something that is none. */
@Composable
private fun Meeting(middle: Modifier?, colour: Color, isDashed: Boolean = false, hasPhone: Boolean = false, content: @Composable () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Device(Modifier.size(64.dp, 84.dp)) { AppIcon(Res.drawable.ic_draw, null) }
    Ways(colour, isDashed)
    if (middle == null) Box(Modifier.padding(horizontal = 6.dp)) { content() } else Device(middle) { content() }
    Ways(colour, isDashed)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Device(Modifier.size(76.dp, 54.dp)) { AppIcon(Res.drawable.ic_edit, null) }
        if (hasPhone) Device(Modifier.size(38.dp, 62.dp)) { }
    }
}

/** Looks like a QR code and is none: nobody should scan a picture in the help. */
@Composable
private fun Code(side: Dp) = Canvas(Modifier.size(side).background(Color.White)) {
    val n = 13; val dot = size.width / n
    for (y in 0 until n) for (x in 0 until n) {
        val corner = listOf(0 to 0, n - 5 to 0, 0 to n - 5).firstOrNull { (cx, cy) -> x in cx until cx + 5 && y in cy until cy + 5 }
        val isDark = if (corner == null) (x * 7 + y * 5 + x * y) % 3 == 0 else (x - corner.first).let { dx -> (y - corner.second).let { dy -> dx == 0 || dy == 0 || dx == 4 || dy == 4 || (dx == 2 && dy == 2) } }
        if (isDark) drawRect(Color.Black, Offset(x * dot, y * dot), Size(dot + 0.5f, dot + 0.5f))
    }
}

// What follows is measured in parts of the paper: 0 is its left or upper edge, 1 the other.

private val RULE = Color(0xFFBFD0E6)

private fun DrawScope.lined() { var y = 22.dp.toPx(); while (y < size.height) { drawLine(RULE, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()); y += 18.dp.toPx() } }

private fun DrawScope.squares() { val step = 14.dp.toPx(); var at = step; while (at < maxOf(size.width, size.height)) { drawLine(RULE, Offset(0f, at), Offset(size.width, at), 1f); drawLine(RULE, Offset(at, 0f), Offset(at, size.height), 1f); at += step } }

private fun DrawScope.dots() { val step = 14.dp.toPx(); var y = step; while (y < size.height) { var x = step; while (x < size.width) { drawCircle(Color(0xFF8FA6C0), 1.3.dp.toPx(), Offset(x, y)); x += step }; y += step } }

/** Something that looks like a line of handwriting. */
private fun DrawScope.words(colour: Color, x: Float, y: Float, width: Float, scale: Float = 1f) {
    val path = Path(); val step = 1.5.dp.toPx(); val high = 6.dp.toPx() * scale
    val from = x * size.width; val until = from + width * size.width; val middle = y * size.height
    var at = from; var isDown = false; var i = 0
    while (at < until) {
        val t = (at - from) / (5.dp.toPx() * scale)
        // A gap between words.
        if (t % 9f > 7.6f) isDown = false else {
            val point = Offset(at, middle - high * (sin(t * 2.1f) * 0.6f + sin(t * 3.7f + 1f) * 0.45f))
            if (isDown) path.lineTo(point.x, point.y) else path.moveTo(point.x, point.y)
            isDown = true
        }
        at += step; i++
    }
    drawPath(path, colour, style = Stroke(1.8.dp.toPx() * scale.coerceIn(0.5f, 1.4f), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.wave(colour: Color, y: Float, width: Float, effect: PathEffect? = null) {
    val path = Path()
    for (i in 0..60) { val x = size.width * (0.06f + 0.88f * i / 60); val at = size.height * y + sin(i * 0.28f) * 7.dp.toPx(); if (i == 0) path.moveTo(x, at) else path.lineTo(x, at) }
    drawPath(path, colour, style = Stroke(width.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect))
}

private fun DrawScope.at(x: Float, y: Float) = Offset(x * size.width, y * size.height)
private fun DrawScope.line(colour: Color, x: Float, y: Float, toX: Float, toY: Float) = drawLine(colour, at(x, y), at(toX, toY), 2.5.dp.toPx(), StrokeCap.Round)
private fun DrawScope.circle(colour: Color, x: Float, y: Float, radius: Float) = drawCircle(colour, radius * size.height, at(x, y), style = Stroke(2.5.dp.toPx()))

/** A circle as a hand draws it. */
private fun DrawScope.rough(colour: Color, x: Float, y: Float, radius: Float) {
    val path = Path(); val middle = at(x, y); val r = radius * size.height
    for (i in 0..52) {
        val a = 2 * PI.toFloat() * i / 48 - 1.4f; val far = r * (1f + 0.09f * sin(a * 3) + 0.05f * cos(a * 5) - i * 0.002f)
        val point = Offset(middle.x + far * cos(a), middle.y + far * sin(a))
        if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
    }
    drawPath(path, colour, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.box(colour: Color, x: Float, y: Float, width: Float, height: Float) = drawRoundRect(colour, at(x, y), Size(width * size.width, height * size.height), CornerRadius(4.dp.toPx()))
private fun DrawScope.frame(colour: Color, x: Float, y: Float, width: Float, height: Float) = drawRoundRect(colour, at(x, y), Size(width * size.width, height * size.height), CornerRadius(4.dp.toPx()), style = Stroke(2.dp.toPx()))

/** Where a finger is. */
private fun DrawScope.touch(x: Float, y: Float) { drawCircle(Accent.copy(alpha = 0.25f), 15.dp.toPx(), at(x, y)); drawCircle(Accent, 7.dp.toPx(), at(x, y)) }

private fun DrawScope.arrow(colour: Color, x: Float, y: Float, toX: Float, toY: Float) {
    val from = at(x, y); val to = at(toX, toY); val way = to - from
    val length = way.getDistance().coerceAtLeast(1f); val ahead = way / length; val aside = Offset(-ahead.y, ahead.x); val tip = 8.dp.toPx()
    drawLine(colour, from, to, 2.5.dp.toPx(), StrokeCap.Round)
    for (side in listOf(1f, -1f)) drawLine(colour, to, to - ahead * tip + aside * (tip * 0.7f * side), 2.5.dp.toPx(), StrokeCap.Round)
}
