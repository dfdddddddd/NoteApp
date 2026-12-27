package com.example.noteapp.core.storage

/** The places the library can live on a device, in order of how much a person can do with them. */
enum class Place {
    /** A folder in the shared Documents directory: visible in Files and over USB, survives uninstalling. */
    PUBLIC,

    /** The app's own folder on shared storage: no permission, but newer Androids hide it from Files. */
    APP_EXTERNAL,

    /** The app's private storage: always there, visible to nothing but the app. */
    INTERNAL,
}

/** What is known about one place right now. */
data class PlaceStatus(
    val place: Place,
    /** Whether the app can read and write it at the moment. */
    val usable: Boolean,
    /** Whether a library (notes, settings) is already in it. Only meaningful when [usable]. */
    val hasLibrary: Boolean,
)

sealed interface Placement {
    /** Open the library in [place], first moving anything found in [migrateFrom] into it. */
    data class Use(val place: Place, val migrateFrom: List<Place> = emptyList()) : Placement

    /**
     * The public folder is where the library belongs but it cannot be used until the person allows
     * it. [fallback] is where to go if they choose not to.
     */
    data class NeedsAccess(val reason: Reason, val fallback: Place) : Placement {
        enum class Reason {
            /** Nothing has been decided yet: offer the visible folder. */
            OFFER,

            /** The library is in the public folder and access to it has gone. */
            ACCESS_LOST,
        }
    }
}

/**
 * Where the library goes, decided from what is on the device and what has happened before.
 *
 * ## Rules, in order of how much damage a wrong answer does
 *
 * * **Never strand notes.** If the library was last used in the public folder and that folder
 *   cannot be read now (permission taken away, app reinstalled), the answer is to *ask*, not to
 *   quietly start an empty library elsewhere: the person would see their notes vanish.
 * * **Public wins when it can be used,** and then everything found in the other places is moved into
 *   it - so granting access later brings notes with it.
 * * **Otherwise stay where the notes already are.** Declining to grant access must not move
 *   anything; a person who said "not now" keeps exactly what they had.
 * * A fresh install with no choice made yet is offered the public folder once.
 */
object LibraryPlacement {

    fun decide(
        status: List<PlaceStatus>,
        /** Where the library was open the last time the app ran, if that was recorded. */
        lastUsed: Place?,
        /** The person said "not now" to the public folder. */
        publicDeclined: Boolean,
        /** Whether this device can offer the public folder at all (it needs Android 11 or later). */
        publicOffered: Boolean,
    ): Placement {
        val byPlace = status.associateBy { it.place }
        val fallback = fallbackFor(byPlace, lastUsed)

        if (byPlace[Place.PUBLIC]?.usable == true) {
            val from = listOf(Place.APP_EXTERNAL, Place.INTERNAL).filter {
                byPlace[it]?.let { s -> s.usable && s.hasLibrary } == true
            }
            return Placement.Use(Place.PUBLIC, from)
        }
        if (lastUsed == Place.PUBLIC) return Placement.NeedsAccess(Placement.NeedsAccess.Reason.ACCESS_LOST, fallback)
        if (publicOffered && !publicDeclined) return Placement.NeedsAccess(Placement.NeedsAccess.Reason.OFFER, fallback)
        return Placement.Use(fallback)
    }

    /** The best place that is not public: where the notes already are, else a sensible home for new ones. */
    private fun fallbackFor(byPlace: Map<Place, PlaceStatus>, lastUsed: Place?): Place {
        val usable = listOf(Place.APP_EXTERNAL, Place.INTERNAL).filter { byPlace[it]?.usable == true }
        val withNotes = usable.filter { byPlace[it]?.hasLibrary == true }
        return when {
            lastUsed != null && lastUsed in withNotes -> lastUsed
            withNotes.isNotEmpty() -> withNotes.first()
            usable.isNotEmpty() -> usable.first()
            else -> Place.INTERNAL
        }
    }
}
