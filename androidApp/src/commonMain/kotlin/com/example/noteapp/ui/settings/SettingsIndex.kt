package com.example.noteapp.ui.settings

import com.example.noteapp.core.search.SearchText
import com.example.noteapp.language.appText
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

/** The parts Settings is divided into, in the order they are listed. */
enum class SettingsSection(val label: StringResource, val icon: DrawableResource) {
    LOOK(Res.string.section_look, Res.drawable.ic_action_palette),
    LIBRARY(Res.string.section_library, Res.drawable.ic_library_books),
    DRAWING(Res.string.section_drawing, Res.drawable.ic_edit),
    GESTURES(Res.string.section_gestures, Res.drawable.ic_gesture),
    NEW_NOTES(Res.string.settings_new_notes, Res.drawable.ic_note_add),
    HANDWRITING(Res.string.section_handwriting, Res.drawable.ic_draw),
    ASSISTANT(Res.string.section_assistant, Res.drawable.ic_auto_awesome),
    TIME(Res.string.section_time, Res.drawable.ic_timer),
    SYNC(Res.string.section_sync, Res.drawable.ic_sync),
    LOCK(Res.string.section_lock, Res.drawable.ic_lock),
    STORAGE(Res.string.section_storage, Res.drawable.ic_hard_drive),
    ABOUT(Res.string.settings_about, Res.drawable.ic_info),
}

/**
 * A setting as the search box knows it: its name on the screen, and other words for it.
 *
 * `SettingsScreenTest` opens every section and looks for every name listed here, so one that is
 * renamed or moved cannot be found by a name it no longer has.
 */
data class SettingEntry(val section: SettingsSection, val title: StringResource, val words: StringResource)

