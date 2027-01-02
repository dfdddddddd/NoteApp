package com.example.noteapp.ui.help

import com.example.noteapp.core.search.SearchText
import com.example.noteapp.language.appText
import com.example.noteapp.platform.Features
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.settings.SettingsSection
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

/** What the help is sorted into, in the order it is listed. */
enum class GuideFolder(val label: StringResource, val about: StringResource, val icon: DrawableResource) {
    FIRST(Res.string.guide_in_first, Res.string.guide_in_first_about, Res.drawable.ic_home),
    WRITE(Res.string.guide_in_write, Res.string.guide_in_write_about, Res.drawable.ic_draw),
    FILL(Res.string.guide_in_fill, Res.string.guide_in_fill_about, Res.drawable.ic_add_photo_alternate),
    LIBRARY(Res.string.guide_in_library, Res.string.guide_in_library_about, Res.drawable.ic_folder),
    TOGETHER(Res.string.guide_in_together, Res.string.guide_in_together_about, Res.drawable.ic_group),
    SAFE(Res.string.guide_in_safe, Res.string.guide_in_safe_about, Res.drawable.ic_sync),
    MORE(Res.string.guide_in_more, Res.string.guide_in_more_about, Res.drawable.ic_auto_awesome),
}

/** A text with the names of the app's own buttons put in, so that they are called what they are called. */
class Say(val text: StringResource, vararg val with: StringResource)

/**
 * One thing explained: what it is, the steps to it, and a picture.
 *
 * @property words other words a person could look for it by.
 * @property opens the part of the settings it is about.
 * @property isHere false on a system that cannot do it.
 */
class GuideArticle(
    val id: String, val folder: GuideFolder, val title: StringResource, val picture: GuidePicture, val about: Say, val steps: List<Say>,
    val words: StringResource, val opens: SettingsSection? = null, val isHere: () -> Boolean = { true },
)

class TourPage(val title: StringResource, val text: Say, val picture: GuidePicture)

/** What somebody sees who starts the app for the first time. */
val TOUR: List<TourPage> = listOf(
    TourPage(Res.string.tour_welcome_title, Say(Res.string.tour_welcome), GuidePicture.WELCOME),
    TourPage(Res.string.tour_pens_title, Say(Res.string.tour_pens), GuidePicture.PENS),
    TourPage(Res.string.tour_insert_title, Say(Res.string.tour_insert, Res.string.action_insert), GuidePicture.INSERT),
    TourPage(Res.string.tour_library_title, Say(Res.string.tour_library), GuidePicture.FOLDERS),
    TourPage(Res.string.tour_sync_title, Say(Res.string.tour_sync), GuidePicture.CLOUD),
    TourPage(Res.string.tour_together_title, Say(Res.string.tour_together), GuidePicture.HOST),
    TourPage(Res.string.tour_help_title, Say(Res.string.tour_help, Res.string.guide_title), GuidePicture.SEARCH_HELP),
)

fun guideArticles(): List<GuideArticle> = ARTICLES.filter { it.isHere() }

/**
 * The articles that have every word of [query] in them, those first that are called that, then those it is
 * another word for. Accents do not matter, and neither does the order. Where nothing has the words as they are, their
 * endings are left out: Czech has many, and *smazaná poznámka* is to find *smazanou poznámku*.
 */
fun findInGuide(query: String): List<GuideArticle> {
    val wanted = SearchText.fold(query.trim()).folded.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (wanted.isEmpty()) return emptyList()
    return findWords(wanted).ifEmpty { findWords(wanted.map { if (it.length > 5) it.dropLast(2) else it }) }
}

private fun findWords(wanted: List<String>): List<GuideArticle> {
    fun says(text: String) = SearchText.fold(text).folded.let { all -> wanted.all { it in all } }
    return guideArticles().mapNotNull { article ->
        val title = appText(article.title)
        val names = "$title ${appText(article.words)} ${appText(article.folder.label)}"
        val rank = when {
            says(title) -> 0
            says(names) -> 1
            says(names + " " + (listOf(article.about) + article.steps).joinToString(" ") { it.plain() }) -> 2
            else -> return@mapNotNull null
        }
        rank to article
    }.sortedBy { it.first }.map { it.second }
}

