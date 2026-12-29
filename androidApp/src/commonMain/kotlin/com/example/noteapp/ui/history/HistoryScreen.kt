package com.example.noteapp.ui.history

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.export.ExportSheet
import com.example.noteapp.core.format.NoteVersion
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.di.inject
import com.example.noteapp.graphics.Bitmap
import com.example.noteapp.graphics.toImageBitmap
import com.example.noteapp.language.DateStyle
import com.example.noteapp.language.appText
import com.example.noteapp.language.dateText
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.platform.startOfDay
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.search.LibrarySearch
import com.example.noteapp.storage.NoteCopies
import com.example.noteapp.sync.SyncService
import com.example.noteapp.ui.components.AppMenu
import com.example.noteapp.ui.components.GroupHeading
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.MenuDivider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.library.ConfirmDialog
import com.example.noteapp.ui.library.TextPromptDialog
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Opens a note's version history over whatever is shown. The menus that offer it are many levels down. */
val LocalOpenHistory = staticCompositionLocalOf<(NoteId) -> Unit> { {} }

const val HISTORY_LIST_TAG: String = "history-list"
const val HISTORY_RESTORE_TAG: String = "history-restore"
const val HISTORY_MENU_TAG: String = "history-menu"
const val HISTORY_PAGES_TAG: String = "history-pages"
fun historyVersionTag(id: String): String = "history-version-$id"
fun historyPageTag(index: Int): String = "history-page-$index"

