package com.example.noteapp

import com.example.noteapp.platform.isWindows
import com.sun.jna.Function

/** Windows begins anew to count how long nobody has done anything. On Linux it depends on the desktop, and is left to the person. */
internal actual fun keepAwake(on: Boolean) {
    if (on && isWindows) runCatching { Function.getFunction("kernel32", "SetThreadExecutionState").invokeInt(arrayOf(SYSTEM_REQUIRED)) }
}

private const val SYSTEM_REQUIRED = 1

internal actual val losesConnectionsWhenAway: Boolean get() = false
