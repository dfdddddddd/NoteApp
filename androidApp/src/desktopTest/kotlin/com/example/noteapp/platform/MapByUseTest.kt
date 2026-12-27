package com.example.noteapp.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MapByUseTest {
    @Test
    fun whatWasUsedLongestAgoIsFirst() {
        val map = MapByUse<String, Int?>()
        map.putAll(mapOf("a" to 1, "b" to 2, "c" to null))
        assertEquals(1, map["a"])
        assertEquals(listOf("b", "c", "a"), map.keys.toList())
        assertNull(map["c"])
        assertNull(map["not there"])
        assertEquals(listOf("b", "a", "c"), map.keys.toList(), "null is a value too")
        assertEquals(2, map.put("b", 3))
        assertEquals(listOf("a" to 1, "c" to null, "b" to 3), map.toList())
        map.entries.iterator().run { next(); remove() }
        assertEquals(setOf("c", "b"), map.keys)
    }
}
