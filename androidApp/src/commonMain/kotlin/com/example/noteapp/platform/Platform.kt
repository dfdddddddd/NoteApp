package com.example.noteapp.platform

import kotlinx.coroutines.CoroutineDispatcher
import okio.FileSystem
import okio.Path

/** For reading and writing files, which may take its time. */
expect val ioDispatcher: CoroutineDispatcher

expect fun nowMillis(): Long
expect fun nanoTime(): Long

/** Something that is the same as long as the same thread asks. */
expect fun threadMark(): Any

/** The device's memory, or 0 when it does not say. */
expect fun memoryBytes(): Long

/** The offset of the device's own time zone from UTC at [atMillis]. */
expect fun zoneOffsetMillis(atMillis: Long): Long

/** The moment the day of [at] began, by the device's own time zone. A day of a clock change is an hour longer or shorter. */
fun startOfDay(at: Long): Long {
    val offset = zoneOffsetMillis(at)
    val midnight = (at + offset).floorDiv(DAY_MILLIS) * DAY_MILLIS
    return midnight - zoneOffsetMillis(midnight - offset)
}

/** The year of [at] by the device's own time zone. */
fun yearOf(at: Long): Int {
    // Counted in years that begin in March, where the odd day of a leap year comes last.
    val days = (at + zoneOffsetMillis(at)).floorDiv(DAY_MILLIS) + 719_468
    val era = days.floorDiv(146_097)
    val day = days.mod(146_097)
    val year = (day - day / 1_460 + day / 36_524 - day / 146_096) / 365
    val dayOfYear = day - (365 * year + year / 4 - year / 100)
    return (year + era * 400).toInt() + if (dayOfYear >= 306) 1 else 0
}

private const val DAY_MILLIS = 86_400_000L

/** A file as the platform's own libraries want it. Everything here goes through its path. */
expect class File

expect fun Path.asFile(): File
expect fun File.asPath(): Path

/** The files of this device. */
expect val deviceFiles: FileSystem

fun File.isThere(): Boolean = deviceFiles.exists(asPath())
fun File.size(): Long = deviceFiles.metadataOrNull(asPath())?.size ?: 0L
fun File.bytes(): ByteArray = deviceFiles.read(asPath()) { readByteArray() }
fun File.put(bytes: ByteArray) { deviceFiles.write(asPath()) { write(bytes) } }
fun File.remove() { runCatching { deviceFiles.delete(asPath(), mustExist = false) } }

/** Lets one thread in at a time. The one that is in may come in again. */
expect class Guard()

expect inline fun <T> Guard.hold(block: () -> T): T

/** The little of a map that several threads share that is needed here. */
class SharedMap<K, V : Any> {
    private val guard = Guard()
    private val map = HashMap<K, V>()

    operator fun get(key: K): V? = guard.hold { map[key] }
    operator fun set(key: K, value: V) = guard.hold { map[key] = value }
    fun getOrPut(key: K, make: () -> V): V = guard.hold { map.getOrPut(key, make) }
    fun remove(key: K): V? = guard.hold { map.remove(key) }
    val values: List<V> get() = guard.hold { map.values.toList() }
    fun clear() = guard.hold { map.clear() }
}

/** The same for a set. */
class SharedSet<T> {
    private val guard = Guard()
    private val set = HashSet<T>()

    operator fun contains(item: T): Boolean = guard.hold { item in set }
    operator fun plusAssign(item: T) { guard.hold { set.add(item) } }
    fun isEmpty(): Boolean = guard.hold { set.isEmpty() }

    /** Takes out what [of] is true for, and says what that was. */
    fun takeIf(of: (T) -> Boolean): Set<T> = guard.hold { set.filterTo(HashSet(), of).also { set -= it } }
}

/** A map that goes over what was used longest ago first; reading something is using it. */
expect fun <K, V> mapByUse(): MutableMap<K, V>

/** One of something for each thread, made when that thread first asks. */
expect class PerThread<T : Any>(make: () -> T) {
    fun get(): T
}

expect fun noteLock(): com.example.noteapp.core.common.NoteLock

/** Runs [block] on the main thread, later. */
expect fun onMainThread(block: () -> Unit)
