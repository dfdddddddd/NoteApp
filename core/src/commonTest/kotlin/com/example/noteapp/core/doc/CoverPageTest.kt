package com.example.noteapp.core.doc

import com.example.noteapp.core.oplog.DocumentState
import com.example.noteapp.core.testDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CoverPageTest {
    private val document = testDocument().first
    private fun page() = document.edit("new") { create(ObjectTypes.PAGE, DocumentState.ROOT) }

    @Test
    fun aChosenPageIsRememberedAndCanBeCleared() {
        page()
        val second = page()
        assertNull(document.state.coverPage)
        document.setCoverPage(second)
        assertEquals(second, document.state.coverPage)
        document.setCoverPage(null)
        assertNull(document.state.coverPage)
    }

    @Test
    fun aDeletedPageIsNoLongerTheCover() {
        page()
        val second = page()
        document.setCoverPage(second)
        document.deletePage(second)
        assertNull(document.state.coverPage)
    }
}
