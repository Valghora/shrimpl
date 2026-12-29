package com.valghora.shrimpl.core.backend

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a certificate's fingerprint is written (docs/SHRIMPL_SPEC.md R5.4). */
class FingerprintsTest {
    @Test
    fun aFingerprintIsShortOnAPageAndNeverCutWhenItIsAlready() {
        val whole = fingerprintOf("7c419e02b65d18f3" + "00".repeat(22) + "a920")
        assertEquals(32, whole.split(":").size)
        assertEquals("7C:41:9E:02:B6:5D:18:F3 … A9:20", shortFingerprint(whole))
        assertEquals("AA:BB", shortFingerprint(fingerprintOf("aabb")))
    }
}
