package com.example.noteapp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.sync.SyncStatus
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.SyncWaiting
import com.example.noteapp.ui.theme.NoteAppTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1000dp")
class SyncSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private var status by mutableStateOf(SyncStatus())
    private var offered by mutableStateOf(listOf(CloudService.GOOGLE_DRIVE, CloudService.ONEDRIVE))
    private var network by mutableStateOf(SyncNetwork.WIFI_FOR_BIG_FILES)
    private val done = mutableListOf<String>()

    private fun show() = compose.setContent {
        NoteAppTheme {
            Column {
                SyncSectionContent(status, offered, network, { network = it }, { done += "in $it" }, { done += "now" }, { done += "stop" })
            }
        }
    }

    private val on = SyncStatus(service = CloudService.GOOGLE_DRIVE, user = CloudUser("1", "me@example.com"))

    @Test
    fun aServiceIsChosenBySigningInToIt() {
        show()
        compose.onNodeWithTag(syncSignInTag(CloudService.ONEDRIVE)).performClick()
        compose.onNodeWithTag(syncSignInTag(CloudService.GOOGLE_DRIVE)).performClick()
        assertEquals(listOf("in ONEDRIVE", "in GOOGLE_DRIVE"), done)
        compose.onNodeWithTag(SYNC_NOW_TAG).assertDoesNotExist()
        offered = listOf(CloudService.GOOGLE_DRIVE)
        compose.onNodeWithTag(syncSignInTag(CloudService.ONEDRIVE)).assertDoesNotExist()
        status = SyncStatus(signInTrouble = SyncTrouble.Offline)
        compose.onNodeWithText("No internet connection").assertExists()
    }

    @Test
    fun oneOfTheThreeConnectionsIsChosen() {
        show()
        compose.onNodeWithText("Big files on Wi-Fi only").assertIsSelected()
        compose.onNodeWithText("Wi-Fi only").performClick()
        assertEquals(SyncNetwork.WIFI_ONLY, network)
        compose.onNodeWithText("Wi-Fi and mobile data").performClick()
        assertEquals(SyncNetwork.EVERYTHING, network)
        compose.onNodeWithText("Wi-Fi and mobile data").assertIsSelected()
    }

    @Test
    fun itSaysHowItIsGoing() {
        status = on
        show()
        compose.onNodeWithText("Google Drive · me@example.com").assertExists()
        fun says(text: String, now: SyncStatus) { status = now; compose.onNodeWithTag(SYNC_STATUS_TAG).assertTextEquals(text) }
        says("Not synced yet", on)
        says("Syncing…", on.copy(running = true, trouble = SyncTrouble.StorageFull))
        says("Waiting for Wi-Fi", on.copy(waiting = SyncWaiting.WIFI, waitingFiles = 2))
        says("Up to date, except for 2 files still on their way", on.copy(waitingFiles = 2, lastGoodMillis = 1))
        says("Up to date", on.copy(lastGoodMillis = System.currentTimeMillis()))
        says("Up to date · 5 minutes ago", on.copy(lastGoodMillis = System.currentTimeMillis() - 5 * 60_000 - 5_000))
        says("1 note could not be synced. It will be tried again.", on.copy(trouble = SyncTrouble.SomeNotes(1)))
        compose.onNodeWithTag(SYNC_NOW_TAG).performClick()
        says("You need to sign in again", on.copy(trouble = SyncTrouble.SignIn))
        compose.onNodeWithTag(SYNC_NOW_TAG).assertDoesNotExist()
        compose.onNodeWithTag(syncSignInTag(CloudService.GOOGLE_DRIVE)).performClick()
        assertEquals(listOf("now", "in GOOGLE_DRIVE"), done)
    }

    @Test
    fun stoppingIsAskedAboutFirst() {
        status = on
        show()
        compose.onNodeWithTag(SYNC_STOP_TAG).performClick()
        assertEquals(emptyList(), done)
        compose.onNodeWithText("Stop").performClick()
        assertEquals(listOf("stop"), done)
        compose.onNodeWithText("Stop syncing?").assertDoesNotExist()
    }
}
