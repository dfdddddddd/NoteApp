package com.example.noteapp.language

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import com.example.noteapp.R
import java.util.Locale
import org.xmlpull.v1.XmlPullParser

/**
 * The language the app speaks: the tablet's, or one chosen in Settings.
 *
 * From Android 13 the system keeps the choice, and offers it in its own settings too. Before that the
 * app keeps it, and hands each of its contexts the right language itself.
 *
 * What is on offer is `res/xml/locales_config.xml` and nothing else; see `docs/LANGUAGES.md`.
 */
object AppLanguages {
    private const val PREFERENCES = "language"
    private const val KEY_CHOSEN = "chosen"

    /** Not a constant only so that a test can go the older way. */
    internal var systemKeepsChoice: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    /** The language tags there is a translation for, as `cs`. */
    fun offered(context: Context): List<String> = known ?: read(context).also { known = it }

    // Asked for with every message, and it cannot change while the app runs.
    private var known: List<String>? = null

    private fun read(context: Context): List<String> = buildList {
        val parser = context.resources.getXml(R.xml.locales_config)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "locale") {
                add(parser.getAttributeValue("http://schemas.android.com/apk/res/android", "name"))
            }
        }
    }

    /** The chosen language, or null when the app follows the tablet. */
    fun chosen(context: Context): String? {
        val tag = if (systemKeepsChoice) {
            context.getSystemService(LocaleManager::class.java).applicationLocales.takeIf { !it.isEmpty }?.get(0)?.toLanguageTag()
        } else {
            preferences(context).getString(KEY_CHOSEN, null)
        } ?: return null
        // The system may hand back a country with it: cs-CZ is cs here.
        return offered(context).firstOrNull { languageOf(it) == languageOf(tag) }
    }

    /** Changes the language, or goes back to the tablet's with null. The screen is built again in it. */
    fun choose(activity: Activity, tag: String?) {
        if (tag == chosen(activity)) return
        if (systemKeepsChoice) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
        } else {
            preferences(activity).edit().putString(KEY_CHOSEN, tag).apply()
            activity.recreate()
        }
    }

    /** [base] in the chosen language. For an activity's `attachBaseContext`, and for [appText]. */
    fun localised(base: Context): Context {
        if (systemKeepsChoice) return base
        val tag = chosen(base) ?: return base
        return base.createConfigurationContext(Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) })
    }

    /** Dates and decimal commas are written by the process's default, which only later Androids set. */
    fun setDefaults(context: Context) {
        if (systemKeepsChoice) return
        val tag = chosen(context)
        LocaleList.setDefault(if (tag == null) Resources.getSystem().configuration.locales else LocaleList.forLanguageTags(tag))
    }

    /** What a language calls itself: `Čeština`. Someone who cannot read the rest can still find it. */
    fun ownName(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(it).startingLarge(it) }

    /** What the app's present language calls [tag]: `Czech`. */
    fun nameOf(tag: String): String {
        val now = appResources().configuration.locales[0]
        return Locale.forLanguageTag(tag).getDisplayLanguage(now).startingLarge(now)
    }

    private fun String.startingLarge(locale: Locale) = replaceFirstChar { it.titlecase(locale) }
    private fun languageOf(tag: String) = Locale.forLanguageTag(tag).language
    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
