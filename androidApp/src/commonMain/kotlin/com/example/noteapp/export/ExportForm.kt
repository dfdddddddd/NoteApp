package com.example.noteapp.export

import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.ExportResolution
import com.example.noteapp.core.export.PageRange
import com.example.noteapp.core.export.PageSelection
import com.example.noteapp.language.appText
import com.example.noteapp.language.message
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res

/** Which pages the person wants. */
enum class PagesChoice { ALL, THIS_PAGE, RANGE }

/**
 * The export sheet's form, as plain data with the rules about it: what is shown for which format,
 * and what the choices come to as [ExportOptions].
 *
 * Kept out of the composable so it can be tested without a screen: a sheet that offers a
 * resolution for a text file, or lets a bad page range through to the exporter, is a bug in these
 * rules, not in how they are drawn.
 */
data class ExportForm(
    val format: ExportFormat = ExportFormat.PDF,
    val pages: PagesChoice = PagesChoice.ALL,
    val rangeText: String = "",
    val dpi: Int = ExportResolution.DEFAULT_DPI,
    /** A picture without paper, for putting a page's ink over something else. PNG only. */
    val transparent: Boolean = false,
    val includeTitle: Boolean = true,
) {
    sealed interface Result {
        data class Ready(val options: ExportOptions) : Result
        data class Problem(val reason: String) : Result
    }

    /** Whether to ask which pages. An endless note and a canvas have one page, so it is not asked. */
    fun asksPages(paged: Boolean, pageCount: Int): Boolean = paged && pageCount > 1

    val asksResolution: Boolean get() = format.isPicture
    val asksTransparency: Boolean get() = format == ExportFormat.PNG
    val asksTitle: Boolean get() = format == ExportFormat.TXT

    /** A line under the format saying what comes out - the one thing a person cannot guess. */
    val explanation: String
        get() = when (format) {
            ExportFormat.PDF ->
                appText(Res.string.export_about_pdf)
            ExportFormat.PNG -> appText(Res.string.export_about_png)
            ExportFormat.JPEG -> appText(Res.string.export_about_jpeg)
            ExportFormat.DOCX ->
                appText(Res.string.export_about_docx)
            ExportFormat.TXT ->
                appText(Res.string.export_about_txt)
        }

    fun options(paged: Boolean, pageCount: Int, currentPage: Int): Result {
        val selection: PageSelection = if (!asksPages(paged, pageCount)) {
            PageSelection.All
        } else {
            when (pages) {
                PagesChoice.ALL -> PageSelection.All
                PagesChoice.THIS_PAGE -> PageSelection.Only(listOf(currentPage.coerceIn(0, pageCount - 1)))
                PagesChoice.RANGE -> when (val parsed = PageRange.parse(rangeText, pageCount)) {
                    is PageRange.Result.Pages -> PageSelection.Only(parsed.indices)
                    is PageRange.Result.Invalid -> return Result.Problem(parsed.message())
                }
            }
        }
        return Result.Ready(
            ExportOptions(
                format = format,
                selection = selection,
                dpi = dpi,
                includePaper = !(transparent && asksTransparency),
                includeTitle = includeTitle,
            ),
        )
    }
}
