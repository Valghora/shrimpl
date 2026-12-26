package com.valghora.shrimpl.core

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The dark-mode fetch reaches only public addresses (docs/TEMPLATE_SPEC.md T6.21); a search asks first for the local network (docs/SHRIMPL_SPEC.md
 * R9.4); a certificate question is for private hosts only (docs/TEMPLATE_SPEC.md T6.25).
 */
class PublicAddressTest {
    private fun public(literal: String) = PublicAddress.isPublic(InetAddress.getByName(literal))

    @Test
    fun theDeviceAndLocalNetworksAreNotPublic() {
        listOf(
            "127.0.0.1", "127.8.9.10", "0.0.0.0", "0.1.2.3", "10.0.0.1", "172.16.5.4", "172.31.255.255",
            "192.168.1.1", "169.254.169.254", "100.64.0.1", "100.127.255.255", "224.0.0.251",
            "::1", "::", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1", "::ffff:192.168.0.1",
        ).forEach { assertFalse(it, public(it)) }
    }

    @Test
    fun internetAddressesArePublic() {
        listOf("8.8.8.8", "1.1.1.1", "172.32.0.1", "100.128.0.1", "100.63.255.255", "2606:4700::1111", "::ffff:8.8.8.8")
            .forEach { assertTrue(it, public(it)) }
    }

    private fun local(host: String, vararg literals: String) = PublicAddress.isLocalNetwork(host, literals.map(InetAddress::getByName))

    @Test
    fun otherDevicesAreOnTheLocalNetworkByAddressOrName() {
        assertTrue(local("192.168.1.10", "192.168.1.10"))
        assertTrue("a public name for a private address", local("nas.example.com", "10.0.0.5"))
        assertTrue("one of several addresses", local("nas.example.com", "2606:4700::1111", "fd12:3456::1"))
        assertTrue("a .local name isn't found without the permission", local("nas.LOCAL"))
    }

    @Test
    fun theInternetTheDeviceItselfAndUnknownNamesAreNot() {
        assertFalse(local("example.com", "8.8.8.8"))
        assertFalse(local("127.0.0.1", "127.0.0.1"))
        assertFalse(local("0.0.0.0", "0.0.0.0"))
        assertFalse(local("nohost.example.com"))
        assertFalse(local("local.example.com", "8.8.8.8"))
    }

    @Test
    fun privateHostsAreAddressesAndNamesNoPublicSiteHas() {
        listOf(
            "192.168.0.1", "10.0.0.2", "100.100.1.1", "127.0.0.1", "[fe80::1]", "[fd12:3456::1]", "::1", "localhost", "router",
            "nas.local", "NAS.LOCAL.", "diskstation.home.arpa", "server.lan", "vm.internal",
        ).forEach { assertTrue(it, PublicAddress.isPrivateHost(it)) }
    }

    @Test
    fun otherHostsAreNotPrivateWhereverTheyLead() {
        listOf(
            "8.8.8.8", "[2606:4700::1111]", "example.com", "192.168.0.1.example.com", "nas.local.example.com", "notlocal.com",
            "fritz.box", "192.168.0.256", "192.168.0", "3232235521", "", ".", "[nonsense:]",
        ).forEach { assertFalse(it, PublicAddress.isPrivateHost(it)) }
    }
}
