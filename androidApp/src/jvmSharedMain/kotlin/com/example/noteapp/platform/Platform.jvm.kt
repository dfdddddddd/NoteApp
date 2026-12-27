package com.example.noteapp.platform

import java.util.TimeZone
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath

actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.IO
actual fun nowMillis(): Long = System.currentTimeMillis()
actual fun nanoTime(): Long = System.nanoTime()
actual fun threadMark(): Any = Thread.currentThread()
actual fun zoneOffsetMillis(atMillis: Long): Long = TimeZone.getDefault().getOffset(atMillis).toLong()

actual typealias File = java.io.File

actual fun Path.asFile(): File = toFile()
actual fun File.asPath(): Path = toOkioPath()
actual val deviceFiles: FileSystem get() = FileSystem.SYSTEM

actual class Guard

actual inline fun <T> Guard.hold(block: () -> T): T = synchronized(this, block)

actual fun <K, V> mapByUse(): MutableMap<K, V> = LinkedHashMap(64, 0.75f, true)

actual class PerThread<T : Any> actual constructor(make: () -> T) {
    private val each = ThreadLocal.withInitial(make)
    actual fun get(): T = each.get()!!
}

actual fun noteLock(): com.example.noteapp.core.common.NoteLock = com.example.noteapp.core.platform.JvmNoteLock()
