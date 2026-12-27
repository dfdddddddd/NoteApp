package com.example.noteapp.lock

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** [FingerprintCiphers] with a key in the Android Keystore. */
class KeystoreCiphers(private val alias: String = "noteapp-fingerprint") : FingerprintCiphers {
    private val store get() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    override fun toClose(): Cipher {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            // Somebody who knows the device's PIN could otherwise add their own finger and be let in.
            .setInvalidatedByBiometricEnrollment(true)
        // For one use after each reading, and by a fingerprint only: not by the PIN. Android 10 does
        // that when nothing is said.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) spec.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec.build()) }.generateKey()
        return Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    override fun toOpen(iv: ByteArray): Cipher {
        val key = checkNotNull(store.getKey(alias, null) as? SecretKey) { "the key is gone" }
        return Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv)) }
    }

    override fun forget() = store.deleteEntry(alias)

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val CIPHER = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
