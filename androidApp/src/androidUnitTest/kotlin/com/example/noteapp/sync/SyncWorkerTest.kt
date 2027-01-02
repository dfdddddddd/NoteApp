package com.example.noteapp.sync

import android.content.Intent
import android.net.Uri
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.core.sync.cloud.CloudUser
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** What is left to Android when the app is left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = com.example.noteapp.TestApplication::class)
class SyncWorkerTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val on = SyncStatus(service = CloudService.GOOGLE_DRIVE, user = CloudUser("me", "me"))

    @Before
    fun setUp() = WorkManagerTestInitHelper.initializeTestWorkManager(context)

    private fun waitsFor(name: String): NetworkType? = WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()
        .singleOrNull { it.state == WorkInfo.State.ENQUEUED }?.constraints?.requiredNetworkType

    @Test
    fun itWaitsForTheConnectionThatWasChosen() {
        SyncWorker.afterLeaving(context, SyncStatus(), SyncNetwork.EVERYTHING)
        SyncWorker.afterLeaving(context, on.copy(user = null), SyncNetwork.EVERYTHING)
        assertEquals(null to null, waitsFor("sync") to waitsFor("sync-wifi"), "nothing to do when it is off")

        SyncWorker.afterLeaving(context, on, SyncNetwork.WIFI_ONLY)
        assertEquals(null to NetworkType.UNMETERED, waitsFor("sync") to waitsFor("sync-wifi"))
    }

    @Test
    fun notesGoOverAnythingAndBigFilesWaitForWiFi() {
        SyncWorker.afterLeaving(context, on, SyncNetwork.WIFI_FOR_BIG_FILES)
        assertEquals(NetworkType.CONNECTED to null, waitsFor("sync") to waitsFor("sync-wifi"))
        SyncWorker.afterLeaving(context, on.copy(waitingFiles = 1), SyncNetwork.WIFI_FOR_BIG_FILES)
        assertEquals(NetworkType.CONNECTED to NetworkType.UNMETERED, waitsFor("sync") to waitsFor("sync-wifi"))
    }

    @Test
    fun aBackupAloneIsFinishedToo() {
        val backup = BackupStatus(service = CloudService.ONEDRIVE, user = CloudUser("me", "me"))
        SyncWorker.afterLeaving(context, SyncStatus(), SyncNetwork.WIFI_FOR_BIG_FILES, backup.copy(user = null))
        assertEquals(null to null, waitsFor("sync") to waitsFor("sync-wifi"))
        SyncWorker.afterLeaving(context, SyncStatus(), SyncNetwork.WIFI_FOR_BIG_FILES, backup)
        assertEquals(NetworkType.CONNECTED to null, waitsFor("sync") to waitsFor("sync-wifi"))
        SyncWorker.afterLeaving(context, SyncStatus(), SyncNetwork.WIFI_FOR_BIG_FILES, backup.copy(waitingFiles = 1))
        assertEquals(NetworkType.CONNECTED to NetworkType.UNMETERED, waitsFor("sync") to waitsFor("sync-wifi"))
    }

    /** The browser comes back to an address only this app answers to. */
    @Test
    fun theAnswerToSigningInFindsItsWayBack() {
        val back = Intent(Intent.ACTION_VIEW, Uri.parse("${context.packageName}://oauth?code=1")).addCategory(Intent.CATEGORY_BROWSABLE)
        assertEquals("net.openid.appauth.RedirectUriReceiverActivity", context.packageManager.resolveActivity(back, 0)?.activityInfo?.name)
    }
}
