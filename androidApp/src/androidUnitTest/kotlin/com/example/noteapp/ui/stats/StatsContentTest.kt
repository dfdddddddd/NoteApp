package com.example.noteapp.ui.stats

import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.stats.NoteTime
import com.example.noteapp.core.stats.StatsBuilder
import com.example.noteapp.core.stats.TimeSession
import com.example.noteapp.core.stats.TimeStats
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class StatsContentTest {
    @get:Rule val compose = createComposeRule()
    private val day = 86_400_000L
    private val utc = TimeStats.ZoneOffset { 0L }
    private val notes = listOf(
        NoteTime("1", "Maths", "School", listOf(TimeSession(day * 10, day * 10 + 80 * 60_000, 30 * 60_000))),
    )

    private fun show(report: com.example.noteapp.core.stats.StatsReport?, loading: Boolean = false, onPeriod: (StatsPeriod) -> Unit = {}) {
        compose.setContent { StatsContent(StatsPeriod.ALL, report, loading, onPeriod) }
    }

    @Test
    fun theTotalIsSaidInWordsAndSplitIntoWriting() {
        show(StatsBuilder.build(notes, null, utc))
        compose.onNodeWithTag(STATS_TOTAL_TAG).assertTextContains("1 h 20 min")
        compose.onNodeWithTag(statsDayBarTag(10)).assertExists()
    }

    @Test
    fun anEmptyPeriodSaysWhyInsteadOfShowingZeros() {
        show(StatsBuilder.build(emptyList(), null, utc))
        compose.onNodeWithTag(STATS_EMPTY_TAG).assertExists()
        assertEquals(0, compose.onAllNodes(hasTestTag(STATS_TOTAL_TAG)).fetchSemanticsNodes().size)
    }

    @Test
    fun whileLoadingNothingIsClaimed() {
        show(null, loading = true)
        assertEquals(0, compose.onAllNodes(hasTestTag(STATS_EMPTY_TAG)).fetchSemanticsNodes().size)
    }

    @Test
    fun choosingAPeriodReportsIt() {
        var chosen: StatsPeriod? = null
        show(StatsBuilder.build(notes, null, utc)) { chosen = it }
        compose.onNodeWithTag(statsPeriodTag(StatsPeriod.MONTH)).performClick()
        assertEquals(StatsPeriod.MONTH, chosen)
    }
}
