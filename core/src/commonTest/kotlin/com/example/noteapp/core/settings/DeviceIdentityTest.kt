package com.example.noteapp.core.settings

import com.example.noteapp.core.newFakeFileSystem
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import okio.Path.Companion.toPath

class DeviceIdentityTest {
    private val visible = "/library/settings.json".toPath()
    private val hidden = "/private/device".toPath()

    @Test
    fun itStaysTheSameOnOneDevice() {
        val files = newFakeFileSystem()
        val first = SettingsStore(files, visible).also { it.load(); DeviceIdentity(files, hidden, Random(1)).confirm(it) }.actorId()
        val second = SettingsStore(files, visible).also { it.load(); DeviceIdentity(files, hidden, Random(2)).confirm(it) }.actorId()
        assertEquals(first, second)
    }

    @Test
    fun aCopiedLibraryDoesNotTakeTheNameAlong() {
        val tablet = newFakeFileSystem()
        val name = SettingsStore(tablet, visible).also { it.load(); DeviceIdentity(tablet, hidden, Random(1)).confirm(it) }.actorId()
        val phone = newFakeFileSystem()
        phone.createDirectories(visible.parent!!)
        phone.write(visible) { write(tablet.read(visible) { readByteString() }) }
        val settings = SettingsStore(phone, visible).also { it.load() }
        assertEquals(name, settings.actorId(), "the copy says it is the tablet")
        DeviceIdentity(phone, hidden, Random(2)).confirm(settings)
        assertNotEquals(name, settings.actorId())
        assertEquals(settings.actorId(), SettingsStore(phone, visible).also { it.load() }.actorId())
    }

    /** At start nothing has read the settings yet. */
    @Test
    fun theSettingsSurviveBeingNamedBeforeTheyWereRead() {
        val files = newFakeFileSystem()
        SettingsStore(files, visible).also { it.load(); it.update { s -> s.copy(fullscreen = !AppSettings().fullscreen, recognitionLanguage = "cs") } }
        val settings = SettingsStore(files, visible)
        DeviceIdentity(files, hidden, Random(1)).confirm(settings)
        for (now in listOf(settings.current, SettingsStore(files, visible).load())) {
            assertEquals("cs", now.recognitionLanguage)
            assertEquals(!AppSettings().fullscreen, now.fullscreen)
            assertEquals(settings.actorId(), now.actorId)
        }
    }
}
