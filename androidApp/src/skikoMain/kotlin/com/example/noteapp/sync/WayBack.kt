package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService

/** Where a service sends the browser back to: Google wants its own ID turned around, Microsoft what it was told. */
internal fun wayBack(service: CloudService, clientId: String): Pair<String, String> = when (service) {
    CloudService.GOOGLE_DRIVE -> ("com.googleusercontent.apps." + clientId.removeSuffix(".apps.googleusercontent.com")).let { it to "$it:/oauth2redirect" }
    else -> APP_SCHEME to "$APP_SCHEME://oauth"
}

private const val APP_SCHEME = "com.example.noteapp"
