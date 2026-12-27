package com.example.noteapp.core.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SearchTest {

    // ---- folding -----------------------------------------------------------------------------

    @Test
    fun accentsAndCaseAreIgnoredInTheLanguagesTheAppSupports() {
        assertEquals("cesky", SearchText.fold("Český").folded)
        assertEquals("prilis zlutoucky kun", SearchText.fold("Příliš žluťoučký kůň").folded)
        assertEquals("uber grosse", SearchText.fold("Über Größe").folded)
        assertEquals("zlta", SearchText.fold("žltá").folded)
        assertEquals("ostravsky", SearchText.fold("ostravský").folded)
        assertEquals("lodz", SearchText.fold("Łódź").folded)
    }

    @Test
    fun sharpSAndLigaturesBecomeTheLettersPeopleType() {
        assertEquals("strasse", SearchText.fold("Straße").folded)
        assertEquals("aether", SearchText.fold("Æther").folded)
        assertEquals("coeur", SearchText.fold("cœur").folded)
    }

    @Test
    fun theFoldTableIsInStepAndCoversEveryDiacriticInTheSupportedAlphabets() {
        // The init block checks the lengths; here, every letter of the four languages' alphabets
        // that carries a mark folds to a plain ASCII letter.
        val marked = "áäčďéěíĺľňóôöŕřšťúůüýž" + "ÁÄČĎÉĚÍĹĽŇÓÔÖŔŘŠŤÚŮÜÝŽ"
        for (c in marked) {
            val f = SearchText.fold(c.toString()).folded
            assertTrue(f.all { it in 'a'..'z' }, "$c folded to '$f'")
        }
    }

    @Test
    fun punctuationDigitsAndOtherScriptsPassThroughUntouched() {
        assertEquals("a1-b 数学", SearchText.fold("A1-B 数学").folded)
    }

    @Test
    fun theMapBackPointsAtTheOriginalCharacter() {
        val f = SearchText.fold("Straße x")
        assertEquals("strasse x", f.folded)
        assertEquals(4, f.originalIndex(4), "the first s of ss is the ß")
        assertEquals(4, f.originalIndex(5), "and so is the second")
        assertEquals(5, f.originalIndex(6), "the letter after it is one on in the original")
        assertEquals(7, f.originalIndex(8))
    }

    @Test
    fun termsAreFoldedSplitAndDeduplicated() {
        assertEquals(listOf("cesky", "text"), SearchText.terms("  Český,  text; ČESKÝ "))
        assertEquals(emptyList(), SearchText.terms("  ,; "))
    }

    // ---- the index ---------------------------------------------------------------------------

    private fun index() = SearchIndex().apply {
        put("a", "Fyzika", "Newtonův zákon síly: F = m a. Zrychlení tělesa je úměrné síle.")
        put("b", "Nákup", "mléko, chléb, vejce a máslo")
        put("c", "Síla v praxi", "Poznámky ze cvičení. Gravitační síla a tření.")
        put("d", "Deník", "")
    }

    @Test
    fun aWordWithoutAccentsFindsTheAccentedOne() {
        assertEquals(listOf("a", "c"), index().search("sil").map { it.noteId }.sorted())
    }

    @Test
    fun everyWordMustMatchButOrderDoesNotMatter() {
        assertEquals(listOf("a"), index().search("zakon newtonuv").map { it.noteId })
        assertEquals(emptyList(), index().search("zakon vejce").map { it.noteId })
    }

    @Test
    fun aTitleMatchOutranksABodyMatch() {
        val hits = index().search("sil")
        assertEquals("c", hits.first().noteId, "'Síla v praxi' has it in the title")
        assertTrue(hits.first().inTitle)
        assertFalse(hits.last().inTitle)
    }

    @Test
    fun aNoteWhoseTitleHasTheWordBeatsOneWhoseBodyOnlyDoes() {
        val i = SearchIndex()
        i.put("body", "Alpha", "a note that says integral somewhere")
        i.put("title", "Zeta integral", "nothing relevant here")
        assertEquals(listOf("title", "body"), i.search("integral").map { it.noteId })
    }

    @Test
    fun aSnippetFromTheMiddleOfALongTextIsMarkedAsCutAtBothEnds() {
        val i = SearchIndex()
        i.put("n", "T", "x".repeat(200) + " needle " + "y".repeat(200))
        val snippet = i.search("needle").single().snippet
        assertTrue(snippet.startsWith("…") && snippet.endsWith("…"), snippet)
        assertTrue("needle" in snippet)
        assertTrue(snippet.length < 120)
    }

    @Test
    fun aWholeWordOutranksTheMiddleOfAnother() {
        val i = SearchIndex()
        i.put("mid", "x", "the catalogue of items")
        i.put("whole", "x", "a cat sat")
        assertEquals(listOf("whole", "mid"), i.search("cat").map { it.noteId })
    }

    @Test
    fun theSnippetShowsTheOriginalSpellingAroundTheMatch() {
        val hit = index().search("trenI").first { it.noteId == "c" }
        assertTrue("tření" in hit.snippet, hit.snippet)
        assertTrue(hit.snippet.startsWith("…") || hit.snippet.length <= 90)
    }

    @Test
    fun aTitleOnlyMatchHasNoSnippet() {
        val hit = index().search("denik").single()
        assertEquals("d", hit.noteId)
        assertEquals("", hit.snippet)
        assertTrue(hit.inTitle)
    }

    @Test
    fun anEmptyQueryFindsNothingAndAnUnknownWordFindsNothing() {
        assertEquals(emptyList(), index().search("   "))
        assertEquals(emptyList(), index().search("xyzzy"))
    }

    @Test
    fun updatingAndRemovingANoteChangesWhatIsFound() {
        val i = index()
        i.put("b", "Nákup", "teď i jablka")
        assertEquals(listOf("b"), i.search("jablka").map { it.noteId })
        assertEquals(emptyList(), i.search("vejce").map { it.noteId })
        i.remove("b")
        assertEquals(emptyList(), i.search("jablka"))
        assertFalse(i.contains("b"))
    }

    @Test
    fun theLimitIsHonouredAndTiesSortByTitle() {
        val i = SearchIndex()
        for (n in listOf("Beta", "alpha", "Gamma")) i.put(n, n, "same words")
        assertEquals(listOf("alpha", "Beta", "Gamma"), i.search("same").map { it.title })
        assertEquals(2, i.search("same", limit = 2).size)
    }
}
