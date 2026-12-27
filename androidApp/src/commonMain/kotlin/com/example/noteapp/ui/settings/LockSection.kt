package com.example.noteapp.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.noteapp.lock.FingerprintReader
import com.example.noteapp.lock.rememberFingerprintReader
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import com.example.noteapp.ui.components.MenuRow
import com.example.noteapp.ui.components.RowLine
import com.example.noteapp.ui.components.SettingRow
import com.example.noteapp.ui.components.SwitchRow
import com.example.noteapp.ui.lock.LocalNoteLock
import com.example.noteapp.ui.lock.LockViewModel
import org.jetbrains.compose.resources.stringResource

const val LOCK_CHANGE_PASSWORD_TAG: String = "lock-change-password"
const val LOCK_NEW_CODE_TAG: String = "lock-new-code"
const val LOCK_NOW_TAG: String = "lock-now"

const val LOCK_FINGERPRINT_SWITCH_TAG: String = "lock-fingerprint-switch"

/** Not there on a device that has nothing to read a fingerprint with. */
@Composable
private fun FingerprintRow(lock: LockViewModel) {
    val reader = rememberFingerprintReader() ?: return
    var readiness by remember { mutableStateOf(reader.readiness()) }
    // The person may come back from adding one in the device's settings.
    LifecycleResumeEffect(reader) {
        readiness = reader.readiness()
        onPauseOrDispose { }
    }
    val on by lock.fingerprintOn.collectAsState()
    if (!on && readiness == FingerprintReader.Readiness.NOT_POSSIBLE) return
    if (!on && readiness == FingerprintReader.Readiness.NONE_ADDED) {
        SettingRow(stringResource(Res.string.lock_fingerprint), detail = stringResource(Res.string.lock_fingerprint_none))
    } else {
        SwitchRow(
            stringResource(Res.string.lock_fingerprint), on, { if (it) lock.turnOnFingerprint() else lock.turnOffFingerprint() },
            Modifier.testTag(LOCK_FINGERPRINT_SWITCH_TAG), stringResource(Res.string.lock_fingerprint_about),
        )
    }
    RowLine()
}

@Composable
fun LockSection() {
    val lock = LocalNoteLock.current
    // Read again whenever a password is chosen or given.
    val changes = lock?.changes?.collectAsState()
    changes?.value
    val hasPassword = lock?.hasPassword == true
    SettingRow(
        stringResource(Res.string.lock_locked_notes),
        detail = stringResource(if (hasPassword) Res.string.lock_settings_about else Res.string.lock_settings_none),
    )
    if (lock == null || !hasPassword) return
    RowLine()
    FingerprintRow(lock)
    if (lock.isUnlocked) MenuRow(stringResource(Res.string.lock_now), lock::lockNow, Modifier.testTag(LOCK_NOW_TAG), icon = Res.drawable.ic_lock)
    MenuRow(stringResource(Res.string.lock_change_password), lock::changePassword, Modifier.testTag(LOCK_CHANGE_PASSWORD_TAG), icon = Res.drawable.ic_edit)
    MenuRow(stringResource(Res.string.lock_new_code), lock::newCode, Modifier.testTag(LOCK_NEW_CODE_TAG), icon = Res.drawable.ic_description)
}
