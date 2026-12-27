@file:OptIn(ExperimentalForeignApi::class, ExperimentalEncodingApi::class)

package com.example.noteapp.lock

import androidx.compose.runtime.Composable
import com.example.noteapp.platform.Keychain
import com.example.noteapp.platform.deviceFiles
import com.example.noteapp.platform.onMainThread
import kotlin.coroutines.resume
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okio.Path
import platform.Foundation.NSError
import platform.LocalAuthentication.LAContext
import platform.LocalAuthentication.LAErrorAppCancel
import platform.LocalAuthentication.LAErrorBiometryNotEnrolled
import platform.LocalAuthentication.LAErrorSystemCancel
import platform.LocalAuthentication.LAErrorUserCancel
import platform.LocalAuthentication.LAPolicyDeviceOwnerAuthenticationWithBiometrics

/** Somebody whose finger or face is about to be looked at, or just was. */
actual class KeyCipher(internal val who: LAContext)

/**
 * The keys of locked notes in the system's keychain, which gives them out only to a finger or a face that the device
 * knew when they were put there. [mark] says that there are some, for asking the keychain would ask the person.
 */
class AppleFingerprintKeys(private val mark: Path) : FingerprintLock {
    private val _isOn = MutableStateFlow(deviceFiles.exists(mark))
    override val isOn: StateFlow<Boolean> = _isOn.asStateFlow()

    override fun toClose(): KeyCipher = KeyCipher(LAContext())

    override fun close(cipher: KeyCipher, keys: Map<String, ByteArray>) {
        require(keys.isNotEmpty()) { "nothing to keep" }
        val text = JsonObject(keys.mapValues { JsonPrimitive(Base64.encode(it.value)) }).toString()
        check(Keychain.put(NAME, text.encodeToByteArray(), cipher.who)) { "the key could not be kept" }
        mark.parent?.let(deviceFiles::createDirectories)
        deviceFiles.write(mark) { writeUtf8("on") }
        _isOn.value = true
    }

    /** The keychain cannot be asked whether the key is still good before the person is; so that comes out in [open]. */
    override fun toOpen(): KeyCipher? = if (_isOn.value) KeyCipher(LAContext()) else null

    override fun open(cipher: KeyCipher): Map<String, ByteArray> {
        val kept = Keychain.get(NAME, cipher.who)
        if (kept == null) turnOff()
        checkNotNull(kept) { "the fingers or faces of this device have changed" }
        return Json.parseToJsonElement(kept.decodeToString()).jsonObject.mapValues { Base64.decode(it.value.jsonPrimitive.content) }
    }

    override fun turnOff() {
        Keychain.delete(NAME)
        runCatching { deviceFiles.delete(mark, mustExist = false) }
        _isOn.value = false
    }

    private companion object { const val NAME = "locked-notes" }
}

private object AppleReader : FingerprintReader {
    override fun readiness(): FingerprintReader.Readiness = memScoped {
        val why = alloc<ObjCObjectVar<NSError?>>()
        when {
            LAContext().canEvaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, why.ptr) -> FingerprintReader.Readiness.READY
            why.value?.code == LAErrorBiometryNotEnrolled -> FingerprintReader.Readiness.NONE_ADDED
            else -> FingerprintReader.Readiness.NOT_POSSIBLE
        }
    }

    override suspend fun read(cipher: KeyCipher, title: String): String? = suspendCancellableCoroutine { waiting ->
        // No button for the device's code: it does not open the keys. "" is how iOS is told so.
        cipher.who.localizedFallbackTitle = ""
        waiting.invokeOnCancellation { cipher.who.invalidate() }
        cipher.who.evaluatePolicy(LAPolicyDeviceOwnerAuthenticationWithBiometrics, title) { yes, why ->
            val said = when {
                yes -> null
                why?.code in setOf(LAErrorUserCancel, LAErrorSystemCancel, LAErrorAppCancel) -> ""
                else -> why?.localizedDescription.orEmpty()
            }
            onMainThread { if (waiting.isActive) waiting.resume(said) }
        }
    }
}

@Composable
actual fun rememberFingerprintReader(): FingerprintReader? = AppleReader
