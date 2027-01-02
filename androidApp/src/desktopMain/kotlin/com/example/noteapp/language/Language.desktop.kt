package com.example.noteapp.language

import java.time.Instant
import java.time.ZoneId
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

private val ofComputer = Locale.getDefault()

internal actual fun speak(tag: String?) = Locale.setDefault(tag?.let(Locale::forLanguageTag) ?: ofComputer)

internal actual fun ownNameOf(tag: String): String = Locale.forLanguageTag(tag).let { it.getDisplayName(it).startingLarge(it) }

private fun String.startingLarge(locale: Locale) = replaceFirstChar { it.titlecase(locale) }

/** What there are words for: a computer set to Dutch shows English, and its dates should be English too. */
private val spoken: Locale
    get() = Locale.getDefault().let { if (it.language in AppLanguage.OFFERED) it else Locale.ENGLISH }

actual fun presentLanguage(): String = Locale.getDefault().toLanguageTag()

actual fun languageName(tag: String): String = Locale.forLanguageTag(tag).getDisplayLanguage(spoken).startingLarge(spoken)

actual fun dateText(at: Long, style: DateStyle): String {
    val moment = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    fun by(skeleton: String) = moment.format(DateTimeFormatter.ofLocalizedPattern(skeleton).withLocale(spoken))
    val time = moment.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(spoken))
    return when (style) {
        DateStyle.TIME -> time
        DateStyle.SHORT_WEEKDAY -> moment.format(DateTimeFormatter.ofPattern("ccc", spoken))
        DateStyle.SHORT_DAY -> by("MMMd")
        DateStyle.SHORT_DAY_AND_YEAR -> by("yMMMd")
        DateStyle.WEEKDAY_AND_DAY -> moment.format(DateTimeFormatter.ofPattern(wholeDayWithoutYear(), spoken))
        DateStyle.DAY_AND_TIME -> by("MMMd") + ", " + time
    }
}

/** Asked for by its parts, Java shortens the names of the day and the month; so it is the long date, less the year and its word. */
private fun wholeDayWithoutYear(): String =
    DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.FULL, null, IsoChronology.INSTANCE, spoken).replace(Regex("[,\\s]*(?:'[^']*'\\s*)?y+(?:年|[\\s\u202F\u00A0]*'р'\\.?)?"), "").trim()
