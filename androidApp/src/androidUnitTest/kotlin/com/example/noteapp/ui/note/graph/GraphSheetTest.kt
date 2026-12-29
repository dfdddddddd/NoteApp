package com.example.noteapp.ui.note.graph

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.doc.GraphSlider
import com.example.noteapp.core.doc.GraphSpec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class GraphSheetTest {
    @get:Rule val compose = createComposeRule()

    private fun show(initial: GraphSpec?, onPicture: ((GraphSpec) -> Unit)? = null, onSave: (GraphSpec) -> Unit = {}) =
        compose.setContent { MaterialTheme { GraphSheetContent(initial, onSave, onPicture, onDismiss = {}) } }

    @Test
    fun whatCannotBeDrawnIsSaidAndNotSaved() {
        show(null)
        compose.onNodeWithTag(GRAPH_SAVE_TAG).assertIsEnabled()
        compose.onNodeWithTag(GRAPH_EQUATION_TAG).performTextReplacement("y < x")
        compose.onNodeWithTag(GRAPH_PROBLEM_TAG).assertExists()
        compose.onNodeWithTag(GRAPH_SAVE_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(GRAPH_EQUATION_TAG).performTextReplacement("y = cx")
        compose.onNodeWithTag(GRAPH_PROBLEM_TAG).assertDoesNotExist()
        compose.onNodeWithTag(GRAPH_SAVE_TAG).assertIsEnabled()
    }

    @Test
    fun anotherEquationKeepsTheSlidersItStillHas() {
        var saved: GraphSpec? = null
        show(GraphSpec("y = ax", mapOf("a" to GraphSlider(3.0)))) { saved = it }
        compose.onNodeWithTag(GRAPH_EQUATION_TAG).performTextReplacement("y = ax^2 + k")
        compose.onNodeWithTag(graphRangeTag("k", isFrom = false)).performScrollTo().performTextReplacement("2,5")
        compose.onNodeWithTag(GRAPH_SAVE_TAG).performScrollTo().performClick()
        val spec = assertNotNull(saved)
        assertEquals("y = ax^2 + k", spec.equation)
        assertEquals(3.0, spec.sliders["a"]?.value)
        assertEquals(GraphSlider(1.0, -10.0, 2.5), spec.sliders["k"])
    }

    @Test
    fun aRangeThatEndsBeforeItBeginsIsRefused() {
        show(null)
        compose.onNodeWithTag(graphRangeTag("a", isFrom = true)).performScrollTo().performTextReplacement("50")
        compose.onNodeWithTag(GRAPH_SAVE_TAG).assertIsNotEnabled()
    }

    @Test
    fun aPictureIsOfferedForANewGraphOnly() {
        var picture: GraphSpec? = null
        show(null, onPicture = { picture = it })
        compose.onNodeWithTag(GRAPH_PICTURE_TAG).performScrollTo().performClick()
        assertEquals("y = ax + b", picture?.equation)
    }
}
