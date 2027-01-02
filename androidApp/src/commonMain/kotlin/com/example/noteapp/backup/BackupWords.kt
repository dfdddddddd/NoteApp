package com.example.noteapp.backup

import com.example.noteapp.core.settings.CloudService
import com.example.noteapp.language.appCount
import com.example.noteapp.language.appText
import com.example.noteapp.language.timeAgo
import com.example.noteapp.platform.nowMillis
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.sync.SyncTrouble
import com.example.noteapp.sync.SyncWaiting
import com.example.noteapp.sync.words

/** What went wrong, where sync's own words would speak of syncing. */
fun SyncTrouble.wordsForBackup(): String = when (this) {
    is SyncTrouble.SomeNotes -> appCount(Res.plurals.backup_trouble_notes, count)
    is SyncTrouble.Said -> appText(Res.string.backup_trouble_said, message)
    SyncTrouble.StorageFull -> appText(Res.string.backup_trouble_full)
    else -> words()
}

/** How the backup is going, in one sentence: what is wrong first, then what it waits for. */
fun BackupStatus.words(): String = when {
    running -> appText(Res.string.backup_running)
    trouble != null -> trouble.wordsForBackup()
    service == CloudService.NAS && (waiting == SyncWaiting.CONNECTION || waiting == SyncWaiting.SERVICE) -> appText(Res.string.backup_waiting_nas)
    waiting == SyncWaiting.CONNECTION -> appText(Res.string.sync_waiting_connection)
    waiting == SyncWaiting.WIFI -> appText(Res.string.sync_waiting_wifi)
    waiting == SyncWaiting.SERVICE -> appText(Res.string.backup_waiting_service)
    waitingFiles > 0 -> appCount(Res.plurals.backup_waiting_files, waitingFiles)
    lockedNotes > 0 -> appCount(Res.plurals.backup_locked, lockedNotes)
    putOff > 0 -> appText(Res.string.backup_put_off)
    lastGoodMillis != null -> appText(Res.string.backup_all_there)
    else -> appText(Res.string.backup_never)
}

/** Said whatever else is wrong: it is what somebody wants to know of a backup. */
fun BackupStatus.lastGoodWords(): String? {
    val at = lastGoodMillis ?: return appText(Res.string.backup_never).takeIf { it != words() }
    val now = nowMillis()
    return appText(Res.string.backup_last, if (now - at < 60_000) appText(Res.string.backup_just_now) else timeAgo(at, now))
}
