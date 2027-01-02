package com.example.noteapp.together

import com.example.noteapp.server.RelayServer
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

/**
 * A computer often has networks of its own, made by programs for virtual machines, where nobody else is. The one it
 * goes to the internet by comes first, and those are left out.
 */
fun hostAddressesOfThisComputer(): List<String> {
    val names = runCatching { NetworkInterface.getNetworkInterfaces().asSequence().associate { it.name to it.displayName.orEmpty() } }.getOrDefault(emptyMap())
    return hostAddressesInOrder(RelayServer.addressesByInterface(), names, wayOut())
}

internal fun hostAddressesInOrder(all: List<Pair<String, String>>, displayNames: Map<String, String>, wayOut: String?): List<String> =
    all.filter { (name, _) -> OWN.none { "$name ${displayNames[name].orEmpty()}".contains(it, ignoreCase = true) } }.map { it.second }.distinct().sortedBy { it != wayOut }

/** Nothing is sent: the system only says which of its addresses it would send from. Null without a network. */
private fun wayOut(): String? = runCatching {
    DatagramSocket().use { it.connect(InetAddress.getByName("192.0.2.1"), 9); it.localAddress.hostAddress }
}.getOrNull()

/** What networks are called that lead nowhere else, or to somewhere far away. */
private val OWN = listOf("virtualbox", "vmware", "vmnet", "hyper-v", "vethernet", "docker", "veth", "virbr", "br-", "wsl", "tailscale", "wireguard", "tap-", "tun", "zerotier", "loopback")
