package com.example.noteapp.ui.workspace

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.example.noteapp.core.workspace.SplitAxis
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The divider, and the one piece of arithmetic in this layout.
 *
 * A drag arrives in pixels and has to become a fraction of the container, which is the kind of
 * expression that is wrong by a factor of the density or inverted in sign and looks fine in a
 * review. Composition and layout both run here, so the proportions are measurable; what cannot be
 * seen is how any of it is drawn.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SplitPaneLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    // Inside Robolectric's default 320 x 470 dp screen: a container larger than the window is
    // clipped to it, and then the proportions under test would be of the wrong rectangle.
    private val width = 300.dp
    private val height = 200.dp

    private val reported = mutableListOf<Float>()
    private var swaps = 0

    /**
     * Feeds each reported fraction back, as the app does.
     *
     * The divider is not stateful: it reports `fraction + delta / extent` and the model stores the
     * result, so a drag accumulates only because each report comes back as the next composition's
     * fraction. A test that did not feed it back would measure one pointer event rather than a
     * gesture - and would have passed while the divider lagged a finger by a whole drag.
     */
    private fun layout(axis: SplitAxis, start: Float = 0.5f) {
        compose.setContent {
            var fraction by remember { mutableFloatStateOf(start) }
            Box(modifier = Modifier.size(width, height)) {
                SplitPaneLayout(
                    axis = axis,
                    fraction = fraction,
                    onFractionChange = { reported += it; fraction = it },
                    onSwap = { swaps += 1 },
                    first = { modifier ->
                        Box(modifier.testTag("first").then(Modifier.fillMaxSize()))
                    },
                    second = { modifier ->
                        Box(modifier.testTag("second").then(Modifier.fillMaxSize()))
                    },
                )
            }
        }
    }

    @Test
    fun aRowSplitGivesEachPaneItsShareOfTheWidth() {
        layout(SplitAxis.ROW, start = 0.25f)

        // 400 dp less the 6 dp divider, split one quarter to three quarters.
        val usable = width - DIVIDER_THICKNESS
        compose.onNodeWithTag("first").assertWidthIsEqualTo(usable * 0.25f)
        compose.onNodeWithTag("second").assertWidthIsEqualTo(usable * 0.75f)
        compose.onNodeWithTag("first").assertHeightIsEqualTo(height)
    }

    @Test
    fun aColumnSplitGivesEachPaneItsShareOfTheHeight() {
        layout(SplitAxis.COLUMN, start = 0.75f)

        val usable = height - DIVIDER_THICKNESS
        compose.onNodeWithTag("first").assertHeightIsEqualTo(usable * 0.75f)
        compose.onNodeWithTag("second").assertHeightIsEqualTo(usable * 0.25f)
        compose.onNodeWithTag("first").assertWidthIsEqualTo(width)
    }

    /** Dragging right gives the first pane more, which is the sign it is easy to get backwards. */
    @Test
    fun draggingTheDividerRightWidensTheFirstPane() {
        layout(SplitAxis.ROW, start = 0.5f)

        // Across the whole container rather than across the divider: the divider is six dp wide,
        // and a six dp swipe never clears the touch slop, so nothing would be reported at all.
        compose.onNodeWithTag(DIVIDER_TAG).performTouchInput {
            swipeRight(startX = 0f, endX = 300f)
        }

        assertTrue(reported.isNotEmpty(), "the drag reported nothing at all")
        assertTrue(
            reported.all { it > 0.5f },
            "dragging right should raise the fraction, got $reported",
        )
    }

    @Test
    fun draggingTheDividerLeftNarrowsIt() {
        layout(SplitAxis.ROW, start = 0.5f)

        compose.onNodeWithTag(DIVIDER_TAG).performTouchInput {
            swipeLeft(startX = 0f, endX = -300f)
        }

        assertTrue(reported.isNotEmpty(), "the drag reported nothing at all")
        assertTrue(reported.all { it < 0.5f }, "dragging left should lower it, got $reported")
    }

    /**
     * A tap on the divider flips the panes round.
     *
     * The divider is the only thing on screen belonging to both panes, so a gesture about their
     * arrangement belongs there - and a tap is free, because its other gesture is a drag.
     */
    @Test
    fun tappingTheDividerAsksForTheSplitToBeFlipped() {
        layout(SplitAxis.ROW)

        compose.onNodeWithTag(DIVIDER_TAG).performClick()

        assertEquals(1, swaps)
        assertTrue(reported.isEmpty(), "a tap is not a drag")
    }

    @Test
    fun draggingTheDividerIsNotATap() {
        layout(SplitAxis.ROW)

        compose.onNodeWithTag(DIVIDER_TAG).performTouchInput {
            swipeRight(startX = 0f, endX = 300f)
        }

        assertEquals(0, swaps, "a drag must not also flip the panes")
        assertTrue(reported.isNotEmpty())
    }

    /**
     * Dragging the divider off the end stops at the edge instead of throwing.
     *
     * This is a real crash the test found: a Compose weight of zero throws, and a full-width drag
     * reaches zero. The workspace clamps a divider to a fifth of the pane, far short of it - but
     * the layout should not depend on a clamp two layers away to avoid an exception, and a path
     * that set a fraction without going through the model would have taken the app down.
     */
    @Test
    fun aDragPastTheEndStopsAtTheEdgeRatherThanThrowing() {
        layout(SplitAxis.ROW, start = 0.5f)

        // Twice the container's width, in both directions, with nothing clamping in between.
        compose.onNodeWithTag(DIVIDER_TAG).performTouchInput {
            swipeRight(startX = 0f, endX = 600f)
        }
        compose.onNodeWithTag(DIVIDER_TAG).performTouchInput {
            swipeLeft(startX = 0f, endX = -600f)
        }

        assertTrue(reported.isNotEmpty())
        assertTrue(reported.max() > 0.9f, "the divider should have reached the far edge")
        assertTrue(reported.min() < 0.1f, "and the near one")
        // Both panes still exist and still have a size, which is what the exception took away.
        compose.onNodeWithTag("first").assertIsDisplayed()
        compose.onNodeWithTag("second").assertIsDisplayed()
    }

    /** A finger that comes down just beside the line would draw on the paper otherwise. */
    @Test
    fun aFingerJustBesideTheLineMovesItToo() {
        layout(SplitAxis.ROW)
        compose.onNodeWithTag("first").performTouchInput { swipe(centerRight - Offset(6.dp.toPx(), 0f), center, durationMillis = 200) }
        compose.waitForIdle()
        assertTrue(reported.isNotEmpty() && reported.last() < 0.4f, "$reported")
        assertEquals(0, swaps)
    }
}
