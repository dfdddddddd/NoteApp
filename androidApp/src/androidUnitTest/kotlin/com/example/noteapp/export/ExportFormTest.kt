package com.example.noteapp.export

import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.PageSelection
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class ExportFormTest {

    private fun ExportForm.ready(paged: Boolean = true, pages: Int = 10, current: Int = 3): ExportOptions =
        (options(paged, pages, current) as ExportForm.Result.Ready).options

    @Test
    fun whatIsAskedDependsOnTheFormat() {
        assertTrue(ExportForm(ExportFormat.PNG).asksResolution)
        assertTrue(ExportForm(ExportFormat.JPEG).asksResolution)
        assertFalse(ExportForm(ExportFormat.PDF).asksResolution, "a PDF is vector; a resolution means nothing")
        assertFalse(ExportForm(ExportFormat.DOCX).asksResolution)
        assertFalse(ExportForm(ExportFormat.TXT).asksResolution)
        assertTrue(ExportForm(ExportFormat.PNG).asksTransparency)
        assertFalse(ExportForm(ExportFormat.JPEG).asksTransparency, "a JPEG cannot be transparent")
        assertTrue(ExportForm(ExportFormat.TXT).asksTitle)
        assertFalse(ExportForm(ExportFormat.PDF).asksTitle)
    }

    @Test
    fun everyFormatSaysWhatComesOut() {
        ExportFormat.entries.forEach { assertTrue(ExportForm(it).explanation.isNotBlank(), "$it") }
        assertTrue("handwriting" in ExportForm(ExportFormat.TXT).explanation.lowercase())
        assertTrue("underneath" in ExportForm(ExportFormat.PDF).explanation)
    }

    @Test
    fun pagesAreOnlyAskedForOfAPagedNoteWithMoreThanOne() {
        assertTrue(ExportForm().asksPages(paged = true, pageCount = 2))
        assertFalse(ExportForm().asksPages(paged = true, pageCount = 1))
        assertFalse(ExportForm().asksPages(paged = false, pageCount = 5), "an endless note is one page")
    }

    @Test
    fun allThisPageAndARange() {
        assertEquals(PageSelection.All, ExportForm(pages = PagesChoice.ALL).ready().selection)
        assertEquals(PageSelection.Only(listOf(3)), ExportForm(pages = PagesChoice.THIS_PAGE).ready(current = 3).selection)
        assertEquals(
            PageSelection.Only(listOf(0, 1, 2, 4)),
            ExportForm(pages = PagesChoice.RANGE, rangeText = "1-3, 5").ready().selection,
        )
    }

    @Test
    fun aBadRangeIsAProblemWithAReasonNotAnExport() {
        val result = ExportForm(pages = PagesChoice.RANGE, rangeText = "12").options(true, 10, 0)
        assertTrue(result is ExportForm.Result.Problem)
        assertTrue("12" in (result as ExportForm.Result.Problem).reason)
        assertTrue(ExportForm(pages = PagesChoice.RANGE, rangeText = "").options(true, 10, 0) is ExportForm.Result.Problem)
    }

    @Test
    fun aRangeLeftOverFromBeforeDoesNotApplyToAnEndlessNote() {
        // Switch to a note with no pages to choose: the stale text must not block or narrow it.
        val form = ExportForm(pages = PagesChoice.RANGE, rangeText = "banana")
        assertEquals(PageSelection.All, form.ready(paged = false).selection)
    }

    @Test
    fun theCurrentPageIsKeptInsideTheNote() {
        assertEquals(PageSelection.Only(listOf(9)), ExportForm(pages = PagesChoice.THIS_PAGE).ready(current = 40).selection)
    }

    @Test
    fun transparencyOnlyAppliesToPng() {
        assertFalse(ExportForm(ExportFormat.PNG, transparent = true).ready().includePaper)
        assertTrue(ExportForm(ExportFormat.PNG, transparent = false).ready().includePaper)
        // The tick is still set from before the format changed; it must not strip a PDF's paper.
        assertTrue(ExportForm(ExportFormat.PDF, transparent = true).ready().includePaper)
    }

    @Test
    fun theChoicesAreCarriedThrough() {
        val options = ExportForm(ExportFormat.JPEG, dpi = 300, includeTitle = false).ready()
        assertEquals(ExportFormat.JPEG, options.format)
        assertEquals(300, options.dpi)
        assertFalse(options.includeTitle)
    }
}