internal fun Say.plain(): String = appText(text, *with.map { appText(it) }.toTypedArray())

internal val ARTICLES: List<GuideArticle> = listOf(
    GuideArticle(
        "note", GuideFolder.FIRST, Res.string.guide_how_note, GuidePicture.NEW_NOTE,
        Say(Res.string.guide_how_note_about),
        listOf(
            Say(Res.string.guide_how_note_1, Res.string.action_new_note),
            Say(Res.string.guide_how_note_2, Res.string.action_create),
            Say(Res.string.guide_how_note_3),
        ),
        Res.string.words_guide_how_note,
    ),
    GuideArticle(
        "move", GuideFolder.FIRST, Res.string.guide_how_move, GuidePicture.ZOOM,
        Say(Res.string.guide_how_move_about),
        listOf(
            Say(Res.string.guide_how_move_1),
            Say(Res.string.guide_how_move_2),
            Say(Res.string.guide_how_move_3),
            Say(Res.string.guide_how_move_4, Res.string.action_add_page),
        ),
        Res.string.words_guide_how_move,
    ),
    GuideArticle(
        "tabs", GuideFolder.FIRST, Res.string.guide_how_tabs, GuidePicture.TABS,
        Say(Res.string.guide_how_tabs_about),
        listOf(
            Say(Res.string.guide_how_tabs_1),
            Say(Res.string.guide_how_tabs_2, Res.string.action_pane_options),
            Say(Res.string.guide_how_tabs_3, Res.string.action_split_beside, Res.string.action_split_below),
        ),
        Res.string.words_guide_how_tabs,
    ),
    GuideArticle(
        "look", GuideFolder.FIRST, Res.string.guide_how_look, GuidePicture.LOOK,
        Say(Res.string.guide_how_look_about),
        listOf(
            Say(Res.string.guide_how_look_1, Res.string.action_settings, Res.string.section_look),
            Say(Res.string.guide_how_look_2),
            Say(Res.string.guide_how_look_3),
        ),
        Res.string.words_guide_how_look, opens = SettingsSection.LOOK,
    ),
    GuideArticle(
        "pens", GuideFolder.WRITE, Res.string.guide_how_pens, GuidePicture.PENS,
        Say(Res.string.guide_how_pens_about),
        listOf(
            Say(Res.string.guide_how_pens_1),
            Say(Res.string.guide_how_pens_2),
            Say(Res.string.guide_how_pens_3),
        ),
        Res.string.words_guide_how_pens,
    ),
    GuideArticle(
        "erase", GuideFolder.WRITE, Res.string.guide_how_erase, GuidePicture.ERASE,
        Say(Res.string.guide_how_erase_about),
        listOf(
            Say(Res.string.guide_how_erase_1, Res.string.tool_eraser),
            Say(Res.string.guide_how_erase_2, Res.string.eraser_whole, Res.string.eraser_partial, Res.string.eraser_circle),
            Say(Res.string.guide_how_erase_3, Res.string.action_undo),
        ),
        Res.string.words_guide_how_erase,
    ),
    GuideArticle(
        "shapes", GuideFolder.WRITE, Res.string.guide_how_shapes, GuidePicture.SHAPES,
        Say(Res.string.guide_how_shapes_about),
        listOf(
            Say(Res.string.guide_how_shapes_1),
            Say(Res.string.guide_how_shapes_2),
            Say(Res.string.guide_how_shapes_3, Res.string.tool_ruler),
        ),
        Res.string.words_guide_how_shapes, opens = SettingsSection.DRAWING,
    ),
    GuideArticle(
        "select", GuideFolder.WRITE, Res.string.guide_how_select, GuidePicture.SELECT,
        Say(Res.string.guide_how_select_about),
        listOf(
            Say(Res.string.guide_how_select_1, Res.string.tool_lasso),
            Say(Res.string.guide_how_select_2),
            Say(Res.string.guide_how_select_3),
        ),
        Res.string.words_guide_how_select,
    ),
    GuideArticle(
        "tape", GuideFolder.WRITE, Res.string.guide_how_tape, GuidePicture.TAPE,
        Say(Res.string.guide_how_tape_about),
        listOf(
            Say(Res.string.guide_how_tape_1, Res.string.tool_tape),
            Say(Res.string.guide_how_tape_2),
            Say(Res.string.guide_how_tape_3),
        ),
        Res.string.words_guide_how_tape,
    ),
    GuideArticle(
        "text", GuideFolder.FILL, Res.string.guide_how_text, GuidePicture.TEXT,
        Say(Res.string.guide_how_text_about),
        listOf(
            Say(Res.string.guide_how_text_1, Res.string.tool_text),
            Say(Res.string.guide_how_text_2),
            Say(Res.string.guide_how_text_3, Res.string.action_insert, Res.string.insert_text_box),
        ),
        Res.string.words_guide_how_text,
    ),
    GuideArticle(
        "insert", GuideFolder.FILL, Res.string.guide_how_insert, GuidePicture.INSERT,
        Say(Res.string.guide_how_insert_about),
        listOf(
            Say(Res.string.guide_how_insert_1, Res.string.action_insert),
            Say(Res.string.guide_how_insert_2, Res.string.insert_pdf, Res.string.insert_slides, Res.string.insert_sheet),
            Say(Res.string.guide_how_insert_3, Res.string.new_note_from_pdf),
        ),
        Res.string.words_guide_how_insert,
    ),
    GuideArticle(
        "paper", GuideFolder.FILL, Res.string.guide_how_paper, GuidePicture.PAPER,
        Say(Res.string.guide_how_paper_about),
        listOf(
            Say(Res.string.guide_how_paper_1, Res.string.page_setup),
            Say(Res.string.guide_how_paper_2),
            Say(Res.string.guide_how_paper_3, Res.string.action_insert, Res.string.insert_template_page),
        ),
        Res.string.words_guide_how_paper,
    ),
    GuideArticle(
        "canvas", GuideFolder.FILL, Res.string.guide_how_canvas, GuidePicture.CANVASES,
        Say(Res.string.guide_how_canvas_about),
        listOf(
            Say(Res.string.guide_how_canvas_1, Res.string.canvas_paged),
            Say(Res.string.guide_how_canvas_2, Res.string.canvas_infinite_scroll),
            Say(Res.string.guide_how_canvas_3, Res.string.canvas_infinite_canvas),
            Say(Res.string.guide_how_canvas_4, Res.string.note_canvas),
        ),
        Res.string.words_guide_how_canvas, opens = SettingsSection.NEW_NOTES,
    ),
    GuideArticle(
        "folders", GuideFolder.LIBRARY, Res.string.guide_how_folders, GuidePicture.FOLDERS,
        Say(Res.string.guide_how_folders_about),
        listOf(
            Say(Res.string.guide_how_folders_1, Res.string.library_folders),
            Say(Res.string.guide_how_folders_2, Res.string.action_move_to_folder),
            Say(Res.string.guide_how_folders_3, Res.string.folder_look),
        ),
        Res.string.words_guide_how_folders,
    ),
    GuideArticle(
        "search", GuideFolder.LIBRARY, Res.string.guide_how_search, GuidePicture.SEARCH,
        Say(Res.string.guide_how_search_about),
        listOf(
            Say(Res.string.guide_how_search_1),
            Say(Res.string.guide_how_search_2),
            Say(Res.string.guide_how_search_3, Res.string.find_in_note),
        ),
        Res.string.words_guide_how_search,
    ),
    GuideArticle(
        "trash", GuideFolder.LIBRARY, Res.string.guide_how_trash, GuidePicture.TRASH,
        Say(Res.string.guide_how_trash_about),
        listOf(
            Say(Res.string.guide_how_trash_1, Res.string.library_trash),
            Say(Res.string.guide_how_trash_2, Res.string.action_restore),
            Say(Res.string.guide_how_trash_3, Res.string.action_undo, Res.string.history_title),
        ),
        Res.string.words_guide_how_trash,
    ),
    GuideArticle(
        "host", GuideFolder.TOGETHER, Res.string.guide_how_host, GuidePicture.HOST,
        Say(Res.string.guide_how_host_about),
        listOf(
            Say(Res.string.guide_how_host_1),
            Say(Res.string.guide_how_host_2, Res.string.together_write),
            Say(Res.string.guide_how_host_3, Res.string.together_host),
            Say(Res.string.guide_how_host_4, Res.string.together_copy),
            Say(Res.string.guide_how_host_5),
        ),
        Res.string.words_guide_how_host,
    ),
    GuideArticle(
        "join", GuideFolder.TOGETHER, Res.string.guide_how_join, GuidePicture.JOIN,
        Say(Res.string.guide_how_join_about),
        listOf(
            Say(Res.string.guide_how_join_1, Res.string.together_join),
            Say(Res.string.guide_how_join_2),
            Say(Res.string.guide_how_join_3),
            Say(Res.string.guide_how_join_4),
        ),
        Res.string.words_guide_how_join,
    ),
    GuideArticle(
        "server", GuideFolder.TOGETHER, Res.string.guide_how_server, GuidePicture.SERVER,
        Say(Res.string.guide_how_server_about),
        listOf(
            Say(Res.string.guide_how_server_1, Res.string.action_settings, Res.string.section_sync, Res.string.together_own_server),
            Say(Res.string.guide_how_server_2),
            Say(Res.string.guide_how_server_3, Res.string.together_write, Res.string.together_use_server),
            Say(Res.string.guide_how_server_4),
        ),
        Res.string.words_guide_how_server, opens = SettingsSection.SYNC,
    ),
    GuideArticle(
        "internet", GuideFolder.TOGETHER, Res.string.guide_how_internet, GuidePicture.INTERNET,
        Say(Res.string.guide_how_internet_about),
        listOf(
            Say(Res.string.guide_how_internet_1, Res.string.internet_server),
            Say(Res.string.guide_how_internet_2),
        ),
        Res.string.words_guide_how_internet,
    ),
    GuideArticle(
        "devices", GuideFolder.TOGETHER, Res.string.guide_how_devices, GuidePicture.DEVICES,
        Say(Res.string.guide_how_devices_about),
        listOf(
            Say(Res.string.guide_how_devices_1, Res.string.action_settings, Res.string.section_sync, Res.string.devices_title),
            Say(Res.string.guide_how_devices_2, Res.string.devices_add),
            Say(Res.string.guide_how_devices_3, Res.string.together_write),
            Say(Res.string.guide_how_devices_4),
        ),
        Res.string.words_guide_how_devices, opens = SettingsSection.SYNC,
    ),
    GuideArticle(
        "sync", GuideFolder.SAFE, Res.string.guide_how_sync, GuidePicture.CLOUD,
        Say(Res.string.guide_how_sync_about),
        listOf(
            Say(Res.string.guide_how_sync_1, Res.string.action_settings, Res.string.section_sync),
            Say(Res.string.guide_how_sync_2),
            Say(Res.string.guide_how_sync_3),
            Say(Res.string.guide_how_sync_4, Res.string.sync_now),
        ),
        Res.string.words_guide_how_sync, opens = SettingsSection.SYNC, isHere = { Features.sync },
    ),
    GuideArticle(
        "nas", GuideFolder.SAFE, Res.string.guide_how_nas, GuidePicture.NAS,
        Say(Res.string.guide_how_nas_about),
        listOf(
            Say(Res.string.guide_how_nas_1),
            Say(Res.string.guide_how_nas_2, Res.string.action_settings, Res.string.section_sync, Res.string.sync_nas),
            Say(Res.string.guide_how_nas_3, Res.string.sync_nas_connect),
        ),
        Res.string.words_guide_how_nas, opens = SettingsSection.SYNC, isHere = { Features.sync },
    ),
    GuideArticle(
        "lock", GuideFolder.SAFE, Res.string.guide_how_lock, GuidePicture.LOCK,
        Say(Res.string.guide_how_lock_about),
        listOf(
            Say(Res.string.guide_how_lock_1, Res.string.lock_note),
            Say(Res.string.guide_how_lock_2),
            Say(Res.string.guide_how_lock_3),
        ),
        Res.string.words_guide_how_lock, opens = SettingsSection.LOCK,
    ),
    GuideArticle(
        "history", GuideFolder.SAFE, Res.string.guide_how_history, GuidePicture.HISTORY,
        Say(Res.string.guide_how_history_about),
        listOf(
            Say(Res.string.guide_how_history_1, Res.string.history_title),
            Say(Res.string.guide_how_history_2),
            Say(Res.string.guide_how_history_3, Res.string.history_restore, Res.string.history_copy),
        ),
        Res.string.words_guide_how_history,
    ),
    GuideArticle(
        "export", GuideFolder.MORE, Res.string.guide_how_export, GuidePicture.EXPORT,
        Say(Res.string.guide_how_export_about),
        listOf(
            Say(Res.string.guide_how_export_1, Res.string.note_export_share, Res.string.note_export_as),
            Say(Res.string.guide_how_export_2),
            Say(Res.string.guide_how_export_3, Res.string.library_select, Res.string.action_export_short),
        ),
        Res.string.words_guide_how_export,
    ),
    GuideArticle(
        "read", GuideFolder.MORE, Res.string.guide_how_read, GuidePicture.READ,
        Say(Res.string.guide_how_read_about),
        listOf(
            Say(Res.string.guide_how_read_1, Res.string.action_settings, Res.string.section_handwriting),
            Say(Res.string.guide_how_read_2, Res.string.tool_lasso),
            Say(Res.string.guide_how_read_3, Res.string.typing_menu),
        ),
        Res.string.words_guide_how_read, opens = SettingsSection.HANDWRITING, isHere = { Features.handwriting },
    ),
    GuideArticle(
        "maths", GuideFolder.MORE, Res.string.guide_how_maths, GuidePicture.MATHS,
        Say(Res.string.guide_how_maths_about),
        listOf(
            Say(Res.string.guide_how_maths_1),
            Say(Res.string.guide_how_maths_2, Res.string.tool_lasso, Res.string.maths_read),
            Say(Res.string.guide_how_maths_3, Res.string.maths_check),
        ),
        Res.string.words_guide_how_maths,
    ),
    GuideArticle(
        "audio", GuideFolder.MORE, Res.string.guide_how_audio, GuidePicture.AUDIO,
        Say(Res.string.guide_how_audio_about),
        listOf(
            Say(Res.string.guide_how_audio_1, Res.string.note_record),
            Say(Res.string.guide_how_audio_2, Res.string.note_stop_recording),
            Say(Res.string.guide_how_audio_3),
        ),
        Res.string.words_guide_how_audio, isHere = { Features.recording },
    ),
    GuideArticle(
        "ai", GuideFolder.MORE, Res.string.guide_how_ai, GuidePicture.AI,
        Say(Res.string.guide_how_ai_about),
        listOf(
            Say(Res.string.guide_how_ai_1, Res.string.action_settings, Res.string.section_assistant),
            Say(Res.string.guide_how_ai_2, Res.string.help_open),
            Say(Res.string.guide_how_ai_3, Res.string.assistant_menu),
        ),
        Res.string.words_guide_how_ai, opens = SettingsSection.ASSISTANT,
    ),
)
