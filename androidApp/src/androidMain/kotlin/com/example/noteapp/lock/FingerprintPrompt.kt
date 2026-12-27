package com.example.noteapp.lock

import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.noteapp.language.appText
import com.example.noteapp.resources.*
import com.example.noteapp.resources.Res
import javax.crypto.Cipher
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/** Reading a fingerprint, which a test does without a finger. */
interface FingerprintPrompt {
    fun readiness(activity: Activity): FingerprintReader.Readiness

    /** Null when [cipher] may be used now, otherwise what went wrong: empty when the person only said no. */
    suspend fun read(activity: Activity, cipher: Cipher, title: String): String?
}

val LocalFingerprintPrompt = staticCompositionLocalOf<FingerprintPrompt> { AndroidFingerprintPrompt }

/** Android's own window for it, which is above the app and which the app cannot see into. */
object AndroidFingerprintPrompt : FingerprintPrompt {
    override fun readiness(activity: Activity): FingerprintReader.Readiness {
        val manager = activity.getSystemService(BiometricManager::class.java) ?: return FingerprintReader.Readiness.NOT_POSSIBLE
        @Suppress("DEPRECATION")
        val answer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        } else {
            manager.canAuthenticate()
        }
        return when (answer) {
            BiometricManager.BIOMETRIC_SUCCESS -> FingerprintReader.Readiness.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> FingerprintReader.Readiness.NONE_ADDED
            else -> FingerprintReader.Readiness.NOT_POSSIBLE
        }
    }

    override suspend fun read(activity: Activity, cipher: Cipher, title: String): String? = suspendCancellableCoroutine { waiting ->
        val stop = CancellationSignal()
        waiting.invokeOnCancellation { stop.cancel() }
        val executor = activity.mainExecutor
        val prompt = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setNegativeButton(appText(Res.string.lock_fingerprint_no), executor) { _, _ -> waiting.answer("") }
            .setConfirmationRequired(false)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG) }
            .build()
        prompt.authenticate(BiometricPrompt.CryptoObject(cipher), stop, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = waiting.answer(null)

            // A finger that is not known is not the end: the window says so and goes on waiting.
            override fun onAuthenticationError(code: Int, text: CharSequence?) = waiting.answer(
                if (code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED) "" else text?.toString().orEmpty(),
            )
        })
    }

    private fun CancellableContinuation<String?>.answer(text: String?) { if (isActive) resume(text) }
}

@Composable
actual fun rememberFingerprintReader(): FingerprintReader? {
    val activity = LocalActivity.current ?: return null
    val prompt = LocalFingerprintPrompt.current
    return remember(activity, prompt) {
        object : FingerprintReader {
            override fun readiness() = prompt.readiness(activity)
            override suspend fun read(cipher: KeyCipher, title: String) = prompt.read(activity, cipher, title)
        }
    }
}
