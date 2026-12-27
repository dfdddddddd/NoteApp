package com.example.noteapp.platform

import android.system.Os
import android.system.OsConstants

actual fun memoryBytes(): Long =
    runCatching { Os.sysconf(OsConstants._SC_PHYS_PAGES) * Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(0L)

actual fun onMainThread(block: () -> Unit) {
    android.os.Handler(android.os.Looper.getMainLooper()).post(block)
}
