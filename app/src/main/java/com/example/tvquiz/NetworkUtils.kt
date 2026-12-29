package com.example.tvquiz

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    fun findLocalPrivateIpv4(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }
            .getOrNull()
            .orEmpty()

        val candidates = mutableListOf<Pair<Int, String>>()

        for (iface in interfaces) {
            val isUp = runCatching { iface.isUp }.getOrDefault(false)
            val isLoopback = runCatching { iface.isLoopback }.getOrDefault(true)
            if (!isUp || isLoopback) continue

            val name = iface.name.lowercase()
            val priority = when {
                name.startsWith("wlan") || name.startsWith("eth") -> 0
                name.startsWith("ap") || name.startsWith("softap") -> 1
                else -> 2
            }

            val addresses = runCatching { iface.inetAddresses?.toList() }.getOrNull().orEmpty()
            for (addr in addresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && isPrivateIpv4(addr.hostAddress ?: "")) {
                    candidates.add(priority to addr.hostAddress!!)
                }
            }
        }

        return candidates.minByOrNull { it.first }?.second
    }

    private fun isPrivateIpv4(ip: String): Boolean {
        val parts = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return when {
            parts[0] == 10 -> true
            parts[0] == 192 && parts[1] == 168 -> true
            parts[0] == 172 && parts[1] in 16..31 -> true
            else -> false
        }
    }
}
