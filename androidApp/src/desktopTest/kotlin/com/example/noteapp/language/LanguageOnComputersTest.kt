package com.example.noteapp.language

import java.io.File
import java.nio.file.Files
import java.util.Calendar
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import okio.Path.Companion.toOkioPath

class LanguageOnComputersTest {
    private val before = Locale.getDefault()
    private val file = File(Files.createTempDirectory("language").toFile(), "kept/language")

    @BeforeTest fun english() = Locale.setDefault(Locale.US)
    @AfterTest fun putBack() { AppLanguage.choose(null); Locale.setDefault(before) }

    @Test
    fun whatIsChosenIsKept() {
        AppLanguage.startWith(file.toOkioPath())
        assertNull(AppLanguage.chosen)
        AppLanguage.choose("cs")
        assertEquals("cs", Locale.getDefault().language)
        AppLanguage.startWith(file.toOkioPath())
        assertEquals("cs", AppLanguage.chosen)
        AppLanguage.choose(null)
        AppLanguage.startWith(file.toOkioPath())
        assertNull(AppLanguage.chosen)
        file.writeText("xx")
        AppLanguage.startWith(file.toOkioPath())
        assertNull(AppLanguage.chosen, "a language there are no words for")
    }

    /** Android has its own list of them, which its settings read. */
    @Test
    fun theSameLanguagesAsOnAndroid() {
        val list = File("src/androidMain/res/xml/locales_config.xml").readText()
        assertEquals(Regex("android:name=\"([^\"]+)\"").findAll(list).map { it.groupValues[1] }.toList(), AppLanguage.OFFERED)
    }

    @Test
    fun datesAreWrittenTheWayOfTheLanguage() {
        val at = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 5, 14, 7, 0) }.timeInMillis
        fun all() = DateStyle.entries.map { dateText(at, it).replace('\u202F', ' ').replace('\u00A0', ' ') }
        assertEquals(listOf("2:07 PM", "Thu", "Mar 5", "Mar 5, 2026", "Thursday, March 5", "Mar 5, 2:07 PM"), all())
        Locale.setDefault(Locale.forLanguageTag("cs"))
        assertEquals(listOf("14:07", "čt", "5. 3.", "5. 3. 2026", "čtvrtek 5. března", "5. 3., 14:07"), all())
        for ((tag, day) in listOf(
            "de" to "Donnerstag, 5. März", "es" to "jueves, 5 de marzo", "pl" to "czwartek, 5 marca", "it" to "giovedì 5 marzo",
            "fr" to "jeudi 5 mars", "zh" to "3月5日星期四", "ja" to "3月5日木曜日", "uk" to "четвер, 5 березня",
        )) {
            Locale.setDefault(Locale.forLanguageTag(tag))
            assertEquals(day, dateText(at, DateStyle.WEEKDAY_AND_DAY))
        }
        // English words with Dutch dates among them would be nobody's language.
        Locale.setDefault(Locale.forLanguageTag("nl"))
        assertEquals("Mar 5", dateText(at, DateStyle.SHORT_DAY))
    }

    @Test
    fun howLongAgo() {
        // The library of texts asks the screen how sharp it is, even for words.
        if (java.awt.GraphicsEnvironment.isHeadless()) return println("no screen, so no texts")
        val minute = 60_000L
        fun all() = listOf(0L, minute, 2 * minute, 3 * 60 * minute, 24 * 60 * minute, 9 * 24 * 60 * minute).map { timeAgo(0, it) }
        assertEquals(listOf("just now", "1 minute ago", "2 minutes ago", "3 hours ago", "1 day ago", "9 days ago"), all())
        Locale.setDefault(Locale.forLanguageTag("cs"))
        assertEquals(listOf("právě teď", "před 1 minutou", "před 2 minutami", "před 3 hodinami", "před 1 dnem", "před 9 dny"), all())
    }

    @Test
    fun aLanguageIsCalledByItsName() {
        assertEquals("Czech", languageName("cs"))
        Locale.setDefault(Locale.forLanguageTag("cs"))
        assertEquals("Němčina", languageName("de"))
    }
}
