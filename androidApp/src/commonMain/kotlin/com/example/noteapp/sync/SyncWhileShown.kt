package com.example.noteapp.sync

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.noteapp.core.settings.SettingsStore
import com.example.noteapp.core.settings.SyncNetwork
import com.example.noteapp.di.inject

/** Syncs while the app is on screen, and leaves what is unfinished to Android when it no longer is. */
@Composable
fun SyncWhileShown() {
    val service: SyncService = remember { inject() }
    val connection: DeviceConnection = remember { inject() }
    LifecycleStartEffect(service) {
        service.appShown()
        connection.watch(service::connectionChanged)
        onStopOrDispose {
            service.appHidden()
            connection.stop()
            syncAfterLeaving(service.status.value, inject<SettingsStore>().current.sync.network)
        }
    }
}

/** What connection there is, and word of when it changes. */
expect class DeviceConnection {
    fun now(): Connection
    fun watch(onChange: () -> Unit)
    fun stop()
}

/** The app was left: has the system finish what there is to send, where a system does that. */
expect fun syncAfterLeaving(status: SyncStatus, network: SyncNetwork)
