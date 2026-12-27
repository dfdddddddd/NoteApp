package com.example.noteapp.language

import com.example.noteapp.core.doc.PaperChoice
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.PageRange
import com.example.noteapp.core.library.NoteEntry
import com.example.noteapp.core.template.PageTemplate
import com.example.noteapp.core.template.TemplateText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import org.jetbrains.compose.resources.StringResource

// The shared core names a few things in English, because it has no resources. This is where those get
// the app's language. LanguagesTest goes through all of them.

/** The note's title, or what an untitled one is called. */
fun NoteEntry.shownTitle(): String = displayTitle(appText(Res.string.untitled_note))

fun ExportFormat.nameRes(): StringResource = when (this) {
    ExportFormat.PDF -> Res.string.insert_pdf
    ExportFormat.PNG -> Res.string.format_png
    ExportFormat.JPEG -> Res.string.format_jpeg
    ExportFormat.DOCX -> Res.string.format_docx
    ExportFormat.TXT -> Res.string.format_txt
}

/** The name on the swatch. A colour added to the core without one here keeps its English name. */
fun PaperChoice.shownName(): String = PAPER_NAMES[name]?.let { appText(it) } ?: name

/** What is wrong with the pages that were typed. */
fun PageRange.Result.Invalid.message(): String = when (problem) {
    PageRange.Problem.NO_PAGES -> appText(Res.string.range_no_pages)
    PageRange.Problem.EMPTY -> appText(Res.string.range_empty)
    PageRange.Problem.NOT_A_PAGE -> appText(Res.string.range_not_a_page, part)
    PageRange.Problem.NO_SUCH_PAGE -> appText(Res.string.range_no_such_page, part)
    PageRange.Problem.NOT_A_RANGE -> appText(Res.string.range_not_a_range, part)
    PageRange.Problem.BACKWARDS -> appText(Res.string.range_backwards, part)
}

/** A template that came with the app, its name and its starter text in the app's language. */
fun PageTemplate.inAppLanguage(): PageTemplate {
    if (!isBuiltIn) return this
    fun word(text: String) = TEMPLATE_WORDS[text]?.let { appText(it) } ?: text
    return copy(
        name = word(name),
        description = word(description),
        texts = texts.map { box: TemplateText -> box.copy(paragraphs = box.paragraphs.map { it.copy(text = word(it.text)) }) },
    )
}

internal val PAPER_NAMES: Map<String, StringResource> = mapOf(
    "White" to Res.string.paper_white,
    "Ivory" to Res.string.paper_ivory,
    "Cream" to Res.string.paper_cream,
    "Yellow" to Res.string.colour_yellow,
    "Peach" to Res.string.paper_peach,
    "Pink" to Res.string.paper_pink,
    "Lavender" to Res.string.paper_lavender,
    "Blue" to Res.string.colour_blue,
    "Mint" to Res.string.paper_mint,
    "Grey" to Res.string.colour_grey,
    "Kraft" to Res.string.paper_kraft,
    "Charcoal" to Res.string.paper_charcoal,
    "Navy" to Res.string.paper_navy,
    "Blackboard" to Res.string.paper_blackboard,
    "Black" to Res.string.paper_black,
)

internal val TEMPLATE_WORDS: Map<String, StringResource> = mapOf(
    "Blank" to Res.string.template_blank,
    "Plain white paper." to Res.string.template_blank_detail,
    "Lined" to Res.string.template_lined,
    "Ruled lines, 7 mm apart, with a margin." to Res.string.template_lined_detail,
    "Grid" to Res.string.template_grid,
    "Squares, 5 mm." to Res.string.template_grid_detail,
    "Dot grid" to Res.string.template_dots,
    "Dots, 5 mm apart." to Res.string.template_dots_detail,
    "Graph paper" to Res.string.template_graph,
    "Squares with a heavier line every fifth." to Res.string.template_graph_detail,
    "Cornell notes" to Res.string.template_cornell,
    "Cue column, notes and a summary strip." to Res.string.template_cornell_detail,
    "Music staves" to Res.string.template_music,
    "Five-line staves." to Res.string.template_music_detail,
    "Weekly planner" to Res.string.template_planner,
    "A title and a box for each day, on dotted paper." to Res.string.template_planner_detail,
    "Checklist" to Res.string.template_checklist,
    "A title and a list of tick boxes." to Res.string.template_checklist_detail,
    "Meeting notes" to Res.string.template_meeting,
    "Date, attendees, agenda, notes and action items." to Res.string.template_meeting_detail,
    "Week of" to Res.string.template_word_week_of,
    "Monday" to Res.string.template_word_monday,
    "Tuesday" to Res.string.template_word_tuesday,
    "Wednesday" to Res.string.template_word_wednesday,
    "Thursday" to Res.string.template_word_thursday,
    "Friday" to Res.string.template_word_friday,
    "Saturday" to Res.string.template_word_saturday,
    "Sunday" to Res.string.template_word_sunday,
    "To do" to Res.string.template_word_to_do,
    "Meeting" to Res.string.template_word_meeting,
    "Date" to Res.string.template_word_date,
    "Attendees" to Res.string.template_word_attendees,
    "Agenda" to Res.string.template_word_agenda,
    "Action items" to Res.string.template_word_action_items,
    "Notes" to Res.string.library_title,
)
