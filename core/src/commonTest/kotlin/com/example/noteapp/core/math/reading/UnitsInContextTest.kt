package com.example.noteapp.core.math.reading

import com.example.noteapp.core.math.ReadSign
import kotlin.test.Test
import kotlin.test.assertEquals

class UnitsInContextTest {
    private fun read(text: String, vararg possible: Pair<String, String>): String =
        UnitsInContext.read(text.split(" ").map { ReadToken(it, ReadSign(0.9f, possible.filter { (sign, _) -> sign == it }.map { (_, other) -> other })) }).joinToString(" ") { it.text }

    @Test fun aSignThatLooksLikeItBecomesTheUnit() {
        assertEquals("m = 5 k g", read("m = 5 k 9", "9" to "g"))
        assertEquals("v = 1 0 m / s", read("v = 1 0 m / 5", "5" to "s"))
    }

    @Test fun onlyWhatTheNetworkThoughtPossible() = assertEquals("m = 5 k 9", read("m = 5 k 9", "9" to "q"))

    @Test fun aNumberStaysANumber() {
        assertEquals("t = 9 . 8 5", read("t = 9 . 8 5", "5" to "s"))
        assertEquals("y = 5 x", read("y = 5 x", "5" to "s"))
        assertEquals("m = 5 9 k g", read("m = 5 9 k g", "9" to "g"))
    }

    @Test fun whatWasReadCanBeChosenAgain() {
        val sign = UnitsInContext.read("m = 5 k 9".split(" ").map { ReadToken(it, ReadSign(0.8f, if (it == "9") listOf("g", "q") else emptyList(), listOf("s"))) }).last().sign
        assertEquals(listOf("9", "q"), sign.alternatives)
        assertEquals(listOf("s"), sign.strokeIds)
        assertEquals(0.8f, sign.sure)
    }
}
