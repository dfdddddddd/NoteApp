package com.example.noteapp.core.common

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Kotlin on an iPad knows fewer patterns than Java, and says so only when one is used. Search did not work there because of it. */
class PatternsOnAppleTest {
    @Test
    fun whatAnIpadRunsHasNoPatternOnlyJavaKnows() {
        val shared = listOf("src/commonMain", "src/iosMain", "../androidApp/src/commonMain", "../androidApp/src/skikoMain", "../androidApp/src/iosMain")
        val files = shared.flatMap { File(it).walk().filter { file -> file.extension == "kt" } }
        assertTrue(files.size > 300, "looked at ${files.size} files only")
        val lines = files.flatMap { file -> file.readLines().filter { """\p{""" in it && !it.trim().startsWith("*") }.map { "${file.name}: ${it.trim()}" } }
        assertEquals(emptyList(), lines)
    }
}
