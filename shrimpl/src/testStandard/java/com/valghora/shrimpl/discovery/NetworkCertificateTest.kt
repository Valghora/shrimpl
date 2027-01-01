package com.valghora.shrimpl.discovery

import com.valghora.shrimpl.core.build.SigningKeys
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Discovery's network (docs/SHRIMPL_SPEC.md R9.4) against a server with a certificate, which the APK Builder's signing keys make. */
class NetworkCertificateTest {
    /** A server at home, whose certificate no authority signed. */
    private val server: SSLServerSocket = run {
        val key = SigningKeys.generate()
        val password = CharArray(0)
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("site", key.privateKey, password, arrayOf(key.certificate))
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")) as SSLServerSocket
    }

    /** R3.2. */
    @Test
    fun aCertificateNoAuthoritySignedNamesItsHost() = server.use {
        // The client hangs up on the certificate, so the server's handshake fails too.
        thread(isDaemon = true) { runCatching { server.accept().use { (it as SSLSocket).startHandshake() } } }
        val failure = assertThrows(UnconfirmedCertificate::class.java) { Network("test").get("https://127.0.0.1:${server.localPort}/") }
        assertEquals("127.0.0.1", failure.host)
    }

    @Test
    fun aRedirectIsNotFollowedToWhereItMayNotReach() = server.use {
        thread(isDaemon = true) {
            runCatching {
                server.accept().use {
                    it.getInputStream().bufferedReader().readLine()
                    it.getOutputStream().write("HTTP/1.1 302 Found\r\nLocation: https://10.99.0.1/\r\nContent-Length: 0\r\n\r\n".toByteArray())
                }
            }
        }
        val asked = mutableListOf<String>()
        trustingAll {
            assertThrows(OutOfReach::class.java) { Network("test", mayReach = { host -> asked += host; host != "10.99.0.1" }).get("https://127.0.0.1:${server.localPort}/") }
        }
        assertEquals(listOf("127.0.0.1", "10.99.0.1"), asked)
    }

    private fun trustingAll(work: () -> Unit) {
        val factory = HttpsURLConnection.getDefaultSSLSocketFactory()
        val verifier = HttpsURLConnection.getDefaultHostnameVerifier()
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit

            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        HttpsURLConnection.setDefaultSSLSocketFactory(SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }.socketFactory)
        HttpsURLConnection.setDefaultHostnameVerifier { _, _ -> true }
        try {
            work()
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(factory)
            HttpsURLConnection.setDefaultHostnameVerifier(verifier)
        }
    }
}
