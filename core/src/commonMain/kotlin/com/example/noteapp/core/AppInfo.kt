package com.example.noteapp.core

/**
 * Every user-visible or externally-visible identity string for the product lives here.
 *
 * The product name is still a placeholder (section 15 of the spec). Renaming the app means
 * editing [NAME] here and `app_name` in `androidApp/src/androidMain/res/values/strings.xml`; nothing
 * else in the codebase hard-codes it. The package id is deliberately separate from the name so
 * a rename does not break installed builds or the file association.
 */
object AppInfo {
    /** Product name. Placeholder - see docs/milestones/M1-foundation.md. */
    const val NAME: String = "NoteApp"

    /** Android application id / iOS bundle prefix. */
    const val PACKAGE: String = "com.example.noteapp"

    /**
     * The build's version, shown on the library screen and written into every note's manifest as
     * `writerVersion`.
     *
     * Bumped with each milestone. `androidApp`'s `versionName` must match it, and a test in the
     * Android module asserts that it does - the two drifted silently once, and a build that calls
     * itself the first milestone while running the third one's code is how a bug report becomes
     * unanswerable.
     */
    const val VERSION: String = "0.15.0-m14"

    /** Native document extension, without the dot. */
    const val NOTE_EXTENSION: String = "inknote"

    /** Registered media type for the native package. */
    const val NOTE_MIME_TYPE: String = "application/vnd.noteapp.inknote+zip"

    /**
     * Version of the on-disk format this build *writes*.
     *
     * Bump only for changes that older readers cannot tolerate. Additive changes (new fields,
     * new object types, new operation kinds) do not need a bump, because unknown fields and
     * unknown operations are preserved verbatim on load and re-emitted on save - see FORMAT.md.
     */
    const val FORMAT_VERSION: Int = 1

    /**
     * Oldest format version this build can read. A file whose `formatVersion` is newer than
     * [FORMAT_VERSION] is still opened read-only-safe: we keep what we do not understand.
     */
    const val MIN_SUPPORTED_FORMAT_VERSION: Int = 1
}
