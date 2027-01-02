package com.example.noteapp.core.tools

import com.example.noteapp.core.common.NoteJson
import com.example.noteapp.core.doc.ArgbColor
import com.example.noteapp.core.doc.BrushSpec
import com.example.noteapp.core.doc.LineKind
import com.example.noteapp.core.doc.LinePattern
import com.example.noteapp.core.doc.PaperColors
import com.example.noteapp.core.doc.PenKind
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PenPresetsTest {
    private val random = Random(4)
    private val red = ArgbColor.of(0xFF, 0xD3, 0x2F, 0x2F)
    private val green = ArgbColor.of(0xFF, 0x38, 0x8E, 0x3C)

    private fun ToolPalette.kept(): ToolPalette = NoteJson.decodeFromString(ToolPalette.serializer(), NoteJson.encodeToString(ToolPalette.serializer(), this))

    /** The red ballpoint a new install has second on the bar, set in its own way. */
    private val withRed = ToolPalette().withTakenUp("default1").withActiveBrush(
        BrushSpec.of(PenKind.BALLPOINT, red).copy(pressureResponse = 0.8f, tiltResponse = 0.2f, line = LinePattern(LineKind.DOTS)),
    )

    private fun full(pens: Int) = (ToolPalette.defaultFavourites().size until pens).fold(ToolPalette()) { palette, _ -> palette.withSavedAsNew(random) }

    // ----------------------------------------------------------------- what was there before

    @Test
    fun settingsFromBeforePresetsOpenAsTheyWere() {
        val old = """{"favourites":[{"id":"default0","brush":{"color":"#FF112233","sizePoints":7.0}},{"id":"mine","brush":{"pen":"PENCIL"}}],"activeFavouriteIndex":1}"""
        val palette = NoteJson.decodeFromString(ToolPalette.serializer(), old)
        assertEquals(listOf("default0", "mine"), palette.favourites.map { it.id })
        assertEquals(7f, palette.favourites[0].brush.sizePoints)
        assertEquals("mine", palette.penInHand.id)
        assertTrue(palette.offBar.isEmpty())
        assertEquals(BrushSpec.of(PenKind.BALLPOINT), palette.normal.brush)
    }

    // ----------------------------------------------------------------- presets

    @Test
    fun aCopyStandsBesideThePenItIsOfAndIsChangedByItself() {
        val named = withRed.edited("default1") { it.copy(name = "Corrections") }
        val saved = named.withSavedAsNew(random)
        assertEquals(listOf("default0", "default1", saved.penInHand.id, "default2", "default3", "default4"), saved.favourites.map { it.id })
        assertEquals(withRed.activePen, saved.activePen)
        assertNull(saved.penInHand.name)
        // Told from the first at once: the next picture no ballpoint on the bar has.
        assertEquals(1, saved.penInHand.picture)
        assertEquals(2, saved.withSavedAsNew(random).penInHand.picture)

        val changed = saved.withActiveBrush(saved.activePen.copy(sizePoints = 9f)).kept()
        assertEquals(9f, changed.activePen.sizePoints)
        assertEquals(named.penInHand, changed.favourites[1])
    }

    @Test
    fun aTwentyFirstIsKeptButIsNotOnTheBar() {
        val twenty = full(20)
        assertEquals(20, twenty.favourites.size)
        val more = twenty.withSavedAsNew(random)
        assertEquals(20, more.favourites.size)
        assertEquals(listOf(more.penInHand), more.offBar)
        assertFalse(more.isOnBar(more.penInHand.id))
        // One has to come off first.
        assertEquals(more, more.withOnBar(more.penInHand.id, true))
        val room = more.withOnBar("default2", false)
        assertEquals(19, room.favourites.size)
        assertTrue(room.offBar.any { it.id == "default2" })
        val on = room.withOnBar(more.penInHand.id, true).kept()
        assertEquals(20, on.favourites.size)
        assertTrue(on.isOnBar(more.penInHand.id))
    }

    @Test
    fun thereIsNoLimitToAllPresetsAndOneOffTheBarCanBeInHand() {
        val many = full(100).kept()
        assertEquals(100, many.presets.size)
        assertEquals(100, many.presets.map { it.id }.distinct().size)
        val hidden = many.offBar[40]
        val taken = many.withTakenUp(hidden.id).kept()
        assertEquals(hidden.id, taken.penInHand.id)
        assertEquals(3f, taken.withActiveBrush(taken.activePen.copy(sizePoints = 3f)).offBar[40].brush.sizePoints)
    }

    @Test
    fun aDeletedPresetCanBeBroughtBackWhereItWas() {
        val named = withRed.edited("default1") { it.copy(name = "Corrections") }
        val deleted = named.withDeleted("default1")
        assertFalse(deleted.presets.any { it.id == "default1" })
        assertTrue(deleted.isNormalInHand)
        assertEquals(named.favourites, deleted.withRestored(named.favourites[1], named.placeOf("default1")).favourites)

        // Not on the bar, should that be full by now.
        val full = full(20)
        val gone = full.withDeleted("default3").withSavedAsNew(random)
        val back = gone.withRestored(full.favourites.first { it.id == "default3" }, full.placeOf("default3"))
        assertEquals(20, back.favourites.size)
        assertTrue(back.offBar.any { it.id == "default3" })
    }

    @Test
    fun theLastPresetAndTheNormalPenStay() {
        val one = ToolPalette.defaultFavourites().drop(1).fold(ToolPalette()) { palette, pen -> palette.withDeleted(pen.id) }
        assertEquals(1, one.presets.size)
        assertEquals(one, one.withDeleted(one.presets.single().id))
        assertEquals(one, one.withDeleted(ToolPalette.NORMAL_ID))
    }

    @Test
    fun pensAreMovedAmongTheirOwn() {
        val moved = withRed.withMoved("default1", -1)
        assertEquals(listOf("default1", "default0"), moved.favourites.take(2).map { it.id })
        assertEquals("default1", moved.penInHand.id)
        assertEquals(moved, moved.withMoved("default1", -1))
        assertEquals(withRed.favourites, moved.withMoved("default1", 1).favourites)
        // Also where nothing says yet which is in hand.
        assertEquals("default0", ToolPalette().withMoved("default0", 2).penInHand.id)
    }

    @Test
    fun aNewPresetIsAnOrdinaryBallpoint() {
        val made = withRed.withNewPreset(random)
        assertEquals(BrushSpec.of(PenKind.BALLPOINT), made.activePen)
        assertEquals(made.penInHand, made.favourites.last())
        assertNotEquals(0, made.penInHand.picture)
    }

    @Test
    fun aPictureThisVersionDoesNotKnowIsTheFirst() {
        assertEquals(0, PenPreset("a", BrushSpec(), picture = 7).shownPicture)
        assertEquals(4, PenPreset("a", BrushSpec(), picture = 4).shownPicture)
    }

    // ----------------------------------------------------------------- sizes, colours and the normal pen

    @Test
    fun aSizeGoesToTheNormalPenAndLeavesThePresetAlone() {
        val palette = withRed.edited("default1") { it.copy(name = "Corrections", picture = 3) }
        val picked = palette.withSizePicked(2).kept()
        assertEquals(palette.favourites, picked.favourites)
        assertTrue(picked.isNormalInHand)
        assertEquals(palette.activePen.copy(sizePoints = 3.2f), picked.activePen)
        assertNull(picked.normal.name)
        assertEquals(0, picked.normal.picture)
        // With the normal pen in hand only the size changes, and a tap on the preset brings that back.
        assertEquals(picked.activePen.copy(sizePoints = 0.8f), picked.withSizePicked(0).activePen)
        assertEquals(palette.activePen, picked.withTakenUp("default1").activePen)
    }

    @Test
    fun aColourDoesTheSame() {
        val picked = withRed.withColor(green)
        assertEquals(withRed.favourites, picked.favourites)
        assertEquals(withRed.activePen.copy(color = green), picked.activePen)
        assertTrue(picked.isNormalInHand)
        assertEquals(withRed.normal, withRed.withTakenUp("default2").normal)
    }

    @Test
    fun everyKindOfPenHasThreeSizesOfItsOwn() {
        assertEquals(listOf(0.8f, 1.6f, 3.2f), ToolPalette().sizesOf(PenKind.BALLPOINT))
        assertEquals(listOf(9f, 18f, 36f), ToolPalette().sizesOf(PenKind.HIGHLIGHTER))
        val set = ToolPalette().withSize(PenKind.BALLPOINT, 2, 5f).withSize(PenKind.HIGHLIGHTER, 0, 6f).kept()
        assertEquals(listOf(0.8f, 1.6f, 5f), set.sizesOf(PenKind.BALLPOINT))
        assertEquals(listOf(6f, 18f, 36f), set.sizesOf(PenKind.HIGHLIGHTER))
        assertEquals(2, set.withSizePicked(2).sizeInHand)
        assertEquals(1, set.sizeInHand)
        assertNull(set.withActiveBrush(set.activePen.copy(sizePoints = 11f)).sizeInHand)
    }

    @Test
    fun theNormalPenCanBeMadeAPreset() {
        val picked = withRed.withSizePicked(2)
        val saved = picked.withSavedAsNew(random)
        assertEquals(saved.penInHand.id, saved.favourites.first().id)
        assertEquals(picked.normal.brush, saved.activePen)
        assertEquals(6, saved.favourites.size)
    }

    // ----------------------------------------------------------------- kinds

    @Test
    fun aKindComesBackAsItWasSetInThatPlace() {
        val asPencil = withRed.edited("default1") { it.ofKind(PenKind.PENCIL) }
        assertEquals(BrushSpec.of(PenKind.PENCIL, red).copy(line = LinePattern(LineKind.DOTS)), asPencil.activePen)
        val back = asPencil.withActiveBrush(asPencil.activePen.copy(color = green)).kept().edited("default1") { it.ofKind(PenKind.BALLPOINT) }
        // The colour is the one in hand.
        assertEquals(withRed.activePen.copy(color = green), back.activePen)
        // Another place knows nothing of it.
        assertEquals(1.6f, back.edited("default3") { it.ofKind(PenKind.BALLPOINT) }.favourites[3].brush.sizePoints)
    }

    // ----------------------------------------------------------------- dark paper

    @Test
    fun aBlackNobodyChoseIsNotUsedOnDarkPaper() {
        val fresh = ToolPalette()
        for (pen in listOf(fresh.penInHand, fresh.normal)) {
            assertEquals(ArgbColor.BLACK, pen.brushOn(ArgbColor.BLACK).color)
            assertEquals(PaperColors.TEXT_ON_DARK, pen.brushOn(PaperColors.TEXT_ON_DARK).color)
        }
        // Red, or a black that was picked, is what was asked for.
        assertEquals(red, withRed.penInHand.brushOn(PaperColors.TEXT_ON_DARK).color)
        assertEquals(ArgbColor.BLACK, fresh.withColor(ArgbColor.BLACK).kept().penInHand.brushOn(PaperColors.TEXT_ON_DARK).color)
        // A size changes nothing about that, nor does a copy.
        assertEquals(PaperColors.TEXT_ON_DARK, fresh.withSizePicked(2).penInHand.brushOn(PaperColors.TEXT_ON_DARK).color)
        assertEquals(PaperColors.TEXT_ON_DARK, fresh.withSavedAsNew(random).kept().penInHand.brushOn(PaperColors.TEXT_ON_DARK).color)
    }
}
