package com.example.noteapp.core.recognition

import com.example.noteapp.core.common.ObjectId
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.format.StrokePoints
import com.example.noteapp.core.ink.LoadedStroke
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class InkStrokesTest {
    private fun loaded(id: String, brush: BrushSpec, offsets: IntArray? = intArrayOf(0, 5, 12)) = LoadedStroke(
        id = ObjectId(id),
        dataId = "d$id",
        points = StrokePoints(floatArrayOf(1f, 2f, 3f), floatArrayOf(4f, 5f, 6f), timeOffsetsMillis = offsets),
        storedBrush = brush,
    )

    @Test
    fun theSamplesAndTheirTimesComeThrough() {
        val s = loaded("s1", BrushSpec.DEFAULT_BALLPOINT).toInkStroke()
        assertEquals("s1", s.id)
        assertContentEquals(floatArrayOf(1f, 2f, 3f), s.x)
        assertContentEquals(longArrayOf(0, 5, 12), s.timeMillis)
    }

    @Test
    fun aDeviceThatReportedNoTimesGetsAnEvenPace() {
        val s = loaded("s1", BrushSpec.DEFAULT_BALLPOINT, offsets = null).toInkStroke()
        assertContentEquals(longArrayOf(0, 10, 20), s.timeMillis)
    }

    @Test
    fun theHighlighterIsNotReadAndTheOrderIsKept() {
        val highlighter = BrushSpec.of(com.example.noteapp.core.doc.PenKind.HIGHLIGHTER)
        val strokes = listOf(
            loaded("b", BrushSpec.DEFAULT_BALLPOINT),
            loaded("h", highlighter),
            loaded("a", BrushSpec.DEFAULT_BALLPOINT),
        ).forRecognition()
        assertEquals(listOf("b", "a"), strokes.map { it.id })
    }
}
