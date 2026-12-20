package com.valghora.shrimpl.core

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dark-mode fetch reaches only public addresses (docs/TEMPLATE_SPEC.md T6.21). */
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
}
