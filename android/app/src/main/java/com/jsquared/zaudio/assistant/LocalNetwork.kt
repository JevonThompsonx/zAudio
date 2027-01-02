package com.jsquared.zaudio.assistant

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Whether a host name is the owner's own machine or home network, where plain
 * HTTP is expected. Mirrors the old app's `Uri.isLocal`.
 */
fun isLocalHostName(rawHost: String?): Boolean {
    var host = rawHost?.trim()?.lowercase() ?: return false
    if (host.isEmpty()) return false
    if (host.startsWith("[") && host.endsWith("]")) {
        host = host.substring(1, host.length - 1)
    }
    if (host == "localhost" || host == "::1") return true
    if (host.endsWith(".local")) return true

    ipv4Local(host)?.let { return it }
    if (host.contains(':')) return ipv6Local(host)

    // A bare host name such as "myserver" is reached on the local network.
    if (!host.contains('.')) return true
    return false
}

private fun ipv4Local(host: String): Boolean? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    for (i in 0 until 4) {
        val value = parts[i].toIntOrNull() ?: return null
        if (value !in 0..255) return null
        octets[i] = value
    }
    val a = octets[0]
    val b = octets[1]
    return a == 127 ||
        a == 10 ||
        (a == 172 && b in 16..31) ||
        (a == 192 && b == 168) ||
        (a == 169 && b == 254)
}

private fun ipv6Local(host: String): Boolean {
    if (host == "::1") return true
    val first = host.substringBefore(':').takeIf { it.isNotEmpty() }?.toIntOrNull(16)
    // Link-local is fe80::/10, i.e. the first hextet fe80..febf.
    return first != null && first in 0xFE80..0xFEBF
}

val HttpUrl.isLocalHost: Boolean get() = isLocalHostName(host)

/**
 * The warning rule from the server screen: a key would travel without encryption
 * when the address is not HTTPS and the host is not on the local network.
 */
fun isUnencryptedRemoteAddress(address: String): Boolean {
    val url = Service.address(address).toHttpUrlOrNull() ?: return false
    return url.scheme != "https" && !url.isLocalHost
}
