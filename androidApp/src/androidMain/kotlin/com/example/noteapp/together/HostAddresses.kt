package com.example.noteapp.together

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.noteapp.server.RelayServer

/** Not by mobile data or a VPN, where nobody beside this device gets to it. A hotspot of its own comes first: it was switched on for others. */
fun hostAddressesOf(context: Context): List<String> {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val networks = @Suppress("DEPRECATION") manager.allNetworks.mapNotNull { network ->
        val name = manager.getLinkProperties(network)?.interfaceName ?: return@mapNotNull null
        name to (manager.getNetworkCapabilities(network) ?: return@mapNotNull null)
    }
    val closed = networks.filter { (_, can) -> can.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || can.hasTransport(NetworkCapabilities.TRANSPORT_VPN) }.map { it.first }
    return DeviceHost.inOrder(RelayServer.addressesByInterface(), closed.toSet(), networks.map { it.first }.toSet())
}
