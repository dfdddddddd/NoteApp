@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.platform

import com.example.noteapp.core.platform.toBytes
import com.example.noteapp.core.platform.toData
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.LocalAuthentication.LAContext
import platform.Security.SecAccessControlCreateWithFlags
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAccessControlBiometryCurrentSet
import platform.Security.kSecAttrAccessControl
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecUseAuthenticationContext
import platform.Security.kSecValueData

/**
 * What the system keeps secret for this app, by name. It stays on this device: not in a backup, and not in
 * iCloud. What is kept with a [LAContext] is given out only after the person's own finger or face, and is gone for
 * good once somebody adds another finger or face.
 */
internal object Keychain {
    private const val SERVICE = "com.example.noteapp"

    /** A value of the system's own, which the dictionary takes as it is. */
    private class Own(val ref: CFTypeRef?)

    private fun put(all: CFMutableDictionaryRef?, key: CFStringRef?, value: Any) {
        if (value is Own) return CFDictionaryAddValue(all, key, value.ref)
        val held = CFBridgingRetain(value)
        CFDictionaryAddValue(all, key, held)
        CFRelease(held)
    }

    private inline fun <T> query(name: String, more: Map<CFStringRef?, Any>, use: (CFDictionaryRef?) -> T): T {
        val all = CFDictionaryCreateMutable(null, 0, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        put(all, kSecClass, Own(kSecClassGenericPassword))
        put(all, kSecAttrService, SERVICE)
        put(all, kSecAttrAccount, name)
        for ((key, value) in more) put(all, key, value)
        return try { use(all) } finally { CFRelease(all) }
    }

    fun put(name: String, bytes: ByteArray, forWhoOpens: LAContext? = null): Boolean {
        delete(name)
        fun add(more: Map<CFStringRef?, Any>) = query(name, more + (kSecValueData to bytes.toData())) { SecItemAdd(it, null) == errSecSuccess }
        if (forWhoOpens == null) return add(mapOf(kSecAttrAccessible to Own(kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)))
        val access = SecAccessControlCreateWithFlags(null, kSecAttrAccessibleWhenPasscodeSetThisDeviceOnly, kSecAccessControlBiometryCurrentSet, null) ?: return false
        return try { add(mapOf(kSecUseAuthenticationContext to forWhoOpens, kSecAttrAccessControl to Own(access))) } finally { CFRelease(access) }
    }

    /** Null when there is nothing by that name, or not for this person. */
    fun get(name: String, whoOpens: LAContext? = null): ByteArray? = memScoped {
        val found = alloc<CFTypeRefVar>()
        val more = buildMap<CFStringRef?, Any> { put(kSecReturnData, Own(kCFBooleanTrue)); if (whoOpens != null) put(kSecUseAuthenticationContext, whoOpens) }
        val answer = query(name, more) { SecItemCopyMatching(it, found.ptr) }
        if (answer == errSecSuccess) (CFBridgingRelease(found.value) as? NSData)?.toBytes() else null
    }

    fun delete(name: String) { query(name, emptyMap()) { SecItemDelete(it) } }
}
