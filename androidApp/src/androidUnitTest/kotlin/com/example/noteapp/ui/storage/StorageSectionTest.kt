package com.example.noteapp.ui.storage

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.noteapp.core.storage.Place
import com.example.noteapp.ui.settings.STORAGE_MOVE_TAG
import com.example.noteapp.ui.settings.STORAGE_PATH_TAG
import com.example.noteapp.ui.settings.StorageSectionContent
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w600dp-h900dp")
class StorageSectionTest {
    @get:Rule
    val compose = createComposeRule()

    private var moves = 0

    private fun section(place: Place?, path: String?, canOffer: Boolean = true, asked: Boolean = false) {
        compose.setContent { StorageSectionContent(place, path, canOffer, asked) { moves += 1 } }
    }

    @Test
    fun thePathOfTheNotesIsShown() {
        section(Place.PUBLIC, "/storage/emulated/0/Documents/NoteApp")
        compose.onNodeWithTag(STORAGE_PATH_TAG).assertIsDisplayed()
        compose.onNodeWithText("/storage/emulated/0/Documents/NoteApp").assertIsDisplayed()
    }

    @Test
    fun inTheVisibleFolderThereIsNothingToMove() {
        section(Place.PUBLIC, "/storage/emulated/0/Documents/NoteApp")
        compose.onNodeWithTag(STORAGE_MOVE_TAG).assertDoesNotExist()
        compose.onNodeWithText("Visible in the Files app", substring = true).assertIsDisplayed()
    }

    @Test
    fun inThePrivateFolderTheMoveIsOfferedAndSaysUninstallingDeletesTheNotes() {
        section(Place.INTERNAL, "/data/user/0/com.example.noteapp/files/library")
        compose.onNodeWithText("uninstalling the app deletes the notes", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(STORAGE_MOVE_TAG).performClick()
        assertEquals(1, moves)
    }

    @Test
    fun afterAskingThePersonIsToldToReopenTheApp() {
        section(Place.INTERNAL, "/x", asked = true)
        compose.onNodeWithText("close the app completely", substring = true).assertIsDisplayed()
    }

    @Test
    fun anOldAndroidIsToldToUseExportInsteadOfOfferedAMoveItCannotDo() {
        section(Place.INTERNAL, "/x", canOffer = false)
        compose.onNodeWithTag(STORAGE_MOVE_TAG).assertDoesNotExist()
        compose.onNodeWithText("Use Export or Share", substring = true).assertIsDisplayed()
    }
}
