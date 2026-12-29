package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService

private val GOOGLE = Regex("[0-9]+-[a-z0-9]+\\.apps\\.googleusercontent\\.com")
private val MICROSOFT = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

/** The ID a service gave the app, wherever it stands in [text]: in the file Google offers, or typed into a note. */
internal fun idIn(text: String, service: CloudService): String? = when (service) {
    CloudService.GOOGLE_DRIVE -> GOOGLE.find(text)?.value
    CloudService.ONEDRIVE -> MICROSOFT.find(text)?.value?.lowercase()
    CloudService.NONE, CloudService.NAS -> null
}
