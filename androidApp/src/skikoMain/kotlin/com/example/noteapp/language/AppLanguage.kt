package com.example.noteapp.language

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.resources.*
import okio.Path

/** The language the app speaks: the device's, or one chosen in Settings and kept in a small file. Android does this itself. */
object AppLanguage {
    /** Those there is a translation for. A test checks it against Android's own list. */
    val OFFERED = listOf("en", "cs", "de", "es", "pl", "it", "fr", "zh", "ja", "uk")

    private var file: Path? = null

    /** The app is drawn anew when this changes. */
    var chosen: String? by mutableStateOf(null)
        private set

    /** Told before the app is drawn anew, while where the person is in it can still be asked. */
    internal var beforeChange: () -> Unit = {}

    fun startWith(keptIn: Path) {
        file = keptIn
        use(runCatching { deviceFiles.read(keptIn) { readUtf8() }.trim() }.getOrNull()?.takeIf { it in OFFERED })
    }

    fun choose(tag: String?) {
        if (tag == chosen) return
        beforeChange()
        file?.let { runCatching { if (tag == null) deviceFiles.delete(it) else { it.parent?.let(deviceFiles::createDirectories); deviceFiles.write(it) { writeUtf8(tag) } } } }
        use(tag)
    }

    private fun use(tag: String?) {
        speak(tag)
        chosen = tag
    }
}

/** Has texts, dates and decimal commas go by [tag], or by the device again. */
internal expect fun speak(tag: String?)

/** What a language calls itself. */
internal expect fun ownNameOf(tag: String): String

@Composable
actual fun rememberLanguageChoice(): LanguageChoice? = remember(AppLanguage.chosen) {
    object : LanguageChoice {
        override val offered = AppLanguage.OFFERED
        override val chosen = AppLanguage.chosen
        override fun ownName(tag: String) = ownNameOf(tag)
        override fun choose(tag: String?) = AppLanguage.choose(tag)
    }
}

/**
 * What is kept is found again by its place in the app, and the hash of a key is part of that place. With
 * the language itself as the key nothing was found: the settings closed when a language was chosen in them.
 */
private class Spoken(val tag: String?) {
    override fun equals(other: Any?) = other is Spoken && other.tag == tag
    override fun hashCode() = 1
}

/**
 * Draws [app] anew when another language is chosen: some of its texts were asked for once and kept. What
 * was open stays open, as when Android starts an activity again.
 */
@Composable
fun InChosenLanguage(app: @Composable () -> Unit) {
    var kept by remember { mutableStateOf<Map<String, List<Any?>>?>(null) }
    key(Spoken(AppLanguage.chosen)) {
        val registry = remember { SaveableStateRegistry(kept) { true } }
        DisposableEffect(registry) {
            AppLanguage.beforeChange = { kept = registry.performSave() }
            onDispose { }
        }
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = app)
    }
}

actual fun timeAgo(at: Long, now: Long): String {
    val minutes = ((now - at) / 60_000).toInt()
    return when {
        minutes < 1 -> appText(Res.string.ago_now)
        minutes < 60 -> appCount(Res.plurals.ago_minutes, minutes)
        minutes < 24 * 60 -> appCount(Res.plurals.ago_hours, minutes / 60)
        else -> appCount(Res.plurals.ago_days, minutes / (24 * 60))
    }
}
