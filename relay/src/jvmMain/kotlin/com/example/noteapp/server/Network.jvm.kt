package com.example.noteapp.server

import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

actual fun secureBytes(count: Int): ByteArray = ByteArray(count).also(SecureRandom()::nextBytes)

internal actual fun localAddresses(): List<Pair<String, String>> = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isVirtual }
        .flatMap { way -> way.inetAddresses.asSequence().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.map { way.name to it.hostAddress } }
        .toList()
}.getOrDefault(emptyList())
