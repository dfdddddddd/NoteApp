package com.example.noteapp.core.doc

import com.example.noteapp.core.template.BuiltInTemplates
import com.example.noteapp.core.template.addPageFromTemplate
import com.example.noteapp.core.template.applyTemplate
import com.example.noteapp.core.testDocument
import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaperColorsTest {
    private val yellow = PaperColors.PRESETS.single { it.name == "Yellow" }.color
    private val navy = PaperColors.PRESETS.single { it.name == "Navy" }.color

    private fun luminance(color: ArgbColor) = relativeLuminance(color)

    @Test
    fun aColourThatWasPickedStaysAsPickedInADarkTheme() {
        for (choice in PaperColors.PRESETS.filter { it.color != ArgbColor.WHITE }) {
            assertEquals(choice.color, BackgroundSpec.BLANK.withPaperColor(choice.color).resolveColors(darkTheme = true).paper, choice.name)
        }
        assertTrue(BackgroundSpec.BLANK.withPaperColor(yellow).withPaperColor(ArgbColor.WHITE).resolveColors(darkTheme = true).inverted)
    }

    @Test
    fun darkPaperIsNeverTurnedLight() {
        val asked = BackgroundSpec(paperColor = navy, invertInDarkTheme = true)
        assertEquals(navy, asked.resolveColors(darkTheme = true).paper)
        // Light coloured paper can still be darkened, by asking.
        assertFalse(BackgroundSpec(paperColor = yellow, invertInDarkTheme = true).resolveColors(darkTheme = true).paper.isLightPaper)
    }

    @Test
    fun theRulingAndTypedTextShowOnEveryPaperInEitherTheme() {
        for (choice in PaperColors.PRESETS) for (dark in listOf(false, true)) {
            val colors = BackgroundSpec.LINED_7MM.withPaperColor(choice.color).resolveColors(darkTheme = dark)
            assertTrue(abs(luminance(colors.line) - luminance(colors.paper)) > 0.12f, "lines on ${choice.name}, dark=$dark")
            assertTrue(abs(luminance(colors.text) - luminance(colors.paper)) > 0.45f, "text on ${choice.name}, dark=$dark")
        }
    }

    @Test
    fun paperIsNeverSeeThrough() =
        assertEquals(0xFF, BackgroundSpec.BLANK.withPaperColor(yellow.withAlpha(20)).paperColor.alpha)

    @Test
    fun theWholeNoteMeansPagesWithPaperOfTheirOwnToo() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val first = document.state.firstPage()!!
        val second = document.addPage()
        document.setPageBackground(first, BackgroundSpec.GRID_5MM)

        document.setBackgroundOfEveryPage(BackgroundSpec.LINED_7MM.withPaperColor(yellow))

        for (page in listOf(first, second, document.addPage())) {
            assertEquals(yellow, document.state.background(page).paperColor)
            assertEquals(BackgroundPattern.LINED, document.state.background(page).pattern)
        }
    }

    @Test
    fun itIsTakenBackInOneStep() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note")
        val page = document.state.firstPage()!!
        document.setPageBackground(page, BackgroundSpec.GRID_5MM)
        document.setBackgroundOfEveryPage(BackgroundSpec.BLANK.withPaperColor(yellow))
        document.undo()
        assertEquals(BackgroundSpec.GRID_5MM, document.state.background(page))
        assertEquals(ArgbColor.WHITE, document.state.defaultBackground.paperColor)
    }

    @Test
    fun aTemplateGoesOnThePaperThatIsThere() {
        val (document, _, _) = testDocument()
        document.initialiseNewNote("Note", background = BackgroundSpec.BLANK.withPaperColor(yellow))
        val page = document.state.firstPage()!!
        document.setPageBackground(page, BackgroundSpec.BLANK.withPaperColor(navy))
        document.applyTemplate(page, BuiltInTemplates.MEETING_NOTES)
        assertEquals(navy, document.state.background(page).paperColor)
        assertEquals(yellow, document.state.background(document.addPageFromTemplate(BuiltInTemplates.MEETING_NOTES)).paperColor)

        val own = BuiltInTemplates.MEETING_NOTES.copy(background = BackgroundSpec.BLANK.withPaperColor(ArgbColor.BLACK))
        document.applyTemplate(page, own)
        assertEquals(ArgbColor.BLACK, document.state.background(page).paperColor, "a template with a colour brings it")
    }

    @Test
    fun aPenWithoutAColourCanBeSeenOnEveryPaperInBothThemes() {
        fun brightness(color: ArgbColor) = listOf(color.red to 0.2126, color.green to 0.7152, color.blue to 0.0722).sumOf { (part, share) ->
            val value = part / 255.0
            share * if (value <= 0.03928) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        fun contrast(a: ArgbColor, b: ArgbColor) = listOf(brightness(a), brightness(b)).sorted().let { (dark, light) -> (light + 0.05) / (dark + 0.05) }
        for (paper in PaperColors.PRESETS) {
            val sheet = BackgroundSpec().withPaperColor(paper.color)
            val (light, dark) = listOf(false, true).map { sheet.resolveColors(darkTheme = it) }
            assertTrue(contrast(light.unchosenInk, light.paper) >= 4.5, paper.name)
            // What is written in the dark theme is looked at in the light one too, and printed as there.
            for (seen in listOf(light, dark)) assertTrue(contrast(dark.unchosenInk, seen.paper) >= 4.5, "${paper.name}: ${contrast(dark.unchosenInk, seen.paper)}")
        }
    }
}
