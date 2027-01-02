package com.example.noteapp.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.noteapp.backup.BackupService
import com.example.noteapp.core.AppInfo
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.withPaperColor
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.settings.AppSettings
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.core.settings.PreviewSettings
import com.example.noteapp.core.settings.PreviewShape
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.core.settings.SidebarSize
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.core.settings.UiDensity
import com.example.noteapp.di.inject
import com.example.noteapp.language.rememberLanguageChoice
import com.example.noteapp.language.appText
import com.example.noteapp.platform.BackHandler
import com.example.noteapp.platform.Features
import com.example.noteapp.recognition.RecognitionModelState
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SyncService
import com.example.noteapp.ui.components.AppIcon
import com.example.noteapp.ui.components.CardGroup
import com.example.noteapp.ui.components.ChoicePills
import com.example.noteapp.ui.components.GroupHeading
import com.example.noteapp.ui.components.IconAction
import com.example.noteapp.ui.components.LabelledSlider
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.PaperColourChoice
import com.example.noteapp.ui.components.RowLine
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.library.previewSize
import com.example.noteapp.ui.math.AngleChoice
import com.example.noteapp.ui.theme.LocalIsDarkTheme
import com.example.noteapp.ui.theme.appColors
import org.jetbrains.compose.resources.stringResource

fun settingsSectionTag(section: SettingsSection): String = "settings-section-${section.name}"
const val SETTINGS_SEARCH_TAG: String = "settings-search"

/**
 * Settings: a list of sections beside the one that is open, or before it on a phone, with a box
 * that finds a setting by name.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenStats: () -> Unit = {},
    onOpenMathSamples: () -> Unit = {},
    onOpenPerformance: () -> Unit = {},
    models: () -> RecognitionModelState = { inject() },
    sync: () -> SyncService = { inject() },
    backup: () -> BackupService = { inject() },
) {
    val settings by viewModel.state.collectAsState()
    var section by rememberSaveable { mutableStateOf(SettingsSection.LOOK) }
    // Only a phone has to choose between the list and a section.
    var inside by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val open: (SettingsSection) -> Unit = { section = it; inside = true }

    Surface(color = appColors.ground, contentColor = MaterialTheme.colorScheme.onSurface) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            if (maxWidth >= TWO_PARTS_FROM) {
                Row(Modifier.fillMaxSize()) {
                    Sections(section, query, { query = it }, open, onBack, Modifier.width(272.dp).fillMaxHeight())
                    SectionPage(section, settings, viewModel::update, onOpenStats, onOpenMathSamples, onOpenPerformance, models, sync, backup, onBack = null, Modifier.weight(1f))
                }
            } else {
                BackHandler(enabled = inside) { inside = false }
                if (inside) {
                    SectionPage(section, settings, viewModel::update, onOpenStats, onOpenMathSamples, onOpenPerformance, models, sync, backup, onBack = { inside = false }, Modifier.fillMaxSize())
                } else {
                    Sections(null, query, { query = it }, open, onBack, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun Sections(
    current: SettingsSection?,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (SettingsSection) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.imePadding().padding(horizontal = 12.dp)) {
        PageTitle(stringResource(Res.string.action_settings), onBack)
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().testTag(SETTINGS_SEARCH_TAG).semantics { contentDescription = appText(Res.string.settings_search) },
            decorationBox = { field ->
                Row(
                    Modifier.clip(CircleShape).background(appColors.card).heightIn(min = 44.dp).padding(start = 14.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AppIcon(Res.drawable.ic_search, null)
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(stringResource(Res.string.settings_search), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        field()
                    }
                    if (query.isNotEmpty()) IconAction(Res.drawable.ic_close, stringResource(Res.string.settings_search_clear), { onQuery("") }, Modifier.size(40.dp))
                }
            },
        )
        Column(Modifier.padding(top = 10.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (query.isBlank()) {
                for (section in shownSections()) SectionLine(section, section == current) { onOpen(section) }
            } else {
                val found = findSettings(query)
                if (found.isEmpty()) {
                    Text(stringResource(Res.string.settings_search_none), Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for (entry in found) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .selectable(selected = false, role = Role.Button, onClick = { onOpen(entry.section) })
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(stringResource(entry.title), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(entry.section.label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLine(section: SettingsSection, current: Boolean, onOpen: () -> Unit) {
    val content = if (current) appColors.onSelected else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(settingsSectionTag(section))
            .clip(RoundedCornerShape(14.dp))
            .background(if (current) appColors.selected else Color.Transparent)
            .selectable(selected = current, role = Role.Tab, onClick = onOpen)
            .heightIn(min = 44.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(section.icon, null, tint = if (current) content else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(section.label), color = content, style = MaterialTheme.typography.bodyLarge, fontWeight = if (current) FontWeight.SemiBold else null)
    }
}

@Composable
private fun PageTitle(text: String, onBack: (() -> Unit)?) = Row(
    Modifier.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    if (onBack != null) IconAction(Res.drawable.ic_arrow_back, stringResource(Res.string.action_back), onBack)
    Text(
        text, Modifier.padding(start = if (onBack == null) 12.dp else 0.dp).semantics { heading() },
        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun SectionPage(
    section: SettingsSection,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onOpenStats: () -> Unit,
    onOpenMathSamples: () -> Unit,
    onOpenPerformance: () -> Unit,
    models: () -> RecognitionModelState,
    sync: () -> SyncService,
    backup: () -> BackupService,
    onBack: (() -> Unit)?,
    modifier: Modifier,
) {
    // Each section has its own place in its own scroll.
    androidx.compose.runtime.key(section) {
        Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 760.dp).padding(bottom = 32.dp)) {
                PageTitle(stringResource(section.label), onBack)
                SectionContent(section, settings, update, onOpenStats, onOpenMathSamples, onOpenPerformance, models, sync, backup)
            }
        }
    }
}

/** Which language the app speaks. Whatever `locales_config.xml` lists is offered, under its own name. */
@Composable
private fun LanguageRow() {
    val languages = rememberLanguageChoice() ?: return
    ChoiceRow(
        stringResource(Res.string.settings_language),
        listOf(null to stringResource(Res.string.language_system)) + languages.offered.map { it to languages.ownName(it) },
        languages.chosen, languages::choose,
        detail = stringResource(Res.string.settings_language_detail),
    )
}

