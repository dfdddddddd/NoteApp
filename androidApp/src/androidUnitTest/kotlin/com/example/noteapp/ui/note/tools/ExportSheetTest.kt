package com.example.noteapp.ui.note.tools

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.noteapp.core.export.ExportFormat
import com.example.noteapp.core.export.PageSelection
import com.example.noteapp.export.ExportOptions
import com.example.noteapp.export.PagesChoice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The export sheet's contents: what it offers for each format, and what it hands back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class ExportSheetTest {

    @get:Rule
    val compose = createComposeRule()

    private var shared: ExportOptions? = null
    private var saved: ExportOptions? = null

    private fun show(paged: Boolean = true, pages: Int = 6, current: Int = 2) {
        compose.setContent {
            ExportSheetContent(paged, pages, current, onShare = { shared = it }, onSaveToFolder = { saved = it })
        }
    }

    private fun tag(t: String) = compose.onNodeWithTag(t)
    private fun exists(t: String) = compose.onAllNodesWithTagCount(t) > 0

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagCount(t: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(t)).fetchSemanticsNodes().size

    @Test
    fun aPdfIsTheDefaultAndShareHandsItBack() {
        show()
        tag(EXPORT_SHARE_TAG).performScrollTo().performClick()
        assertEquals(ExportOptions(ExportFormat.PDF), shared)
    }

    @Test
    fun saveToFolderHandsBackTheSameChoices() {
        show()
        tag(exportFormatTag(ExportFormat.DOCX)).performClick()
        tag(EXPORT_FOLDER_TAG).performScrollTo().performClick()
        assertEquals(ExportFormat.DOCX, saved?.format)
    }

    @Test
    fun resolutionAppearsForPicturesAndNotForTheRest() {
        show()
        assertEquals(false, exists(exportDpiTag(150)))
        tag(exportFormatTag(ExportFormat.PNG)).performClick()
        assertEquals(true, exists(exportDpiTag(150)))
        assertEquals(true, exists(EXPORT_TRANSPARENT_TAG))
        tag(exportFormatTag(ExportFormat.JPEG)).performClick()
        assertEquals(true, exists(exportDpiTag(300)))
        assertEquals(false, exists(EXPORT_TRANSPARENT_TAG))
        tag(exportFormatTag(ExportFormat.TXT)).performClick()
        assertEquals(false, exists(exportDpiTag(150)))
    }

    @Test
    fun theChosenResolutionAndTransparencyGoBack() {
        show()
        tag(exportFormatTag(ExportFormat.PNG)).performClick()
        tag(exportDpiTag(300)).performClick()
        tag(EXPORT_TRANSPARENT_TAG).performScrollTo().performClick()
        tag(EXPORT_SHARE_TAG).performScrollTo().performClick()
        assertEquals(300, shared?.dpi)
        assertEquals(false, shared?.includePaper)
    }

    @Test
    fun aRangeIsParsedAndABadOneBlocksExportingWithAReason() {
        show()
        tag(exportPagesTag(PagesChoice.RANGE)).performClick()
        tag(EXPORT_SHARE_TAG).assertIsNotEnabled()
        tag(EXPORT_RANGE_FIELD_TAG).performTextInput("9")
        tag(EXPORT_RANGE_ERROR_TAG).assertExists()
        tag(EXPORT_SHARE_TAG).assertIsNotEnabled()
    }

    @Test
    fun aGoodRangeEnablesExportAndSelectsThosePages() {
        show()
        tag(exportPagesTag(PagesChoice.RANGE)).performClick()
        tag(EXPORT_RANGE_FIELD_TAG).performTextInput("1-2, 4")
        tag(EXPORT_SHARE_TAG).assertIsEnabled()
        tag(EXPORT_SHARE_TAG).performScrollTo().performClick()
        assertEquals(PageSelection.Only(listOf(0, 1, 3)), shared?.selection)
    }

    @Test
    fun thisPageIsTheOneBeingLookedAt() {
        show(current = 2)
        tag(exportPagesTag(PagesChoice.THIS_PAGE)).performClick()
        tag(EXPORT_SHARE_TAG).performScrollTo().performClick()
        assertEquals(PageSelection.Only(listOf(2)), shared?.selection)
    }

    @Test
    fun anEndlessNoteIsNotAskedWhichPages() {
        show(paged = false, pages = 1)
        assertEquals(false, exists(exportPagesTag(PagesChoice.ALL)))
    }

    @Test
    fun theExplanationFollowsTheFormat() {
        show()
        tag(exportFormatTag(ExportFormat.TXT)).performClick()
        compose.onNodeWithTag(EXPORT_EXPLANATION_TAG).assertExists()
    }
}
