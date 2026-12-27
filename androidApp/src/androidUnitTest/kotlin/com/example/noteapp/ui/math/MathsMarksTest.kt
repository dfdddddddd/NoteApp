package com.example.noteapp.ui.math

import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.math.check.LineCheck
import com.example.noteapp.core.math.check.ReadLine
import com.example.noteapp.core.math.check.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which strokes of a page are marked for a line that is wrong. */
class MathsMarksTest {
    private val page = mapOf("a" to RectPt(0f, 0f, 10f, 10f), "b" to RectPt(20f, 5f, 30f, 15f), "above" to RectPt(0f, -40f, 10f, -30f))
    private fun line(verdict: Verdict = Verdict.WRONG, isDoubtful: Boolean = false, marked: Set<String> = setOf("a", "b", "above")) =
        ReadLine(null, LineCheck(verdict), setOf("a", "b", "c"), marked, isDoubtful, null)

    @Test
    fun whatIsWrongIsOneMarkAndWhatItComesFromAnother() {
        assertEquals(setOf(MathsMark(RectPt(0f, 0f, 30f, 15f), false), MathsMark(RectPt(0f, -40f, 10f, -30f), false)), line().marks(page::get).toSet())
    }

    @Test
    fun whatWasChangedSinceIsNotMarked() {
        assertEquals(listOf(RectPt(0f, -40f, 10f, -30f)), line().marks((page - "b")::get).map { it.bounds })
        assertEquals(emptyList(), line().marks { null })
    }

    @Test
    fun aDoubtfulOneIsMarkedAsSuch() = assertEquals(listOf(true, true), line(isDoubtful = true).marks(page::get).map { it.isDoubtful })

    @Test
    fun onlyMistakesAreMarked() = assertEquals(emptyList(), line(Verdict.LOST).marks(page::get))
}
