package com.example.noteapp.ui.note.office

import com.example.noteapp.core.doc.MAX_PDF_IMPORT_PAGES
import com.example.noteapp.core.office.NoTable
import com.example.noteapp.core.office.NumberLook
import com.example.noteapp.core.office.OfficeProblem
import com.example.noteapp.core.office.SheetPlacement
import com.example.noteapp.core.text.TableSpec
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res

/** The files each entry of the Insert menu takes. Those with macros too: the macros are not looked at. */
object OfficeTypes {
    val SHEETS = listOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.template",
        "application/vnd.ms-excel.sheet.macroEnabled.12",
    )
    val SLIDES = listOf(
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "application/vnd.openxmlformats-officedocument.presentationml.slideshow",
        "application/vnd.openxmlformats-officedocument.presentationml.template",
        "application/vnd.ms-powerpoint.presentation.macroEnabled.12",
    )
}

/** Numbers as they are written in the language of the app. */
fun numberLookFor(language: String): NumberLook = when (language.substringBefore('-').substringBefore('_')) {
    "cs" -> NumberLook.CZECH
    "de" -> NumberLook(decimal = ',', group = '.', shortDate = "dd\\.mm\\.yyyy")
    "es", "it" -> NumberLook(decimal = ',', group = '.', shortDate = "dd\\/mm\\/yyyy")
    "fr" -> NumberLook(decimal = ',', group = '\u00A0', shortDate = "dd\\/mm\\/yyyy")
    "pl", "uk" -> NumberLook(decimal = ',', group = '\u00A0', shortDate = "dd\\.mm\\.yyyy")
    "zh", "ja" -> NumberLook(shortDate = "yyyy\\/mm\\/dd")
    else -> NumberLook.INTERNATIONAL
}

/** What to tell the person, in words that say what to do next. [ofSlides] when PowerPoint was asked for. */
fun OfficeImportResult.message(ofSlides: Boolean = false): String = when (this) {
    is OfficeImportResult.Done -> listOfNotNull(
        tables.takeIf { it > 0 }?.let { appCount(Res.plurals.sheet_tables_imported, it) },
        pages.takeIf { it > 0 }?.let { appCount(if (slides) Res.plurals.slides_imported else Res.plurals.pdf_imported, it) },
        // One reason is enough to read in passing.
        noTables.firstOrNull()?.let { (name, why) -> why.message(name) },
        if (leftOut) appText(if (slides) Res.string.slides_left_out else Res.string.office_left_out) else null,
    ).joinToString(" ")
    is OfficeImportResult.Refused -> when (problem) {
        OfficeProblem.NOT_THIS_KIND -> appText(if (ofSlides) Res.string.slides_not_powerpoint else Res.string.sheet_not_excel)
        OfficeProblem.PASSWORD -> appText(Res.string.office_password)
        OfficeProblem.OLD_FORMAT -> appText(Res.string.office_old_format)
        OfficeProblem.DAMAGED -> appText(Res.string.office_unreadable)
        OfficeProblem.TOO_LARGE -> appText(Res.string.office_too_large)
    }
    is OfficeImportResult.TooManyPages -> appText(Res.string.office_too_many_pages, count, MAX_PDF_IMPORT_PAGES)
    OfficeImportResult.Empty -> appText(if (ofSlides) Res.string.slides_empty else Res.string.sheet_empty)
    is OfficeImportResult.Ready -> ""
}

private fun NoTable.message(sheet: String): String = when (this) {
    is NoTable.TooManyCells -> appText(Res.string.sheet_too_many_cells, sheet, cells, SheetPlacement.MOST_CELLS)
    is NoTable.TooManyColumns -> appText(Res.string.sheet_too_many_columns, sheet, columns, TableSpec.MAX_COLUMNS)
    NoTable.TooLargeForAPage -> appText(Res.string.sheet_too_large_for_page, sheet)
    NoTable.TooSmallToRead -> appText(Res.string.sheet_too_small_to_read, sheet)
}
