package com.example.noteapp.core.storage

import com.example.noteapp.core.storage.Place.APP_EXTERNAL
import com.example.noteapp.core.storage.Place.INTERNAL
import com.example.noteapp.core.storage.Place.PUBLIC
import com.example.noteapp.core.storage.Placement.NeedsAccess.Reason
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryPlacementTest {
    private fun status(
        public: Pair<Boolean, Boolean> = false to false,
        external: Pair<Boolean, Boolean> = true to false,
        internal: Pair<Boolean, Boolean> = true to false,
    ) = listOf(
        PlaceStatus(PUBLIC, public.first, public.second),
        PlaceStatus(APP_EXTERNAL, external.first, external.second),
        PlaceStatus(INTERNAL, internal.first, internal.second),
    )

    private fun decide(
        status: List<PlaceStatus>,
        lastUsed: Place? = null,
        declined: Boolean = false,
        offered: Boolean = true,
    ) = LibraryPlacement.decide(status, lastUsed, declined, offered)

    // ------------------------------------------------------------------ the public folder

    @Test
    fun whenThePublicFolderCanBeUsedItIsUsed() {
        assertEquals(Placement.Use(PUBLIC), decide(status(public = true to false)))
    }

    @Test
    fun notesFoundElsewhereAreMovedIntoThePublicFolder() {
        val placement = decide(status(public = true to false, external = true to true, internal = true to true))
        assertEquals(Placement.Use(PUBLIC, listOf(APP_EXTERNAL, INTERNAL)), placement)
    }

    @Test
    fun anEmptyPlaceIsNotASourceToMigrateFrom() {
        val placement = decide(status(public = true to true, external = true to false, internal = true to true))
        assertEquals(Placement.Use(PUBLIC, listOf(INTERNAL)), placement)
    }

    @Test
    fun aPlaceThatCannotBeReadIsNeverASource() {
        val placement = decide(status(public = true to false, external = false to true, internal = true to false))
        assertEquals(Placement.Use(PUBLIC), placement)
    }

    // ------------------------------------------------------------------ not allowed (yet)

    @Test
    fun aFreshInstallIsOfferedThePublicFolderOnce() {
        val placement = decide(status())
        assertEquals(Placement.NeedsAccess(Reason.OFFER, APP_EXTERNAL), placement)
    }

    @Test
    fun anExistingLibraryIsOfferedItToo_andKeepsItsPlaceIfNotTaken() {
        val placement = decide(status(internal = true to true))
        assertEquals(Placement.NeedsAccess(Reason.OFFER, INTERNAL), placement)
    }

    /** "Not now" must not move anything: the person keeps exactly what they had. */
    @Test
    fun decliningLeavesTheNotesWhereTheyAre() {
        assertEquals(Placement.Use(INTERNAL), decide(status(internal = true to true), declined = true))
        assertEquals(Placement.Use(APP_EXTERNAL), decide(status(external = true to true, internal = true to false), declined = true))
    }

    @Test
    fun aNewLibraryThatDeclinedGoesToTheAppsOwnFolderOnSharedStorage() {
        assertEquals(Placement.Use(APP_EXTERNAL), decide(status(), declined = true))
    }

    @Test
    fun whenSharedStorageIsGoneANewLibraryUsesPrivateStorage() {
        assertEquals(Placement.Use(INTERNAL), decide(status(external = false to false), declined = true))
    }

    @Test
    fun aDeviceThatCannotOfferThePublicFolderNeverAsks() {
        assertEquals(Placement.Use(APP_EXTERNAL), decide(status(), offered = false))
        assertEquals(Placement.Use(INTERNAL), decide(status(internal = true to true), offered = false))
    }

    // ------------------------------------------------------------------ never strand notes

    /** The case that matters most: access taken away must ask, not start an empty library. */
    @Test
    fun aLibraryInThePublicFolderWhoseAccessWasLostAsksInsteadOfStartingEmpty() {
        val placement = decide(status(public = false to false), lastUsed = PUBLIC, declined = true)
        assertEquals(Placement.NeedsAccess(Reason.ACCESS_LOST, APP_EXTERNAL), placement)
    }

    @Test
    fun lostAccessIsAskedAboutEvenIfThePersonDeclinedBefore() {
        val placement = decide(status(), lastUsed = PUBLIC, declined = true, offered = true)
        assertEquals(Reason.ACCESS_LOST, (placement as Placement.NeedsAccess).reason)
    }

    @Test
    fun lostAccessOnADeviceThatCannotOfferItStillAsks() {
        val placement = decide(status(), lastUsed = PUBLIC, offered = false)
        assertEquals(Reason.ACCESS_LOST, (placement as Placement.NeedsAccess).reason)
    }

    // ------------------------------------------------------------------ the fallback

    @Test
    fun theFallbackIsWhereTheLastRunHadItsNotes() {
        val both = status(external = true to true, internal = true to true)
        assertEquals(Placement.Use(INTERNAL), decide(both, lastUsed = INTERNAL, declined = true))
        assertEquals(Placement.Use(APP_EXTERNAL), decide(both, lastUsed = APP_EXTERNAL, declined = true))
    }

    @Test
    fun withNotesInBothFallbacksAndNoHistoryNothingIsMergedAndTheExternalOneWins() {
        val both = status(external = true to true, internal = true to true)
        assertEquals(Placement.Use(APP_EXTERNAL), decide(both, declined = true))
    }

    @Test
    fun theFallbackAfterLostAccessIsWhereTheNotesAre() {
        val placement = decide(status(internal = true to true), lastUsed = PUBLIC)
        assertEquals(Placement.NeedsAccess(Reason.ACCESS_LOST, INTERNAL), placement)
    }
}
