package com.example.noteapp.core.format

/**
 * What to do with a `.inknote` file the person opened.
 *
 * The file may be a note this library already holds - above all the single-file copy kept beside
 * each note - or one from somewhere else, possibly an edited version of a note the library has.
 * Making a duplicate every time would turn tapping a note's own file into a second copy of it;
 * silently replacing the note would lose whichever edits were not in the file. So:
 */
sealed interface PackageImport {
    /** Not in the library: add it under the id it carries. */
    data object AddAsItIs : PackageImport

    /** In the library and not newer: just open the note that is there. */
    data object OpenExisting : PackageImport

    /** In the library, but the file is newer (edited elsewhere): add it as a separate note. */
    data object AddAsCopy : PackageImport

    companion object {
        fun decide(
            declared: NoteManifest,
            /** The library's own manifest for that id, or null when it holds no such note. */
            local: NoteManifest?,
            localIsTrashed: Boolean,
        ): PackageImport = when {
            local == null -> AddAsItIs
            // A note in the trash is not somewhere a tap should land: bring the file back as its
            // own note and leave the trashed one to the trash's rules.
            localIsTrashed -> AddAsCopy
            declared.modifiedAtMillis <= local.modifiedAtMillis -> OpenExisting
            else -> AddAsCopy
        }
    }
}