val SETTING_ENTRIES: List<SettingEntry> = listOf(
    SettingEntry(SettingsSection.LOOK, Res.string.settings_language, Res.string.words_language),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_theme, Res.string.words_theme),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_dynamic_colour, Res.string.words_wallpaper),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_text_colour, Res.string.words_text_colour),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_density, Res.string.words_compact),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_invert_paper, Res.string.words_darken),
    SettingEntry(SettingsSection.LOOK, Res.string.settings_fullscreen, Res.string.words_fullscreen),
    SettingEntry(SettingsSection.LIBRARY, Res.string.preview_size, Res.string.words_preview_size),
    SettingEntry(SettingsSection.LIBRARY, Res.string.preview_page, Res.string.words_preview_page),
    SettingEntry(SettingsSection.LIBRARY, Res.string.preview_shape, Res.string.words_preview_shape),
    SettingEntry(SettingsSection.LIBRARY, Res.string.preview_paper, Res.string.words_preview_paper),
    SettingEntry(SettingsSection.LIBRARY, Res.string.folders_first, Res.string.words_folders_first),
    SettingEntry(SettingsSection.LIBRARY, Res.string.sidebar_size, Res.string.words_sidebar_size),
    SettingEntry(SettingsSection.LIBRARY, Res.string.sidebar_two_columns, Res.string.words_sidebar),
    SettingEntry(SettingsSection.LIBRARY, Res.string.sidebar_numbers, Res.string.words_sidebar),
    SettingEntry(SettingsSection.DRAWING, Res.string.settings_low_latency_ink, Res.string.words_low_latency),
    SettingEntry(SettingsSection.DRAWING, Res.string.draw_ahead, Res.string.words_draw_ahead),
    SettingEntry(SettingsSection.DRAWING, Res.string.shape_snap, Res.string.words_shape_snap),
    SettingEntry(SettingsSection.DRAWING, Res.string.shape_hold, Res.string.words_shape_hold),
    SettingEntry(SettingsSection.DRAWING, Res.string.shape_adjust, Res.string.words_shape_adjust),
    SettingEntry(SettingsSection.DRAWING, Res.string.simplify_ink, Res.string.words_simplify),
    SettingEntry(SettingsSection.GESTURES, Res.string.pencil_squeeze, Res.string.words_pencil),
    SettingEntry(SettingsSection.GESTURES, Res.string.pencil_tap, Res.string.words_pencil),
    SettingEntry(SettingsSection.GESTURES, Res.string.pencil_vibration, Res.string.words_pencil),
    SettingEntry(SettingsSection.GESTURES, Res.string.gesture_scribble, Res.string.words_scribble),
    SettingEntry(SettingsSection.GESTURES, Res.string.gesture_double_tap, Res.string.words_double_tap),
    SettingEntry(SettingsSection.NEW_NOTES, Res.string.canvas, Res.string.words_canvas),
    SettingEntry(SettingsSection.NEW_NOTES, Res.string.new_note_paper, Res.string.words_paper),
    SettingEntry(SettingsSection.NEW_NOTES, Res.string.new_note_background, Res.string.words_background),
    SettingEntry(SettingsSection.NEW_NOTES, Res.string.paper_colour, Res.string.words_paper_colour),
    SettingEntry(SettingsSection.HANDWRITING, Res.string.recognition_manual, Res.string.words_recognition),
    SettingEntry(SettingsSection.HANDWRITING, Res.string.recognition_language, Res.string.words_recognition_language),
    SettingEntry(SettingsSection.HANDWRITING, Res.string.angles_elsewhere, Res.string.words_angles),
    SettingEntry(SettingsSection.HANDWRITING, Res.string.angles_in_calculus, Res.string.words_angles),
    SettingEntry(SettingsSection.HANDWRITING, Res.string.maths_samples, Res.string.words_maths_samples),
    SettingEntry(SettingsSection.TIME, Res.string.time_on_notes, Res.string.words_time),
    SettingEntry(SettingsSection.ASSISTANT, Res.string.assistant_who, Res.string.words_assistant),
    SettingEntry(SettingsSection.SYNC, Res.string.sync_service, Res.string.words_sync_service),
    SettingEntry(SettingsSection.SYNC, Res.string.sync_network, Res.string.words_sync_network),
    SettingEntry(SettingsSection.SYNC, Res.string.backup_title, Res.string.words_backup),
    SettingEntry(SettingsSection.SYNC, Res.string.together_title, Res.string.words_together),
    SettingEntry(SettingsSection.LOCK, Res.string.lock_locked_notes, Res.string.words_lock),
    SettingEntry(SettingsSection.STORAGE, Res.string.storage_folder, Res.string.words_storage_folder),
    SettingEntry(SettingsSection.STORAGE, Res.string.storage_copies, Res.string.words_storage_copies),
    SettingEntry(SettingsSection.ABOUT, Res.string.version, Res.string.words_version),
)

/**
 * The settings that have every word of [query] somewhere in their name, other words or section, in
 * the app's language. Accents do not matter: `cestina` finds Čeština.
 */
fun findSettings(query: String): List<SettingEntry> {
    val wanted = SearchText.fold(query.trim()).folded.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (wanted.isEmpty()) return emptyList()
    fun says(text: String) = SearchText.fold(text).folded.let { all -> wanted.all { it in all } }
    return SETTING_ENTRIES
        .filter { it.isHere() }
        .filter { says("${appText(it.title)} ${appText(it.words)} ${appText(it.section.label)}") }
        // What is called that before what is only like it.
        .sortedByDescending { says(appText(it.title)) }
}

/** The sections there is something in on this device. */
fun shownSections(): List<SettingsSection> = SettingsSection.entries.filter { it != SettingsSection.SYNC || Features.sync }

internal fun SettingEntry.isHere(): Boolean = section in shownSections() && when (title) {
    Res.string.settings_dynamic_colour -> Features.systemColours
    Res.string.settings_fullscreen -> Features.fullscreen
    Res.string.recognition_manual, Res.string.recognition_language -> Features.handwriting
    Res.string.sync_network -> Features.mobileData
    Res.string.pencil_squeeze, Res.string.pencil_tap, Res.string.pencil_vibration -> Features.pencil
    else -> true
}
