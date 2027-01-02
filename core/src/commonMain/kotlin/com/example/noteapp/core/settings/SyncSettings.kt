package com.example.noteapp.core.settings

import com.example.noteapp.core.sync.NetworkAllowance
import kotlinx.serialization.Serializable

enum class CloudService { NONE, GOOGLE_DRIVE, ONEDRIVE, NAS }

/** What sync may use mobile data for. A phone's hotspot is mobile data too. */
enum class SyncNetwork {
    WIFI_ONLY,

    /** Handwriting and small pictures go over anything; what is over 5 MB waits. */
    WIFI_FOR_BIG_FILES,
    EVERYTHING,
    ;

    /** What may be sent now, or null for nothing at all. */
    fun allowance(connected: Boolean, metered: Boolean): NetworkAllowance? = when {
        !connected -> null
        !metered || this == EVERYTHING -> NetworkAllowance.EVERYTHING
        this == WIFI_FOR_BIG_FILES -> NetworkAllowance.SMALL_FILES_ONLY
        else -> null
    }
}

/** Who is signed in is not here: this file is where anyone can see it. */
@Serializable
data class SyncSettings(
    val service: CloudService = CloudService.NONE,
    val network: SyncNetwork = SyncNetwork.WIFI_FOR_BIG_FILES,
    /** Where a second copy of every note is kept, apart from what [service] does. */
    val backup: CloudService = CloudService.NONE,
)
