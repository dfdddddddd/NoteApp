package com.example.noteapp.together

import com.example.noteapp.server.RelayServer

/** `bridge…` is the hotspot of this device and comes first: it was switched on for others. `en…` is Wi-Fi or a cable. */
fun hostAddressesOfThisDevice(): List<String> =
    RelayServer.addressesByInterface().filter { (name, _) -> name.startsWith("bridge") || name.startsWith("en") }.sortedBy { (name, _) -> !name.startsWith("bridge") }.map { it.second }.distinct()
