package com.example.noteapp.storage

import android.app.AppOpsManager
import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.storage.Place
import com.example.noteapp.storage.StorageStartup.State
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment

/** Two NoteApps on one device: the start of the second. One test, as the start happens once in a process. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class StorageStartupTest {
    private val app: Application = RuntimeEnvironment.getApplication()

    @After fun tearDown() {
        if (GlobalContext.getOrNull() != null) stopKoin()
        StorageStartup.forgetForTest()
    }

    @Test
    fun notesAnotherAppUsesAreNotTouchedUntilThePersonSaysSo() {
        ShadowEnvironment.addExternalDir("shared")
        // "All files access", as given on its settings page.
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, AppOpsManager.MODE_ALLOWED)
        val other = if (app.packageName.endsWith(".debug")) app.packageName.removeSuffix(".debug") else app.packageName + ".debug"
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = other; versionName = "0.9"; applicationInfo = ApplicationInfo().apply { packageName = other; name = "NoteApp" } })
        val root = LibraryLocation.root(app, Place.PUBLIC)!!.apply { mkdirs() }
        // As a build leaves it that does not yet say who it is.
        val settings = File(root, "settings.json").apply { writeText("{}") }

        StorageStartup.begin(app)

        val waiting = assertIs<State.UsedElsewhere>(StorageStartup.state.value)
        assertTrue(waiting.name.endsWith("0.9"), waiting.name)
        assertFalse(waiting.isOpenHere)
        assertNull(GlobalContext.getOrNull())
        assertEquals(listOf("settings.json"), root.list()!!.toList())
        assertEquals("{}", settings.readText())

        StorageStartup.takeOver(app)

        assertEquals(State.Ready, StorageStartup.state.value)
        assertEquals(Place.PUBLIC, StorageStartup.current)
        assertTrue(app.packageName in File(root, "used-by.json").readText())
        assertTrue(GlobalContext.get().get<SettingsStore>().actorId().value.isNotEmpty())
        StorageStartup.recheck(app)
        assertEquals(State.Ready, StorageStartup.state.value)

        // The other one takes them back while this one is still there.
        File(root, "used-by.json").writeText("""{"app":"$other"}""")
        assertFalse(StorageStartup.isStillMine(app))
        StorageStartup.recheck(app)
        assertTrue(assertIs<State.UsedElsewhere>(StorageStartup.state.value).isOpenHere)

        // A start with nobody to ask about: it says who uses the notes, for the next app to see.
        File(root, "used-by.json").delete()
        stopKoin()
        StorageStartup.forgetForTest()
        StorageStartup.begin(app)
        assertEquals(State.Ready, StorageStartup.state.value)
        assertTrue(app.packageName in File(root, "used-by.json").readText())
    }
}
