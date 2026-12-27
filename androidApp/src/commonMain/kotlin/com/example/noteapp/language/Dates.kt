package com.example.noteapp.language

/** The ways a moment is written, each in the words of the app's language. */
enum class DateStyle {
    /** 14:20 */
    TIME,
    /** Mon */
    SHORT_WEEKDAY,
    /** 3 Dec */
    SHORT_DAY,
    /** 3 Dec 2026 */
    SHORT_DAY_AND_YEAR,
    /** Thursday, 3 December */
    WEEKDAY_AND_DAY,
    /** 3 Dec, 14:20 */
    DAY_AND_TIME,
}

expect fun dateText(at: Long, style: DateStyle): String

/** `7.5`, with the comma or the point of the language. */
expect fun decimalText(value: Float): String

/** "5 minutes ago". */
expect fun timeAgo(at: Long, now: Long): String

/** The language the app speaks now, as `cs` or `en-GB`. */
expect fun presentLanguage(): String

/** What the app's present language calls the language [tag]: `Czech`. */
expect fun languageName(tag: String): String

/** The languages to choose from in Settings. */
interface LanguageChoice {
    val offered: List<String>

    /** Null when the app speaks what the device does. */
    val chosen: String?

    /** What a language calls itself. */
    fun ownName(tag: String): String
    fun choose(tag: String?)
}

/** Null where it cannot be chosen now. */
@androidx.compose.runtime.Composable
expect fun rememberLanguageChoice(): LanguageChoice?
