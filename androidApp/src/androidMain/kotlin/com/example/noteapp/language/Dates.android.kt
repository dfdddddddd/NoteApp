package com.example.noteapp.language

import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration

// The year is asked for or not, rather than left to the platform, which goes by its own idea of now.
actual fun dateText(at: Long, style: DateStyle): String = DateUtils.formatDateTime(
    appContext(), at,
    when (style) {
        DateStyle.TIME -> DateUtils.FORMAT_SHOW_TIME
        DateStyle.SHORT_WEEKDAY -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
        DateStyle.SHORT_DAY -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR
        DateStyle.SHORT_DAY_AND_YEAR -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR
        DateStyle.WEEKDAY_AND_DAY -> DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE
        DateStyle.DAY_AND_TIME -> DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    },
)

actual fun timeAgo(at: Long, now: Long): String = DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()

actual fun presentLanguage(): String = appResources().configuration.locales[0].toLanguageTag()

actual fun languageName(tag: String): String = AppLanguages.nameOf(tag)

@Composable
actual fun rememberLanguageChoice(): LanguageChoice? {
    val activity = LocalActivity.current ?: return null
    // Read again whenever the language changes: that is what rebuilds this screen.
    return remember(activity, LocalConfiguration.current) {
        object : LanguageChoice {
            override val offered = AppLanguages.offered(activity)
            override val chosen = AppLanguages.chosen(activity)
            override fun ownName(tag: String) = AppLanguages.ownName(tag)
            override fun choose(tag: String?) = AppLanguages.choose(activity, tag)
        }
    }
}
