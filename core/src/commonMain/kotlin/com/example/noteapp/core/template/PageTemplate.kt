package com.example.noteapp.core.template

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.background
import com.example.noteapp.core.doc.pageSize
import com.example.noteapp.core.doc.richParagraphsOf
import com.example.noteapp.core.doc.textBoxesOn
import com.example.noteapp.core.doc.textFrameOf
import com.example.noteapp.core.doc.transformOfObject
import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.text.ListKind
import com.example.noteapp.core.text.ParagraphStyle
import com.example.noteapp.core.text.StyleRole
import kotlinx.serialization.Serializable

/** One paragraph of starter text. Plain text and a paragraph style: no character formatting. */
@Serializable
data class TemplateParagraph(
    val text: String = "",
    val style: ParagraphStyle = ParagraphStyle.BODY,
)

/** A text box a template puts on the page, at a place in points. */
@Serializable
data class TemplateText(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val paragraphs: List<TemplateParagraph>,
    /** Set for a box that is a sticky note. */
    val fill: ArgbColor? = null,
) {
    val bounds: RectPt get() = RectPt(x, y, x + width, y + height)
}

/**
 * A page set-up that can be applied again: paper, size and any starter text.
 *
 * ## What a template is not
 *
 * It carries *layout*, never the user's work. Ink, pictures, tables and PDF pages are not captured:
 * a template of a page full of handwriting would stamp that handwriting on every new page, which is
 * never what "template" means. Text boxes are captured, as plain text with its paragraph styles -
 * bold and colour inside a paragraph are not kept.
 */
@Serializable
data class PageTemplate(
    val id: String,
    val name: String,
    val description: String = "",
    /** The paper size to apply, or null to leave the page as it is. */
    val pageSize: PageSize? = null,
    val background: BackgroundSpec = BackgroundSpec.BLANK,
    val texts: List<TemplateText> = emptyList(),
) {
    val isBuiltIn: Boolean get() = id.startsWith(BUILT_IN_PREFIX)

    companion object {
        const val BUILT_IN_PREFIX: String = "builtin:"
        const val MAX_NAME_LENGTH: Int = 60

        /** Captures what [page] looks like as a template called [name]. */
        fun capture(state: DocumentState, page: ObjectId, id: String, name: String): PageTemplate =
            PageTemplate(
                id = id,
                name = name.trim().take(MAX_NAME_LENGTH),
                pageSize = state.pageSize(page),
                background = state.background(page),
                texts = state.textBoxesOn(page).map { box ->
                    val bounds = state.transformOfObject(box).bounds
                    TemplateText(
                        x = bounds.left,
                        y = bounds.top,
                        width = bounds.width,
                        height = bounds.height,
                        paragraphs = state.richParagraphsOf(box).map { TemplateParagraph(it.text, it.style) },
                        fill = state.textFrameOf(box).fill,
                    )
                },
            )
    }
}

/**
 * The templates that ship with the app.
 *
 * Ids are fixed strings, never regenerated: a note records nothing about the template it started
 * from, so they are only keys in the picker - but a stable id lets a future build change a
 * built-in without a user's list of favourites forgetting it.
 */
object BuiltInTemplates {
    private val a4 = PageSize.of(PaperFormat.A4)
    private const val MARGIN = 36f

    private fun heading(text: String) = TemplateParagraph(text, ParagraphStyle(role = StyleRole.HEADING_3))
    private fun title(text: String) = TemplateParagraph(text, ParagraphStyle(role = StyleRole.TITLE))
    private fun checkbox() = TemplateParagraph("", ParagraphStyle(listKind = ListKind.CHECKBOX))

    val BLANK = PageTemplate("builtin:blank", "Blank", "Plain white paper.")

    val LINED = PageTemplate(
        "builtin:lined", "Lined", "Ruled lines, 7 mm apart, with a margin.",
        background = BackgroundSpec.LINED_7MM.copy(marginLine = true),
    )

    val GRID = PageTemplate("builtin:grid", "Grid", "Squares, 5 mm.", background = BackgroundSpec.GRID_5MM)

    val DOT_GRID = PageTemplate("builtin:dots", "Dot grid", "Dots, 5 mm apart.", background = BackgroundSpec.DOTTED_5MM)

    val GRAPH = PageTemplate(
        "builtin:graph", "Graph paper", "Squares with a heavier line every fifth.",
        background = BackgroundSpec(pattern = BackgroundPattern.GRAPH, spacingMm = 5f),
    )

    val CORNELL = PageTemplate(
        "builtin:cornell", "Cornell notes", "Cue column, notes and a summary strip.",
        background = BackgroundSpec(pattern = BackgroundPattern.CORNELL, spacingMm = 7f),
    )

    val MUSIC = PageTemplate(
        "builtin:music", "Music staves", "Five-line staves.",
        background = BackgroundSpec(pattern = BackgroundPattern.MUSIC_STAFF),
    )

    val WEEKLY_PLANNER = PageTemplate(
        id = "builtin:planner",
        name = "Weekly planner",
        description = "A title and a box for each day, on dotted paper.",
        pageSize = a4,
        background = BackgroundSpec.DOTTED_5MM,
        texts = buildList {
            add(TemplateText(MARGIN, 30f, 523f, 44f, listOf(title("Week of"))))
            val days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday", "Notes")
            val columnWidth = 253f
            days.forEachIndexed { i, day ->
                val column = i % 2
                val row = i / 2
                add(
                    TemplateText(
                        x = MARGIN + column * (columnWidth + 17f),
                        y = 96f + row * 182f,
                        width = columnWidth,
                        height = 168f,
                        paragraphs = listOf(heading(day), TemplateParagraph()),
                    ),
                )
            }
        },
    )

    val CHECKLIST = PageTemplate(
        id = "builtin:checklist",
        name = "Checklist",
        description = "A title and a list of tick boxes.",
        pageSize = a4,
        background = BackgroundSpec.LINED_7MM,
        texts = listOf(
            TemplateText(MARGIN, 30f, 523f, 44f, listOf(title("To do"))),
            TemplateText(MARGIN, 96f, 523f, 640f, List(14) { checkbox() }),
        ),
    )

    val MEETING_NOTES = PageTemplate(
        id = "builtin:meeting",
        name = "Meeting notes",
        description = "Date, attendees, agenda, notes and action items.",
        pageSize = a4,
        background = BackgroundSpec.LINED_7MM,
        texts = listOf(
            TemplateText(MARGIN, 30f, 523f, 44f, listOf(title("Meeting"))),
            TemplateText(MARGIN, 84f, 253f, 70f, listOf(heading("Date"), TemplateParagraph())),
            TemplateText(MARGIN + 270f, 84f, 253f, 70f, listOf(heading("Attendees"), TemplateParagraph())),
            TemplateText(MARGIN, 170f, 523f, 110f, listOf(heading("Agenda"), TemplateParagraph())),
            TemplateText(MARGIN, 296f, 523f, 300f, listOf(heading("Notes"), TemplateParagraph())),
            TemplateText(MARGIN, 612f, 523f, 180f, listOf(heading("Action items"), checkbox(), checkbox(), checkbox())),
        ),
    )

    val ALL: List<PageTemplate> = listOf(
        BLANK, LINED, GRID, DOT_GRID, GRAPH, CORNELL, MUSIC, WEEKLY_PLANNER, CHECKLIST, MEETING_NOTES,
    )
}
