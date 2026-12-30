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

    /**
     * Whether [host], as an address has it, can only be on this device or a private network: an address that isn't
     * public, or a name that sites on the internet don't have. A name that merely leads to a private address isn't one, since whoever
     * runs the network decides where names lead (docs/TEMPLATE_SPEC.md T6.25).
     */
    fun isPrivateHost(host: String): Boolean {
        val name = host.removeSurrounding("[", "]").removeSuffix(".").lowercase()
        if (':' in name || IPV4.matches(name)) return runCatching { !isPublic(InetAddress.getByName(name)) }.getOrDefault(false)
        // A name of digits alone is an IPv4 address in another notation.
        return name.any(Char::isLetter) && ('.' !in name || PRIVATE_DOMAINS.any(name::endsWith))
    }

    private val IPV4 = Regex("""((25[0-5]|2[0-4]\d|1?\d?\d)(\.(?!$)|$)){4}""")

    /**
     * `.local` (RFC 6762), `.home.arpa` (RFC 8375) and ICANN's `.internal` are reserved for private networks. The others
     * are only commonly used there (RFC 6762, appendix G): one that ICANN ever gives out has to go.
     */
    private val PRIVATE_DOMAINS = listOf(".local", ".home.arpa", ".internal", ".intranet", ".private", ".corp", ".home", ".lan")
}
