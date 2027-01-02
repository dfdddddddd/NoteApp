package com.example.noteapp.ui.settings

import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.math.check.AngleUnit
import com.example.noteapp.core.math.check.AngleUse
import com.example.noteapp.core.math.check.Angles
import com.example.noteapp.core.settings.PreviewPage
import com.example.noteapp.core.settings.PreviewSize
import com.example.noteapp.core.settings.SidebarSize
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.language.AppLanguages
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.assistant.LocalAssistant
import com.example.noteapp.ui.components.paperColourTag
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.math.angleUnitTag
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Settings in sections: every one can be reached, found by name, and does what it says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1000dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val library = LibraryFixture()
    private val now get() = library.settings.settings.value
    private var left = 0
    private var stats = 0
    private var samples = 0
    private var performance = 0

    @After
    fun tearDown() = library.close()

    private fun show() {
        val model = SettingsViewModel(library.settings)
        compose.setContent {
            NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) {
                CompositionLocalProvider(LocalAssistant provides library.assistant) { SettingsScreen(model, onBack = { left++ }, onOpenStats = { stats++ }, onOpenMathSamples = { samples++ }, onOpenPerformance = { performance++ }, models = { library.koin.get() }, sync = { library.koin.get() }, backup = { library.koin.get() }) }
            }
        }
    }

    private fun open(section: SettingsSection) = compose.onNodeWithTag(settingsSectionTag(section)).performClick()
    private fun search(text: String) = compose.onNodeWithTag(SETTINGS_SEARCH_TAG).performTextInput(text)

    private fun until(what: String, condition: () -> Boolean) = compose.waitUntil(what, 10_000) { library.idle(); condition() }

    @Test
    fun everySettingTheSearchKnowsIsInTheSectionItNames() {
        show()
        for (section in SettingsSection.entries) {
            open(section)
            compose.waitForIdle()
            for (entry in SETTING_ENTRIES.filter { it.section == section && it.isHere() }) {
                assertTrue(
                    compose.onAllNodesWithText(appText(entry.title), substring = false).fetchSemanticsNodes().isNotEmpty(),
                    "\"${appText(entry.title)}\" is not under ${appText(section.label)}",
                )
            }
        }
    }

    /** The same, in a language whose names are longer and whose accents people leave out. */
    @Test
    @Config(qualifiers = "+cs")
    fun inCzechEverySettingIsThereAndFoundWithOrWithoutAccents() {
        everySettingTheSearchKnowsIsInTheSectionItNames()
        compose.onNodeWithText("Nastavení").assertExists()
        assertEquals(Res.string.settings_language, findSettings("čeština").first().title)
        assertEquals(Res.string.settings_language, findSettings("cestina").first().title)
        assertEquals(Res.string.shape_snap, findSettings("srovnat").first().title)
    }

    @Test
    fun theLanguageIsChosenByItsOwnName() {
        show()
        compose.onNodeWithText("Same as the device").assertIsSelected()
        compose.onNodeWithText("English").assertExists()
        compose.onNodeWithText("Čeština").performClick()
        compose.waitForIdle()
        assertEquals("cs", AppLanguages.chosen(compose.activity))
    }

    @Test
    fun everySectionHasSomethingTheSearchFinds() {
        assertEquals(SettingsSection.entries.toSet(), SETTING_ENTRIES.map { it.section }.toSet())
    }

    @Test
    fun aSettingIsFoundByItsNameOrByAnotherWordForIt() {
        assertEquals(Res.string.settings_invert_paper, findSettings("darken").single().title)
        assertTrue(findSettings("thumbnail").any { it.title == Res.string.preview_size })
        assertEquals(Res.string.sidebar_size, findSettings("sidebar").first().title, "named so before merely about it")
        assertEquals(emptyList(), findSettings("  "))
        assertEquals(emptyList(), findSettings("zebra"))
    }

    @Test
    fun theMathsSamplesAreOpenedFromHandwriting() {
        show()
        open(SettingsSection.HANDWRITING)
        compose.onNodeWithTag("settings-open-math-samples").performScrollTo().performClick()
        assertEquals(1, samples)
    }

    @Test
    fun anglesAreChosenApartForCalculus() {
        show()
        open(SettingsSection.HANDWRITING)
        compose.onNodeWithTag(angleUnitTag(AngleUse.ELSEWHERE, AngleUnit.DEGREES)).performScrollTo().performClick()
        until("degrees") { now.angles == Angles(AngleUnit.DEGREES, AngleUnit.RADIANS) }
        compose.onNodeWithTag(angleUnitTag(AngleUse.CALCULUS, AngleUnit.DEGREES)).performScrollTo().performClick()
        until("degrees in calculus") { now.angles == Angles(AngleUnit.DEGREES, AngleUnit.DEGREES) }
        compose.onNodeWithTag(angleUnitTag(AngleUse.CALCULUS, AngleUnit.DEGREES)).assertIsSelected()
        assertEquals(Res.string.angles_elsewhere, findSettings("degrees").first().title)
    }

    @Test
    fun aFoundSettingOpensItsSection() {
        show()
        search("rectangle")
        compose.onNodeWithText("Snap shapes when you hold the pen").performClick()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithTag(settingsSectionTag(SettingsSection.DRAWING)).assertIsSelected()
        compose.onNodeWithText("Simplify ink when zoomed out").assertExists()
    }

    @Test
    fun thePreviewSettingsAreKept() {
        show()
        open(SettingsSection.LIBRARY)
        for (pill in listOf("Last viewed", "Always light", "Square")) compose.onNodeWithText(pill).performScrollTo().performClick()
        until("previews") { now.previews.page == PreviewPage.LAST_VIEWED && now.previews.alwaysLight }
        assertEquals(PreviewSize.SMALL, now.previews.size, "the others are left alone")
        // Both the list and the sidebar have a Large; the first is the list's.
        compose.onAllNodesWithText("Large")[0].performScrollTo().performClick()
        until("size") { now.previews.size == PreviewSize.LARGE }
        assertEquals(SidebarSize.MEDIUM, now.previews.sidebarSize)
        compose.onNodeWithText("Folders before notes").performScrollTo().performClick()
        until("folders") { !now.foldersFirst }
    }

    @Test
    fun thePaperOfNewNotesKeepsItsColourWhenTheRulingChanges() {
        show()
        open(SettingsSection.NEW_NOTES)
        compose.onNodeWithTag(paperColourTag("Mint")).performScrollTo().performClick()
        until("colour") { now.defaultBackground.paperColor == ArgbColor.parse("#DBF1E2") }
        compose.onNodeWithText("Grid").performScrollTo().performClick()
        until("ruling") { now.defaultBackground.pattern == BackgroundPattern.GRID }
        assertEquals(ArgbColor.parse("#DBF1E2"), now.defaultBackground.paperColor)
    }

    @Test
    fun theTimeSpentOnNotesIsOpened() {
        show()
        open(SettingsSection.TIME)
        compose.onNodeWithTag("settings-open-stats").performClick()
        assertEquals(1, stats)
    }

    @Test
    @Config(qualifiers = "w390dp-h844dp")
    fun onAPhoneASectionOpensOverTheListAndBackReturnsToIt() {
        show()
        compose.onNodeWithText("Theme").assertDoesNotExist()
        open(SettingsSection.LOOK)
        compose.onNodeWithText("Theme").assertExists()
        compose.onNodeWithTag(settingsSectionTag(SettingsSection.TIME)).assertDoesNotExist()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag(settingsSectionTag(SettingsSection.TIME)).assertExists()
        assertEquals(0, left)
        assertFalse(compose.activity.isFinishing)

        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, left)
    }

    @Test
    fun sevenTapsOnTheVersionOpenThePerformanceTest() {
        show()
        open(SettingsSection.ABOUT)
        fun tap() { compose.onNodeWithTag("settings-version").performClick(); compose.mainClock.advanceTimeBy(500); compose.waitForIdle() }
        repeat(6) { tap() }
        assertEquals(0, performance)
        tap()
        assertEquals(1, performance)
        tap()
        assertEquals(1, performance)
    }

    @Test
    fun theColourOfTextIsPickedAndTakenBack() {
        show()
        open(SettingsSection.LOOK)
        compose.onNodeWithTag(textColourTag(0)).performScrollTo().performClick()
        until("purple") { now.textColor == TEXT_COLOURS[0] }
        compose.onNodeWithTag(TEXT_COLOUR_OWN_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(com.example.noteapp.ui.note.tools.HUE_STRIP_TAG).performScrollTo().performTouchInput { click(centerRight - androidx.compose.ui.geometry.Offset(200f, 0f)) }
        until("one's own") { now.textColor.let { it != null && it !in TEXT_COLOURS } }
        compose.onNodeWithTag(textColourTag(-1)).performScrollTo().performClick()
        until("the usual one") { now.textColor == null }
    }
}
