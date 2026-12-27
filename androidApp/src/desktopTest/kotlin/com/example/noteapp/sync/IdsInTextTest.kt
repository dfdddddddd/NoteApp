package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService
import kotlin.test.Test
import kotlin.test.assertEquals

class IdsInTextTest {
    private val google = "123456789012-abc0def1.apps.googleusercontent.com"
    private val microsoft = "0f8fad5b-d9cb-469f-a165-70867728950e"

    @Test
    fun theIdIsFoundInWhateverTheServiceOffers() {
        assertEquals(google, idIn("""<dict><key>CLIENT_ID</key><string>$google</string><key>REVERSED_CLIENT_ID</key>""", CloudService.GOOGLE_DRIVE))
        assertEquals(google, idIn("""{"installed":{"client_id":"$google","project_id":"x"}}""", CloudService.GOOGLE_DRIVE))
        assertEquals(microsoft, idIn("Application (client) ID: ${microsoft.uppercase()}\n", CloudService.ONEDRIVE))
    }

    @Test
    fun oneServiceIsNotTakenForTheOther() {
        assertEquals(null, idIn(google, CloudService.ONEDRIVE))
        assertEquals(null, idIn(microsoft, CloudService.GOOGLE_DRIVE))
        assertEquals(null, idIn("$google $microsoft", CloudService.NONE))
    }

    @Test
    fun theBrowserComesBackToAnAddressOfThisApp() {
        assertEquals("com.googleusercontent.apps.123456789012-abc0def1" to "com.googleusercontent.apps.123456789012-abc0def1:/oauth2redirect", wayBack(CloudService.GOOGLE_DRIVE, google))
        assertEquals("com.example.noteapp" to "com.example.noteapp://oauth", wayBack(CloudService.ONEDRIVE, microsoft))
    }
}
