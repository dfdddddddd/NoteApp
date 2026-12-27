package com.example.noteapp.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** Whoever wants to be told when somebody goes back. The one asked last is told, for it is on top. */
object BackStack {
    private val waiting = mutableListOf<() -> Unit>()

    /** False when there was nobody to tell. */
    fun goBack(): Boolean {
        val top = waiting.lastOrNull() ?: return false
        top()
        return true
    }

    internal fun add(who: () -> Unit) { waiting += who }
    internal fun remove(who: () -> Unit) { waiting -= who }
}

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    val current by rememberUpdatedState(onBack)
    if (enabled) DisposableEffect(Unit) {
        val me = { current() }
        BackStack.add(me)
        onDispose { BackStack.remove(me) }
    }
}
