@file:OptIn(ExperimentalForeignApi::class)

package com.example.noteapp.server

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocPointerTo
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.refTo
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault
import platform.darwin.freeifaddrs
import platform.darwin.getifaddrs
import platform.darwin.ifaddrs
import platform.posix.AF_INET
import platform.posix.IFF_LOOPBACK
import platform.posix.IFF_UP
import platform.posix.sockaddr_in

actual fun secureBytes(count: Int): ByteArray = ByteArray(count).also {
    check(SecRandomCopyBytes(kSecRandomDefault, count.convert(), it.refTo(0)) == errSecSuccess) { "no random numbers" }
}

internal actual fun localAddresses(): List<Pair<String, String>> = memScoped {
    val first = allocPointerTo<ifaddrs>()
    if (getifaddrs(first.ptr) != 0) return emptyList()
    try {
        generateSequence(first.value) { it.pointed.ifa_next }.mapNotNull { at ->
            val way = at.pointed
            val address = way.ifa_addr?.takeIf { it.pointed.sa_family.toInt() == AF_INET } ?: return@mapNotNull null
            val flags = way.ifa_flags.toInt()
            if (flags and IFF_UP == 0 || flags and IFF_LOOPBACK != 0) return@mapNotNull null
            // In the order of the network, whatever the order of this device's own numbers is.
            val bytes = address.reinterpret<sockaddr_in>().pointed.sin_addr.ptr.reinterpret<kotlinx.cinterop.UByteVar>()
            val parts = List(4) { bytes[it].toInt() }
            if (!isSiteLocal(parts)) null else way.ifa_name!!.toKString() to parts.joinToString(".")
        }.toList()
    } finally {
        freeifaddrs(first.value)
    }
}

private fun isSiteLocal(parts: List<Int>) = parts[0] == 10 || (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 192 && parts[1] == 168)
