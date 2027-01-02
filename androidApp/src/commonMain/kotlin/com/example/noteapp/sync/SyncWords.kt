package com.example.noteapp.sync

import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.core.sync.ServerFault
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.timeAgo
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import org.jetbrains.compose.resources.DrawableResource

fun CloudService.name(): String = when (this) {
    CloudService.NONE -> ""
    CloudService.GOOGLE_DRIVE -> appText(Res.string.sync_google_drive)
    CloudService.ONEDRIVE -> appText(Res.string.sync_onedrive)
    CloudService.NAS -> appText(Res.string.sync_nas)
}

fun SyncTrouble.words(): String = when (this) {
    SyncTrouble.SignIn -> appText(Res.string.sync_trouble_sign_in)
    SyncTrouble.StorageFull -> appText(Res.string.sync_trouble_full)
    SyncTrouble.NewerApp -> appText(Res.string.sync_trouble_newer)
    SyncTrouble.NotRegistered -> appText(Res.string.sync_trouble_unregistered)
    SyncTrouble.NotAllowed -> appText(Res.string.sync_trouble_not_allowed)
    SyncTrouble.NoBrowser -> appText(Res.string.sync_trouble_no_browser)
    SyncTrouble.Offline -> appText(Res.string.sync_trouble_offline)
    SyncTrouble.WrongPassword -> appText(Res.string.sync_nas_wrong_password)
    SyncTrouble.NoAnswer -> appText(Res.string.sync_nas_no_answer)
    SyncTrouble.SamePlace -> appText(Res.string.backup_same_place)
    is SyncTrouble.Server -> words()
    is SyncTrouble.SomeNotes -> appCount(Res.plurals.sync_trouble_notes, count)
    is SyncTrouble.Said -> appText(Res.string.sync_trouble_said, message)
}

private fun SyncTrouble.Server.words(): String = when (fault) {
    ServerFault.BAD_ADDRESS -> appText(Res.string.sync_nas_bad_address)
    ServerFault.NOT_PRIVATE -> appText(Res.string.sync_nas_not_private)
    ServerFault.NOT_WEBDAV -> appText(Res.string.sync_nas_not_webdav)
    ServerFault.ELSEWHERE -> appText(Res.string.sync_nas_elsewhere, detail)
    ServerFault.CERTIFICATE -> appText(Res.string.sync_nas_certificate_changed)
    ServerFault.SIGN_IN_KIND -> appText(Res.string.sync_nas_sign_in_kind)
    ServerFault.NO_FOLDER -> appText(Res.string.sync_nas_no_folder)
    ServerFault.NOT_ALLOWED -> appText(Res.string.sync_nas_not_allowed)
    ServerFault.NOT_RELIABLE -> appText(Res.string.sync_nas_not_reliable, detail)
}

/** How sync is going, in one sentence: what is wrong first, then what it waits for. */
fun SyncStatus.words(): String = when {
    running -> appText(Res.string.sync_running)
    trouble == SyncTrouble.StorageFull && service == CloudService.NAS -> appText(Res.string.sync_nas_full)
    trouble != null -> trouble.words()
    service == CloudService.NAS && (waiting == SyncWaiting.CONNECTION || waiting == SyncWaiting.SERVICE) -> appText(Res.string.sync_nas_waiting)
    waiting == SyncWaiting.CONNECTION -> appText(Res.string.sync_waiting_connection)
    waiting == SyncWaiting.WIFI -> appText(Res.string.sync_waiting_wifi)
    waiting == SyncWaiting.SERVICE -> appText(Res.string.sync_waiting_service)
    waitingFiles > 0 -> appCount(Res.plurals.sync_waiting_files, waitingFiles)
    lastGoodMillis != null && nowMillis() - lastGoodMillis < 60_000 -> appText(Res.string.sync_done_now)
    lastGoodMillis != null -> appText(
        Res.string.sync_done, timeAgo(lastGoodMillis, nowMillis()),
    )
    else -> appText(Res.string.sync_never)
}

/** The answer to somebody who asked for one note. */
fun SyncStatus.wordsForNote(): String =
    if (trouble == null && waiting == null && waitingFiles == 0) appText(Res.string.sync_note_done) else words()

fun SyncStatus.icon(): DrawableResource = when {
    running -> Res.drawable.ic_sync
    trouble != null -> Res.drawable.ic_sync_problem
    waiting != null -> Res.drawable.ic_cloud_off
    waitingFiles > 0 || lastGoodMillis == null -> Res.drawable.ic_cloud_upload
    else -> Res.drawable.ic_cloud_done
}
