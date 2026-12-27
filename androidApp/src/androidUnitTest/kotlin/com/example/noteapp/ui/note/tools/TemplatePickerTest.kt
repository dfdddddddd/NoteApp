package com.example.noteapp.ui.note.tools

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.template.BuiltInTemplates
import com.example.noteapp.core.template.PageTemplate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1200dp")
class TemplatePickerTest {
    @get:Rule
    val compose = createComposeRule()

    private val mine = PageTemplate("user:abc", "My form", background = BackgroundSpec.GRID_5MM)
    private val added = mutableListOf<PageTemplate>()
    private val applied = mutableListOf<PageTemplate>()
    private val saved = mutableListOf<String>()
    private val deleted = mutableListOf<PageTemplate>()

    private fun picker(templates: List<PageTemplate> = listOf(BuiltInTemplates.BLANK, BuiltInTemplates.GRID, mine)) {
        compose.setContent {
            TemplatePickerContent(
                templates = templates,
                onAddPage = { added += it },
                onApplyHere = { applied += it },
                onSaveCurrent = { saved += it },
                onDelete = { deleted += it },
            )
        }
    }

    @Test
    fun everyTemplateIsListedByName() {
        picker()
        for (t in listOf(BuiltInTemplates.BLANK, BuiltInTemplates.GRID, mine)) {
            compose.onNodeWithTag(templateRowTag(t.id)).assertIsDisplayed()
        }
    }

    @Test
    fun theyAreInGroupsAndAnEmptyGroupIsNotThere() {
        assertEquals(
            listOf("Paper" to listOf(BuiltInTemplates.GRID), "Plans and lists" to listOf(BuiltInTemplates.CHECKLIST), "Mine" to listOf(mine)),
            templateGroups(listOf(BuiltInTemplates.GRID, BuiltInTemplates.CHECKLIST, mine)),
        )
        assertEquals(listOf("Paper"), templateGroups(listOf(BuiltInTemplates.GRID)).map { it.first })
        assertEquals(BuiltInTemplates.ALL.toSet(), templateGroups(BuiltInTemplates.ALL).flatMap { it.second }.toSet())
    }

    @Test
    fun tappingARowAddsAPageFromThatTemplate() {
        picker()
        compose.onNodeWithTag(templateRowTag(BuiltInTemplates.GRID.id)).performClick()
        assertEquals(listOf(BuiltInTemplates.GRID), added)
        assertEquals(emptyList(), applied)
    }

    @Test
    fun applyHereAppliesWithoutAddingAPage() {
        picker()
        compose.onNodeWithTag(TEMPLATE_HERE_TAG).performClick()
        compose.onNodeWithTag(templateRowTag(mine.id)).performClick()
        assertEquals(listOf(mine), applied)
        assertEquals(emptyList(), added, "apply also added a page")
    }

    @Test
    fun onlyTheUsersOwnTemplatesCanBeDeleted() {
        picker()
        compose.onNodeWithTag(templateDeleteTag(mine.id)).assertIsDisplayed()
        compose.onNodeWithTag(templateDeleteTag(BuiltInTemplates.GRID.id)).assertDoesNotExist()

        compose.onNodeWithTag(templateDeleteTag(mine.id)).performClick()
        assertEquals(listOf(mine), deleted)
    }

    @Test
    fun savingAsATemplateAsksForANameAndWillNotSaveABlankOne() {
        picker()
        compose.onNodeWithTag(TEMPLATE_NAME_FIELD_TAG).assertDoesNotExist()

        compose.onNodeWithTag(TEMPLATE_SAVE_TAG).performClick()
        compose.onNodeWithTag(TEMPLATE_CONFIRM_SAVE_TAG).assertIsNotEnabled()

        compose.onNodeWithTag(TEMPLATE_NAME_FIELD_TAG).performTextInput("Lab sheet")
        compose.onNodeWithTag(TEMPLATE_CONFIRM_SAVE_TAG).assertIsEnabled()
        compose.onNodeWithTag(TEMPLATE_CONFIRM_SAVE_TAG).performClick()

        assertEquals(listOf("Lab sheet"), saved)
        compose.onNodeWithTag(TEMPLATE_SAVE_TAG).assertIsDisplayed()
    }

    @Test
    fun aNameOfOnlySpacesCannotBeSaved() {
        picker()
        compose.onNodeWithTag(TEMPLATE_SAVE_TAG).performClick()
        compose.onNodeWithTag(TEMPLATE_NAME_FIELD_TAG).performTextInput("    ")
        compose.onNodeWithTag(TEMPLATE_CONFIRM_SAVE_TAG).assertIsNotEnabled()
    }

    @Test
    fun theNameFieldStopsAtTheLimit() {
        picker()
        compose.onNodeWithTag(TEMPLATE_SAVE_TAG).performClick()
        compose.onNodeWithTag(TEMPLATE_NAME_FIELD_TAG).performTextInput("x".repeat(PageTemplate.MAX_NAME_LENGTH + 30))
        compose.onNodeWithTag(TEMPLATE_CONFIRM_SAVE_TAG).performClick()

        assertEquals(PageTemplate.MAX_NAME_LENGTH, saved.single().length)
    }
}
