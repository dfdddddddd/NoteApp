package com.example.noteapp.core.export

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExportNamingTest {

    @Test
    fun `illegal characters become underscores and letters of any script survive`() {
        assertEquals("a_b_c", ExportNaming.baseName("a/b:c"))
        assertEquals("Příliš žluťoučký kůň", ExportNaming.baseName("Příliš žluťoučký kůň"))
        assertEquals("Größe", ExportNaming.baseName("Größe"))
    }

    @Test
    fun `leading dots and underscores cannot make a hidden or odd file`() {
        assertEquals("hidden", ExportNaming.baseName("..hidden"))
        assertEquals(ExportNaming.DEFAULT_NAME, ExportNaming.baseName("///"))
        assertEquals(ExportNaming.DEFAULT_NAME, ExportNaming.baseName("   "))
    }

    @Test
    fun `a long title is cut and never leaves a trailing space`() {
        val name = ExportNaming.baseName("word ".repeat(40))
        assertTrue(name.length <= 80)
        assertEquals(name.trim(), name)
    }

    @Test
    fun `file name carries the extension and an optional suffix`() {
        assertEquals("Lecture 3.pdf", ExportNaming.fileName("Lecture 3", "pdf"))
        assertEquals("Lecture 3-table.xlsx", ExportNaming.fileName("Lecture 3", "xlsx", "-table"))
    }

    @Test
    fun `per page names are padded to the widest page number so they sort`() {
        val names = ExportNaming.perPage("N", "png", listOf(1 to null, 2 to null, 10 to null))
        assertEquals(listOf("N-01.png", "N-02.png", "N-10.png"), names)
        assertEquals(names.sorted(), names)
    }

    @Test
    fun `a page cut into sheets names each sheet`() {
        val names = ExportNaming.perPage("N", "png", listOf(1 to 1, 1 to 2))
        assertEquals(listOf("N-1-1.png", "N-1-2.png"), names)
    }

    @Test
    fun `duplicates are numbered before the extension and the first is untouched`() {
        assertEquals(
            listOf("Notes.pdf", "Notes (2).pdf", "Other.pdf", "Notes (3).pdf"),
            ExportNaming.unique(listOf("Notes.pdf", "Notes.pdf", "Other.pdf", "Notes.pdf")),
        )
    }

    @Test
    fun `names that differ only in case are duplicates`() {
        assertEquals(listOf("Notes.pdf", "notes (2).pdf"), ExportNaming.unique(listOf("Notes.pdf", "notes.pdf")))
    }

    @Test
    fun `a name that already looks numbered does not collide with a made-up one`() {
        val names = ExportNaming.unique(listOf("A.pdf", "A (2).pdf", "A.pdf"))
        assertEquals(3, names.map { it.lowercase() }.toSet().size)
    }

    @Test
    fun `a name without an extension is numbered at the end`() {
        assertEquals(listOf("README", "README (2)"), ExportNaming.unique(listOf("README", "README")))
    }
}
