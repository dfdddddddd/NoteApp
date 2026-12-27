package com.example.noteapp.di

import com.example.noteapp.core.common.NoteId
import com.example.noteapp.core.doc.noteTitle
import com.example.noteapp.core.format.NoteStore
import com.example.noteapp.core.library.LibraryRepository
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.export.NoteExportService
import com.example.noteapp.core.format.NoteHistory
import com.example.noteapp.recognition.MathsReader
import com.example.noteapp.platform.DesktopFolders
import com.example.noteapp.sync.SyncService
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.koin.core.context.stopKoin

class StartAppTest {
    private val folders = DesktopFolders(false, Files.createTempDirectory("app").toFile(), { null })

    @AfterTest fun stop() = stopKoin()

    @Test
    fun everythingTheScreensAskForIsThere() {
        val koin = startApp(folders).koin
        koin.get<LibraryRepository>(); koin.get<SettingsStore>(); koin.get<NoteExportService>(); koin.get<SyncService>()
        assertTrue(koin.get<AppPlaces>().asset(MathsReader.MODEL).size > 10_000, "the maths model came along")
    }

    @Test
    fun aNoteIsThereTheNextTime() {
        val id = NoteId("next000000000000")
        startApp(folders).koin.let { koin -> koin.get<NoteStore>().create(id, koin.get<SettingsStore>().actorId(), "Next time").close() }
        stopKoin()
        val koin = startApp(folders).koin
        koin.get<NoteStore>().open(id, koin.get<SettingsStore>().actorId()).use { assertEquals("Next time", it.document.state.noteTitle) }
        assertTrue(File(folders.library, "used-by.json").readText().contains("desktop"))
    }
}

/** What cannot be done on a computer is not offered on one. */
class WhatIsOfferedTest {
    @Test
    fun nothingThatDoesNotWorkIsInTheMenus() {
        val offered = com.example.noteapp.ui.note.tools.noteMenuEntries(paged = true, pageCount = 3, canSync = true, locked = false).toString()
        assertTrue("RENAME" in offered)
        for (action in listOf("RECORD", "READ_HANDWRITING", "SHARE")) assertTrue(action !in offered, action)
        val sections = com.example.noteapp.ui.settings.shownSections()
        assertTrue(com.example.noteapp.ui.settings.SettingsSection.SYNC in sections && com.example.noteapp.ui.settings.SettingsSection.STORAGE in sections)
        assertTrue(com.example.noteapp.ui.settings.findSettings("wi-fi").none { it.section == com.example.noteapp.ui.settings.SettingsSection.SYNC }, "a computer does not know what its connection costs")
        assertTrue(com.example.noteapp.ui.settings.findSettings("onedrive").isNotEmpty())
    }
}