/** One section's settings. Apart from the screen so that a test can go through them all. */
@Composable
internal fun ColumnScope.SectionContent(
    section: SettingsSection,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    onOpenStats: () -> Unit,
    onOpenMathSamples: () -> Unit,
    onOpenPerformance: () -> Unit,
    models: () -> RecognitionModelState,
    sync: () -> SyncService,
    backup: () -> BackupService,
) {
    when (section) {
        SettingsSection.LOOK -> CardGroup {
            LanguageRow()
            RowLine()
            ChoiceRow(
                stringResource(Res.string.settings_theme),
                listOf(
                    ThemeMode.FOLLOW_SYSTEM to stringResource(Res.string.theme_system),
                    ThemeMode.LIGHT to stringResource(Res.string.theme_light),
                    ThemeMode.DARK to stringResource(Res.string.theme_dark),
                ),
                settings.themeMode, { mode -> update { it.copy(themeMode = mode) } },
            )
            // Material You only exists from Android 12. Showing a switch that does nothing would
            // be worse than not showing it.
            if (Features.systemColours) {
                RowLine()
                SwitchRow(
                    stringResource(Res.string.settings_dynamic_colour), settings.dynamicColor,
                    { value -> update { it.copy(dynamicColor = value) } }, detail = stringResource(Res.string.settings_dynamic_colour_detail),
                )
            }
            RowLine()
            TextColourRow(settings.textColor) { colour -> update { it.copy(textColor = colour) } }
            RowLine()
            SwitchRow(
                stringResource(Res.string.settings_density), settings.uiDensity == UiDensity.COMPACT,
                { compact -> update { it.copy(uiDensity = if (compact) UiDensity.COMPACT else UiDensity.COMFORTABLE) } },
                detail = stringResource(Res.string.settings_density_detail),
            )
            RowLine()
            SwitchRow(
                stringResource(Res.string.settings_invert_paper), settings.invertPaperInDarkTheme,
                { value -> update { it.copy(invertPaperInDarkTheme = value) } }, detail = stringResource(Res.string.settings_invert_paper_detail),
            )
            if (Features.fullscreen) {
                RowLine()
                SwitchRow(
                    stringResource(Res.string.settings_fullscreen), settings.fullscreen,
                    { value -> update { it.copy(fullscreen = value) } }, detail = stringResource(Res.string.settings_fullscreen_detail),
                )
            }
        }

        SettingsSection.LIBRARY -> LibrarySettings(settings, update)

        SettingsSection.DRAWING -> CardGroup {
            SwitchRow(
                stringResource(Res.string.settings_low_latency_ink), settings.lowLatencyInk,
                { value -> update { it.copy(lowLatencyInk = value) } }, detail = stringResource(Res.string.settings_low_latency_ink_detail),
            )
            RowLine()
            SwitchRow(
                stringResource(Res.string.draw_ahead), settings.drawAheadOfPen, { value -> update { it.copy(drawAheadOfPen = value) } },
                detail = stringResource(Res.string.draw_ahead_detail),
            )
            RowLine()
            SwitchRow(
                stringResource(Res.string.shape_snap), settings.shapeSnapEnabled, { value -> update { it.copy(shapeSnapEnabled = value) } },
                detail = stringResource(Res.string.shape_snap_detail),
            )
            LabelledSlider(
                stringResource(Res.string.shape_hold), stringResource(Res.string.milliseconds, settings.shapeSnapHoldMillis), settings.shapeSnapHoldMillis.toFloat(),
                { value -> update { it.copy(shapeSnapHoldMillis = value.toLong()) } }, 250f..1_500f, steps = 4, enabled = settings.shapeSnapEnabled,
            )
            if (settings.shapeSnapEnabled) SwitchRow(
                stringResource(Res.string.shape_adjust), settings.shapeAdjust, { value -> update { it.copy(shapeAdjust = value) } },
                detail = stringResource(Res.string.shape_adjust_detail),
            )
            RowLine()
            SwitchRow(
                stringResource(Res.string.simplify_ink), settings.simplifyDistantInk, { value -> update { it.copy(simplifyDistantInk = value) } },
                detail = stringResource(Res.string.simplify_ink_detail),
            )
        }

        SettingsSection.GESTURES -> CardGroup {
            if (Features.pencil) {
                PencilSettingsSection(settings.stylus) { updated -> update { it.copy(stylus = updated) } }
                RowLine()
            }
            GestureSettingsSection(settings.gestures) { updated -> update { it.copy(gestures = updated) } }
        }

        SettingsSection.NEW_NOTES -> CardGroup {
            ChoiceRow(
                stringResource(Res.string.new_note_canvas),
                CanvasMode.entries.map { mode ->
                    mode to stringResource(
                        when (mode) {
                            CanvasMode.PAGED -> Res.string.canvas_paged
                            CanvasMode.INFINITE_SCROLL -> Res.string.canvas_infinite_scroll
                            CanvasMode.INFINITE_CANVAS -> Res.string.canvas_infinite_canvas
                        },
                    )
                },
                settings.defaultCanvasMode, { mode -> update { it.copy(defaultCanvasMode = mode) } },
            )
            RowLine()
            ChoiceRow(
                stringResource(Res.string.new_note_paper), PaperFormat.entries.map { it to it.name.lowercase().replaceFirstChar(Char::uppercase) },
                settings.defaultPageSize.format ?: PaperFormat.A4, { format -> update { it.copy(defaultPageSize = PageSize.of(format)) } },
            )
            RowLine()
            ChoiceRow(
                stringResource(Res.string.new_note_background), BackgroundPattern.entries.map { it to it.readableName() },
                settings.defaultBackground.pattern, { pattern -> update { it.copy(defaultBackground = it.defaultBackground.copy(pattern = pattern)) } },
            )
            RowLine()
            SettingRow(stringResource(Res.string.paper_colour), below = {
                PaperColourChoice(
                    settings.defaultBackground.paperColor,
                    { color -> update { it.copy(defaultBackground = it.defaultBackground.withPaperColor(color)) } }, settleMillis = 300,
                )
            })
        }

        SettingsSection.HANDWRITING -> CardGroup {
            if (Features.handwriting) {
                RecognitionSection(
                    automatic = !settings.readHandwritingOnlyWhenAsked,
                    language = settings.recognitionLanguage,
                    models = remember { models() },
                    onOnlyWhenAsked = { value -> update { it.copy(readHandwritingOnlyWhenAsked = value) } },
                    onLanguage = { tag -> update { it.copy(recognitionLanguage = tag) } },
                )
                RowLine()
            }
            for (use in listOf(AngleUse.ELSEWHERE, AngleUse.CALCULUS)) {
                AngleChoice(use, settings.angles, { unit -> update { it.copy(angles = it.angles.with(use, unit)) } }, Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                RowLine()
            }
            MenuRow(
                stringResource(Res.string.maths_samples), onOpenMathSamples, Modifier.testTag("settings-open-math-samples"),
                icon = Res.drawable.ic_calculate, trailing = Res.drawable.ic_keyboard_arrow_right,
            )
            Text(
                stringResource(Res.string.maths_samples_about), Modifier.padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsSection.ASSISTANT -> CardGroup { com.example.noteapp.ui.assistant.LocalAssistant.current?.let { com.example.noteapp.ui.assistant.AssistantSettings(it) } }

        SettingsSection.TIME -> CardGroup {
            MenuRow(
                stringResource(Res.string.time_on_notes), onOpenStats, Modifier.testTag("settings-open-stats"),
                icon = Res.drawable.ic_timer, trailing = Res.drawable.ic_keyboard_arrow_right,
            )
        }

        SettingsSection.SYNC -> CardGroup {
            SyncSection(remember { sync() }, settings.sync.network) { chosen -> update { it.copy(sync = it.sync.copy(network = chosen)) } }
            RowLine()
            BackupSection(remember { backup() })
            RowLine()
            com.example.noteapp.ui.together.TogetherSettings()
        }

        SettingsSection.LOCK -> CardGroup { LockSection() }

        SettingsSection.STORAGE -> CardGroup {
            StorageSection()
            RowLine()
            SwitchRow(
                stringResource(Res.string.storage_copies), settings.keepInknoteCopies, { value -> update { it.copy(keepInknoteCopies = value) } },
                detail = stringResource(Res.string.storage_copies_detail),
            )
        }

        SettingsSection.ABOUT -> CardGroup {
            var taps by remember { mutableIntStateOf(0) }
            // Not a button to look at or to be read out: nobody needs it who has not been told of it.
            val hidden = Modifier.testTag("settings-version").pointerInput(Unit) {
                detectTapGestures { if (++taps == TAPS_TO_PERFORMANCE && Features.speedTest) { taps = 0; onOpenPerformance() } }
            }
            SettingRow(stringResource(Res.string.version), hidden, detail = stringResource(Res.string.settings_about_detail, AppInfo.VERSION, AppInfo.FORMAT_VERSION))
            RowLine()
            SettingRow(stringResource(Res.string.maths_data), detail = stringResource(Res.string.maths_data_notice))
        }
    }
}

@Composable
private fun LibrarySettings(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val previews = settings.previews
    fun change(edit: PreviewSettings.() -> PreviewSettings) = update { it.copy(previews = it.previews.edit()) }
    CardGroup {
        val dark = LocalIsDarkTheme.current && settings.invertPaperInDarkTheme && !previews.alwaysLight
        SampleRow(stringResource(Res.string.sample_note_1), stringResource(Res.string.sample_note_1_detail), previews, dark)
        SampleRow(stringResource(Res.string.sample_note_2), stringResource(Res.string.sample_note_2_detail), previews, dark)
    }
    GroupHeading(stringResource(Res.string.library_title))
    CardGroup {
        ChoiceRow(
            stringResource(Res.string.preview_size), listOf(PreviewSize.OFF to stringResource(Res.string.off), PreviewSize.SMALL to stringResource(Res.string.size_small), PreviewSize.LARGE to stringResource(Res.string.size_large)),
            previews.size, { change { copy(size = it) } },
        )
        RowLine()
        ChoiceRow(
            stringResource(Res.string.preview_page), listOf(PreviewPage.FIRST to stringResource(Res.string.preview_page_first), PreviewPage.LAST_VIEWED to stringResource(Res.string.preview_page_last), PreviewPage.CHOSEN to stringResource(Res.string.preview_page_chosen)),
            previews.page, { change { copy(page = it) } }, detail = stringResource(Res.string.preview_page_detail),
        )
        RowLine()
        ChoiceRow(stringResource(Res.string.preview_shape), listOf(PreviewShape.PAGE to stringResource(Res.string.page), PreviewShape.SQUARE to stringResource(Res.string.square)), previews.shape, { change { copy(shape = it) } })
        RowLine()
        ChoiceRow(stringResource(Res.string.preview_paper), listOf(false to stringResource(Res.string.preview_paper_note), true to stringResource(Res.string.preview_paper_light)), previews.alwaysLight, { change { copy(alwaysLight = it) } })
        RowLine()
        SwitchRow(
            stringResource(Res.string.folders_first), settings.foldersFirst, { value -> update { it.copy(foldersFirst = value) } },
            detail = stringResource(Res.string.folders_first_detail),
        )
    }
    GroupHeading(stringResource(Res.string.settings_inside_note))
    CardGroup {
        ChoiceRow(
            stringResource(Res.string.sidebar_size), listOf(SidebarSize.SMALL to stringResource(Res.string.size_small), SidebarSize.MEDIUM to stringResource(Res.string.size_medium), SidebarSize.LARGE to stringResource(Res.string.size_large)),
            previews.sidebarSize, { change { copy(sidebarSize = it) } },
        )
        RowLine()
        SwitchRow(stringResource(Res.string.sidebar_two_columns), previews.sidebarTwoColumns, { change { copy(sidebarTwoColumns = it) } })
        RowLine()
        SwitchRow(stringResource(Res.string.sidebar_numbers), previews.pageNumbers, { change { copy(pageNumbers = it) } }, detail = stringResource(Res.string.sidebar_numbers_detail))
    }
}

/** A made-up note, to show what the settings under it do. */
@Composable
private fun SampleRow(title: String, detail: String, previews: PreviewSettings, dark: Boolean) = Row(
    Modifier.fillMaxWidth().padding(vertical = 7.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    if (previews.size != PreviewSize.OFF) {
        val shape = RoundedCornerShape(5.dp)
        val ink = if (dark) Color(0xFFE3E2E6) else Color(0xFF1F3048)
        Canvas(
            Modifier.size(previewSize(previews)).clip(shape).background(if (dark) Color.Black else Color.White)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            val gap = size.width * 0.16f
            var y = gap * 1.2f
            var line = 0
            while (y < size.height - gap / 2) {
                drawLine(ink, Offset(gap, y), Offset(size.width * SAMPLE_LINES[line++ % SAMPLE_LINES.size], y), size.width * 0.035f, StrokeCap.Round)
                y += gap
            }
        }
    }
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A setting with a few answers: beside its name where they fit, or under it. */
@Composable
internal fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, detail: String? = null) {
    BoxWithConstraints {
        val beside = maxWidth >= 520.dp && options.sumOf { it.second.length + 5 } <= 48
        val pills = @Composable { ChoicePills(options, selected, onSelect) }
        SettingRow(title, detail = detail, below = if (beside) null else pills, control = if (beside) ({ pills() }) else null)
    }
}

/** Shared with the new-note dialog, so one pattern is never named two different things. */
fun BackgroundPattern.readableName(): String = when (this) {
    BackgroundPattern.BLANK -> appText(Res.string.pattern_blank)
    BackgroundPattern.LINED -> appText(Res.string.pattern_lined)
    BackgroundPattern.DOTTED -> appText(Res.string.pattern_dotted)
    BackgroundPattern.GRID -> appText(Res.string.pattern_grid)
    BackgroundPattern.GRAPH -> appText(Res.string.pattern_graph)
    BackgroundPattern.CORNELL -> appText(Res.string.pattern_cornell)
    BackgroundPattern.ISOMETRIC_DOTS -> appText(Res.string.pattern_isometric)
    BackgroundPattern.MUSIC_STAFF -> appText(Res.string.pattern_music)
}

private val TWO_PARTS_FROM = 700.dp
private val SAMPLE_LINES = listOf(0.6f, 0.84f, 0.84f, 0.7f, 0.84f, 0.5f)

/** Taps on the version that open the performance test. */
private const val TAPS_TO_PERFORMANCE = 7
