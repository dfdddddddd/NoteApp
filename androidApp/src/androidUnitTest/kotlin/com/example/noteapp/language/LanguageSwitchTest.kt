package com.example.noteapp.language

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Choosing a language, on Androids that keep the choice themselves and on those that do not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class LanguageSwitchTest {

    /** An activity that takes its language the way [com.example.noteapp.MainActivity] does. */
    class Screen : Activity() {
        override fun attachBaseContext(newBase: Context) {
            AppLanguages.setDefaults(newBase)
            super.attachBaseContext(AppLanguages.localised(newBase))
        }
    }

    private val application: Context = ApplicationProvider.getApplicationContext()
    private val usual = LocaleList.getDefault()
    private val keptBySystem = AppLanguages.systemKeepsChoice

    @BeforeTest
    fun older() { AppLanguages.systemKeepsChoice = false }

    @AfterTest
    fun putBack() {
        AppLanguages.systemKeepsChoice = keptBySystem
        LocaleList.setDefault(usual)
    }

    private fun open() = Robolectric.buildActivity(Screen::class.java).setup()

    @Test
    fun untilOneIsChosenTheAppSpeaksTheTabletsLanguage() {
        assertNull(AppLanguages.chosen(application))
        assertEquals("Settings", appText(Res.string.action_settings))
        assertEquals("Settings", appText(Res.string.action_settings))
    }

    @Test
    fun aChosenLanguageIsOnTheScreenAndInMessagesAndLasts() {
        val screen = open()
        AppLanguages.choose(screen.get(), "cs")
        assertEquals("cs", AppLanguages.chosen(application))
        screen.recreate()
        assertEquals("Nastavení", appText(Res.string.action_settings))
        assertEquals("Nastavení", appText(Res.string.action_settings))
        assertEquals("5 stránek", appCount(Res.plurals.note_page_count, 5))
        assertEquals("cs", Locale.getDefault().language, "dates and decimal commas go by this")
        assertEquals("Nastavení", appText(Res.string.action_settings), "the next start")
    }

    @Test
    fun theTabletsLanguageComesBack() {
        val screen = open()
        AppLanguages.choose(screen.get(), "cs")
        screen.recreate()
        AppLanguages.choose(screen.get(), null)
        screen.recreate()
        assertNull(AppLanguages.chosen(application))
        assertEquals("Settings", appText(Res.string.action_settings))
        assertEquals("en", Locale.getDefault().language)
    }

    @Test
    @Config(qualifiers = "cs")
    fun englishCanBeChosenOnACzechTablet() {
        val screen = open()
        assertEquals("Nastavení", appText(Res.string.action_settings))
        AppLanguages.choose(screen.get(), "en")
        screen.recreate()
        assertEquals("Settings", appText(Res.string.action_settings))
        assertEquals("Settings", appText(Res.string.action_settings))
    }

    /** From Android 13 the tablet's own settings can change it too, and may add a country to it. */
    @Test
    fun aSystemThatKeepsTheChoiceIsAskedAndTold() {
        AppLanguages.systemKeepsChoice = true
        val system = application.getSystemService(LocaleManager::class.java)
        val screen = open().get()
        AppLanguages.choose(screen, "cs")
        assertEquals("cs", system.applicationLocales.toLanguageTags())
        assertEquals("cs", AppLanguages.chosen(application))
        system.applicationLocales = LocaleList.forLanguageTags("cs-CZ")
        assertEquals("cs", AppLanguages.chosen(application))
        AppLanguages.choose(screen, null)
        assertEquals("", system.applicationLocales.toLanguageTags())
        assertNull(AppLanguages.chosen(application))
    }
}
