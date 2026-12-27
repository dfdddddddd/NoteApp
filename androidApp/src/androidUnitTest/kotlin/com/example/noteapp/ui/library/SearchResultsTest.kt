package com.example.noteapp.ui.library

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.search.SearchHit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SearchResultsTest {
    @get:Rule val compose = createComposeRule()
    private val hit = SearchHit("n1", "Fyzika", "…zákon síly a zrychlení…", inTitle = true, score = 10)

    private fun show(query: String, results: List<SearchHit>, onOpen: (SearchHit) -> Unit = {}) {
        compose.setContent { SearchResults(query, results, onOpen) }
    }

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

    @Test
    fun aResultShowsItsTitleAndWhereTheWordsWere() {
        show("sily", listOf(hit))
        compose.onNodeWithTag(searchResultTag("n1")).assertTextContains("Fyzika")
        compose.onNodeWithTag(searchResultTag("n1")).assertTextContains("zákon síly", substring = true)
    }

    @Test
    fun tappingAResultOpensThatNote() {
        var opened: SearchHit? = null
        show("sily", listOf(hit)) { opened = it }
        compose.onNodeWithTag(searchResultTag("n1")).performClick()
        assertEquals(hit, opened)
    }

    @Test
    fun noMatchSaysSoAndAnEmptyBoxExplainsWhatToDo() {
        show("xyzzy", emptyList())
        assertEquals(1, count(SEARCH_EMPTY_TAG))
    }

    @Test
    fun beforeAnythingIsTypedNothingIsClaimedMissing() {
        show("  ", emptyList())
        assertEquals(0, count(SEARCH_EMPTY_TAG))
    }

    private fun notice(status: com.example.noteapp.recognition.HandwritingSearch.Status, reading: Int = 0, onDownload: () -> Unit = {}) =
        compose.setContent {
            SearchResults(
                "hi", emptyList(), {}, handwriting = com.example.noteapp.recognition.HandwritingSearch(status, "cs"),
                notesBeingRead = reading, onDownloadModel = onDownload,
            )
        }

    @Test
    fun findingNothingForWantOfTheModelSaysSoAndOffersIt() {
        var asked = 0
        notice(com.example.noteapp.recognition.HandwritingSearch.Status.NO_MODEL) { asked++ }
        compose.onNodeWithTag(SEARCH_HANDWRITING_TAG).assertTextContains("Czech", substring = true)
        compose.onNodeWithTag(SEARCH_DOWNLOAD_TAG).performClick()
        assertEquals(1, asked)
        assertEquals(1, count(SEARCH_EMPTY_TAG))
    }

    @Test
    fun handwritingStillBeingReadIsSaid() {
        notice(com.example.noteapp.recognition.HandwritingSearch.Status.READING, reading = 2)
        compose.onNodeWithTag(SEARCH_HANDWRITING_TAG).assertTextContains("Still reading", substring = true)
    }

    @Test
    fun nothingIsSaidWhenHandwritingIsSearched() {
        notice(com.example.noteapp.recognition.HandwritingSearch.Status.READING)
        assertEquals(0, count(SEARCH_HANDWRITING_TAG))
    }
}