@Composable
fun HistoryOf(note: NoteId, onBack: () -> Unit, onOpenNote: (NoteId) -> Unit) {
    // Its own store, so that it ends with the screen: the version being looked at is closed, and
    // the list is read again the next time.
    val owner = remember(note) { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val viewModel: HistoryViewModel = viewModel(
        viewModelStoreOwner = owner,
        factory = remember(note) {
            viewModelFactory {
                initializer {
                    HistoryViewModel(note, inject(), inject(), inject(), inject(), inject()) { changed ->
                        inject<NoteCopies>().noteLeft(changed)
                        inject<LibrarySearch>().noteLeft(changed)
                        inject<SyncService>().request()
                    }
                }
            }
        },
    )
    val darkPaper = LocalIsDarkTheme.current && inject<SettingsStore>().current.invertPaperInDarkTheme
    HistoryScreen(viewModel, darkPaper, onBack, onOpenNote)
}

/** The versions beside the pages of the chosen one, or before them on a phone. */
@Composable
fun HistoryScreen(viewModel: HistoryViewModel, darkPaper: Boolean, onBack: () -> Unit, onOpenNote: (NoteId) -> Unit) {
    val state by viewModel.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val open = stringResource(Res.string.action_open)
    LaunchedEffect(darkPaper) { viewModel.setDarkPaper(darkPaper) }
    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(message.text, message.open?.let { open }, duration = SnackbarDuration.Long)
        viewModel.messageShown()
        if (result == SnackbarResult.ActionPerformed) message.open?.let(onOpenNote)
    }

    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (maxWidth >= TWO_PARTS_FROM) {
                Row(Modifier.fillMaxSize()) {
                    Versions(state, viewModel::select, onBack, Modifier.width(320.dp).fillMaxHeight())
                    ChosenVersion(state, viewModel, onBack = null, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                BackHandler(enabled = state.selected != null) { viewModel.select(null) }
                if (state.selected != null) {
                    ChosenVersion(state, viewModel, onBack = { viewModel.select(null) }, Modifier.fillMaxSize())
                } else {
                    Versions(state, viewModel::select, onBack, Modifier.fillMaxSize())
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun Title(text: String, detail: String?, onBack: (() -> Unit)?, modifier: Modifier = Modifier) = Row(
    modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    if (onBack != null) IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack)
    Column(Modifier.padding(start = if (onBack == null) 12.dp else 0.dp)) {
        Text(
            text, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
        )
        if (!detail.isNullOrBlank()) {
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Versions(state: HistoryViewModel.UiState, onSelect: (String) -> Unit, onBack: () -> Unit, modifier: Modifier) {
    val now = remember(state.versions) { nowMillis() }
    Column(modifier.padding(horizontal = 12.dp)) {
        Title(stringResource(Res.string.history_title), state.title, onBack)
        LazyColumn(Modifier.weight(1f).testTag(HISTORY_LIST_TAG), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (!state.loading && state.versions.isEmpty()) item {
                Text(stringResource(Res.string.history_empty), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(state.versions, key = { _, version -> version.id }) { index, version ->
                val day = dayLabel(version.editedAtMillis, now)
                if (index == 0 || day != dayLabel(state.versions[index - 1].editedAtMillis, now)) GroupHeading(day)
                VersionRow(version, isNow = index == 0, selected = version.id == state.selected) { onSelect(version.id) }
            }
            if (state.versions.isNotEmpty()) item {
                Text(
                    stringResource(Res.string.history_about), Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun VersionRow(version: NoteVersion, isNow: Boolean, selected: Boolean, onSelect: () -> Unit) {
    val time = dateText(version.editedAtMillis, DateStyle.TIME)
    val detail = listOfNotNull(
        time.takeIf { version.name != null },
        stringResource(Res.string.history_now).takeIf { isNow },
        pluralStringResource(Res.plurals.note_page_count, version.pageCount, version.pageCount),
        pluralStringResource(Res.plurals.note_stroke_count, version.strokeCount, version.strokeCount),
    )
    Column(
        Modifier.fillMaxWidth().testTag(historyVersionTag(version.id)).clip(RoundedCornerShape(14.dp))
            .background(if (selected) appColors.selected else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onSelect)
            .heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            version.name ?: time, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontWeight = if (version.name != null) FontWeight.SemiBold else null,
            color = if (selected) appColors.onSelected else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
            color = if (selected) appColors.onSelected else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChosenVersion(state: HistoryViewModel.UiState, viewModel: HistoryViewModel, onBack: (() -> Unit)?, modifier: Modifier) {
    val version = state.selectedVersion
    if (version == null) {
        Box(modifier, Alignment.Center) {
            if (state.versions.isNotEmpty()) Text(stringResource(Res.string.history_choose), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    var menu by remember(version.id) { mutableStateOf(false) }
    var naming by remember(version.id) { mutableStateOf(false) }
    var deleting by remember(version.id) { mutableStateOf(false) }
    val date = dateText(version.editedAtMillis, DateStyle.DAY_AND_TIME)

    Column(modifier.padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title(version.name ?: date, if (state.nowSelected) stringResource(Res.string.history_now) else date.takeIf { version.name != null }, onBack, Modifier.weight(1f))
            Box {
                IconAction(Res.drawable.ic_more_vert, stringResource(Res.string.history_menu), { menu = true }, Modifier.testTag(HISTORY_MENU_TAG), active = menu)
                AppMenu(menu, { menu = false }) {
                    fun act(action: () -> Unit): () -> Unit = { menu = false; action() }
                    MenuRow(stringResource(Res.string.history_copy), act { viewModel.copyOut(date) }, icon = Res.drawable.ic_note_add)
                    MenuRow(stringResource(if (version.name == null) Res.string.history_name else Res.string.history_rename), act { naming = true }, icon = Res.drawable.ic_edit)
                    if (version.name != null) MenuRow(stringResource(Res.string.history_unname), act { viewModel.rename(null) }, icon = Res.drawable.ic_close)
                    if (!state.nowSelected) {
                        MenuDivider()
                        MenuRow(stringResource(Res.string.action_delete), act { deleting = true }, icon = Res.drawable.ic_delete, danger = true)
                    }
                }
            }
        }
        Pages(state, Modifier.weight(1f).fillMaxWidth())
        // How it is now is nothing to go back to.
        if (!state.nowSelected) {
            Button(viewModel::restore, Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp).testTag(HISTORY_RESTORE_TAG), enabled = !state.busy) {
                Text(stringResource(Res.string.history_restore))
            }
        }
    }

    if (naming) {
        TextPromptDialog(
            title = stringResource(if (version.name == null) Res.string.history_name else Res.string.history_rename),
            label = stringResource(Res.string.new_note_name),
            initial = version.name.orEmpty(),
            onDismiss = { naming = false },
            confirm = stringResource(Res.string.action_save),
            onConfirm = { naming = false; viewModel.rename(it) },
        )
    }
    if (deleting) {
        ConfirmDialog(
            stringResource(Res.string.history_delete_question), stringResource(Res.string.history_delete_detail), stringResource(Res.string.action_delete),
            onDismiss = { deleting = false },
        ) { deleting = false; viewModel.delete() }
    }
}

@Composable
private fun Pages(state: HistoryViewModel.UiState, modifier: Modifier) {
    val view = state.view
    if (view == null) {
        Box(modifier, Alignment.Center) {
            if (state.viewFailed) Text(stringResource(Res.string.history_view_failed), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else CircularProgressIndicator()
        }
        return
    }
    PagesOf(view, modifier)
}

/** All pages of [view], one under the other. */
@Composable
internal fun PagesOf(view: VersionView, modifier: Modifier) {
    BoxWithConstraints(modifier.testTag(HISTORY_PAGES_TAG), Alignment.TopCenter) {
        val widthPx = with(LocalDensity.current) { minOf(maxWidth, WIDEST_PAGE).roundToPx() }.coerceIn(1, MOST_PIXELS)
        LazyColumn(Modifier.widthIn(max = WIDEST_PAGE).fillMaxHeight()) {
            itemsIndexed(view.sheets) { index, sheet -> PagePicture(view, sheet, index, widthPx) }
        }
    }
}

@Composable
private fun PagePicture(view: VersionView, sheet: ExportSheet, index: Int, widthPx: Int) {
    val picture by produceState<Bitmap?>(null, view, sheet, widthPx) {
        // A page that cannot be drawn stays empty; the others are still there to see.
        value = try {
            // Closed because a newer one is coming: this one stays until then.
            view.picture(sheet, widthPx) ?: value
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
    Box(
        // Pieces of one page touch.
        Modifier.padding(top = if (sheet.part == 0) 10.dp else 0.dp).fillMaxWidth()
            .aspectRatio(sheet.source.width / sheet.source.height).background(appColors.card).testTag(historyPageTag(index)),
    ) {
        picture?.let {
            Image(it.toImageBitmap(), stringResource(Res.string.history_page, sheet.pageIndex + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
    }
}

internal fun dayLabel(at: Long, now: Long): String {
    val today = startOfDay(now)
    return when (startOfDay(at)) {
        today -> appText(Res.string.group_today)
        startOfDay(today - 1) -> appText(Res.string.history_yesterday)
        else -> dateText(at, DateStyle.WEEKDAY_AND_DAY)
    }
}


private val TWO_PARTS_FROM = 700.dp
private val WIDEST_PAGE = 900.dp
private const val MOST_PIXELS = 1600
