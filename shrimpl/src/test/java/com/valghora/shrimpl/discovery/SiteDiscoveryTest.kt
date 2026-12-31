package com.valghora.shrimpl.discovery

import com.valghora.shrimpl.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The address people type (R9.1, R9.4: http is upgraded), what an unconfirmed certificate says (R3.2) and the rendered pass's desktop user agent (R9.3). */
class SiteDiscoveryTest {
    @Test
    fun normalizesWhatPeopleType() {
        assertEquals("https://example.com", SiteDiscovery.normalizeUrl("example.com"))
        assertEquals("https://example.com/app", SiteDiscovery.normalizeUrl("  HTTPS://example.com/app "))
        assertEquals("https://example.com/", SiteDiscovery.normalizeUrl("http://example.com/"))
        assertEquals("https://sub.example.co.uk/a?b=1", SiteDiscovery.normalizeUrl("sub.example.co.uk/a?b=1"))
    }

    @Test
    fun rejectsWhatIsNotAWebAddress() {
        listOf("", "   ", "not a url", "localhost", "ftp://example.com", "javascript:alert(1)", "https://").forEach {
            assertNull(it, SiteDiscovery.normalizeUrl(it))
        }
    }

    @Test
    fun anUnconfirmedCertificateIsTheEndOnlyOnTheInternet() {
        for (host in listOf("192.168.0.1", "nas.local", "[fd00::1]")) assertEquals(host, R.string.search_certificate_private, SiteDiscovery.unconfirmedAt(host))
        for (host in listOf("example.com", "8.8.8.8")) assertEquals(host, R.string.search_certificate, SiteDiscovery.unconfirmedAt(host))
    }

    @Test
    fun desktopUserAgentKeepsTheChromeVersion() {
        val webView = "Mozilla/5.0 (Linux; Android 17; Pixel 9; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/145.0.7632.218 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36",
            RenderedPass.desktopUserAgent(webView),
        )
        assertEquals(true, RenderedPass.desktopUserAgent("Unknown/1.0").contains("Chrome/140.0.0.0"))
    }
}
