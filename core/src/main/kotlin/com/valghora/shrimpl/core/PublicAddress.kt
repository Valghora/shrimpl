package com.valghora.shrimpl.core

import java.net.InetAddress

/**
 * Whether an address is on the public internet rather than this device or a local network, for a
 * fetch a page can ask for past CORS (docs/TEMPLATE_SPEC.md T6.21): such a page mustn't reach the
 * device's own servers or a router's.
 */
object PublicAddress {
    fun isPublic(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) {
            return false
        }
        val bytes = address.address
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        return when (bytes.size) {
            // 0.0.0.0/8 ("this network") and 100.64.0.0/10 (carrier-grade NAT).
            4 -> first != 0 && !(first == 100 && second and 0xC0 == 64)
            // fc00::/7, unique local addresses: IPv6's private networks.
            else -> first and 0xFE != 0xFC
        }
    }

    /**
     * Whether [host], found at [addresses], is another device on the local network, which Android 17 keeps from an
     * app without its permission (docs/SHRIMPL_SPEC.md R9.4). A `.local` name is one without an address: finding
     * it takes the permission too.
     */
    fun isLocalNetwork(host: String, addresses: List<InetAddress>): Boolean =
        host.endsWith(".local", ignoreCase = true) ||
            addresses.any { !isPublic(it) && !it.isLoopbackAddress && !it.isAnyLocalAddress }
}
