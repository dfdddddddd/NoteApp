package com.example.noteapp.core.render

import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BackgroundPattern
import com.example.noteapp.core.doc.BackgroundSpec
import com.example.noteapp.core.doc.PaperFormat
import com.example.noteapp.core.doc.PageSize
import com.example.noteapp.core.doc.RectPt
import com.example.noteapp.core.doc.Units
import com.example.noteapp.core.doc.resolveColors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Ruling is pure geometry - how many lines, how far apart, in what colour - and exactly the sort
 * of thing that is easy to get subtly wrong and impossible to spot in review. Before the painter
 * was extracted into shared code this had no coverage at all.
 */
class PagePainterTest {

    private val a4 = PageSize.of(PaperFormat.A4)

    /** An A4 page rendered at 1 px per point. */
    private fun paint(
        background: BackgroundSpec,
        scale: Float = 1f,
        darkTheme: Boolean = false,
    ): RecordingPaintTarget {
        val target = RecordingPaintTarget()
        PagePainter.paint(
            target = target,
            background = background,
            colors = background.resolveColors(darkTheme = darkTheme),
            scale = scale,
            widthPx = a4.widthPoints * scale,
            heightPx = a4.heightPoints * scale,
        )
        return target
    }

    @Test
    fun blankPaperDrawsOnlyPaper() {
        val target = paint(BackgroundSpec.BLANK)
        assertEquals(1, target.backgrounds.size)
        assertEquals(ArgbColor.WHITE, target.backgrounds.single().color)
        assertTrue(target.lines.isEmpty(), "blank paper should have no ruling")
        assertTrue(target.circles.isEmpty())
    }

    @Test
    fun linedPaperSpacesItsRulesCorrectly() {
        val target = paint(BackgroundSpec.LINED_7MM)
        val rules = target.horizontalLines
        val spacingPx = Units.mmToPoints(7f)

        // Derived rather than hard-coded: rules sit at every multiple of the spacing that still
        // falls on the page.
        val expectedCount = generateSequence(spacingPx) { it + spacingPx }
            .takeWhile { it < a4.heightPoints }
            .count()
        assertEquals(expectedCount, rules.size, "unexpected number of rules")
        for (index in 1 until rules.size) {
            assertEquals(
                spacingPx,
                rules[index].y1 - rules[index - 1].y1,
                absoluteTolerance = 0.01f,
                message = "rules are unevenly spaced",
            )
        }
        assertTrue(rules.all { it.x1 == 0f && abs(it.x2 - a4.widthPoints) < 0.01f })
        assertTrue(target.verticalLines.isEmpty(), "lined paper should have no columns")
    }

    @Test
    fun theSpacingPresetsChangeTheRuleCount() {
        val fiveMm = paint(BackgroundSpec(pattern = BackgroundPattern.LINED, spacingMm = 5f))
        val eightMm = paint(BackgroundSpec(pattern = BackgroundPattern.LINED, spacingMm = 8f))
        assertTrue(
            fiveMm.horizontalLines.size > eightMm.horizontalLines.size,
            "tighter spacing should give more rules",
        )
    }

    @Test
    fun gridRulesBothWays() {
        val target = paint(BackgroundSpec.GRID_5MM)
        assertTrue(target.horizontalLines.isNotEmpty())
        assertTrue(target.verticalLines.isNotEmpty())
    }

    @Test
    fun dottedPaperUsesDotsNotLines() {
        val target = paint(BackgroundSpec.DOTTED_5MM)
        assertTrue(target.circles.isNotEmpty())
        assertTrue(target.lines.isEmpty())
        // Dots sit on a square lattice, so the count is rows times columns. A dot landing exactly
        // on the far edge of the paper is not drawn: it would be half off the page. A4 at 5 mm is
        // precisely that case across the width (210 mm is exactly 42 cells), which is why this
        // counts strictly-inside positions rather than dividing.
        val spacing = Units.mmToPoints(5f)
        val columns = (1..1_000).count { it * spacing < a4.widthPoints }
        val rows = (1..1_000).count { it * spacing < a4.heightPoints }
        assertEquals(rows * columns, target.circles.size)
    }

