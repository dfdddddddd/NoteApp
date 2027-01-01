package com.example.noteapp.core.settings

import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.CanvasMode
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.library.LibraryView
import com.example.noteapp.core.library.NoteSort
import com.example.noteapp.core.newFakeFileSystem
import com.example.noteapp.core.tools.GestureAction
import com.example.noteapp.core.tools.GestureSettings
import okio.ForwardingFileSystem
import okio.IOException
import okio.Path
import okio.Path.Companion.toPath
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SettingsStoreTest {

    private val path = "/library/settings.json".toPath()

    @Test
    fun firstLaunchGetsDefaultsAndAnActorId() {
        val store = SettingsStore(newFakeFileSystem(), path, Random(1))
        val settings = store.load()

        assertEquals(ThemeMode.FOLLOW_SYSTEM, settings.themeMode)
        assertEquals(CanvasMode.PAGED, settings.defaultCanvasMode)
        assertEquals(NoteSort.MODIFIED, settings.noteSort)
        assertEquals(30, settings.trashRetentionDays)
        assertFalse(settings.drawAheadOfPen, "ink goes only where the pen has been unless asked")
        assertNotNull(settings.actorId, "an actor id must be minted on first launch")
    }

    /** A full device must not end the app because a pen was chosen. */
    @Test
    fun aChoiceHoldsAlsoWhileTheStorageIsFull() {
        var isFull = false
        val files = object : ForwardingFileSystem(newFakeFileSystem()) {
            override fun sink(file: Path, mustCreate: Boolean) = if (isFull) throw IOException("no space left") else super.sink(file, mustCreate)
        }
        val store = SettingsStore(files, path, Random(1)).apply { load() }
        isFull = true
        store.update { it.copy(themeMode = ThemeMode.DARK) }
        assertEquals(ThemeMode.DARK, store.current.themeMode)
        isFull = false
        store.update { it.copy(trashRetentionDays = 7) }
        assertEquals(ThemeMode.DARK, SettingsStore(files, path, Random(2)).load().themeMode)
    }

    /** A switch that moves only when the file is written feels broken where the storage is slow. */
    @Test
    fun aChoiceIsShownBeforeItIsWritten() {
        var seen: ThemeMode? = null
        var store: SettingsStore? = null
        val files = object : ForwardingFileSystem(newFakeFileSystem()) {
            override fun sink(file: Path, mustCreate: Boolean) = super.sink(file, mustCreate).also { seen = store?.current?.themeMode }
        }
        store = SettingsStore(files, path, Random(1)).apply { load() }
        store.update { it.copy(themeMode = ThemeMode.DARK) }
        assertEquals(ThemeMode.DARK, seen)
    }

    /** A slider asks for a write at every step, and which of them runs last is anybody's guess. */
    @Test
    fun whatIsWrittenLastIsWhatWasSetLast() {
        val files = newFakeFileSystem()
        val store = SettingsStore(files, path, Random(1)).apply { load() }
        store.change { it.copy(shapeSnapHoldMillis = 300) }
        store.change { it.copy(shapeSnapHoldMillis = 900) }
        assertEquals(500, SettingsStore(files, path, Random(2)).load().shapeSnapHoldMillis, "it is not written yet")
        store.save()
        store.save()
        assertEquals(900, SettingsStore(files, path, Random(2)).load().shapeSnapHoldMillis)
    }

    /**
     * The actor id is the tie-breaker for concurrent edits, so it must be stable for the lifetime
     * of an install - a new one on every launch would reorder a note's history.
     */
    @Test
    fun actorIdIsStableAcrossRestarts() {
        val fileSystem = newFakeFileSystem()
        val first = SettingsStore(fileSystem, path, Random(1)).load().actorId
        val second = SettingsStore(fileSystem, path, Random(99)).load().actorId
        assertEquals(first, second)
    }

    @Test
    fun updatesPersistAndAreObservable() {
        val fileSystem = newFakeFileSystem()
        val store = SettingsStore(fileSystem, path, Random(1))
        store.load()

        store.update {
            it.copy(
                themeMode = ThemeMode.DARK,
                libraryView = LibraryView.LIST,
                defaultPageSize = PageSize.of(PaperFormat.A5),
                defaultBackground = BackgroundSpec.DOTTED_5MM,
                uiDensity = UiDensity.COMPACT,
            )
        }

        assertEquals(ThemeMode.DARK, store.settings.value.themeMode)
        assertEquals(LibraryView.LIST, store.current.libraryView)

        val reloaded = SettingsStore(fileSystem, path, Random(1)).load()
        assertEquals(ThemeMode.DARK, reloaded.themeMode)
        assertEquals(UiDensity.COMPACT, reloaded.uiDensity)
        assertEquals(PaperFormat.A5, reloaded.defaultPageSize.format)
        assertEquals(BackgroundPattern.DOTTED, reloaded.defaultBackground.pattern)
        assertEquals(5f, reloaded.defaultBackground.spacingMm)
    }

    @Test
    fun updateThatChangesNothingDoesNotRewrite() {
        val fileSystem = newFakeFileSystem()
        val store = SettingsStore(fileSystem, path, Random(1))
        val loaded = store.load()
        val before = fileSystem.metadata(path).size

        store.update { it }
        assertEquals(before, fileSystem.metadata(path).size)
        assertEquals(loaded, store.current)
    }

    /** Being unable to start is far worse than losing preferences. */
    @Test
    fun corruptSettingsFileFallsBackToDefaults() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) { writeUtf8("{ this is not json") }

        val settings = SettingsStore(fileSystem, path, Random(1)).load()
        assertEquals(ThemeMode.FOLLOW_SYSTEM, settings.themeMode)
        assertNotNull(settings.actorId)
    }

    /**
     * Fullscreen became an app-wide preference rather than an editor one, and was renamed with it.
     *
     * The stored key was kept (`@SerialName("fullscreenEditor")`), because a rename that quietly
     * drops the old key would turn the preference back on for everyone who had turned it off -
     * and a preference that resets itself on an update is indistinguishable from a bug.
     */
    @Test
    fun fullscreenKeepsItsStoredNameAcrossTheRename() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) { writeUtf8("""{ "fullscreenEditor": false }""") }

        val settings = SettingsStore(fileSystem, path, Random(1)).load()

        assertFalse(settings.fullscreen, "a preference written by an older build still applies")

        // And back out again under the same key. Written from a fresh store on a clean file, so
        // what is asserted is this build's own output rather than the fixture above.
        val fresh = newFakeFileSystem()
        val store = SettingsStore(fresh, path, Random(1))
        store.load()
        store.update { it.copy(fullscreen = false) }

        assertTrue(
            fresh.read(path) { readUtf8() }.contains("fullscreenEditor"),
            "and it is written back under the same key",
        )
        assertFalse(SettingsStore(fresh, path, Random(1)).load().fullscreen)
    }

    @Test
    fun settingsFileIsHumanReadable() {
        val fileSystem = newFakeFileSystem()
        SettingsStore(fileSystem, path, Random(1)).load()
        val text = fileSystem.read(path) { readUtf8() }
        assertTrue(text.contains("actorId"), "settings should be inspectable by hand: $text")
        assertTrue(text.contains("\n"), "settings should be pretty-printed")
    }

    // ------------------------------------------------------------------ gestures

    /** Adding a setting must not change what the app does until it is chosen. */
    @Test
    fun bothGesturesAreOffByDefault() {
        val settings = SettingsStore(newFakeFileSystem(), path, Random(1)).load()

        assertEquals(GestureAction.OFF, settings.gestures.scribble)
        assertEquals(GestureAction.OFF, settings.gestures.doubleTap)
        assertFalse(settings.gestures.isAnyOn)
    }

    @Test
    fun theGestureChoicesSurviveARestart() {
        val fileSystem = newFakeFileSystem()
        val first = SettingsStore(fileSystem, path, Random(1))
        first.load()
        first.update {
            it.copy(
                gestures = GestureSettings(
                    scribble = GestureAction.REMOVE,
                    doubleTap = GestureAction.SELECT,
                ),
            )
        }

        val reloaded = SettingsStore(fileSystem, path, Random(1)).load()

        assertEquals(GestureAction.REMOVE, reloaded.gestures.scribble)
        assertEquals(GestureAction.SELECT, reloaded.gestures.doubleTap)
        assertTrue(reloaded.gestures.isAnyOn)
    }

    /** A settings file from before this existed has no `gestures` key, and must load as Off. */
    @Test
    fun aSettingsFileFromBeforeGesturesLoadsWithThemOff() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) { writeUtf8("""{ "shapeSnapHoldMillis": 700 }""") }

        val settings = SettingsStore(fileSystem, path, Random(1)).load()

        assertEquals(700L, settings.shapeSnapHoldMillis, "the rest of the file should still apply")
        assertEquals(GestureSettings(), settings.gestures)
    }

    @Test
    fun theDoubleTapDistanceDefaultsToThreeMillimetresAndSurvivesARestart() {
        val fileSystem = newFakeFileSystem()
        val first = SettingsStore(fileSystem, path, Random(1))
        assertEquals(3f, first.load().gestures.doubleTapSlopMm)

        first.update { it.copy(gestures = it.gestures.copy(doubleTapSlopMm = 11.5f)) }

        val reloaded = SettingsStore(fileSystem, path, Random(1)).load()
        assertEquals(11.5f, reloaded.gestures.doubleTapSlopMm)
    }

    /** A file from before the distance existed has no such key, and must load with the default. */
    @Test
    fun aGestureRecordFromBeforeTheDistanceLoadsWithTheDefault() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) {
            writeUtf8("""{ "gestures": { "scribble": "REMOVE", "doubleTap": "SELECT" } }""")
        }

        val gestures = SettingsStore(fileSystem, path, Random(1)).load().gestures

        assertEquals(GestureAction.REMOVE, gestures.scribble)
        assertEquals(GestureAction.SELECT, gestures.doubleTap)
        assertEquals(GestureSettings.DEFAULT_SLOP_MM, gestures.doubleTapSlopMm)
    }

    @Test
    fun theTimeBetweenTapsDefaultsAndSurvivesARestart() {
        val fileSystem = newFakeFileSystem()
        val first = SettingsStore(fileSystem, path, Random(1))
        assertEquals(350, first.load().gestures.doubleTapWindowMillis)

        first.update { it.copy(gestures = it.gestures.copy(doubleTapWindowMillis = 600)) }

        val reloaded = SettingsStore(fileSystem, path, Random(1)).load()
        assertEquals(600, reloaded.gestures.doubleTapWindowMillis)
    }

    /** A record from when only the distance existed has no time, and must load the default. */
    @Test
    fun aGestureRecordFromBeforeTheTimeLoadsWithTheDefault() {
        val fileSystem = newFakeFileSystem()
        fileSystem.createDirectories(path.parent!!)
        fileSystem.write(path) {
            writeUtf8(
                """{ "gestures": { "doubleTap": "TOGGLE_ERASER", "doubleTapSlopMm": 6.0 } }""",
            )
        }

        val gestures = SettingsStore(fileSystem, path, Random(1)).load().gestures

        assertEquals(6f, gestures.doubleTapSlopMm, "the distance should still apply")
        assertEquals(GestureSettings.DEFAULT_WINDOW_MILLIS, gestures.doubleTapWindowMillis)
    }
}

