package com.example.noteapp

import com.example.noteapp.core.AppInfo
import org.junit.Test
import kotlin.test.assertEquals

/**
 * The version the package reports and the version the app says it is must be the same string.
 *
 * They drifted: the build shipped milestone 3's code while `versionName` and [AppInfo.VERSION]
 * both still read `0.1.0-m1`, and that string is written into every note's manifest as
 * `writerVersion`. A note whose manifest names the wrong build is a bug report that cannot be
 * answered, so the two are pinned together here rather than in a comment.
 */
class VersionTest {

    @Test
    fun theVersionNameMatchesTheOneTheAppDisplays() {
        assertEquals(AppInfo.VERSION, BuildConfig.VERSION_NAME)
    }
}
