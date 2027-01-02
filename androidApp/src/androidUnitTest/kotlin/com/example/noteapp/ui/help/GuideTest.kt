package com.example.noteapp.ui.help

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.settings.ThemeMode
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.settings.SettingsSection
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideTest {
    @get:Rule val compose = createComposeRule()

    private var left = 0
    private var opened: SettingsSection? = null
    private fun guide() = compose.setContent { NoteAppTheme(ThemeMode.LIGHT, dynamicColor = false) { GuideScreen({ left++ }, {}, { opened = it }) } }

    @Test
    fun everyArticleIsInAFolderAndOpens() {
        guide()
        for (folder in GuideFolder.entries) {
            compose.onNodeWithTag(guideFolderTag(folder)).performScrollTo().performClick()
            val inside = guideArticles().filter { it.folder == folder }
            assertTrue(inside.size >= 3, "$folder")
            for (article in inside) {
                compose.onNodeWithTag(guideArticleTag(article.id)).performScrollTo().performClick()
                compose.onNodeWithText(article.steps.last().plain()).performScrollTo().assertExists()
                back()
            }
            back()
        }
        assertEquals(0, left)
        back()
        assertEquals(1, left)
    }

    private fun back() { compose.onNode(androidx.compose.ui.test.hasContentDescription(appText(Res.string.action_back))).performClick() }

    @Test
    fun aWordLeadsToWhatIsCalledThatFirst() {
        guide()
        compose.onNodeWithTag(GUIDE_SEARCH_TAG).performTextReplacement("nas")
        compose.onNodeWithTag(guideArticleTag("nas")).performClick()
        compose.onNodeWithTag(GUIDE_SETTINGS_TAG).performScrollTo().performClick()
        assertEquals(SettingsSection.SYNC, opened)
        back()
        compose.onNodeWithTag(GUIDE_SEARCH_TAG).performTextReplacement("qwertz")
        compose.onNodeWithText(appText(Res.string.guide_nothing)).assertExists()
        assertEquals("host", findInGuide("hotspot").first().id)
        assertEquals("trash", findInGuide("RECOVER deleted").first().id)
        assertEquals(emptyList(), findInGuide("  "))
    }

    @Test
    fun czechIsFoundWithoutItsAccents() {
        RuntimeEnvironment.setQualifiers("cs")
        java.util.Locale.setDefault(java.util.Locale("cs"))
        try {
            assertEquals("trash", findInGuide("smazana poznamka").first().id)
            assertEquals("host", findInGuide("sdilejte").first().id)
        } finally { java.util.Locale.setDefault(java.util.Locale.ENGLISH) }
    }

    @Test
    fun noBlankIsLeftInWhatIsSaid() {
        for (article in ARTICLES) for (say in article.steps + article.about) assertFalse(Regex("%\\d?\\$?[sd]|[{}]").containsMatchIn(say.plain()), say.plain())
        for (page in TOUR) assertFalse('%' in page.text.plain())
        assertEquals(ARTICLES.size, ARTICLES.map { it.id }.toSet().size)
    }

    @Test
    fun theTourCanBeGoneThroughOrSkipped() {
        var done = 0
        compose.setContent { NoteAppTheme(ThemeMode.DARK, dynamicColor = false) { TourScreen { done++ } } }
        compose.onNodeWithTag(TOUR_BACK_TAG).assertIsNotEnabled()
        for (page in TOUR) {
            compose.waitForIdle()
            compose.onNodeWithText(appText(page.title)).assertExists()
            assertEquals(0, done)
            compose.onNodeWithTag(TOUR_NEXT_TAG).performClick()
        }
        assertEquals(1, done)
        compose.onNodeWithTag(TOUR_SKIP_TAG).performClick()
        assertEquals(2, done)
    }
}
