package com.example.noteapp.language

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSUserDefaults
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localizedStringForLanguageCode
import platform.Foundation.preferredLanguages

/** The name iOS keeps the languages of an app under. The library of texts reads them anew each time. */
private const val LANGUAGES = "AppleLanguages"

internal actual fun speak(tag: String?) {
    val defaults = NSUserDefaults.standardUserDefaults
    if (tag == null) defaults.removeObjectForKey(LANGUAGES) else defaults.setObject(listOf(tag), LANGUAGES)
}

actual fun presentLanguage(): String = NSLocale.preferredLanguages.firstOrNull() as? String ?: "en"

/** What there are words for: an iPad set to French shows English, and its dates should be English too. */
private val spoken: NSLocale
    get() = NSLocale(presentLanguage().takeIf { it.substringBefore('-') in AppLanguage.OFFERED } ?: "en")

private fun String.startingLarge() = replaceFirstChar { it.titlecase() }

internal actual fun ownNameOf(tag: String): String = (NSLocale(tag).localizedStringForLanguageCode(tag) ?: tag).startingLarge()

actual fun languageName(tag: String): String = (spoken.localizedStringForLanguageCode(tag.substringBefore('-')) ?: tag).startingLarge()

private inline fun written(at: Long, how: NSDateFormatter.() -> Unit): String =
    NSDateFormatter().apply { locale = spoken }.apply(how).stringFromDate(NSDate.dateWithTimeIntervalSince1970(at / 1000.0))

private fun by(at: Long, parts: String) = written(at) { setLocalizedDateFormatFromTemplate(parts) }

private fun timeOf(at: Long) = written(at) { dateStyle = NSDateFormatterNoStyle; timeStyle = NSDateFormatterShortStyle }

actual fun dateText(at: Long, style: DateStyle): String = when (style) {
    DateStyle.TIME -> timeOf(at)
    DateStyle.SHORT_WEEKDAY -> by(at, "ccc")
    DateStyle.SHORT_DAY -> by(at, "MMMd")
    DateStyle.SHORT_DAY_AND_YEAR -> by(at, "yMMMd")
    DateStyle.WEEKDAY_AND_DAY -> by(at, "EEEEMMMMd")
    DateStyle.DAY_AND_TIME -> by(at, "MMMd") + ", " + timeOf(at)
}

actual fun decimalText(value: Float): String = NSNumberFormatter().apply {
    locale = spoken
    numberStyle = NSNumberFormatterDecimalStyle
    usesGroupingSeparator = false
    minimumFractionDigits = 1u
    maximumFractionDigits = 1u
}.stringFromNumber(NSNumber(double = value.toDouble())).orEmpty()
