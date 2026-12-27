package com.example.noteapp.platform

/** What Java's `LinkedHashMap` can do and Kotlin's own cannot: what was used last goes to the end. */
internal class MapByUse<K, V> private constructor(private val map: LinkedHashMap<K, V>) : MutableMap<K, V> by map {
    constructor() : this(LinkedHashMap())

    override fun get(key: K): V? {
        if (key !in map) return null
        @Suppress("UNCHECKED_CAST")
        val value = map.remove(key) as V
        map[key] = value
        return value
    }

    override fun put(key: K, value: V): V? {
        val before = map.remove(key)
        map[key] = value
        return before
    }

    override fun putAll(from: Map<out K, V>) = from.forEach { (key, value) -> put(key, value) }
    override fun equals(other: Any?): Boolean = map == other
    override fun hashCode(): Int = map.hashCode()
    override fun toString(): String = map.toString()
}
