package com.example.noteapp.lock

import java.io.File
import java.util.Base64
import javax.crypto.Cipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Where the key comes from that only a fingerprint can use: [KeystoreCiphers], outside of tests. */
interface FingerprintCiphers {
    /** To encrypt with a new key. The one before it is gone. */
    fun toClose(): Cipher

    /** To decrypt what was encrypted with [iv]. Throws when the key is gone, as it is once a fingerprint is added. */
    fun toOpen(iv: ByteArray): Cipher

    fun forget()
}

/**
 * The keys of locked notes, kept on this device so that a fingerprint opens them.
 *
 * What is in [file] is encrypted with a key that never leaves the device's secure hardware, which
 * uses it only for somebody whose fingerprint it has just read. The ciphers handed out here can do
 * nothing before that. The password goes on working, and is needed to turn this on.
 */
class FingerprintKeys(private val file: File, private val ciphers: FingerprintCiphers) : FingerprintLock {
    private val _isOn = MutableStateFlow(file.exists())
    override val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    override fun toClose(): Cipher {
        turnOff()
        return ciphers.toClose()
    }

    override fun close(cipher: Cipher, keys: Map<String, ByteArray>) {
        require(keys.isNotEmpty()) { "nothing to keep" }
        val text = JSONObject(keys.mapValues { Base64.getEncoder().encodeToString(it.value) }).toString()
        val closed = cipher.doFinal(text.encodeToByteArray())
        file.parentFile?.mkdirs()
        val partial = File(file.path + ".tmp")
        partial.writeBytes(byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + closed)
        check(partial.renameTo(file)) { "the key could not be kept" }
        _isOn.value = true
    }

    override fun toOpen(): Cipher? = try {
        val bytes = file.readBytes()
        ciphers.toOpen(bytes.copyOfRange(1, 1 + bytes[0]))
    } catch (_: Exception) {
        turnOff()
        null
    }

    override fun open(cipher: Cipher): Map<String, ByteArray> {
        val bytes = file.readBytes()
        val text = cipher.doFinal(bytes, 1 + bytes[0], bytes.size - 1 - bytes[0]).decodeToString()
        val kept = JSONObject(text)
        return kept.keys().asSequence().associateWith { Base64.getDecoder().decode(kept.getString(it)) }
    }

    override fun turnOff() {
        file.delete()
        runCatching { ciphers.forget() }
        _isOn.value = false
    }
}
