package com.example.noteapp.ui.lock

import android.app.Activity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.lock.NoteLocks
import com.example.noteapp.core.lock.RecoveryWords
import com.example.noteapp.lock.FingerprintCiphers
import com.example.noteapp.lock.FingerprintKeys
import com.example.noteapp.lock.FingerprintLock
import com.example.noteapp.lock.FingerprintPrompt
import com.example.noteapp.lock.FingerprintReader
import com.example.noteapp.lock.LocalFingerprintPrompt
import com.example.noteapp.lock.NoteLocking
import com.example.noteapp.ui.library.LibraryFixture
import com.example.noteapp.ui.settings.LOCK_CHANGE_PASSWORD_TAG
import com.example.noteapp.ui.settings.LOCK_FINGERPRINT_SWITCH_TAG
import com.example.noteapp.ui.settings.LockSection
import com.example.noteapp.ui.theme.NoteAppTheme
import java.io.File
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Locked notes opened with a finger. The finger and the device's secure hardware are played by the test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class, qualifiers = "w1280dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FingerprintTest {
    @get:Rule
    val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private class Hardware : FingerprintCiphers {
        var key: SecretKey? = null
        override fun toClose(): Cipher {
            key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
        }
        override fun toOpen(iv: ByteArray): Cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, checkNotNull(key), GCMParameterSpec(128, iv)) }
        override fun forget() { key = null }
    }

    private class Finger : FingerprintPrompt {
        var ready = FingerprintReader.Readiness.READY
        var answer: String? = null
        var asked = 0
        override fun readiness(activity: Activity) = ready
        override suspend fun read(activity: Activity, cipher: Cipher, title: String): String? { asked++; return answer }
    }

    private val directory: File = Files.createTempDirectory("fingerprint").toFile()
    private val file = File(directory, "lock/fingerprint")
    private val hardware = Hardware()
    private val finger = Finger()
    private val keys = FingerprintKeys(file, hardware)
    private val library = LibraryFixture()
    private val locking: NoteLocking = library.koin.get()
    private val locks: NoteLocks = library.koin.get()
    private val lock = LockViewModel(locking, keys, Random(3))
    private var opened = 0

    @After
    fun tearDown() {
        library.close()
        directory.deleteRecursively()
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(20_000) { library.idle(); condition() }
    private fun exists(tag: String) = runCatching { compose.onNodeWithTag(tag).assertExists() }.isSuccess
    private fun password(text: String) {
        waitFor { exists(LOCK_PASSWORD_TAG) }
        compose.onNodeWithTag(LOCK_PASSWORD_TAG).performTextReplacement(text)
        compose.onNodeWithTag(LOCK_CONFIRM_TAG).performClick()
    }

    private fun show() = compose.setContent {
        NoteAppTheme {
            CompositionLocalProvider(LocalNoteLock provides lock, LocalFingerprintPrompt provides finger) {
                androidx.compose.foundation.layout.Column { LockSection() }
                LockDialogs(lock)
            }
        }
    }

    private fun lockedNote(n: Int, password: String = "password"): NoteId {
        val id = library.note(n, "Diary $n")
        if (!locks.hasPassword) locking.keep(locking.preparePassword(password, RecoveryWords.Language.ENGLISH))
        var done = false
        CoroutineScope(Dispatchers.Main).launch { locking.lock(id) { _, _ -> }; done = true }
        waitFor { done }
        return id
    }

    private fun turnOn() {
        compose.onNodeWithTag(LOCK_FINGERPRINT_SWITCH_TAG).performClick()
        password("password")
        waitFor { keys.isOn.value || lock.message.value != null }
    }

    private fun lockAll() {
        locking.lockNow()
        waitFor { !locks.isUnlocked }
        lock.dismissMessage()
    }

    @Test
    fun aFingerOpensALockedNoteOnceItIsTurnedOnWithThePassword() {
        val id = lockedNote(1)
        show()
        compose.onNodeWithTag(LOCK_FINGERPRINT_SWITCH_TAG).assertIsOff().performClick()
        // Even though the notes are open now.
        password("something else")
        waitFor { (lock.step.value as? LockStep.Password)?.wrong == true }
        assertEquals(0, finger.asked)
        password("password")
        waitFor { keys.isOn.value }
        assertEquals(1, finger.asked)
        compose.onNodeWithTag(LOCK_FINGERPRINT_SWITCH_TAG).assertIsOn()

        lockAll()
        assertFalse(locking.canOpen(id))
        lock.withOpen(id) { opened++ }
        waitFor { opened == 1 }
        assertTrue(locking.canOpen(id))
        assertNull(lock.step.value)
        assertEquals(2, finger.asked)
    }

    @Test
    fun whoeverDoesNotWantToGiveAFingerTypesThePassword() {
        val id = lockedNote(1)
        show()
        turnOn()
        lockAll()
        finger.answer = ""
        val said = org.robolectric.shadows.ShadowToast.shownToastCount()
        lock.withOpen(id) { opened++ }
        waitFor { finger.asked == 2 && lock.reading.value == null }
        assertTrue(exists(LOCK_FINGERPRINT_TAG))
        assertFalse(locks.isUnlocked)
        compose.waitForIdle()
        assertNull(lock.message.value, "nothing went wrong")
        assertEquals(said, org.robolectric.shadows.ShadowToast.shownToastCount(), "an empty message was shown")
        // Asked again when they change their mind.
        compose.onNodeWithTag(LOCK_FINGERPRINT_TAG).performClick()
        waitFor { finger.asked == 3 && lock.reading.value == null }
        assertEquals(0, opened)
        password("password")
        waitFor { opened == 1 }
        assertTrue(keys.isOn.value)
    }

    @Test
    fun itStaysOffWhenTheFingerIsNotReadWhileItIsTurnedOn() {
        lockedNote(1)
        show()
        finger.answer = "Too many attempts"
        turnOn()
        assertEquals("Too many attempts", lock.message.value)
        assertFalse(keys.isOn.value || file.exists())
        assertNull(hardware.key)
    }

    @Test
    fun aFingerAddedToTheDeviceSinceDoesNotOpenAnything() {
        val id = lockedNote(1)
        show()
        turnOn()
        lockAll()
        // What Android does with the key then.
        hardware.key = null
        lock.withOpen(id) { opened++ }
        waitFor { lock.message.value != null }
        assertEquals(1, finger.asked)
        assertFalse(keys.isOn.value || file.exists())
        assertFalse(exists(LOCK_FINGERPRINT_TAG))
        password("password")
        waitFor { opened == 1 }
    }

    @Test
    fun aNewPasswordNeedsTheOldOneAndTheFingerStillWorksAfterIt() {
        val id = lockedNote(1)
        show()
        turnOn()
        compose.onNodeWithTag(LOCK_CHANGE_PASSWORD_TAG).performClick()
        waitFor { exists(LOCK_PASSWORD_TAG) }
        assertFalse(exists(LOCK_FINGERPRINT_TAG), "a finger must not be enough to change the password")
        assertEquals(1, finger.asked)
        password("password")
        waitFor { exists(LOCK_PASSWORD_AGAIN_TAG) }
        compose.onNodeWithTag(LOCK_PASSWORD_AGAIN_TAG).performTextReplacement("another one")
        password("another one")
        waitFor { lock.step.value == null && !locks.unlock("password") }

        lockAll()
        lock.withOpen(id) { opened++ }
        waitFor { opened == 1 }
    }

    /** Such as one locked on another device before the two were synced. */
    @Test
    fun aNoteWithAPasswordOfItsOwnSaysThatTheFingerIsNotForIt() {
        val id = lockedNote(1)
        show()
        turnOn()
        val kept = file.readBytes()
        // What was kept is of other notes than this one.
        keys.close(hardware.toClose(), mapOf("other" to ByteArray(32)))
        assertFalse(kept.contentEquals(file.readBytes()))
        lockAll()
        lock.withOpen(id) { opened++ }
        waitFor { lock.message.value != null }
        assertEquals(0, opened)
        assertFalse((lock.step.value as LockStep.Password).fingerprint)
        assertTrue(keys.isOn.value)
        password("password")
        waitFor { opened == 1 }
    }

    @Test
    fun turnedOffNothingIsKept() {
        val id = lockedNote(1)
        show()
        turnOn()
        compose.onNodeWithTag(LOCK_FINGERPRINT_SWITCH_TAG).performClick()
        waitFor { !keys.isOn.value }
        assertFalse(file.exists())
        assertNull(hardware.key)
        lockAll()
        lock.withOpen(id) { opened++ }
        waitFor { exists(LOCK_PASSWORD_TAG) }
        assertFalse(exists(LOCK_FINGERPRINT_TAG))
        assertEquals(1, finger.asked)
    }

    @Test
    fun settingsOfferItOnlyWhereItCanWork() {
        lockedNote(1)
        finger.ready = FingerprintReader.Readiness.NONE_ADDED
        show()
        compose.onNodeWithText("Add a fingerprint in the settings of the device first.").assertExists()
        assertFalse(exists(LOCK_FINGERPRINT_SWITCH_TAG))
        // Added, and back again.
        finger.ready = FingerprintReader.Readiness.READY
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitFor { exists(LOCK_FINGERPRINT_SWITCH_TAG) }
        finger.ready = FingerprintReader.Readiness.NOT_POSSIBLE
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        waitFor { !exists(LOCK_FINGERPRINT_SWITCH_TAG) }
        compose.onNodeWithText("Open with a fingerprint").assertDoesNotExist()
    }

    @Test
    fun whatIsKeptCannotBeReadWithoutTheKey() {
        val secret = ByteArray(32) { it.toByte() }
        keys.close(keys.toClose(), mapOf("a" to secret, "b" to ByteArray(32) { 9 }))
        val again = FingerprintKeys(file, hardware)
        assertTrue(again.isOn.value, "it has to be on after a restart")
        assertFalse(library.koin.get<FingerprintLock>().isOn.value, "the app's own is off until somebody turns it on")
        val kept = again.open(assertNotNull(again.toOpen()))
        assertEquals(setOf("a", "b"), kept.keys)
        assertContentEquals(secret, kept["a"])
        val text = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(java.util.Base64.getEncoder().encodeToString(secret) in text || secret.toString(Charsets.ISO_8859_1) in text)
        assertEquals(listOf("fingerprint"), file.parentFile!!.list()!!.toList(), "nothing half written is left")

        file.writeBytes(file.readBytes().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() })
        assertFailsWith<Exception> { again.open(assertNotNull(again.toOpen())) }
    }
}
