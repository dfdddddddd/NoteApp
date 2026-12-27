package com.example.noteapp.language

import com.example.noteapp.core.lock.NoteLockedException
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString

/**
 * The app's text for code that is not on a screen: messages from view models, exports, recordings.
 *
 * A composable uses `stringResource`. Everything else asks here. The texts are a small file in the app
 * that is read once and kept, so nothing is really waited for.
 */
fun appText(id: StringResource, vararg values: Any): String =
    runBlocking { if (values.isEmpty()) getString(id) else getString(id, *values) }

/** The form of [id] for [count] of something. Czech has three: 1 stránka, 2 stránky, 5 stránek. */
fun appCount(id: PluralStringResource, count: Int): String = runBlocking { getPluralString(id, count, count) }

/** What went wrong, in whatever words it came with. Those are Android's own, and often English. */
fun Throwable.reason(): String = if (this is NoteLockedException) appText(Res.string.lock_is_locked) else message?.takeIf { it.isNotBlank() } ?: this::class.simpleName.orEmpty()
