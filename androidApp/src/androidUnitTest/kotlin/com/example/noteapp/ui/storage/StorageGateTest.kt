package com.example.noteapp.ui.storage

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.storage.LibraryMigration
import com.example.noteapp.core.storage.Place
import com.example.noteapp.core.storage.Placement
import com.example.noteapp.storage.StorageStartup
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
class StorageGateTest {
    @get:Rule
    val compose = createComposeRule()

    private var allowed = 0
    private var declined = 0
    private var continued = 0

    private fun gate(state: StorageStartup.State) {
        compose.setContent {
            StorageGateContent(state, onAllow = { allowed += 1 }, onDecline = { declined += 1 }, onContinue = { continued += 1 })
        }
    }

    private val offer = StorageStartup.State.AwaitingChoice(Placement.NeedsAccess.Reason.OFFER, Place.APP_EXTERNAL)
    private val lost = StorageStartup.State.AwaitingChoice(Placement.NeedsAccess.Reason.ACCESS_LOST, Place.INTERNAL)

    @Test
    fun theOfferSaysWhereTheNotesWillBeAndThatDecliningMovesNothing() {
        gate(offer)

        compose.onNodeWithText("Keep your notes where you can see them").assertIsDisplayed()
        compose.onNodeWithText("Documents/NoteApp", substring = true).assertIsDisplayed()
        compose.onNodeWithText("nothing moves", substring = true).assertIsDisplayed()
    }

    @Test
    fun allowAndNotNowAreReportedToTheirOwnCallbacks() {
        gate(offer)

        compose.onNodeWithTag(GATE_ALLOW_TAG).performClick()
        compose.onNodeWithTag(GATE_DECLINE_TAG).performClick()

        assertEquals(1 to 1, allowed to declined)
        assertEquals(0, continued)
    }

    /** The risky case: say plainly that carrying on gives an empty library and deletes nothing. */
    @Test
    fun lostAccessSaysTheNotesAreNotDeletedAndWhatContinuingMeans() {
        gate(lost)

        compose.onNodeWithText("Your notes need access to Documents").assertIsDisplayed()
        compose.onNodeWithText("not deleted", substring = true).assertIsDisplayed()
        compose.onNodeWithText("empty library", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Continue without my notes").assertIsDisplayed()
    }

    @Test
    fun movingShowsHowFarItHasGotAndToKeepTheAppOpen() {
        gate(StorageStartup.State.Moving(3, 12))

        compose.onNodeWithText("Moving your notes").assertIsDisplayed()
        compose.onNodeWithText("3 of 12").assertIsDisplayed()
        compose.onNodeWithTag(GATE_PROGRESS_TAG).assertIsDisplayed()
        compose.onNodeWithText("keep the app open", substring = true).assertIsDisplayed()
    }

    @Test
    fun movingWithNothingCountedYetDoesNotShowZeroOfZero() {
        gate(StorageStartup.State.Moving(0, 0))
        compose.onNodeWithText("Getting ready").assertIsDisplayed()
    }

    @Test
    fun aReportOffersContinueAndSaysNothingWasDeleted() {
        val result = LibraryMigration.Result(listOf("a", "b"), listOf("c"), emptyList(), emptyList())
        gate(StorageStartup.State.MoveReport(result, Place.PUBLIC))

        compose.onNodeWithText("Nothing was deleted", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(GATE_CONTINUE_TAG).performClick()
        assertEquals(1, continued)
    }

    @Test
    fun notesThatAnotherAppUsesAreOnlyTakenWhenAsked() {
        var (taken, left) = 0 to 0
        compose.setContent {
            StorageGateContent(StorageStartup.State.UsedElsewhere("NoteApp 0.9.10", false), {}, {}, {}, onTakeOver = { taken += 1 }, onLeave = { left += 1 })
        }
        compose.onNodeWithText("were last used by NoteApp 0.9.10", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(GATE_LEAVE_TAG).performClick()
        assertEquals(0 to 1, taken to left)
        compose.onNodeWithTag(GATE_TAKE_OVER_TAG).performClick()
        assertEquals(1 to 1, taken to left)
    }

    // ------------------------------------------------------------------ the words of a report

    @Test
    fun theReportCountsWhatMovedAndWhatDidNotAndWhy() {
        val text = reportText(LibraryMigration.Result(listOf("a", "b"), listOf("c"), listOf("d", "e"), listOf("settings.json")))

        assertTrue("2 notes were moved." in text, text)
        assertTrue("1 note was not moved because a note with the same identity" in text, text)
        assertTrue("2 notes could not be copied and checked, so they were not moved." in text, text)
        assertTrue("settings.json, which was kept" in text, text)
    }

    @Test
    fun oneNoteIsSingular() {
        val text = reportText(LibraryMigration.Result(listOf("a"), emptyList(), listOf("b"), emptyList()))
        assertTrue("1 note was moved." in text && "1 note could not be copied and checked, so it was not moved." in text, text)
    }
}
