package com.example.noteapp.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.noteapp.backup.BackupService
import com.example.noteapp.backup.BackupStatus
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.di.inject
import com.example.noteapp.language.AppText
import com.example.noteapp.storage.StorageStartup
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.joinAll

/** One run after the app was left, when Android finds the time and there is a connection for it. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        // Not until the person has said where the library goes; there is then nothing to sync either.
        if (StorageStartup.state.value !is StorageStartup.State.Ready || !StorageStartup.isStillMine(applicationContext)) return Result.success()
        val service: SyncService = inject()
        val backup: BackupService = inject()
        // Side by side: that one of them hangs is no reason for the other not to run.
        val runs = listOfNotNull(service.request(), backup.request(all = true))
        if (runs.isEmpty()) return Result.success()
        runs.joinAll()
        val unfinished = listOf(service.status.value.waiting, backup.status.value.waiting).any { it == SyncWaiting.CONNECTION || it == SyncWaiting.SERVICE }
        return if (unfinished && runAttemptCount < MOST_TRIES) Result.retry() else Result.success()
    }

    companion object {
        private const val MOST_TRIES = 5

        /** The app was left: finish what there is to send, and big files once there is Wi-Fi. */
        fun afterLeaving(context: Context, status: SyncStatus, network: SyncNetwork, backup: BackupStatus = BackupStatus()) {
            if ((!status.isOn || status.user == null) && (!backup.isOn || backup.user == null)) return
            if (network != SyncNetwork.WIFI_ONLY) enqueue(context, "sync", NetworkType.CONNECTED)
            if (network == SyncNetwork.WIFI_ONLY || status.waitingFiles > 0 || backup.waitingFiles > 0) enqueue(context, "sync-wifi", NetworkType.UNMETERED)
        }

        private fun enqueue(context: Context, name: String, network: NetworkType) {
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                // Leaving a note folds it to storage first.
                .setInitialDelay(5, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, work)
        }
    }
}

/** What connection there is, and word of when it changes. */
actual class DeviceConnection(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)

    actual fun now(): Connection = Connection(connected = manager?.activeNetwork != null, metered = manager?.isActiveNetworkMetered != false)

    private var watching: ConnectivityManager.NetworkCallback? = null

    actual fun watch(onChange: () -> Unit) {
        stop()
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var last: Boolean? = null
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) {
                val free = now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                if (free != last) { last = free; onChange() }
            }

            override fun onLost(network: Network) { last = null }
        }
        runCatching { manager?.registerDefaultNetworkCallback(callback); watching = callback }
    }

    actual fun stop() {
        watching?.let { runCatching { manager?.unregisterNetworkCallback(it) } }
        watching = null
    }
}

actual fun syncAfterLeaving(status: SyncStatus, backup: BackupStatus, network: SyncNetwork) =
    SyncWorker.afterLeaving(AppText.context, status, network, backup)
