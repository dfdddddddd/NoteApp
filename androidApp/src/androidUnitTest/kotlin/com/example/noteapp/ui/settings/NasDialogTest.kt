package com.example.noteapp.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.cloud.CloudUser
import com.example.noteapp.core.sync.cloud.NasAccount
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
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h1200dp")
class NasDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private var trouble by mutableStateOf<SyncTrouble?>(null)
    private var connecting by mutableStateOf(false)
    private val tried = mutableListOf<NasAccount>()

    private fun show(last: NasAccount? = null) = compose.setContent {
        NoteAppTheme { NasDialog(last, connecting, trouble, { trouble = null }, { tried += it }, {}) }
    }

    @Test
    fun whatIsTypedIsTriedOut() {
        show()
        compose.onNodeWithTag(NAS_CONNECT_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(NAS_ADDRESS_TAG).performTextInput(" http://nas:5005")
        compose.onNodeWithText("Without https", substring = true).assertExists()
        compose.onNodeWithTag(NAS_ADDRESS_TAG).performTextReplacement("https://nas:5006")
        compose.onNodeWithText("Without https", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(NAS_USER_TAG).performTextInput("me")
        compose.onNodeWithTag(NAS_CONNECT_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(NAS_PASSWORD_TAG).performTextInput(" secret ")
        compose.onNodeWithTag(NAS_CONNECT_TAG).assertIsEnabled().performClick()
        assertEquals("https://nas:5006" to " secret ", tried.single().let { it.address to it.password })
        assertEquals("home/NoteApp" to null, tried.single().let { it.folder to it.certificate })
        trouble = SyncTrouble.WrongPassword
        compose.onNodeWithTag(NAS_TROUBLE_TAG).assertTextContains("did not accept", substring = true)
        connecting = true
        compose.onNodeWithTag(NAS_CONNECT_TAG).assertDoesNotExist()
    }

    /** Trust is given to what was shown, and only by pressing the button that says so. */
    @Test
    fun aCertificateIsShownAndAgreedTo() {
        show(NasAccount("https://nas:5006", "notes", "me", "secret", "OLD"))
        trouble = SyncTrouble.Server(ServerFault.CERTIFICATE, "AB:CD")
        compose.onNodeWithTag(NAS_FINGERPRINT_TAG).assertTextEquals("AB:CD")
        compose.onNodeWithText("Trust this one").performClick()
        assertEquals("AB:CD", tried.single().certificate)
        assertEquals("", tried.single().password, "it is the provider that still has it")
        compose.onNodeWithTag(NAS_ADDRESS_TAG).performTextReplacement("https://other:5006")
        compose.onNodeWithTag(NAS_FINGERPRINT_TAG).assertDoesNotExist()
        compose.onNodeWithTag(NAS_CONNECT_TAG).assertIsNotEnabled()
        compose.onNodeWithTag(NAS_PASSWORD_TAG).performTextInput("x")
        compose.onNodeWithText("Connect").performClick()
        assertEquals(null, tried.last().certificate, "what was agreed to was another server's")
    }

    @Test
    fun theSettingsSayWhatIsWrongWithTheNas() {
        var status by mutableStateOf(SyncStatus())
        compose.setContent { NoteAppTheme { androidx.compose.foundation.layout.Column { SyncSectionContent(status, listOf(CloudService.NAS), SyncNetwork.EVERYTHING, {}, {}, {}, {}) } } }
        compose.onNodeWithText("Use your own NAS").assertExists()
        // How Google is told of the app is still to be found, though there is something to choose.
        compose.onNodeWithTag(SYNC_SETUP_TAG).assertExists()
        val on = SyncStatus(service = CloudService.NAS, user = CloudUser("1", "nas/home/NoteApp"))
        status = on.copy(waiting = SyncWaiting.CONNECTION)
        compose.onNodeWithTag(SYNC_STATUS_TAG).assertTextContains("cannot be reached", substring = true)
        status = on.copy(trouble = SyncTrouble.Server(ServerFault.NO_FOLDER))
        compose.onNodeWithTag(SYNC_STATUS_TAG).assertTextContains("safe on this device", substring = true)
        compose.onNodeWithTag(syncSignInTag(CloudService.NAS)).assertExists()
        compose.onNodeWithTag(SYNC_NOW_TAG).assertExists()
        compose.onNodeWithTag(SYNC_STOP_TAG).performClick()
        compose.onNodeWithText("in nas/home/NoteApp", substring = true).assertExists()
    }
}
