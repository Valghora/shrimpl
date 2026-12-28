package com.valghora.shrimpl.discovery

import com.valghora.shrimpl.core.build.SigningKeys
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** Discovery's network (R9.4): redirects it follows (R9.2) and ones it rejects, and certificates it can't confirm (R3.2). */
class NetworkTest {
    @Test
    fun resolvesRelativeAndAbsoluteRedirects() {
        assertEquals("https://example.com/a", Network.resolveRedirect("https://example.com/start", "/a"))
        assertEquals("https://example.com/dir/b", Network.resolveRedirect("https://example.com/dir/start", " b "))
        assertEquals("https://other.example/", Network.resolveRedirect("https://example.com/", "https://other.example/"))
    }

    @Test
    fun invalidRedirectIsAnIOException() {
        assertThrows(IOException::class.java) { Network.resolveRedirect("https://example.com/", "/a b") }
        assertThrows(IOException::class.java) { Network.resolveRedirect("https://example.com/", "http://[bad") }
    }

    @Test
    fun aCertificateNoAuthoritySignedNamesItsHost() {
        val key = SigningKeys.generate()
        val password = CharArray(0)
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("site", key.privateKey, password, arrayOf(key.certificate))
        }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
        tls.serverSocketFactory.createServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            // The client hangs up on the certificate, so the server's handshake fails too.
            thread(isDaemon = true) { runCatching { server.accept().use { (it as SSLSocket).startHandshake() } } }
            val failure = assertThrows(UnconfirmedCertificate::class.java) { Network("test").get("https://127.0.0.1:${server.localPort}/") }
            assertEquals("127.0.0.1", failure.host)
        }
    }

    @Test
    fun aServerWithoutTlsHasNoUnconfirmedCertificate() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            thread(isDaemon = true) { runCatching { server.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) } } }
            val failure = assertThrows(IOException::class.java) { Network("test").get("https://127.0.0.1:${server.localPort}/") }
            assertFalse("$failure", failure is UnconfirmedCertificate)
        }
    }
}
