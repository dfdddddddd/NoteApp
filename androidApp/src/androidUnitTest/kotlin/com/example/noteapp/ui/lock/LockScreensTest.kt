package com.example.noteapp.ui.lock

import android.content.ClipboardManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.platform.isMarkedSecret
import com.example.noteapp.ui.library.EXPORT_SELECTED_TAG
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.library.LibraryScreen
import com.example.noteapp.ui.library.noteLockTag
import com.example.noteapp.ui.library.noteMenuTag
import com.example.noteapp.ui.library.noteTag
import com.example.noteapp.ui.note.NoteEditorScreen
import com.example.noteapp.ui.note.tools.EXPORT_SHARE_TAG
import com.example.noteapp.ui.note.tools.NoteAction
import com.example.noteapp.ui.note.tools.noteActionTag
import com.example.noteapp.ui.settings.LOCK_CHANGE_PASSWORD_TAG
import com.example.noteapp.ui.settings.LOCK_NEW_CODE_TAG
import com.example.noteapp.ui.settings.LockSection
import com.example.noteapp.ui.theme.NoteAppTheme
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The questions around locked notes, answered as a person would. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1280dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LockScreensTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val library = LibraryFixture()
    private val locking: NoteLocking = library.koin.get()
    private val locks: NoteLocks = library.koin.get()
    private val lock = LockViewModel(locking, random = Random(3))

    @After
    fun tearDown() = library.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); condition() }
    private fun show(content: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        NoteAppTheme { CompositionLocalProvider(LocalNoteLock provides lock) { content(); LockDialogs(lock) } }
    }

    private fun showLibrary() {
        show { LibraryScreen(library.viewModel, onOpenSettings = {}) }
        waitFor { !library.viewModel.state.value.loading }
    }

    private fun exists(tag: String) = runCatching { compose.onNodeWithTag(tag).assertExists() }.isSuccess
    private fun type(tag: String, text: String) = compose.onNodeWithTag(tag).performTextReplacement(text)
    private fun confirm() = compose.onNodeWithTag(LOCK_CONFIRM_TAG).performClick()
    private fun textOf(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString("") { it.text }

    private fun chooseInMenu(id: NoteId) {
        compose.onNodeWithTag(noteMenuTag(id), useUnmergedTree = true).performClick()
        compose.onNodeWithTag(noteLockTag(id)).performClick()
    }

    private fun writeDownTheWords(): List<String> {
        waitFor { exists(lockWordTag(0)) }
        val words = List(12) { textOf(lockWordTag(it)) }
        confirm()
        val asked = (lock.step.value as LockStep.CheckCode).places
        type(lockCheckTag(0), words[asked[0]])
        type(lockCheckTag(1), words[asked[1]].uppercase() + " ")
        confirm()
        return words
    }

    private fun chooseThePassword(password: String = "password") = runBlocking { locking.keep(locking.preparePassword(password, RecoveryWords.Language.ENGLISH)) }

    @Test
    fun theFirstNoteIsLockedWithAPasswordAndTwelveWords() {
        val id = library.note(1, "Diary")
        showLibrary()
        chooseInMenu(id)
        type(LOCK_PASSWORD_TAG, "short")
        type(LOCK_PASSWORD_AGAIN_TAG, "short")
        compose.onNodeWithTag(LOCK_CONFIRM_TAG).assertIsNotEnabled()
        type(LOCK_PASSWORD_TAG, "password")
        compose.onNodeWithTag(LOCK_CONFIRM_TAG).assertIsNotEnabled()
        type(LOCK_PASSWORD_AGAIN_TAG, "password")
        compose.onNodeWithTag(LOCK_CONFIRM_TAG).assertIsEnabled()
        confirm()
        waitFor { exists(lockWordTag(0)) }
        val words = List(12) { textOf(lockWordTag(it)) }
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!
        assertTrue(dialog.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0, "the words could be photographed")

        compose.onNodeWithText("Copy").performScrollTo().performClick()
        val clip = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(words.joinToString(" "), clip.getItemAt(0).text.toString())
        assertTrue(isMarkedSecret(clip.description), "a keyboard would show the code")

        confirm()
        assertFalse(locks.hasPassword || locks.isLocked(id), "nothing counts before the words are safe")
        type(lockCheckTag(0), "nonsense")
        type(lockCheckTag(1), "nonsense")
        confirm()
        assertTrue((lock.step.value as LockStep.CheckCode).wrong)
        compose.onNodeWithText("Show the words").performClick()
        assertEquals(words, writeDownTheWords())
        waitFor { locks.isLocked(id) && lock.step.value == null }
        compose.onAllNodesWithContentDescription("Locked", useUnmergedTree = true).fetchSemanticsNodes().let { assertEquals(1, it.size) }

        // The next one needs none of it.
        val next = library.note(2, "Letters")
        library.viewModel.refresh()
        waitFor { exists(noteTag(next)) }
        chooseInMenu(next)
        waitFor { locks.isLocked(next) && lock.step.value == null }
        val entropy = (RecoveryWords.read(words.joinToString(" ")) as RecoveryWords.Reading.Good).entropy
        locks.forget()
        assertTrue(locks.unlockWithCode(entropy, id))
    }

    @Test
    fun givingUpOnTheWordsLocksNothing() {
        val id = library.note(1, "Diary")
        showLibrary()
        chooseInMenu(id)
        type(LOCK_PASSWORD_TAG, "password")
        type(LOCK_PASSWORD_AGAIN_TAG, "password")
        confirm()
        waitFor { exists(lockWordTag(0)) }
        compose.onNodeWithText("Cancel").performClick()
        waitFor { lock.step.value == null }
        assertFalse(locks.hasPassword || locks.isLocked(id))
    }

    @Test
    fun aLockedNoteAsksBeforeItIsOpened() {
        val id = library.note(1, "Diary")
        chooseThePassword()
        runBlocking { locking.lock(id) }
        locks.forget()
        val opened = mutableListOf<NoteId>()
        showLibrary()
        val listening = CoroutineScope(Dispatchers.Unconfined).launch { library.viewModel.openNote.collect { opened += it } }
        compose.onNodeWithTag(noteTag(id)).performClick()
        waitFor { exists(LOCK_PASSWORD_TAG) }
        assertTrue(opened.isEmpty())
        type(LOCK_PASSWORD_TAG, "wrongword")
        confirm()
        waitFor { (lock.step.value as? LockStep.Password)?.wrong == true }
        type(LOCK_PASSWORD_TAG, "password")
        confirm()
        waitFor { opened == listOf(id) && lock.step.value == null }
        listening.cancel()
    }

    @Test
    fun aForgottenPasswordIsReplacedWithTheHelpOfTheWords() {
        val id = library.note(1, "Diary")
        val prepared = locking.preparePassword("password", RecoveryWords.Language.ENGLISH)
        locking.keep(prepared)
        runBlocking { locking.lock(id) }
        locks.forget()
        val editor = library.editor(id)
        show { NoteEditorScreen(editor, onBack = {}) }
        waitFor { exists(LOCK_UNLOCK_TAG) }
        compose.onNodeWithTag(LOCK_UNLOCK_TAG).performClick()
        compose.onNodeWithTag(LOCK_FORGOTTEN_TAG).performClick()

        fun saysAfter(typed: String): String {
            type(LOCK_CODE_TAG, typed)
            confirm()
            waitFor { (lock.step.value as? LockStep.Code)?.problem != null }
            return (lock.step.value as LockStep.Code).problem!!
        }
        val words = prepared.words
        assertEquals("The code has 12 words. This is 11.", saysAfter(words.drop(1).joinToString(" ")))
        assertEquals("“bitcoins” is not one of the words. It may be mistyped.", saysAfter((words.drop(1) + "bitcoins").joinToString(" ")))
        val another = RecoveryWords.of(ByteArray(16) { 7 }, RecoveryWords.Language.ENGLISH)
        assertTrue("not the one for these notes" in saysAfter(another.joinToString(" ")))

        type(LOCK_CODE_TAG, words.withIndex().joinToString("\n") { (place, word) -> "${place + 1}. $word" })
        confirm()
        waitFor { lock.step.value == LockStep.NewPassword(first = false) }
        type(LOCK_PASSWORD_TAG, "another one")
        type(LOCK_PASSWORD_AGAIN_TAG, "another one")
        confirm()
        waitFor { lock.step.value == null && editor.state.value.pages.isNotEmpty() }
        locks.forget()
        assertFalse(locks.unlock("password"))
        assertTrue(locks.unlock("another one", id))
    }

    @Test
    fun exportingSeveralNotesAsksWhenOneOfThemIsLocked() {
        val id = library.note(1, "Diary")
        library.note(2, "Shopping")
        chooseThePassword()
        runBlocking { locking.lock(id) }
        locks.forget()
        showLibrary()
        library.viewModel.startSelecting(null)
        library.viewModel.selectAll()
        waitFor { library.viewModel.state.value.selected.size == 2 && exists(EXPORT_SELECTED_TAG) }
        compose.onNodeWithTag(EXPORT_SELECTED_TAG).performClick()
        waitFor { exists(LOCK_PASSWORD_TAG) }
        assertFalse(exists(EXPORT_SHARE_TAG))
        type(LOCK_PASSWORD_TAG, "password")
        confirm()
        waitFor { exists(EXPORT_SHARE_TAG) }
    }

    @Test
    fun aNoteIsLockedAndUnlockedFromItsOwnMenuAndCannotBePhotographedMeanwhile() {
        val id = library.note(1, "Diary")
        chooseThePassword()
        val editor = library.editor(id)
        show { NoteEditorScreen(editor, onBack = {}) }
        waitFor { editor.state.value.pages.isNotEmpty() }
        fun secret() = compose.activity.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0
        fun choose(action: NoteAction) {
            compose.onNodeWithContentDescription("Note menu").performClick()
            compose.onNodeWithTag(noteActionTag(action)).performClick()
        }
        assertFalse(secret())
        choose(NoteAction.LOCK)
        waitFor { locks.isLocked(id) && lock.step.value == null }
        compose.waitForIdle()
        assertTrue(secret())
        choose(NoteAction.REMOVE_LOCK)
        waitFor { !locks.isLocked(id) && lock.step.value == null }
        compose.waitForIdle()
        assertFalse(secret())
    }

    @Test
    fun settingsAskForThePasswordBeforeItOrTheCodeIsChanged() {
        val prepared = locking.preparePassword("password", RecoveryWords.Language.ENGLISH)
        locking.keep(prepared)
        show { androidx.compose.foundation.layout.Column { LockSection() } }
        compose.onNodeWithTag(LOCK_CHANGE_PASSWORD_TAG).performClick()
        assertEquals(LockStep.Password(toOpen = false), lock.step.value)
        type(LOCK_PASSWORD_TAG, "password"); confirm()
        waitFor { lock.step.value is LockStep.NewPassword }
        type(LOCK_PASSWORD_TAG, "another one"); type(LOCK_PASSWORD_AGAIN_TAG, "another one"); confirm()
        waitFor { lock.step.value == null }
        locks.forget()
        assertTrue(locks.unlock("another one") && !locks.unlock("password"))

        compose.onNodeWithTag(LOCK_NEW_CODE_TAG).performClick()
        type(LOCK_PASSWORD_TAG, "another one"); confirm()
        waitFor { exists(lockWordTag(0)) }
        // Taking the code to another app drops the keys, and must not drop the code.
        locks.forget()
        val words = writeDownTheWords()
        waitFor { lock.step.value == null }
        fun opens(of: List<String>) = locks.unlockWithCode((RecoveryWords.read(of.joinToString(" ")) as RecoveryWords.Reading.Good).entropy)
        assertFalse(opens(prepared.words))
        assertTrue(opens(words))
    }

    @Test
    fun theSheetHasTheWordsOnIt() {
        val words = RecoveryWords.of(ByteArray(16) { it.toByte() }, RecoveryWords.Language.CZECH)
        val png = RecoverySheet.pictureFile(words)
        val picture = android.graphics.BitmapFactory.decodeByteArray(png, 0, png.size)
        assertEquals(RecoverySheet.WIDTH * 3, picture.width)
        // Dark on white where the words are: both columns, all six rows.
        val other = RecoverySheet.picture(words.reversed())
        fun differs(left: Int, right: Int) = (0 until picture.height step 2).count { y -> (left until right step 2).any { x -> picture.getPixel(x, y) != other.getPixel(x, y) } }
        assertTrue(differs(0, picture.width / 2) > 60 && differs(picture.width / 2, picture.width) > 60)
        // The same drawing on a page of a PDF. Android's own writer of those does not run here.
        val pages = object : com.example.noteapp.export.PdfPagesWriter {
            val page = android.graphics.Bitmap.createBitmap(RecoverySheet.WIDTH, RecoverySheet.HEIGHT, android.graphics.Bitmap.Config.ARGB_8888)
            override fun page(widthPoints: Int, heightPoints: Int, draw: (androidx.compose.ui.graphics.Canvas) -> Unit) = draw(androidx.compose.ui.graphics.Canvas(android.graphics.Canvas(page)))
            override fun finish() = "pdf".toByteArray()
        }
        assertEquals("pdf", RecoverySheet.pdf(words, pages).decodeToString())
        assertTrue((0 until RecoverySheet.HEIGHT).count { y -> (0 until RecoverySheet.WIDTH).any { x -> android.graphics.Color.red(pages.page.getPixel(x, y)) < 100 } } > 60)
    }
}