    /** On paper that has been moved, every place for a dot that is on it and on the screen, and no other. */
    @Test
    fun dotsAreWhereTheyBelongOnPaperThatIsMoved() {
        for (pattern in listOf(BackgroundPattern.DOTTED, BackgroundPattern.ISOMETRIC_DOTS)) {
            val background = BackgroundSpec(pattern, spacingMm = 5f)
            for (step in 0..40) {
                val x = -300f + step * 17.3f
                val y = 90f - step * 13.1f
                val scale = 0.4f + step * 0.05f
                val frame = PageFrame(
                    scale, x, y, 500f * scale, 700f * scale, RectPt(0f, 0f, 320f, 410f), beforeXPx = 60f * scale, beforeYPx = 95f * scale,
                )
                val target = RecordingPaintTarget()
                PagePainter.paint(target, background, background.resolveColors(darkTheme = false), frame)

                val across = Units.mmToPoints(5f) * scale
                val iso = pattern == BackgroundPattern.ISOMETRIC_DOTS
                val down = if (iso) across * kotlin.math.sqrt(3f) / 2f else across
                val expected = buildSet {
                    for (row in -200..200) for (column in -200..200) {
                        val phase = if (iso && row % 2 != 0) across / 2f else 0f
                        val cx = x + phase + column * across
                        val cy = y + row * down
                        val isOnPaper = cx - phase > frame.leftPx + 0.01f && cx < frame.rightPx - 0.01f && cy > frame.topPx + 0.01f && cy < frame.bottomPx - 0.01f
                        if (isOnPaper && cx in 0f..320f && cy in 0f..410f) add((cx * 10).roundToInt() to (cy * 10).roundToInt())
                    }
                }
                val drawn = target.circles.map { (it.cx * 10).roundToInt() to (it.cy * 10).roundToInt() }
                assertEquals(drawn.size, drawn.toSet().size, "drawn twice")
                val near = { a: Pair<Int, Int>, all: Set<Pair<Int, Int>> -> (-1..1).any { dx -> (-1..1).any { dy -> (a.first + dx) to (a.second + dy) in all } } }
                assertTrue(drawn.all { near(it, expected) } && expected.all { near(it, drawn.toSet()) }, "$pattern $step: ${drawn.size} dots, ${expected.size} expected")
            }
        }
    }

    @Test
    fun graphPaperDrawsHeavierMajorLines() {
        val target = paint(
            BackgroundSpec(pattern = BackgroundPattern.GRAPH, spacingMm = 5f, majorEvery = 5),
        )
        val widths = target.horizontalLines.map { it.widthPx }.distinct()
        assertEquals(2, widths.size, "graph paper needs minor and major line weights")
        val heavy = widths.max()
        val light = widths.min()
        assertEquals(2f, heavy / light, absoluteTolerance = 0.01f)
        // Major lines are counted from the page edge, not from the first drawn line: the 5th,
        // 10th and 15th cell boundaries are heavy, so the first rule on the page is a light one.
        // That is how graph paper is actually printed, and it keeps which lines are major
        // independent of where the visible region happens to start - which matters now that only
        // the on-screen slice of a page is drawn.
        val total = target.horizontalLines.size
        val heavyCount = target.horizontalLines.count { it.widthPx == heavy }
        assertEquals(total / 5, heavyCount, "every fifth rule should be heavy")
        assertEquals(
            light,
            target.horizontalLines.first().widthPx,
            "the first rule below the page edge is a light one",
        )
    }

    @Test
    fun cornellLeavesTheCueColumnAndSummaryBandClear() {
        val target = paint(BackgroundSpec(pattern = BackgroundPattern.CORNELL, spacingMm = 7f))
        val cueX = a4.widthPoints * 0.28f
        val summaryY = a4.heightPoints * 0.8f

        val rules = target.horizontalLines.filter { it.widthPx < 1.1f }
        assertTrue(rules.isNotEmpty())
        assertTrue(
            rules.all { it.x1 >= cueX - 0.5f },
            "ruling must not run into the cue column",
        )
        assertTrue(
            rules.all { it.y1 < summaryY + 0.5f },
            "ruling must not run into the summary band",
        )
        assertTrue(
            target.verticalLines.any { abs(it.x1 - cueX) < 0.5f },
            "the cue column divider is missing",
        )
    }

    @Test
    fun musicStavesAreGroupedInFives() {
        val target = paint(BackgroundSpec(pattern = BackgroundPattern.MUSIC_STAFF, spacingMm = 3f))
        val rules = target.horizontalLines
        assertTrue(rules.isNotEmpty())
        assertEquals(
            0,
            rules.size % 5,
            "staves come in fives, got ${rules.size} lines",
        )
    }

