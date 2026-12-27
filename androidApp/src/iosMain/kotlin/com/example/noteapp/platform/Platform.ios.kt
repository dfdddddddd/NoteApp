@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.platform

import com.example.noteapp.core.common.NoteLock
import com.example.noteapp.core.platform.AppleNoteLock
import kotlin.native.concurrent.ThreadLocal
import kotlin.time.TimeSource
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.Foundation.timeIntervalSince1970
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

actual fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()

private val started = TimeSource.Monotonic.markNow()
actual fun nanoTime(): Long = started.elapsedNow().inWholeNanoseconds

@ThreadLocal
private val ofThisThread = Any()
actual fun threadMark(): Any = ofThisThread

actual fun memoryBytes(): Long = NSProcessInfo.processInfo.physicalMemory.toLong()

actual fun zoneOffsetMillis(atMillis: Long): Long =
    NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(atMillis / 1000.0)) * 1000L

/** Apple's libraries take addresses, which are made of the path when they are asked. */
actual class File(internal val path: Path) {
    override fun equals(other: Any?): Boolean = other is File && other.path == path
    override fun hashCode(): Int = path.hashCode()
    override fun toString(): String = path.toString()
}

actual fun Path.asFile(): File = File(this)
actual fun File.asPath(): Path = path
actual val deviceFiles: FileSystem get() = FileSystem.SYSTEM

fun String.asPath(): Path = toPath()

actual class Guard {
    @PublishedApi internal val lock = NSRecursiveLock()
}

actual inline fun <T> Guard.hold(block: () -> T): T {
    lock.lock()
    try {
        return block()
    } finally {
        lock.unlock()
    }
}

actual fun <K, V> mapByUse(): MutableMap<K, V> = MapByUse()

@ThreadLocal
private val things = HashMap<Any, Any>()

actual class PerThread<T : Any> actual constructor(private val make: () -> T) {
    @Suppress("UNCHECKED_CAST")
    actual fun get(): T = things.getOrPut(this, make) as T
}

actual fun noteLock(): NoteLock = AppleNoteLock()

actual fun onMainThread(block: () -> Unit) = dispatch_async(dispatch_get_main_queue(), block)
