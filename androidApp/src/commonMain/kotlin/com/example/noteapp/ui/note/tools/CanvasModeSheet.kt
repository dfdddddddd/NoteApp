package com.example.noteapp.ui.note.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageNavigation
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.ScrollAxis
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.AppSheet
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.SheetTitle
import org.jetbrains.compose.resources.stringResource

/**
 * Converting a note between the three canvas models, and the options that belong to each.
 *
 * ## Why the warning is shown rather than the conversion refused
 *
 * A paged note's later pages keep existing when it becomes an infinite one - an infinite note
 * shows only the first - so converting hides them until it is converted back. The spec asks for "a
 * preview of what changes", and this is the honest form of that: say what will happen, let the
 * user decide, and lose nothing either way. Refusing the conversion, or silently discarding pages,
 * would both be worse.
 */
@Composable
fun CanvasModeSheet(
    mode: CanvasMode,
    scrollAxis: ScrollAxis,
    navigation: PageNavigation,
    scrollWidthPoints: Float,
    pageCount: Int,
    onModeChange: (CanvasMode) -> Unit,
    onScrollAxisChange: (ScrollAxis) -> Unit,
    onNavigationChange: (PageNavigation) -> Unit,
    onScrollWidthChange: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    AppSheet(onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetTitle(stringResource(Res.string.canvas))

            ChoicePills(CanvasMode.entries.map { option -> option to option.label() }, mode, onModeChange)

            if (mode != CanvasMode.PAGED && pageCount > 1) {
                Text(
                    stringResource(Res.string.canvas_other_pages_kept, pageCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when (mode) {
                CanvasMode.PAGED -> {
                    Text(stringResource(Res.string.canvas_page_navigation), style = MaterialTheme.typography.labelLarge)
                    ChoicePills(PageNavigation.entries.map { option -> option to option.label() }, navigation, onNavigationChange)
                }

                CanvasMode.INFINITE_SCROLL -> {
                    Text(stringResource(Res.string.canvas_scroll_direction), style = MaterialTheme.typography.labelLarge)
                    ChoicePills(ScrollAxis.entries.map { option -> option to (if (option == ScrollAxis.VERTICAL) stringResource(Res.string.canvas_down) else stringResource(Res.string.canvas_across)) }, scrollAxis, onScrollAxisChange)
                    Text(stringResource(Res.string.canvas_paper_width), style = MaterialTheme.typography.labelLarge)
                    val formats = listOf(PaperFormat.A4, PaperFormat.A5, PaperFormat.LETTER)
                    ChoicePills(
                        options = formats.map { it to it.name },
                        selected = formats.firstOrNull { kotlin.math.abs(PageSize.of(it).widthPoints - scrollWidthPoints) < 1f },
                        onSelect = { format -> format?.let { onScrollWidthChange(PageSize.of(it).widthPoints) } },
                    )
                }

                CanvasMode.INFINITE_CANVAS -> {
                    Text(
                        stringResource(Res.string.canvas_infinite_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

fun CanvasMode.label(): String = when (this) {
    CanvasMode.PAGED -> appText(Res.string.pages)
    CanvasMode.INFINITE_SCROLL -> appText(Res.string.canvas_endless)
    CanvasMode.INFINITE_CANVAS -> appText(Res.string.canvas_infinite_canvas)
}

fun PageNavigation.label(): String = when (this) {
    PageNavigation.CONTINUOUS_VERTICAL -> appText(Res.string.navigation_down)
    PageNavigation.CONTINUOUS_HORIZONTAL -> appText(Res.string.navigation_across)
    PageNavigation.ONE_PAGE_AT_A_TIME -> appText(Res.string.navigation_one_page)
}
