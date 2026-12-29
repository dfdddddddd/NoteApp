package com.example.noteapp.sync

import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.core.sync.SyncProblem
import com.example.noteapp.core.sync.cloud.NasAccount
import com.example.noteapp.together.KeptSecret
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/** What is kept of a NAS, and how often one is asked that says no. What it does with files is tested in the core. */
class NasProviderTest {
    private var asked = 0
    private var status = HttpStatusCode.Unauthorized
    private var now = 1_000_000L
    private val secret = object : KeptSecret {
        var kept: String? = null
        override fun get() = kept
        override fun put(text: String?) { kept = text }
    }
    private val lines = NasLines {
        object : NasLine {
            override val client = HttpClient(MockEngine { asked += 1; respond("", status) })
            override fun takeTurnedDown(): String? = null
            override fun close() = Unit
        }
    }
    private fun provider() = NasProvider(lines, secret, FileSystem.SYSTEM, Files.createTempDirectory("nas").toOkioPath(), { now })
    private val account = NasAccount("https://nas:5006", "home/NoteApp", "me", "pass", device = "abc")

    @Test
    fun aNasThatSaysNoIsNotAskedAgainAndAgain() = runTest {
        secret.kept = account.toText()
        val storage = provider().also { assertEquals("nas/home/NoteApp", it.user.value?.label) }.storage()
        repeat(5) { assertFailsWith<SyncProblem.SignInNeeded> { storage.changes(null) }; now += 60_000 }
        assertEquals(1, asked)
        now += 15 * 60_000
        assertFailsWith<SyncProblem.SignInNeeded> { storage.changes(null) }
        assertEquals(2, asked)
    }

    @Test
    fun whatDoesNotWorkChangesNothing() = runTest {
        secret.kept = account.toText()
        val provider = provider()
        assertFailsWith<SyncProblem.SignInNeeded> { provider.connect(account.copy(password = "other")) }
        assertEquals(account.toText(), secret.kept)
        assertEquals(account, provider.last)
        assertEquals(1, asked)
        assertEquals(ServerFault.NOT_PRIVATE, assertFailsWith<SyncProblem.ServerNotReady> { provider.connect(account.copy(address = "http://nas.example.com")) }.fault)
        assertEquals(1, asked, "the password did not leave the device")
        provider.signOut()
        assertNull(secret.kept); assertNull(provider.user.value); assertNull(provider.last)
    }

    @Test
    fun thePasswordIsNotInWhatEndsUpInALog() = assertFalse("pass" in account.toString())
}
