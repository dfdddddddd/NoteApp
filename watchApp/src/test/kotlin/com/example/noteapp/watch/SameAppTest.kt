package com.example.noteapp.watch

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The system brings notes over only between two apps of one id, and the phone looks for a watch by one word. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SameAppTest {
    private fun ids(build: String): List<String> =
        Regex("""applicationId(Suffix)? = "([^"]*)"""").findAll(File(build).readText()).map { it.groupValues[2] }.toList()

    @Test
    fun theWatchAppHasTheIdsOfThePhoneApp() {
        val watch = ids("build.gradle.kts")
        assertEquals(ids("../androidApp/build.gradle.kts"), watch)
        assertTrue("com.example.noteapp" in watch && ".debug" in watch, "$watch")
    }

    @Test
    fun theTwoAppsAreOfOneVersion() {
        fun version(build: String) = Regex("""versionName = "([^"]*)"""").find(File(build).readText())?.groupValues?.get(1)
        assertEquals(version("../androidApp/build.gradle.kts"), version("build.gradle.kts"))
    }

    /** By mistake it would be installed over the phone app, which has the same id. */
    @Test
    fun aPhoneRefusesTheWatchApp() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(Regex("""<uses-library android:name="com.google.android.wearable" android:required="true"""").containsMatchIn(manifest))
    }

    @Test
    fun theWatchSaysWhatThePhoneLooksFor() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(listOf(WatchPlace.CAPABILITY), context.resources.getStringArray(R.array.android_wear_capabilities).toList())
    }

    /** With the app closed, the system starts this when a note comes or goes. */
    @Test
    fun whatThePhoneSendsWakesTheApp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun awoken(path: String) = context.packageManager.queryIntentServices(
            Intent("com.google.android.gms.wearable.DATA_CHANGED", Uri.parse("wear://phone$path")).setPackage(context.packageName), 0,
        ).map { it.serviceInfo.name }
        assertEquals(listOf(WatchPostService::class.java.name), awoken(WatchPlace.Page("a", "p").path))
        assertEquals(emptyList(), awoken("/other"))
    }

    @Test
    fun everyTextIsInCzechToo() {
        fun names(folder: String) = Regex("""<string name="(\w+)">""").findAll(File("src/main/res/$folder/strings.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(names("values"), names("values-cs"))
    }
}