    /**
     * The staves on screen, and not one more.
     *
     * Every other pattern works out which lines can reach the clip; this one walked from the top
     * of the page to the bottom, so a long infinite note asked for every system in the document
     * on every frame. The check is both that the cost is bounded and that the output did not
     * change: the lines drawn for a window are exactly the ones a whole-page render puts in it.
     */
    @Test
    fun musicStavesOnALongNoteCostTheWindowRatherThanTheNote() {
        val background = BackgroundSpec(pattern = BackgroundPattern.MUSIC_STAFF, spacingMm = 3f)
        val colors = background.resolveColors(darkTheme = false)
        // Fifty pages of paper, with one screen of it visible a long way down.
        val pageHeight = a4.heightPoints * 50f
        val originY = -20_000f
        fun render(clip: RectPt): RecordingPaintTarget {
            val target = RecordingPaintTarget()
            PagePainter.paintRuling(
                target = target,
                background = background,
                colors = colors,
                frame = PageFrame(
                    scale = 1f,
                    originXPx = 0f,
                    originYPx = originY,
                    widthPx = a4.widthPoints,
                    heightPx = pageHeight,
                    clipPx = clip,
                ),
            )
            return target
        }

        val window = RectPt(0f, 0f, a4.widthPoints, 800f)
        val onScreen = render(window).horizontalLines
        val whole = render(RectPt(0f, originY, a4.widthPoints, originY + pageHeight))
            .horizontalLines

        assertTrue(onScreen.isNotEmpty(), "the visible staves should still be drawn")
        assertTrue(whole.size > 1_000, "the note should hold far more than one screen of staves")
        assertTrue(
            onScreen.size < 100,
            "one screen of staves should be a few dozen lines, drew ${onScreen.size}",
        )
        assertEquals(
            whole.map { it.y1 }.filter { it >= window.top && it <= window.bottom },
            onScreen.map { it.y1 },
        )
    }

    @Test
    fun isometricDotsSitOnATriangularLattice() {
        val target = paint(BackgroundSpec(pattern = BackgroundPattern.ISOMETRIC_DOTS, spacingMm = 6f))
        assertTrue(target.circles.isNotEmpty())
        // Alternate rows are offset by half the spacing, so x values are not all identical
        // between the first two rows.
        val byRow = target.circles.groupBy { it.cy }.entries.sortedBy { it.key }
        assertTrue(byRow.size >= 2)
        val firstRowX = byRow[0].value.map { it.cx }.sorted()
        val secondRowX = byRow[1].value.map { it.cx }.sorted()
        assertTrue(firstRowX.first() != secondRowX.first(), "rows should be staggered")
    }

    /** Ruling finer than a couple of pixels is noise, and drawing it would cost thousands of lines. */
    @Test
    fun rulingTooFineToSeeIsSkipped() {
        val target = paint(BackgroundSpec.LINED_7MM, scale = 0.05f)
        assertTrue(target.lines.isEmpty(), "sub-pixel ruling should be skipped entirely")
        assertEquals(1, target.backgrounds.size, "the paper itself should still be drawn")
    }

    @Test
    fun theMarginLineIsDrawnWhenAskedFor() {
        val withoutMargin = paint(BackgroundSpec.LINED_7MM)
        val withMargin = paint(BackgroundSpec.LINED_7MM.copy(marginLine = true, marginOffsetMm = 25f))

        assertTrue(withoutMargin.verticalLines.isEmpty())
        val margin = withMargin.verticalLines.single()
        assertEquals(Units.mmToPoints(25f), margin.x1, absoluteTolerance = 0.01f)
        assertEquals(
            BackgroundSpec.LINED_7MM.marginLineColor,
            margin.color,
            "the margin should use its own colour",
        )
    }

    /** Ink colours are untouched by the theme; only paper and ruling flip. */
    @Test
    fun darkThemeInvertsPaperAndRuling() {
        val light = paint(BackgroundSpec.LINED_7MM, darkTheme = false)
        val dark = paint(BackgroundSpec.LINED_7MM, darkTheme = true)

        val lightPaper = light.backgrounds.single().color
        val darkPaper = dark.backgrounds.single().color
        assertTrue(
            darkPaper.red + darkPaper.green + darkPaper.blue <
                lightPaper.red + lightPaper.green + lightPaper.blue,
            "dark-mode paper should be darker: $lightPaper -> $darkPaper",
        )
        assertEquals(
            light.horizontalLines.size,
            dark.horizontalLines.size,
            "inverting colours must not change the geometry",
        )
    }

    @Test
    fun aPerNoteOverrideCanKeepTheTruePaperColour() {
        val dark = paint(
            BackgroundSpec.LINED_7MM.copy(invertInDarkTheme = false),
            darkTheme = true,
        )
        assertEquals(
            ArgbColor.WHITE,
            dark.backgrounds.single().color,
            "a note that opts out should keep white paper even in a dark theme",
        )
    }

    @Test
    fun opacityIsAppliedToTheRuling() {
        val faint = paint(BackgroundSpec.LINED_7MM.copy(opacity = 0.25f))
        val solid = paint(BackgroundSpec.LINED_7MM.copy(opacity = 1f))
        assertTrue(
            faint.horizontalLines.first().color.alpha < solid.horizontalLines.first().color.alpha,
            "a lower opacity should produce a more transparent rule",
        )
    }

    @Test
    fun scalingMovesTheRulingWithThePage() {
        val target = paint(BackgroundSpec.LINED_7MM, scale = 2f)
        val rules = target.horizontalLines
        val spacingPx = Units.mmToPoints(7f) * 2f
        assertEquals(spacingPx, rules[1].y1 - rules[0].y1, absoluteTolerance = 0.02f)
    }
}
