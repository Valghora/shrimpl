package com.valghora.shrimpl.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The answers to a certificate WebView can't confirm (docs/TEMPLATE_SPEC.md T6.25). */
class CertificateAnswerTest {
    @Test
    fun aPrivateHostAsksUntilItsCertificateIsAccepted() {
        assertEquals(CertificateAnswer.ASK, CertificateAnswer.of("192.168.0.1", "A1", null))
        assertEquals(CertificateAnswer.CONTINUE, CertificateAnswer.of("192.168.0.1", "A1", "A1"))
        assertEquals(CertificateAnswer.ASK_AGAIN, CertificateAnswer.of("192.168.0.1", "B2", "A1"))
    }

    @Test
    fun aSiteOnTheInternetIsAlwaysBlocked() {
        assertEquals(CertificateAnswer.BLOCK, CertificateAnswer.of("example.com", "A1", null))
        assertEquals(CertificateAnswer.BLOCK, CertificateAnswer.of("example.com", "A1", "A1"))
    }

    @Test
    fun aCertificateThatCannotBeReadIsBlocked() {
        assertEquals(CertificateAnswer.BLOCK, CertificateAnswer.of("192.168.0.1", null, null))
        assertEquals(CertificateAnswer.BLOCK, CertificateAnswer.of("192.168.0.1", null, "A1"))
    }
}
